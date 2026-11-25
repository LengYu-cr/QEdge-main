package me.lengyu.qedge.coldrain.ai;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import me.lengyu.qedge.coldrain.ColdRainCore;
import me.lengyu.qedge.utils.LogUtils;

/**
 * 外部 MCP（Model Context Protocol）客户端，支持多个服务。
 *
 * 配置存在 ai_mcp_servers（JSON 数组），ai_mcp_enabled 是总开关；
 * 每个服务有自己的开关，连接/列工具失败一次就自动把它关掉，避免每次聊天都卡在超时上。
 *
 * 只走 Streamable HTTP：POST JSON-RPC，响应支持普通 JSON 与 text/event-stream。
 * 对外工具名统一为 mcp_<服务名>_<原工具名>。
 */
public final class McpClient {

    public static final String CFG_ENABLED = "ai_mcp_enabled";
    public static final String CFG_SERVERS = "ai_mcp_servers";
    public static final String DEFAULT_NAME = "mt";

    private static final String LEGACY_NAME = "ai_mcp_name";
    private static final String LEGACY_URL = "ai_mcp_url";
    private static final String LEGACY_TOKEN = "ai_mcp_token";

    private static final String TAG = "McpClient";
    private static final long CACHE_MS = 10 * 60 * 1000L;
    private static final long FAIL_BACKOFF_MS = 5 * 60 * 1000L;
    private static final int MAX_TOOLS_PER_SERVER = 30;
    private static final int MAX_TOTAL_TOOLS = 40;
    private static final int CONNECT_TIMEOUT = 5000;
    /** 初始化 / 列工具这类控制消息，卡住就尽快放弃，别拖慢聊天 */
    private static final int CONTROL_TIMEOUT = 20000;
    /** 真正执行工具的调用可以慢一点 */
    private static final int READ_TIMEOUT = 60000;

    private static final Object LOCK = new Object();
    private static final Map<String, ServerState> STATES = new LinkedHashMap<>();
    private static final Map<String, ToolRef> TOOL_INDEX = new LinkedHashMap<>();

    private McpClient() {
    }

    // ---------------------------------------------------------------- 配置

    /** 一个 MCP 服务的配置，面板直接读写这些字段 */
    public static final class ServerConfig {
        public String name;
        public String url;
        public String token;
        public boolean enabled;
        /** 最低使用权限：0=普通群友，1=本群代管，2=主人/全局代管 */
        public int minPerm;
        public String lastError;

        public ServerConfig() {
            name = "";
            url = "";
            token = "";
            enabled = true;
            minPerm = 1;
            lastError = "";
        }

        public ServerConfig(String name, String url, String token, boolean enabled) {
            this(name, url, token, enabled, 1);
        }

        public ServerConfig(String name, String url, String token, boolean enabled, int minPerm) {
            this.name = name == null ? "" : name;
            this.url = url == null ? "" : url;
            this.token = token == null ? "" : token;
            this.enabled = enabled;
            this.minPerm = minPerm < 0 ? 0 : (minPerm > 2 ? 2 : minPerm);
            this.lastError = "";
        }

        public String key() {
            return name + "|" + url + "|" + token;
        }

        public String label() {
            return name == null || name.trim().isEmpty() ? "MCP" : name.trim();
        }
    }

    public static boolean isEnabled() {
        return cfg(CFG_ENABLED, "false").equalsIgnoreCase("true");
    }

