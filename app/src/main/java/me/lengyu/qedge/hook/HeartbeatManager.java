package me.lengyu.qedge.hook;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Timer;
import java.util.TimerTask;

import com.tencent.common.app.AppInterface;
import com.tencent.common.app.BaseApplicationImpl;

import me.lengyu.qedge.coldrain.ColdRainCore;
import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.hook.base.HookRegistry;
import me.lengyu.qedge.hook.item.keepalive.KeepAliveHook;
import me.lengyu.qedge.plugin.PluginManager;
import me.lengyu.qedge.ui.components.dialogs.WelcomeDialog;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ModuleConfig;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.Toasts;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;


/**
 * @Author 冷雨
 * @Description 心跳管理类
 */
public class HeartbeatManager {

    private static final String API_URL = "https://v.yuafeng.cn/QEdge/heartbeat/index.php";
    public static final String BANNED_MESSAGE = "您的账号已被拉黑，模块功能已禁用";
    private static final long HEARTBEAT_INTERVAL = 600000;
    /** 心跳网络失败后的重试间隔与次数上限，避免启动瞬间网络未就绪时要空等一整个周期。 */
    private static final long HEARTBEAT_RETRY_DELAY = 30000;
    private static final int HEARTBEAT_MAX_RETRY = 2;
    private static final String KEY_ACCOUNT_BANNED = "account_banned";
    private static final String KEY_BAN_REASON = "account_ban_reason";

    private static HeartbeatManager instance;
    private static volatile boolean isBanned = false;
    private static volatile String banReason = "";
    private static boolean banStateLoaded = false;
    private static boolean bannedPollingStarted = false;

    private volatile Timer heartbeatTimer;
    private String lastInitialPassword;

    /** 连续失败的重试计数，收到成功响应后清零。仅由 Timer 线程与 startHeartbeat 访问。 */
    private int retryAttempt;
    private boolean retryScheduled;

    private HeartbeatManager() {
    }

    public static synchronized HeartbeatManager getInstance() {
        if (instance == null) {
            instance = new HeartbeatManager();
        }
        return instance;
    }

    public static boolean isBanned() {
        return isBanned;
    }

    /** 从本地配置恢复封禁状态（每个进程只读一次），保证重启后不加载任何功能 */
    public static synchronized void restoreBannedState() {
        if (banStateLoaded) return;
        banStateLoaded = true;
        try {
            isBanned = ModuleConfig.INSTANCE.getBoolean(KEY_ACCOUNT_BANNED, false);
            banReason = ModuleConfig.INSTANCE.getString(KEY_BAN_REASON, "");
        } catch (Throwable e) {
            LogUtils.e("HeartbeatManager", "restore banned state failed: " + e.getMessage());
        }
    }

    /** 拉黑提示文案，带上服务端下发的原因（未下发原因时只提示被拉黑） */
    public static String getBannedMessage() {
        String reason = banReason;
        return (reason == null || reason.isEmpty()) ? BANNED_MESSAGE : BANNED_MESSAGE + "，原因：" + reason;
    }

    private static synchronized void setBannedState(boolean banned) {
        setBannedState(banned, banned ? banReason : "");
    }

    private static synchronized void setBannedState(boolean banned, String reason) {
        banStateLoaded = true;
        isBanned = banned;
        banReason = banned ? (reason == null ? "" : reason) : "";
        try {
            ModuleConfig.INSTANCE.putBoolean(KEY_ACCOUNT_BANNED, banned);
            ModuleConfig.INSTANCE.putString(KEY_BAN_REASON, banReason);
        } catch (Throwable e) {
            LogUtils.e("HeartbeatManager", "persist banned state failed: " + e.getMessage());
        }
    }

    /** 启动时已处于封禁状态：仅发送一次心跳用于检测是否解封，不再持续轮询 */
    public static synchronized void startBannedHeartbeatPolling() {
        if (!isMainProcess() || bannedPollingStarted) return;
        bannedPollingStarted = true;
        ModuleScope.launchDelayedIO("BannedHeartbeat", 3000, () -> {
            try {
                getInstance().sendHeartbeat();
            } catch (Throwable e) {
                LogUtils.e("HeartbeatManager", "banned startup heartbeat failed: " + e.getMessage());
            }
        });
    }

