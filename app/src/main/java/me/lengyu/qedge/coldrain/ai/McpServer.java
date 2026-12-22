package me.lengyu.qedge.coldrain.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.NetworkInterface;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import me.lengyu.qedge.coldrain.ColdRainCore;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.LogUtils;

/**
 * 正向 MCP 服务：模块自己当 MCP 服务端，把大肥鱼的工具接口暴露给外部应用。
 *
 * 无第三方依赖，极简 Streamable HTTP + JSON-RPC 2.0（POST）。
 * 支持 initialize / notifications/initialized / ping / tools/list / tools/call。
 * 外部调用一律按主人身份执行，需要操作某个群/好友时由外部显式传 group / uin。
 */
public final class McpServer {

    private static final String TAG = "McpServer";

    public static final String CFG_ENABLED = "ai_mcp_server_enabled";
    public static final String CFG_PORT = "ai_mcp_server_port";
    public static final String CFG_TOKEN = "ai_mcp_server_token";
    public static final int DEFAULT_PORT = 8765;

    private static final int MIN_PORT = 1024;
    private static final int MAX_BODY = 4 * 1024 * 1024;
    private static final String SESSION_ID = "qedge-mcp";

    private static final McpServer INSTANCE = new McpServer();

    public static McpServer getInstance() {
        return INSTANCE;
    }

    private final Object lock = new Object();
    private volatile boolean running = false;
    private volatile int port = DEFAULT_PORT;
    private volatile String lastError = "";
    private ServerSocket serverSocket;
    private Thread acceptThread;
    private ExecutorService workers;

    private McpServer() {
    }

    // ---------------------------------------------------------------- 配置

    public static boolean isEnabled() {
        return configBoolean(CFG_ENABLED, false);
    }

    /** 面板里配置的端口，超出范围回落到默认值 */
    public static int configuredPort() {
        int p = configInt(CFG_PORT, DEFAULT_PORT);
        return p >= MIN_PORT && p <= 65535 ? p : DEFAULT_PORT;
    }

    public static String configuredToken() {
        String t = configString(CFG_TOKEN, "");
        return t == null ? "" : t.trim();
    }

    /** 当前实际监听端口，未启动时为 0 */
    public int currentPort() {
        return running ? port : 0;
    }

    public boolean isRunning() {
        return running;
    }

    public String lastError() {
        return lastError;
    }

    /**
     * 只允许宿主主进程监听：QQ 有 main / :MSF / :tool / :peak 等多个进程，
     * 每个进程都会跑 ColdRainCore.init → sync()，谁先抢到端口谁 running=true，
     * 其余进程一直 EADDRINUSE，且悬浮球会跟着「哪个进程抢到」乱跑。
     * 进程名未知时按主进程处理，避免拿不到进程名导致服务完全不启动。
     */
    private static boolean isHostMainProcess() {
        String pkg = HostInfo.packageName;
        String proc = HostInfo.processName;
        // 模块自身 APK 进程（packageName 未初始化）不承载 MCP 服务
        if (pkg == null || pkg.isEmpty()) return false;
        if (proc == null || proc.isEmpty()) return true;
        return pkg.equals(proc);
    }

    /** 按配置启动/停止/重启；开关或端口变化后调用它即可 */
    public void sync() {
        if (!isHostMainProcess()) return;
        if (!isEnabled()) {
            stop();
            McpWindow.sync();
            return;
        }
        int target = configuredPort();
        synchronized (lock) {
            if (running && port == target) {
                McpWindow.sync();
                return;
            }
            stopLocked();
            startLocked(target);
        }
        McpWindow.sync();
    }

    public void stop() {
        synchronized (lock) {
            stopLocked();
        }
    }

    // ---------------------------------------------------------------- 生命周期