    public static List<ServerConfig> servers() {
        List<ServerConfig> list = new ArrayList<>();
        String raw = cfg(CFG_SERVERS, "");
        if (raw != null && !raw.trim().isEmpty()) {
            try {
                JSONArray array = new JSONArray(raw);
                for (int i = 0; i < array.length(); i++) {
                    JSONObject obj = array.optJSONObject(i);
                    if (obj == null) continue;
                    ServerConfig c = new ServerConfig();
                    c.name = obj.optString("name", DEFAULT_NAME);
                    c.url = obj.optString("url", "");
                    c.token = obj.optString("token", "");
                    c.enabled = obj.optBoolean("enabled", true);
                    c.minPerm = obj.optInt("min_perm", 1);
                    if (c.minPerm < 0) c.minPerm = 0;
                    if (c.minPerm > 2) c.minPerm = 2;
                    c.lastError = obj.optString("last_error", "");
                    if (!c.url.trim().isEmpty()) list.add(c);
                }
            } catch (Throwable e) {
                LogUtils.e(TAG, "解析 MCP 配置失败: " + e.getMessage());
            }
        }
        if (list.isEmpty()) {
            // 老版本只支持单个服务，第一次进来时迁移过来
            String oldUrl = cfg(LEGACY_URL, "");
            if (oldUrl != null && !oldUrl.trim().isEmpty()) {
                ServerConfig c = new ServerConfig(cfg(LEGACY_NAME, DEFAULT_NAME).trim(), oldUrl.trim(),
                        cfg(LEGACY_TOKEN, ""), true);
                list.add(c);
                saveServers(list);
            }
        }
        return list;
    }

    public static void saveServers(List<ServerConfig> list) {
        JSONArray array = new JSONArray();
        if (list != null) {
            for (ServerConfig c : list) {
                JSONObject obj = new JSONObject();
                try {
                    obj.put("name", c.name == null ? "" : c.name);
                    obj.put("url", c.url == null ? "" : c.url);
                    obj.put("token", c.token == null ? "" : c.token);
                    obj.put("enabled", c.enabled);
                    obj.put("min_perm", c.minPerm);
                    if (c.lastError != null && !c.lastError.isEmpty()) {
                        obj.put("last_error", c.lastError);
                    }
                } catch (Throwable ignored) {
                }
                array.put(obj);
            }
        }
        try {
            ColdRainCore.getInstance().setConfigString(CFG_SERVERS, array.toString());
        } catch (Throwable e) {
            LogUtils.e(TAG, "保存 MCP 配置失败: " + e.getMessage());
        }
    }

    /** 配置变更后清空连接状态，下次对话按新配置重连 */
    public static void resetStates() {
        synchronized (LOCK) {
            STATES.clear();
            TOOL_INDEX.clear();
        }
    }

    /**
     * 面板用：逐个尝试连接已启用的服务，连不上的自动停用并写回配置。
     * 返回最新的服务列表，面板直接刷新即可。
     */
    public static List<ServerConfig> probeServers() {
        if (!isEnabled()) return servers();
        List<ServerConfig> list = servers();
        List<ServerConfig> failed = null;
        synchronized (LOCK) {
            long now = System.currentTimeMillis();
            for (ServerConfig c : list) {
                if (!c.enabled) continue;
                ServerState state = STATES.get(c.key());
                if (state == null) {
                    state = new ServerState();
                    STATES.put(c.key(), state);
                }
                if (state.session != null) continue;
                try {
                    connect(state, c);
                } catch (Throwable e) {
                    String message = e.getMessage() == null ? e.toString() : e.getMessage();
                    state.failAt = now + FAIL_BACKOFF_MS;
                    state.session = null;
                    state.remoteTools.clear();
                    state.lastError = message;
                    c.enabled = false;
                    c.lastError = message;
                    if (failed == null) failed = new ArrayList<>();
                    failed.add(c);
                    LogUtils.e(TAG, "探测 " + c.label() + " 失败: " + message);
                }
            }
        }
        if (failed == null) return list;

        // 基于磁盘里的最新配置批量停用，避免覆盖用户刚做的其他修改
        List<ServerConfig> latest = servers();
        for (ServerConfig failure : failed) {
            for (ServerConfig c : latest) {
                if (c.key().equals(failure.key())) {
                    c.enabled = false;
                    c.lastError = failure.lastError;
                }
            }
            ToolLog.write("", "mcp_connect", failure.key(), "连接失败，已自动停用：" + failure.lastError);
        }
        saveServers(latest);
        return latest;
    }

    private static String cfg(String key, String def) {
        try {
            String v = ColdRainCore.getInstance().getConfigString(key, def);
            return v == null ? def : v;
        } catch (Throwable e) {
            return def;
        }
    }

    // ---------------------------------------------------------------- 工具表