    /** 彻底关闭模块所有已生效能力（账号被拉黑时调用） */
    private void enforceBan() {
        try {
            HookRegistry.disableAllHooks();
        } catch (Throwable e) {
            LogUtils.e("HeartbeatManager", "disableAllHooks failed: " + e.getMessage());
        }
        try {
            PluginManager.stopAllPlugins();
        } catch (Throwable e) {
            LogUtils.e("HeartbeatManager", "stop plugins failed: " + e.getMessage());
        }
        try {
            ColdRainCore.getInstance().shutdown();
        } catch (Throwable e) {
            LogUtils.e("HeartbeatManager", "shutdown coldrain failed: " + e.getMessage());
        }
        try {
            KeepAliveHook.stopAll();
        } catch (Throwable e) {
            LogUtils.e("HeartbeatManager", "stop keepalive failed: " + e.getMessage());
        }
    }

    public synchronized void startHeartbeat() {
        // 心跳只在主进程运行：子进程（:tool / :MSF / :qzone 等）的 AppRuntime 不是 AppInterface，
        // 既取不到 UIN，又会重复发送同一个账号的心跳。进程名取不到时按主进程处理，避免误伤。
        if (!isMainProcess()) {
            return;
        }
        // Timer 已在运行：多路账号回调只需要补发一次，不能 stop/重建，否则 30 秒内会重复打多条启动日志
        if (heartbeatTimer != null) {
            try {
                heartbeatTimer.schedule(new TimerTask() {
                    @Override
                    public void run() {
                        sendHeartbeat();
                    }
                }, 0);
            } catch (IllegalStateException ignored) {
                // Timer 已被 cancel，交给下次调用重建
            }
            return;
        }
        stopHeartbeat();
        retryAttempt = 0;
        retryScheduled = false;

        heartbeatTimer = new Timer("QEdge_Heartbeat");
        heartbeatTimer.scheduleAtFixedRate(new TimerTask() {
            @Override
            public void run() {
                sendHeartbeat();
            }
        }, 0, HEARTBEAT_INTERVAL);
    }

    public synchronized void stopHeartbeat() {
        if (heartbeatTimer != null) {
            heartbeatTimer.cancel();
            heartbeatTimer = null;
        }
    }

    /** 当前是否宿主主进程。进程名未知时按主进程处理，避免因拿不到进程名导致心跳完全不启动。 */
    public static boolean isMainProcess() {
        String pkg = HostInfo.packageName;
        String proc = HostInfo.processName;
        if (pkg == null || pkg.isEmpty() || proc == null || proc.isEmpty()) {
            return true;
        }
        return pkg.equals(proc);
    }

    /**
     * 网络失败后在当前 Timer 上补发一次心跳。
     * 连续失败最多重试 {@link #HEARTBEAT_MAX_RETRY} 次，之后回到 10 分钟的正常周期，避免网络长期不可用时死循环。
     */
    private synchronized void scheduleRetry() {
        if (retryScheduled || retryAttempt >= HEARTBEAT_MAX_RETRY) {
            return;
        }
        Timer timer = heartbeatTimer;
        if (timer == null) {
            return;
        }
        retryAttempt++;
        retryScheduled = true;
        try {
            timer.schedule(new TimerTask() {
                @Override
                public void run() {
                    synchronized (HeartbeatManager.this) {
                        retryScheduled = false;
                    }
                    sendHeartbeat();
                }
            }, HEARTBEAT_RETRY_DELAY);
        } catch (IllegalStateException e) {
            retryScheduled = false;
        }
    }

    /** 心跳成功：清空失败计数，允许下一轮网络故障重新快速重试。 */
    private synchronized void clearRetry() {
        retryAttempt = 0;
        retryScheduled = false;
    }