    private void startLocked(int target) {
        lastError = "";
        ServerSocket socket = null;
        try {
            socket = new ServerSocket();
            socket.setReuseAddress(true);
            socket.bind(new InetSocketAddress("0.0.0.0", target));
        } catch (Throwable e) {
            lastError = e.getMessage() == null ? e.toString() : e.getMessage();
            LogUtils.e(TAG, "启动失败 端口=" + target + " " + lastError);
            try {
                if (socket != null) socket.close();
            } catch (Throwable ignored) {
            }
            return;
        }
        serverSocket = socket;
        final ServerSocket listening = socket;
        port = target;
        running = true;
        workers = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "qedge-mcp-worker");
            t.setDaemon(true);
            return t;
        });
        acceptThread = new Thread(() -> acceptLoop(listening), "qedge-mcp-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    private void stopLocked() {
        running = false;
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (Throwable ignored) {
            }
            serverSocket = null;
        }
        if (workers != null) {
            workers.shutdownNow();
            workers = null;
        }
        acceptThread = null;
    }

    private void acceptLoop(ServerSocket socket) {
        while (running && socket != null && !socket.isClosed()) {
            try {
                Socket client = socket.accept();
                ExecutorService pool = workers;
                if (pool == null || pool.isShutdown()) {
                    closeQuietly(client);
                    break;
                }
                pool.submit(() -> handle(client));
            } catch (Throwable e) {
                if (!running) break;
                LogUtils.e(TAG, "accept 失败: " + e.getMessage());
                break;
            }
        }
    }

    // ---------------------------------------------------------------- 请求处理

    private void handle(Socket client) {
        try {
            client.setSoTimeout(20000);
            // readLine 逐字节读，套一层缓冲避免每次 read() 都走一次 socket 系统调用
            InputStream in = new BufferedInputStream(client.getInputStream(), 4096);
            String requestLine = readLine(in);
            if (requestLine == null) return;
            String[] parts = requestLine.split(" ");
            String method = parts.length > 0 ? parts[0].toUpperCase(Locale.ROOT) : "";
            String target = parts.length > 1 ? parts[1] : "/";
            int queryIndex = target.indexOf('?');
            String query = queryIndex >= 0 ? target.substring(queryIndex + 1) : "";

            Map<String, String> headers = new LinkedHashMap<>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int idx = line.indexOf(':');
                if (idx > 0) {
                    headers.put(line.substring(0, idx).trim().toLowerCase(Locale.ROOT), line.substring(idx + 1).trim());
                }
            }

            if ("OPTIONS".equals(method)) {
                respond(client, 204, "No Content", null, "", false);
                return;
            }
            if ("GET".equals(method) || "HEAD".equals(method)) {
                // 未提供 SSE 流，按规范返回 405，客户端会继续走 POST
                respond(client, 405, "Method Not Allowed", "application/json",
                        "{\"error\":\"POST only\"}", true);
                return;
            }
            if ("DELETE".equals(method)) {
                respond(client, 200, "OK", "application/json", "{}", true);
                return;
            }
            if (!"POST".equals(method)) {
                respond(client, 405, "Method Not Allowed", "application/json",
                        "{\"error\":\"POST only\"}", true);
                return;
            }
            if (!authorized(headers, query)) {
                respond(client, 401, "Unauthorized", "application/json",
                        "{\"error\":\"invalid token\"}", false);
                return;
            }

            byte[] raw;
            try {
                raw = readBody(in, headers);
            } catch (IOException e) {
                respond(client, 413, "Payload Too Large", "application/json",
                        "{\"error\":\"body too large\"}", true);
                return;
            }

            String text = new String(raw, StandardCharsets.UTF_8);
            JSONObject request;
            try {
                request = new JSONObject(text);
            } catch (Throwable e) {
                respond(client, 200, "OK", "application/json",
                        rpcError(JSONObject.NULL, -32700, "解析失败: " + e.getMessage()), true);
                return;
            }

            String rpcMethod = request.optString("method", "");
            boolean notification = !request.has("id") || request.isNull("id");
            if (notification) {
                // notifications/initialized 等通知直接收下
                if ("notifications/initialized".equals(rpcMethod)) {
                    LogUtils.i(TAG, "外部客户端初始化完成");
                }
                respond(client, 202, "Accepted", null, "", false);
                return;
            }

            Object id = request.opt("id");
            String body = dispatchRpc(rpcMethod, request.optJSONObject("params"), id);
            respond(client, 200, "OK", "application/json", body, true);
        } catch (Throwable e) {
            LogUtils.e(TAG, "处理请求失败: " + e.getMessage());
        } finally {
            closeQuietly(client);
        }
    }

    private String dispatchRpc(String method, JSONObject params, Object id) {
        switch (method) {
            case "initialize": {
                String requested = params == null ? "" : params.optString("protocolVersion", "");
                String version = requested == null || requested.trim().isEmpty()
                        ? "2024-11-05" : requested.trim();
                JSONObject toolsCap = new JSONObject();
                toolsCap = put(toolsCap, "listChanged", false);
                JSONObject capabilities = new JSONObject();
                capabilities = put(capabilities, "tools", toolsCap);
                JSONObject info = new JSONObject();
                info = put(info, "name", "大肥鱼");
                info = put(info, "version", "1.0.0");
                JSONObject out = new JSONObject();
                out = put(out, "protocolVersion", version);
                out = put(out, "capabilities", capabilities);
                out = put(out, "serverInfo", info);
                out = put(out, "instructions", "大肥鱼工具接口。发送消息类工具必须显式传 group / uin；返回内容是工具原始 JSON。");
                return rpcResult(id, out);
            }
            case "ping":
                return rpcResult(id, new JSONObject());
            case "tools/list": {
                JSONObject out = new JSONObject();
                out = put(out, "tools", toolList());
                return rpcResult(id, out);
            }
            case "tools/call": {
                String name = params == null ? "" : params.optString("name", "");
                JSONObject arguments = params == null ? null : params.optJSONObject("arguments");
                if (arguments == null) arguments = new JSONObject();
                String result;
                try {
                    result = ColdRainAi.getInstance().callExternalTool(name, arguments);
                } catch (Throwable e) {
                    result = "{\"ok\":false,\"error\":\"" + escape(e.getMessage() == null ? e.toString() : e.getMessage()) + "\"}";
                }
                ToolLog.write("external-mcp", name, arguments.toString(), result);
                boolean failed = result == null || result.contains("\"ok\":false");
                JSONObject content = new JSONObject();
                content = put(content, "type", "text");
                content = put(content, "text", result == null ? "" : result);
                JSONArray contentArray = new JSONArray();
                contentArray.put(content);
                JSONObject out = new JSONObject();
                out = put(out, "content", contentArray);
                out = put(out, "isError", failed);
                return rpcResult(id, out);
            }
            case "resources/list": {
                JSONObject out = new JSONObject();
                out = put(out, "resources", new JSONArray());
                return rpcResult(id, out);
            }
            case "prompts/list": {
                JSONObject out = new JSONObject();
                out = put(out, "prompts", new JSONArray());
                return rpcResult(id, out);
            }
            default:
                return rpcError(id, -32601, "未知方法: " + method);
        }
    }

    private JSONArray toolList() {
        JSONArray array = new JSONArray();
        List<JSONObject> definitions;
        try {
            definitions = ColdRainAi.getInstance().externalTools();
        } catch (Throwable e) {
            LogUtils.e(TAG, "读取工具列表失败: " + e.getMessage());
            return array;
        }
        if (definitions == null) return array;
        for (JSONObject def : definitions) {
            JSONObject fn = def == null ? null : def.optJSONObject("function");
            if (fn == null) continue;
            String name = fn.optString("name", "");
            if (name.isEmpty()) continue;
            JSONObject tool = new JSONObject();
            tool = put(tool, "name", name);
            tool = put(tool, "description", fn.optString("description", ""));
            JSONObject schema = fn.optJSONObject("parameters");
            if (schema == null) {
                schema = new JSONObject();
                schema = put(schema, "type", "object");
                schema = put(schema, "properties", new JSONObject());
            }
            tool = put(tool, "inputSchema", schema);
            array.put(tool);
        }
        return array;
    }

    // ---------------------------------------------------------------- 鉴权

    private boolean authorized(Map<String, String> headers, String query) {
        String expected = configuredToken();
        if (expected.isEmpty()) return true;
        String auth = headers.get("authorization");
        if (auth != null && auth.trim().equalsIgnoreCase("Bearer " + expected)) {
            return true;
        }
        if (query != null && !query.isEmpty()) {
            for (String pair : query.split("&")) {
                int idx = pair.indexOf('=');
                if (idx > 0 && "token".equals(pair.substring(0, idx))
                        && expected.equals(pair.substring(idx + 1))) {
                    return true;
                }
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- HTTP 工具

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        int c;
        boolean any = false;
        while ((c = in.read()) != -1) {
            any = true;
            if (c == '\n') break;
            if (c != '\r') buffer.write(c);
            if (buffer.size() > 8192) break;
        }
        if (!any && buffer.size() == 0) return null;
        return new String(buffer.toByteArray(), StandardCharsets.ISO_8859_1);
    }

    private static byte[] readBody(InputStream in, Map<String, String> headers) throws IOException {
        String encoding = headers.get("transfer-encoding");
        if (encoding != null && encoding.toLowerCase(Locale.ROOT).contains("chunked")) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            while (out.size() <= MAX_BODY) {
                String line = readLine(in);
                if (line == null) break;
                int semi = line.indexOf(';');
                if (semi >= 0) line = line.substring(0, semi);
                line = line.trim();
                if (line.isEmpty()) continue;
                int size;
                try {
                    size = Integer.parseInt(line, 16);
                } catch (Throwable e) {
                    break;
                }
                if (size <= 0) {
                    readLine(in);
                    break;
                }
                byte[] chunk = new byte[size];
                int read = 0;
                while (read < size) {
                    int n = in.read(chunk, read, size - read);
                    if (n < 0) break;
                    read += n;
                }
                out.write(chunk, 0, read);
                readLine(in);
            }
            return out.toByteArray();
        }
        int length = 0;
        String contentLength = headers.get("content-length");
        if (contentLength != null) {
            try {
                length = Integer.parseInt(contentLength.trim());
            } catch (Throwable ignored) {
            }
        }
        if (length <= 0) return new byte[0];
        if (length > MAX_BODY) throw new IOException("body too large");
        byte[] body = new byte[length];
        int read = 0;
        while (read < length) {
            int n = in.read(body, read, length - read);
            if (n < 0) break;
            read += n;
        }
        return body;
    }

    private void respond(Socket client, int code, String reason, String contentType,
                         String body, boolean withSession) {
        byte[] payload = body == null ? new byte[0] : body.getBytes(StandardCharsets.UTF_8);
        StringBuilder head = new StringBuilder();
        head.append("HTTP/1.1 ").append(code).append(' ').append(reason).append("\r\n");
        if (contentType != null && !contentType.isEmpty()) {
            head.append("Content-Type: ").append(contentType).append("; charset=utf-8\r\n");
        }
        if (withSession) {
            head.append("Mcp-Session-Id: ").append(SESSION_ID).append("\r\n");
            head.append("Mcp-Protocol-Version: 2024-11-05\r\n");
        }
        head.append("Access-Control-Allow-Origin: *\r\n");
        head.append("Access-Control-Allow-Methods: POST, GET, OPTIONS, DELETE\r\n");
        head.append("Access-Control-Allow-Headers: Content-Type, Authorization, Mcp-Session-Id, Mcp-Protocol-Version\r\n");
        head.append("Access-Control-Expose-Headers: Mcp-Session-Id, Mcp-Protocol-Version\r\n");
        head.append("Content-Length: ").append(payload.length).append("\r\n");
        head.append("Connection: close\r\n\r\n");
        try {
            OutputStream out = client.getOutputStream();
            out.write(head.toString().getBytes(StandardCharsets.ISO_8859_1));
            out.write(payload);
            out.flush();
        } catch (Throwable e) {
            LogUtils.e(TAG, "写响应失败: " + e.getMessage());
        }
    }

    private static void closeQuietly(Socket socket) {
        if (socket == null) return;
        try {
            socket.close();
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- JSON 工具

    private static JSONObject put(JSONObject target, String key, Object value) {
        try {
            target.put(key, value == null ? JSONObject.NULL : value);
        } catch (Throwable ignored) {
        }
        return target;
    }

    private static String rpcResult(Object id, JSONObject result) {
        JSONObject out = new JSONObject();
        out = put(out, "jsonrpc", "2.0");
        out = put(out, "id", id);
        out = put(out, "result", result);
        return out.toString();
    }

    private static String rpcError(Object id, int code, String message) {
        JSONObject error = new JSONObject();
        error = put(error, "code", code);
        error = put(error, "message", message);
        JSONObject out = new JSONObject();
        out = put(out, "jsonrpc", "2.0");
        out = put(out, "id", id);
        out = put(out, "error", error);
        return out.toString();
    }

    private static String escape(String text) {
        if (text == null) return "";
        return text.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }

    // ---------------------------------------------------------------- 地址展示

    /** 面板展示用：本机可连的地址（局域网 IPv4 在前） */
    public static List<String> addresses(int port) {
        List<String> lan = new ArrayList<>();
        List<String> loopback = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> interfaces = NetworkInterface.getNetworkInterfaces();
            while (interfaces != null && interfaces.hasMoreElements()) {
                NetworkInterface ni = interfaces.nextElement();
                try {
                    if (!ni.isUp() || ni.isLoopback()) continue;
                    Enumeration<InetAddress> addresses = ni.getInetAddresses();
                    while (addresses.hasMoreElements()) {
                        InetAddress address = addresses.nextElement();
                        if (address instanceof Inet4Address && !address.isLoopbackAddress()) {
                            String host = address.getHostAddress();
                            if (host != null && !host.isEmpty()) lan.add("http://" + host + ":" + port + "/mcp");
                        }
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable e) {
            LogUtils.e(TAG, "枚举网卡失败: " + e.getMessage());
        }
        loopback.add("http://127.0.0.1:" + port + "/mcp");
        List<String> out = new ArrayList<>(lan);
        out.addAll(loopback);
        return Collections.unmodifiableList(out);
    }

    private static boolean configBoolean(String key, boolean def) {
        try {
            return ColdRainCore.getInstance().getConfigBoolean(key, def);
        } catch (Throwable e) {
            return def;
        }
    }

    private static int configInt(String key, int def) {
        try {
            return ColdRainCore.getInstance().getConfigInt(key, def);
        } catch (Throwable e) {
            return def;
        }
    }

    private static String configString(String key, String def) {
        try {
            String v = ColdRainCore.getInstance().getConfigString(key, def);
            return v == null ? def : v;
        } catch (Throwable e) {
            return def;
        }
    }
}