    /**
     * 给 AI 的 tools 字段：只返回调用者权限够用的服务工具，连接失败的服务会被自动停用。
     *
     * @param perm 当前调用者代管等级：0=普通群友，1=本群代管，2=主人/全局代管
     */
    public static List<JSONObject> tools(int perm) {
        List<JSONObject> out = new ArrayList<>();
        if (!isEnabled()) return out;
        List<ServerConfig> list = servers();
        if (list.isEmpty()) return out;

        List<ServerConfig> failed = null;
        synchronized (LOCK) {
            Set<String> alive = new HashSet<>();
            for (ServerConfig c : list) alive.add(c.key());
            STATES.keySet().retainAll(alive);
            TOOL_INDEX.clear();

            long now = System.currentTimeMillis();
            int indexed = 0;
            for (ServerConfig c : list) {
                if (!c.enabled) continue;
                if (indexed >= MAX_TOTAL_TOOLS) break;
                ServerState state = STATES.get(c.key());
                if (state == null) {
                    state = new ServerState();
                    STATES.put(c.key(), state);
                }
                boolean fresh = !state.remoteTools.isEmpty() && now - state.cacheAt < CACHE_MS;
                if (!fresh && now >= state.failAt) {
                    try {
                        connect(state, c);
                    } catch (Throwable e) {
                        String message = e.getMessage() == null ? e.toString() : e.getMessage();
                        state.failAt = now + FAIL_BACKOFF_MS;
                        state.session = null;
                        state.remoteTools.clear();
                        LogUtils.e(TAG, "连接 " + c.label() + " 失败: " + message);
                        if (failed == null) failed = new ArrayList<>();
                        c.enabled = false;
                        c.lastError = message;
                        failed.add(c);
                    }
                }
                if (!c.enabled) continue;

                String prefix = uniquePrefix(c, list);
                Set<String> used = new HashSet<>();
                int count = 0;
                for (RemoteTool tool : state.remoteTools) {
                    if (count >= MAX_TOOLS_PER_SERVER || indexed >= MAX_TOTAL_TOOLS) break;
                    if (tool.name == null || tool.name.isEmpty()) continue;
                    String exposed = prefix + "_" + sanitize(tool.name);
                    if (exposed.length() > 60) exposed = exposed.substring(0, 60);
                    while (used.contains(exposed) || TOOL_INDEX.containsKey(exposed)) exposed = exposed + "x";
                    used.add(exposed);
                    TOOL_INDEX.put(exposed, new ToolRef(c.key(), tool.name, c.minPerm));
                    indexed++;
                    count++;
                    // 索引始终建全量，返回给模型的列表才按权限过滤
                    if (perm >= c.minPerm) out.add(schemaOf(exposed, tool));
                }
            }
        }
        if (failed != null) {
            for (ServerConfig c : failed) disableServer(c.key(), c.lastError);
        }
        return out;
    }

    public static boolean hasTool(String name, int perm) {
        if (name == null || name.isEmpty() || !isEnabled()) return false;
        synchronized (LOCK) {
            ToolRef ref = TOOL_INDEX.get(name);
            return ref != null && perm >= ref.minPerm;
        }
    }

    /** 这个工具是否存在（不管权限），用来区分“没权限”和“编造工具” */
    public static boolean exists(String name) {
        if (name == null || name.isEmpty() || !isEnabled()) return false;
        synchronized (LOCK) {
            return TOOL_INDEX.containsKey(name);
        }
    }