    private void sendHeartbeat() {
        long start = System.currentTimeMillis();
        String currentUin = null;
        String uinSource = "none";

        try {
            try {
                // 只有主进程的 Runtime 是 AppInterface；:tool / :MSF 等子进程拿到的是
                // ToolAppRuntime / QzoneMainRuntime / ToolRuntimePeak / WadlRuntime，
                // 强转会抛 ClassCastException，这里先判断类型，避免每次心跳都刷一条异常日志。
                Object runtime = BaseApplicationImpl.getApplication().peekAppRuntime();
                if (runtime instanceof AppInterface) {
                    AppInterface app = (AppInterface) runtime;
                    currentUin = app.getCurrentAccountUin();
                    if (currentUin != null && !currentUin.isEmpty()) {
                        uinSource = "host";
                    }
                }
            } catch (Throwable e) {
                LogUtils.e("HeartbeatManager", "Failed to get uin from BaseApplicationImpl: " + e.getMessage());
            }

            if (currentUin == null || currentUin.isEmpty()) {
                // defaultValue 不能传 null：ModuleConfig.getString 的第二个参数是 Kotlin 非空 String，
                // Java 传 null 会在方法入口直接抛 NullPointerException，导致下面的"未取到 UIN"分支永远走不到。
                currentUin = ModuleConfig.INSTANCE.getString("heartbeat_current_uin", "");
                if (currentUin != null && !currentUin.isEmpty()) {
                    uinSource = "config";
                }
            }

            if (currentUin == null || currentUin.isEmpty()) {
                // 取不到 UIN 时首页用户卡片就没有可用的 key，必然显示"未登录"，这里把获取过程完整打出来
                LogUtils.e("HeartbeatManager", "心跳失败：未取到当前 UIN，跳过本次心跳"
                        + " | uin来源=" + uinSource
                        + " | qq=" + HostInfo.versionName
                        + " | module=" + HostInfo.moduleVersionName
                        + " | url=" + API_URL);
                return;
            }

            String qqVersion = HostInfo.versionName;
            String moduleVersion = HostInfo.moduleVersionName;
            String nickname = QQCurrentEnv.getCurrentName();

            // 记录本地环境信息（跨进程可读，供模块首页用户卡片展示）
            UserData.updateEnv(currentUin, moduleVersion, qqVersion, nickname);

            JSONObject json = new JSONObject();
            json.put("qq", currentUin);
            json.put("qq_version", qqVersion);
            json.put("module_version", moduleVersion);
            json.put("nickname", nickname);

            String hexData = stringToHex(json.toString());

            sendHeartbeatRequest(API_URL, hexData, currentUin, uinSource, start);
        } catch (Exception e) {
            // 构造请求体等环节异常：同样带上完整上下文与堆栈，方便定位
            LogUtils.e("HeartbeatManager", "心跳失败：构造请求异常"
                    + " | uin=" + currentUin + "(" + uinSource + ")"
                    + " | qq=" + HostInfo.versionName
                    + " | module=" + HostInfo.moduleVersionName
                    + " | url=" + API_URL
                    + " | 耗时=" + (System.currentTimeMillis() - start) + "ms"
                    + " | 原因=" + e.getClass().getSimpleName() + ": " + e.getMessage());
            LogUtils.e("HeartbeatManager", e);
        }
    }