    /** 执行一个 MCP 工具，返回和内置工具一致的 {ok,...} 结构，不抛异常 */
    public static String call(String exposedName, String argsJson, int perm) {
        if (!isEnabled()) return error(exposedName, "外部 MCP 未开启");
        JSONObject arguments;
        try {
            arguments = argsJson == null || argsJson.trim().isEmpty()
                    ? new JSONObject() : new JSONObject(argsJson);
        } catch (Throwable e) {
            return error(exposedName, "参数不是合法 JSON: " + e.getMessage());
        }

        ToolRef ref;
        synchronized (LOCK) {
            ref = TOOL_INDEX.get(exposedName);
        }
        if (ref == null) {
            tools(perm);
            synchronized (LOCK) {
                ref = TOOL_INDEX.get(exposedName);
            }
        }
        if (ref == null) return error(exposedName, "MCP 里找不到这个工具，可能服务已停用或被删掉了");
        if (perm < ref.minPerm) return error(exposedName, "权限不足：该 MCP 服务要求更高权限");

        ServerConfig config = findServer(ref.serverKey);
        if (config == null) return error(exposedName, "MCP 服务已被删除");
        if (!config.enabled) return error(exposedName, "该 MCP 服务已停用");
        if (perm < config.minPerm) return error(exposedName, "权限不足：该 MCP 服务要求更高权限");

        Session session = ensureSession(config);
        if (session == null) {
            String message = lastErrorOf(ref.serverKey);
            disableServer(ref.serverKey, message.isEmpty() ? "连接失败" : message);
            return error(exposedName, "MCP 服务连接失败：" + (message.isEmpty() ? "未知原因" : message));
        }

        try {
            return buildResult(exposedName, session.callTool(ref.remoteName, arguments));
        } catch (Throwable e) {
            String message = e.getMessage() == null ? e.toString() : e.getMessage();
            String lower = message.toLowerCase(Locale.ROOT);
            // 会话失效时重连一次再试
            if (message.contains("404") || lower.contains("session")) {
                synchronized (LOCK) {
                    STATES.remove(ref.serverKey);
                }
                Session retry = ensureSession(config);
                if (retry != null) {
                    try {
                        return buildResult(exposedName, retry.callTool(ref.remoteName, arguments));
                    } catch (Throwable retryError) {
                        message = retryError.getMessage() == null
                                ? retryError.toString() : retryError.getMessage();
                    }
                }
            }
            LogUtils.e(TAG, "调用 " + exposedName + " 失败: " + message);
            return error(exposedName, message);
        }
    }

    /** 面板「测试连接」用：不影响已保存的连接状态，返回给人看的文本 */
    public static String testConnection(String name, String url, String token) {
        if (url == null || url.trim().isEmpty()) return "失败：MCP 地址为空";
        Session s = new Session(name == null || name.trim().isEmpty() ? DEFAULT_NAME : name.trim(),
                url.trim(), token == null ? "" : token.trim());
        try {
            s.connect();
            List<RemoteTool> list = s.listTools();
            StringBuilder sb = new StringBuilder();
            sb.append("连接成功：").append(s.serverName.isEmpty() ? "MCP 服务" : s.serverName)
                    .append("，共 ").append(list.size()).append(" 个工具");
            int shown = 0;
            for (RemoteTool t : list) {
                if (shown++ >= 10) {
                    sb.append("\n……还有 ").append(list.size() - 10).append(" 个");
                    break;
                }
                sb.append("\n· ").append(t.name);
                String desc = t.description == null ? "" : t.description.replace('\n', ' ').trim();
                if (!desc.isEmpty()) {
                    sb.append(" —— ").append(desc.length() > 40 ? desc.substring(0, 40) + "…" : desc);
                }
            }
            return sb.toString();
        } catch (Throwable e) {
            return "失败：" + (e.getMessage() == null ? e.toString() : e.getMessage());
        }
    }

    // ---------------------------------------------------------------- 内部

    private static void disableServer(String serverKey, String message) {
        List<ServerConfig> list = servers();
        boolean changed = false;
        for (ServerConfig c : list) {
            if (c.key().equals(serverKey)) {
                c.enabled = false;
                c.lastError = message == null ? "" : message;
                changed = true;
            }
        }
        if (!changed) return;
        saveServers(list);
        ToolLog.write("", "mcp_connect", serverKey, "连接失败，已自动停用：" + message);
        LogUtils.i(TAG, "MCP 已自动停用: " + serverKey + " 原因=" + message);
    }

    private static ServerConfig findServer(String serverKey) {
        for (ServerConfig c : servers()) {
            if (c.key().equals(serverKey)) return c;
        }
        return null;
    }

    private static String lastErrorOf(String serverKey) {
        synchronized (LOCK) {
            ServerState state = STATES.get(serverKey);
            return state == null || state.lastError == null ? "" : state.lastError;
        }
    }

    private static Session ensureSession(ServerConfig config) {
        synchronized (LOCK) {
            ServerState state = STATES.get(config.key());
            if (state == null) {
                state = new ServerState();
                STATES.put(config.key(), state);
            }
            if (state.session != null) return state.session;
            long now = System.currentTimeMillis();
            if (now < state.failAt) return null;
            try {
                connect(state, config);
                return state.session;
            } catch (Throwable e) {
                String message = e.getMessage() == null ? e.toString() : e.getMessage();
                state.failAt = now + FAIL_BACKOFF_MS;
                state.session = null;
                state.lastError = message;
                LogUtils.e(TAG, "连接 " + config.label() + " 失败: " + message);
                return null;
            }
        }
    }

    private static void connect(ServerState state, ServerConfig config) throws Exception {
        Session session = new Session(config.name, config.url, config.token);
        session.connect();
        List<RemoteTool> tools = session.listTools();
        state.session = session;
        state.remoteTools = tools;
        state.cacheAt = System.currentTimeMillis();
        state.failAt = 0;
        state.lastError = "";
        LogUtils.i(TAG, "MCP 已连接 " + config.label() + "，工具数=" + tools.size());
    }

    private static String uniquePrefix(ServerConfig target, List<ServerConfig> list) {
        String base = sanitize(target.name == null || target.name.trim().isEmpty()
                ? "srv" : target.name.trim());
        int index = 1;
        for (ServerConfig c : list) {
            if (c == target) break;
            if (!c.enabled) continue;
            String other = sanitize(c.name == null || c.name.trim().isEmpty() ? "srv" : c.name.trim());
            if (other.equals(base)) index++;
        }
        return "mcp_" + base + (index > 1 ? String.valueOf(index) : "");
    }

    private static JSONObject schemaOf(String exposed, RemoteTool tool) {
        JSONObject function = new JSONObject();
        try {
            function.put("name", exposed);
            String desc = tool.description == null ? "" : tool.description.trim();
            if (desc.length() > 300) desc = desc.substring(0, 300) + "…";
            function.put("description", "外部 MCP 工具" + (desc.isEmpty() ? "：" + tool.name : "：" + desc));
            function.put("parameters", tool.inputSchema != null ? tool.inputSchema : emptySchema());
        } catch (Throwable ignored) {
        }
        JSONObject schema = new JSONObject();
        try {
            schema.put("type", "function");
            schema.put("function", function);
        } catch (Throwable ignored) {
        }
        return schema;
    }

    private static JSONObject emptySchema() {
        JSONObject schema = new JSONObject();
        try {
            schema.put("type", "object");
            schema.put("properties", new JSONObject());
            schema.put("required", new JSONArray());
        } catch (Throwable ignored) {
        }
        return schema;
    }