    /**
     * 心跳 POST 请求。成功（HTTP 200 且响应非空）不打任何日志，直接交给 parseResponse；
     * 失败（非 200 / 空响应 / 网络异常）输出带完整上下文的详细日志。
     *
     * <p>这里不用 HttpUtils.post 是因为它把 IOException 与状态码全部吞掉只剩 null，
     * 无法区分超时 / DNS 失败 / 非 200，定位不了"部分用户首页显示未登录"。
     */
    private void sendHeartbeatRequest(String urlStr, String body, String uin, String uinSource, long start) {
        HttpURLConnection connection = null;
        try {
            URL url = new URL(urlStr);
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("Content-Type", "application/json");
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            connection.setDoOutput(true);

            try (OutputStream os = connection.getOutputStream()) {
                os.write(body.getBytes("UTF-8"));
                os.flush();
            }

            int code = connection.getResponseCode();
            long cost = System.currentTimeMillis() - start;

            if (code != HttpURLConnection.HTTP_OK) {
                String errorResponse = readQuietly(connection.getErrorStream());
                // 兼容服务端直接以 HTTP 403 下发拉黑的情况
                if (code == 403 && errorResponse != null && !errorResponse.isEmpty()) {
                    clearRetry();
                    parseResponse(errorResponse, uin);
                }
                LogUtils.e("HeartbeatManager", "心跳失败：HTTP " + code
                        + " | uin=" + uin + "(" + uinSource + ")"
                        + " | qq=" + HostInfo.versionName
                        + " | module=" + HostInfo.moduleVersionName
                        + " | url=" + urlStr
                        + " | 耗时=" + cost + "ms"
                        + " | 返回=" + errorResponse);
                return;
            }

            String response = readQuietly(connection.getInputStream());
            if (response == null || response.isEmpty()) {
                LogUtils.e("HeartbeatManager", "心跳失败：响应为空"
                        + " | uin=" + uin + "(" + uinSource + ")"
                        + " | qq=" + HostInfo.versionName
                        + " | module=" + HostInfo.moduleVersionName
                        + " | url=" + urlStr
                        + " | 耗时=" + cost + "ms");
                return;
            }

            // 请求成功：不输出日志
            clearRetry();
            parseResponse(response, uin);
        } catch (IOException e) {
            LogUtils.e("HeartbeatManager", "心跳失败：网络异常"
                    + " | uin=" + uin + "(" + uinSource + ")"
                    + " | qq=" + HostInfo.versionName
                    + " | module=" + HostInfo.moduleVersionName
                    + " | url=" + urlStr
                    + " | 耗时=" + (System.currentTimeMillis() - start) + "ms"
                    + " | 原因=" + e.getClass().getSimpleName() + ": " + e.getMessage());
            LogUtils.e("HeartbeatManager", e);
            // 进程刚启动时网络可能还没就绪，等 10 分钟太久，这里快速补发
            scheduleRetry();
        } finally {
            if (connection != null) {
                connection.disconnect();
            }
        }
    }

    /** 读取流内容，出错或流为 null 时返回 null，绝不抛异常影响心跳主流程。 */
    private String readQuietly(InputStream is) {
        if (is == null) return null;
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, "UTF-8"))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            return sb.toString();
        } catch (Exception ignored) {
            return null;
        }
    }

    private void parseResponse(String response, String currentUin) {
        try {
            JSONObject json = new JSONObject(response);
            int code = json.optInt("code", 0);
            boolean wasBanned = isBanned;

            if (code == 403) {
                boolean newlyBanned = !isBanned;
                JSONObject data = json.optJSONObject("data");
                String reason = (data != null) ? data.optString("reason", "") : "";
                // 原因一并落盘：重启后 isBanned 已恢复为 true，本轮不会再弹提示，
                // 入口点击只能靠本地存的原因文字，否则永远只显示"已被拉黑"
                setBannedState(true, reason);
                stopHeartbeat();
                if (newlyBanned) {
                    LogUtils.e("HeartbeatManager", "Account banned!");
                    enforceBan();
                    Toasts.toast(getBannedMessage());
                }
                return;
            }

            if (wasBanned && (code == 200 || code == 0)) {
                setBannedState(false);
                stopHeartbeat();
                LogUtils.e("HeartbeatManager", "Account unbanned, restart QQ to re-enable module");
                Toasts.toast("封禁已解除，请重启QQ后生效");
            }

            if (code == 200) {
                JSONObject data = json.optJSONObject("data");
                if (data != null) {
                    String initialPassword = data.optString("initial_password", null);
                    if (!wasBanned && initialPassword != null && !initialPassword.isEmpty()) {
                        // 口令只留在内存中，直接传给欢迎弹窗，不落盘（外部存储 JSON 为明文）
                        lastInitialPassword = initialPassword;
                        boolean hasShownWelcome = ModuleConfig.INSTANCE.getBoolean("has_shown_welcome_" + currentUin, false);

                        if (!hasShownWelcome) {
                            showWelcomeDialog(initialPassword, currentUin);
                        }
                    }
                    // 心跳下发的用户数据存入内存（随进程存活，用时直接取，不落盘）
                    UserData.update(data, currentUin);
                }
            } else if (code == 0) {
                JSONObject data = json.optJSONObject("data");
                if (data != null) {
                    String version = data.optString("version", "");
                    String updateLog = data.optString("update", "");
                    String apkUrl = data.optString("apk", "");
                    
                    if (!version.isEmpty() && !apkUrl.isEmpty()) {
                        String ignoredVersion = ModuleConfig.INSTANCE.getString("ignored_version", "");
                        // 已经装上这个版本了就不再提示：只按"服务端版本 > 本机安装版本"判定
                        if (isNewerVersion(version, HostInfo.moduleVersionName) && !version.equals(ignoredVersion)) {
                            // 只落盘更新数据，进入设置页时再弹更新日志
                            UserData.setUpdateInfo(version, updateLog, apkUrl);
                            // 温柔提醒，不打断使用
                            Toasts.toast("发现新版本 " + version + "，进入设置页可查看更新日志");
                        }
                    }
                }
            } else {
                // HTTP 请求本身是成功的，但服务端返回了未处理的业务码：用户数据不会被写入，
                // 首页用户卡片拿不到昵称就会显示"未登录"，需要日志留痕才能定位
                LogUtils.e("HeartbeatManager", "心跳异常：服务端返回未处理的 code=" + code
                        + " | uin=" + currentUin
                        + " | 原始响应=" + response);
            }
        } catch (Exception e) {
            LogUtils.e("HeartbeatManager", "Parse response failed: " + e.getMessage());
        }
    }

    /**
     * 服务端版本是否比本机安装的模块版本新。
     * 只按分段数字比较（1.0.10 > 1.0.9），任一版本号解析不出数字时保守返回 false，
     * 宁可少提示一次，也不要把"已经装上的版本"再报一遍更新。
     */
    public static boolean isNewerVersion(String remoteVersion, String installedVersion) {
        int[] remote = parseVersion(remoteVersion);
        int[] installed = parseVersion(installedVersion);
        if (remote.length == 0 || installed.length == 0) return false;

        int length = Math.max(remote.length, installed.length);
        for (int i = 0; i < length; i++) {
            int r = i < remote.length ? remote[i] : 0;
            int c = i < installed.length ? installed[i] : 0;
            if (r != c) return r > c;
        }
        return false;
    }

    /** 把 "0.2.8" / "v1.0.10-beta" 解析成 {0,2,8} / {1,0,10}，非数字段记 0。 */
    private static int[] parseVersion(String version) {
        if (version == null) return new int[0];
        String trimmed = version.trim();
        if (trimmed.isEmpty()) return new int[0];

        String[] parts = trimmed.split("\\.");
        int[] numbers = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            StringBuilder digits = new StringBuilder();
            for (int j = 0; j < parts[i].length(); j++) {
                char ch = parts[i].charAt(j);
                if (ch >= '0' && ch <= '9') digits.append(ch);
                else if (digits.length() > 0) break;
            }
            try {
                numbers[i] = digits.length() == 0 ? 0 : Integer.parseInt(digits.toString());
            } catch (NumberFormatException e) {
                numbers[i] = 0;
            }
        }
        return numbers;
    }

    private void showWelcomeDialog(String initialPassword, String currentUin) {
        runOnMainThread(() -> {
            try {
                android.app.Activity activity = QQCurrentEnv.getActivity();
                if (activity != null) {
                    WelcomeDialog dialog = new WelcomeDialog(activity, currentUin, initialPassword);
                    dialog.show();

                    ModuleConfig.INSTANCE.putBoolean("has_shown_welcome_" + currentUin, true);
                }
            } catch (Exception e) {
                LogUtils.e("HeartbeatManager", "Show welcome dialog failed: " + e.getMessage());
            }
        });
    }

    private String stringToHex(String input) {
        byte[] bytes = input.getBytes(StandardCharsets.UTF_8);
        StringBuilder hexString = new StringBuilder();
        for (byte b : bytes) {
            hexString.append(String.format("%02X", b));
        }
        return hexString.toString();
    }

    private void runOnMainThread(Runnable runnable) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            runnable.run();
        } else {
            new Handler(Looper.getMainLooper()).post(runnable);
        }
    }
}