    private static String sanitize(String raw) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length() && sb.length() < 16; i++) {
            char c = raw.charAt(i);
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '_' || c == '-';
            sb.append(ok ? c : '_');
        }
        return sb.length() == 0 ? "srv" : sb.toString();
    }

    private static String buildResult(String exposedName, JSONObject result) {
        JSONObject out = new JSONObject();
        try {
            out.put("ok", !(result != null && result.optBoolean("isError", false)));
            out.put("tool", exposedName);
            String text = flatten(result);
            if (!text.isEmpty()) out.put("text", text);
            out.put("result", result == null ? JSONObject.NULL : result);
        } catch (Throwable ignored) {
        }
        return out.toString();
    }

    private static String error(String tool, String message) {
        JSONObject out = new JSONObject();
        try {
            out.put("ok", false);
            out.put("tool", tool);
            out.put("error", message == null ? "MCP 调用失败" : message);
        } catch (Throwable ignored) {
        }
        return out.toString();
    }

    /** 把 MCP 的 content 数组拼成纯文本，方便模型直接读 */
    private static String flatten(JSONObject result) {
        if (result == null) return "";
        JSONArray content = result.optJSONArray("content");
        if (content == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < content.length(); i++) {
            JSONObject item = content.optJSONObject(i);
            if (item == null) continue;
            if (sb.length() > 0) sb.append('\n');
            String type = item.optString("type", "");
            if ("text".equals(type)) {
                sb.append(item.optString("text", ""));
            } else {
                sb.append('[').append(type.isEmpty() ? "content" : type).append(']');
            }
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- 会话

    private static final class ServerState {
        Session session;
        List<RemoteTool> remoteTools = new ArrayList<>();
        long cacheAt = 0;
        long failAt = 0;
        String lastError = "";
    }

    private static final class ToolRef {
        final String serverKey;
        final String remoteName;
        final int minPerm;

        ToolRef(String serverKey, String remoteName, int minPerm) {
            this.serverKey = serverKey;
            this.remoteName = remoteName;
            this.minPerm = minPerm;
        }
    }

    private static final class RemoteTool {
        String name;
        String description;
        JSONObject inputSchema;
    }

    private static final class Session {
        final String name;
        final String url;
        final String token;
        String sessionId = "";
        String protocol = "";
        String serverName = "";
        long nextId = 1;

        Session(String name, String url, String token) {
            this.name = name == null ? "" : name;
            this.url = url == null ? "" : url.trim();
            this.token = token == null ? "" : token;
        }

        void connect() throws Exception {
            // 版本有些服务只认旧的，出错就换一个再试
            String[] versions = {"2024-11-05", "2025-03-26", "2025-06-18"};
            Exception last = null;
            for (String version : versions) {
                try {
                    JSONObject params = new JSONObject();
                    params.put("protocolVersion", version);
                    params.put("capabilities", new JSONObject());
                    JSONObject client = new JSONObject();
                    client.put("name", "QEdge");
                    client.put("version", "1.0");
                    params.put("clientInfo", client);

                    JSONObject resp = request("initialize", params);
                    JSONObject result = resp.optJSONObject("result");
                    protocol = result == null ? version : result.optString("protocolVersion", version);
                    JSONObject info = result == null ? null : result.optJSONObject("serverInfo");
                    serverName = info == null ? "" : info.optString("name", "");

                    JSONObject notify = new JSONObject();
                    notify.put("jsonrpc", "2.0");
                    notify.put("method", "notifications/initialized");
                    post(notify, -1, CONTROL_TIMEOUT);
                    return;
                } catch (Exception e) {
                    last = e;
                    String message = e.getMessage() == null ? "" : e.getMessage().toLowerCase(Locale.ROOT);
                    // 只有协议版本不匹配才换版本重试，别把连接失败也重试三遍
                    if (!(message.contains("protocol") || message.contains("version"))) break;
                    sessionId = "";
                    protocol = "";
                }
            }
            throw last != null ? last : new IOException("MCP 初始化失败");
        }

        List<RemoteTool> listTools() throws Exception {
            List<RemoteTool> out = new ArrayList<>();
            String cursor = "";
            for (int page = 0; page < 10; page++) {
                JSONObject params = new JSONObject();
                if (!cursor.isEmpty()) params.put("cursor", cursor);
                JSONObject resp = request("tools/list", params);
                JSONObject result = resp.optJSONObject("result");
                if (result == null) break;
                JSONArray array = result.optJSONArray("tools");
                if (array != null) {
                    for (int i = 0; i < array.length(); i++) {
                        JSONObject obj = array.optJSONObject(i);
                        if (obj == null) continue;
                        RemoteTool tool = new RemoteTool();
                        tool.name = obj.optString("name", "");
                        tool.description = obj.optString("description", "");
                        tool.inputSchema = obj.optJSONObject("inputSchema");
                        out.add(tool);
                    }
                }
                cursor = result.optString("nextCursor", "");
                if (cursor.isEmpty()) break;
            }
            return out;
        }

        JSONObject callTool(String remoteName, JSONObject arguments) throws Exception {
            JSONObject params = new JSONObject();
            params.put("name", remoteName);
            params.put("arguments", arguments == null ? new JSONObject() : arguments);
            JSONObject resp = request("tools/call", params, READ_TIMEOUT);
            return resp.optJSONObject("result");
        }

        private JSONObject request(String method, JSONObject params) throws Exception {
            return request(method, params, CONTROL_TIMEOUT);
        }

        private JSONObject request(String method, JSONObject params, int timeout) throws Exception {
            long id = nextId++;
            JSONObject req = new JSONObject();
            req.put("jsonrpc", "2.0");
            req.put("id", id);
            req.put("method", method);
            if (params != null) req.put("params", params);
            return post(req, id, timeout);
        }

        private JSONObject post(JSONObject payload, long expectId, int readTimeout) throws Exception {
            HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
            try {
                conn.setRequestMethod("POST");
                conn.setDoOutput(true);
                conn.setConnectTimeout(CONNECT_TIMEOUT);
                conn.setReadTimeout(readTimeout);
                conn.setRequestProperty("Content-Type", "application/json");
                conn.setRequestProperty("Accept", "application/json, text/event-stream");
                if (!token.isEmpty()) conn.setRequestProperty("Authorization", "Bearer " + token);
                if (!sessionId.isEmpty()) conn.setRequestProperty("Mcp-Session-Id", sessionId);
                if (!protocol.isEmpty()) conn.setRequestProperty("MCP-Protocol-Version", protocol);

                byte[] bytes = payload.toString().getBytes(StandardCharsets.UTF_8);
                conn.setFixedLengthStreamingMode(bytes.length);
                OutputStream os = conn.getOutputStream();
                try {
                    os.write(bytes);
                } finally {
                    os.close();
                }

                int code = conn.getResponseCode();
                String sid = conn.getHeaderField("Mcp-Session-Id");
                if (sid != null && !sid.isEmpty()) sessionId = sid;

                if (expectId < 0) {
                    // 通知类消息：服务一般回 202/204，不需要正文
                    drain(conn);
                    if (code >= 400) throw new IOException("HTTP " + code + " " + readBody(conn));
                    return new JSONObject();
                }

                if (code < 200 || code >= 300) {
                    String body = readBody(conn);
                    throw new IOException("HTTP " + code + (body.isEmpty() ? "" : " " + body));
                }

                String contentType = conn.getContentType();
                if (contentType != null
                        && contentType.toLowerCase(Locale.ROOT).contains("text/event-stream")) {
                    return readSse(conn, expectId);
                }

                String body = readBody(conn);
                if (body.trim().isEmpty()) throw new IOException("MCP 返回空响应");
                return check(new JSONObject(body.trim()));
            } finally {
                conn.disconnect();
            }
        }

        /** 读 SSE：凑齐一个事件就解析，拿到对应 id 立刻返回，不等连接关闭 */
        private JSONObject readSse(HttpURLConnection conn, long expectId) throws Exception {
            BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8));
            StringBuilder data = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                if (line.isEmpty()) {
                    JSONObject found = takeEvent(data, expectId);
                    if (found != null) return found;
                    continue;
                }
                if (line.startsWith("data:")) data.append(line.substring(5).trim());
            }
            JSONObject found = takeEvent(data, expectId);
            if (found != null) return found;
            throw new IOException("MCP 流式响应里没有结果");
        }

        private JSONObject takeEvent(StringBuilder data, long expectId) throws Exception {
            if (data.length() == 0) return null;
            String raw = data.toString().trim();
            data.setLength(0);
            if (raw.isEmpty()) return null;
            JSONObject obj;
            try {
                obj = new JSONObject(raw);
            } catch (Throwable e) {
                return null;
            }
            if (!obj.has("id") || obj.optLong("id", Long.MIN_VALUE) != expectId) {
                // 服务端主动通知（没有 id）或别的响应，跳过
                return null;
            }
            return check(obj);
        }

        private JSONObject check(JSONObject obj) throws IOException {
            if (obj.has("error") && !obj.isNull("error")) {
                JSONObject err = obj.optJSONObject("error");
                String message = err != null ? err.optString("message", err.toString()) : obj.optString("error");
                throw new IOException("MCP 错误：" + message);
            }
            return obj;
        }

        private static String readBody(HttpURLConnection conn) {
            try {
                InputStream is = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
                if (is == null) return "";
                BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8));
                StringBuilder sb = new StringBuilder();
                String line;
                while ((line = reader.readLine()) != null) sb.append(line).append('\n');
                return sb.toString().trim();
            } catch (Throwable e) {
                return "";
            }
        }

        private static void drain(HttpURLConnection conn) {
            try {
                InputStream is = conn.getResponseCode() >= 400 ? conn.getErrorStream() : conn.getInputStream();
                if (is == null) return;
                byte[] buf = new byte[1024];
                while (is.read(buf) != -1) {
                    // 丢弃
                }
                is.close();
            } catch (Throwable ignored) {
            }
        }
    }
}
