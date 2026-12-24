package me.lengyu.qedge.coldrain;

import android.content.Context;

import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import org.json.JSONObject;

import com.tencent.qqnt.kernel.nativeinterface.MsgElement;
import com.tencent.qqnt.kernelpublic.nativeinterface.Contact;
import com.tencent.mobileqq.data.troop.TroopInfo;
import me.lengyu.qedge.coldrain.ai.ColdRainAi;
import me.lengyu.qedge.coldrain.features.BanDetectionFeature;
import me.lengyu.qedge.coldrain.features.GroupManagerFeature;
import me.lengyu.qedge.coldrain.features.MenuFeature;
import me.lengyu.qedge.coldrain.features.QueryFeature;
import me.lengyu.qedge.coldrain.features.QuestionFeature;
import me.lengyu.qedge.coldrain.features.SignInFeature;
import me.lengyu.qedge.coldrain.features.StatusFeature;
import me.lengyu.qedge.coldrain.features.WelcomeJoinFeature;
import me.lengyu.qedge.coldrain.features.WelcomeQuitFeature;
import me.lengyu.qedge.coldrain.features.VideoParseFeature;
import me.lengyu.qedge.coldrain.features.MusicMenuFeature;
import me.lengyu.qedge.coldrain.features.ImageFeature;
import me.lengyu.qedge.coldrain.features.WeatherFeature;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.coldrain.features.HourlyChimeFeature;
import me.lengyu.qedge.coldrain.features.TitleFeature;
import me.lengyu.qedge.coldrain.features.LikeFeature;
import me.lengyu.qedge.coldrain.features.AutoAdminFeature;
import me.lengyu.qedge.coldrain.features.AtFeature;
import me.lengyu.qedge.coldrain.features.AdminManageFeature;
import me.lengyu.qedge.coldrain.features.AvatarMenuFeature;
import me.lengyu.qedge.coldrain.features.BlackWhiteListFeature;
import me.lengyu.qedge.hook.api.OnReceiveMsg;
import me.lengyu.qedge.plugin.bean.MemberInfo;
import me.lengyu.qedge.plugin.bean.MsgData;
import me.lengyu.qedge.utils.HttpUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.Toasts;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.qq.CookieTool;
import me.lengyu.qedge.utils.qq.FriendTool;
import me.lengyu.qedge.utils.qq.MsgTool;
/**
 * @Author 冷雨
 * @Description 冷雨Java核心类
 */
public class ColdRainCore {
    private static final String TAG = "ColdRainCore";
    private static final String CONFIG_FILE_NAME = "config.dat";
    private static volatile ColdRainCore instance;
    private Context context;
    private JSONObject configData = new JSONObject();
    private File configFile;
    private volatile boolean initialized = false;
    private long lastFileModified = 0;

    /** 配置读写共用锁：loadConfig/saveConfig 与所有 get/set 都走它，避免多进程/多线程读到半截内容 */
    private final Object configLock = new Object();

    /** 配置落盘线程：内存改完立即返回，写盘后台串行执行，避免主线程卡顿 */
    private final java.util.concurrent.ExecutorService saveExecutor =
        java.util.concurrent.Executors.newSingleThreadExecutor(r -> {
            Thread t = new Thread(r, "ColdRainConfigSaver");
            t.setDaemon(true);
            return t;
        });
    /** 内存中是否有尚未落盘的改动 */
    private boolean pendingSave = false;
    /** 是否已有一个落盘任务在排队 */
    private boolean saveScheduled = false;

    private final Map<String, ColdRainFeature> features = new HashMap<>();

    private static final String[] PERSONAL_FEATURES = {
        "feature_status",
        "feature_group_manager",
        "feature_at",
        "feature_admin_manage"
    };

    /** 仅群聊可用的功能，好友聊天不适用 */
    private static final String[] GROUP_ONLY_FEATURES = {
        "feature_welcome_join",
        "feature_welcome_quit",
        "feature_hourly",
        "feature_black_white_list",
        "feature_ban",
        "feature_autoadmin",
        "feature_at",
        "feature_title",
        "feature_signin",
        "feature_question",
        "feature_group_manager"
    };

    public static ColdRainCore getInstance() {
        if (instance == null) {
            synchronized (ColdRainCore.class) {
                if (instance == null) {
                    instance = new ColdRainCore();
                }
            }
        }
        return instance;
    }

    private ColdRainCore() {}

    /**
     * 是否允许在当前进程初始化冷雨。
     * 宿主主进程（包名 == 进程名）和模块自身 APK 进程放行；
     * 宿主的 :MSF / :tool / :peak 等子进程不初始化，避免多份内存配置互相覆盖。
     */
    private static boolean shouldInitInThisProcess() {
        String pkg = HostInfo.packageName;
        String proc = HostInfo.processName;
        // 进程信息未就绪（例如模块自身 APK 进程）：放行，避免主进程被误拦
        if (pkg == null || pkg.isEmpty()) return true;
        // 非宿主包（模块自身进程）：放行
        if (!HostInfo.PACKAGE_NAME_QQ.equals(pkg) && !HostInfo.PACKAGE_NAME_TIM.equals(pkg)) return true;
        if (proc == null || proc.isEmpty()) return true;
        return pkg.equals(proc);
    }

    public void init(Context ctx) {
        if (initialized) return;
        if (me.lengyu.qedge.hook.HeartbeatManager.isBanned()) return;
        // 只在宿主主进程 / 模块自身进程初始化：QQ 的 :MSF、:tool、:peak 等子进程若各持一份
        // 内存配置并整份落盘，页面关掉的开关会被其它进程的旧快照覆盖回开，表现为「关了还能用」
        if (!shouldInitInThisProcess()) return;
        this.context = ctx.getApplicationContext();
        
        initConfigFile();
        loadConfig();
        migrateMasterToGlobalAdmins();
        initialized = true;

        registerFeatures();
        initDefaultConfig();
        setupMessageListener();
        WelcomeJoinFeature.registerListeners(this);
        WelcomeQuitFeature.registerListeners(this);
        BlackWhiteListFeature.registerListeners(this);
        HourlyChimeFeature.startTimer(this);
        // 冷雨AI 独立运行：只受 ai_enabled 控制，与冷雨Java 总开关无关
        ColdRainAi.getInstance().init(context);
    }

    /** 账号被拉黑时立即停止冷雨相关定时器、MCP 服务与 AI 回调 */
    public void shutdown() {
        initialized = false;
        try {
            HourlyChimeFeature.stopTimer();
        } catch (Throwable ignored) {
        }
        try {
            ColdRainAi.getInstance().shutdown();
        } catch (Throwable ignored) {
        }
    }

    private File dataDir;

    private void initConfigFile() {
        String basePath = QQCurrentEnv.getLocalPath()
            + "Android/media/" + context.getPackageName() + "/冷雨Java";
        File baseDir = new File(basePath);
        if (!baseDir.exists()) {
            baseDir.mkdirs();
        }
        configFile = new File(baseDir, CONFIG_FILE_NAME);
        // 兼容旧文件：config.json 存在则迁移到 config.dat
        File legacyConfig = new File(baseDir, "config.json");
        if (!configFile.exists() && legacyConfig.exists()) {
            try {
                java.io.FileInputStream in = new java.io.FileInputStream(legacyConfig);
                byte[] buf = new byte[(int) legacyConfig.length()];
                in.read(buf);
                in.close();
                java.io.FileOutputStream out = new java.io.FileOutputStream(configFile);
                out.write(buf);
                out.close();
            } catch (Exception e) {
                LogUtils.e(TAG, "migrate config.json -> .dat error: " + e.getMessage());
            }
        }
        
        // 数据目录
        dataDir = new File(baseDir, "data");
        if (!dataDir.exists()) {
            dataDir.mkdirs();
        }
    }

    /** 主人与全局代管已合并：把旧配置里的 master_uin 并入 global_admins 后删除该键 */
    private void migrateMasterToGlobalAdmins() {
        String masterUin = getString("master_uin", "");
        if (masterUin == null || masterUin.isEmpty()) return;
        String globalAdmins = getGlobalAdmins();
        if (!matchesAdminList(globalAdmins, masterUin)) {
            globalAdmins = globalAdmins.isEmpty() ? masterUin : globalAdmins + "," + masterUin;
            setString("global_admins", globalAdmins);
        }
        removeConfig("master_uin");
    }

    private void loadConfig() {
        synchronized (configLock) {
            if (!configFile.exists()) {
                return;
            }
            try {
                FileReader reader = new FileReader(configFile);
                StringBuilder sb = new StringBuilder();
                char[] buffer = new char[1024];
                int len;
                while ((len = reader.read(buffer)) != -1) {
                    sb.append(buffer, 0, len);
                }
                reader.close();
                // 解析成功才替换内存配置；失败（如读到写入中的半截内容）保留上一次有效配置，避免清空数据
                configData = new JSONObject(sb.toString());
                lastFileModified = configFile.lastModified();
            } catch (Exception e) {
                LogUtils.e(TAG, "loadConfig error: " + e.getMessage());
            }
        }
    }

    public void reloadConfig() {
        loadConfig();
    }

    private void saveConfig() {
        // 未初始化的进程（QQ 子进程）不写配置，避免空指针和多份内存快照互相覆盖
        if (configFile == null) return;
        synchronized (configLock) {
            pendingSave = true;
            if (saveScheduled) return;
            saveScheduled = true;
        }
        saveExecutor.execute(this::flushConfig);
    }

    /** 后台落盘：锁内只取快照，磁盘 IO 不持锁，避免阻塞读配置的线程 */
    private void flushConfig() {
        String json;
        synchronized (configLock) {
            saveScheduled = false;
            if (!pendingSave) return;
            pendingSave = false;
            if (configFile == null) return;
            try {
                json = configData.toString(4);
            } catch (Exception e) {
                LogUtils.e(TAG, "saveConfig serialize error: " + e.getMessage());
                return;
            }
        }
        // 先写临时文件再原子重命名，避免其他进程读到被截断的半截 JSON
        File tmpFile = new File(configFile.getParentFile(), configFile.getName() + ".tmp");
        try (FileWriter writer = new FileWriter(tmpFile)) {
            writer.write(json);
            writer.flush();
        } catch (Exception e) {
            LogUtils.e(TAG, "saveConfig error: " + e.getMessage());
            tmpFile.delete();
            return;
        }
        if (!tmpFile.renameTo(configFile)) {
            LogUtils.e(TAG, "saveConfig rename error");
            tmpFile.delete();
            return;
        }
        synchronized (configLock) {
            // 同步更新时间戳，避免自己的写入被 checkAndReloadIfModified 判为“外部修改”而立刻重读
            lastFileModified = configFile.lastModified();
        }
    }

    /** 立即同步落盘（页面退出等关键时机调用，避免进程被杀丢配置） */
    public void flushNow() {
        flushConfig();
    }

    private boolean getBoolean(String key, boolean defaultValue) {
        synchronized (configLock) {
            if (configData == null) {
                return defaultValue;
            }
            checkAndReloadIfModified();
            if (configData.has(key)) {
                return configData.optBoolean(key, defaultValue);
            }
            return defaultValue;
        }
    }

    private void setBoolean(String key, boolean value) {
        try {
            synchronized (configLock) {
                // 写之前先同步磁盘上的最新配置，避免把外部（手动编辑等）改动整份覆盖掉
                checkAndReloadIfModified();
                if (configData == null) {
                    configData = new JSONObject();
                }
                configData.put(key, value);
                saveConfig();
            }
        } catch (Exception e) {
            LogUtils.e(TAG, "setBoolean error: " + e.getMessage());
        }
    }

    private String getString(String key, String defaultValue) {
        synchronized (configLock) {
            if (configData == null) {
                return defaultValue;
            }
            checkAndReloadIfModified();
            if (configData.has(key)) {
                return configData.optString(key, defaultValue);
            }
            return defaultValue;
        }
    }

    private void setString(String key, String value) {
        try {
            synchronized (configLock) {
                // 写之前先同步磁盘上的最新配置，避免把外部（手动编辑等）改动整份覆盖掉
                checkAndReloadIfModified();
                if (configData == null) {
                    configData = new JSONObject();
                }
                configData.put(key, value);
                saveConfig();
            }
        } catch (Exception e) {
            LogUtils.e(TAG, "setString error: " + e.getMessage());
        }
    }

    public void setConfigString(String key, String value) {
        setString(key, value);
    }

    public String getConfigString(String key, String defaultValue) {
        return getString(key, defaultValue);
    }

    public void setConfigBoolean(String key, boolean value) {
        setBoolean(key, value);
    }

    public boolean getConfigBoolean(String key, boolean defaultValue) {
        return getBoolean(key, defaultValue);
    }

    public void setConfigInt(String key, int value) {
        try {
            synchronized (configLock) {
                // 写之前先同步磁盘上的最新配置，避免把外部（手动编辑等）改动整份覆盖掉
                checkAndReloadIfModified();
                if (configData == null) {
                    configData = new JSONObject();
                }
                configData.put(key, value);
                saveConfig();
            }
        } catch (Exception e) {
            LogUtils.e(TAG, "setConfigInt error: " + e.getMessage());
        }
    }

    public int getConfigInt(String key, int defaultValue) {
        synchronized (configLock) {
            if (configData == null) {
                return defaultValue;
            }
            checkAndReloadIfModified();
            if (configData.has(key)) {
                return configData.optInt(key, defaultValue);
            }
            return defaultValue;
        }
    }

    // ========== 数据文件操作 ==========

    /** 把 .json 请求映射到 .dat，并对旧 .json 文件做一次性迁移。 */
    private File resolveDataFile(String fileName) {
        String targetName = fileName.endsWith(".json")
                ? fileName.substring(0, fileName.length() - 5) + ".dat" : fileName;
        File file = new File(dataDir, targetName);
        if (!file.exists() && !fileName.equals(targetName)) {
            File legacy = new File(dataDir, fileName);
            if (legacy.exists()) {
                try {
                    java.io.FileInputStream in = new java.io.FileInputStream(legacy);
                    byte[] buf = new byte[(int) legacy.length()];
                    in.read(buf);
                    in.close();
                    java.io.FileOutputStream out = new java.io.FileOutputStream(file);
                    out.write(buf);
                    out.close();
                } catch (Exception e) {
                    LogUtils.e(TAG, "migrate data " + fileName + " -> .dat error: " + e.getMessage());
                }
            }
        }
        return file;
    }

    // 数据文件内存缓存：shouldHandle 跑在消息线程上，禁止每条消息都读盘；
    // 缓存原始文本并以 lastModified 判定失效，本类写入后同步刷新，跨进程外部改写也能检测到。
    private final java.util.Map<String, String> dataFileCache = new java.util.HashMap<>();
    private final java.util.Map<String, Long> dataFileCacheMtime = new java.util.HashMap<>();
    private final Object dataLock = new Object();

    public JSONObject getDataFile(String fileName) {
        synchronized (dataLock) {
            File file = resolveDataFile(fileName);
            if (!file.exists()) {
                dataFileCache.remove(fileName);
                dataFileCacheMtime.remove(fileName);
                return new JSONObject();
            }

            String cached = dataFileCache.get(fileName);
            Long cachedMtime = dataFileCacheMtime.get(fileName);
            if (cached != null && cachedMtime != null && cachedMtime.longValue() == file.lastModified()) {
                try {
                    // 命中缓存：只解析内存文本，不碰磁盘
                    return new JSONObject(cached);
                } catch (Exception ignored) {
                    // 缓存文本异常时回退到磁盘重读
                }
            }

            try {
                FileReader reader = new FileReader(file);
                StringBuilder sb = new StringBuilder();
                char[] buffer = new char[1024];
                int len;
                while ((len = reader.read(buffer)) != -1) {
                    sb.append(buffer, 0, len);
                }
                reader.close();
                String raw = sb.toString();
                dataFileCache.put(fileName, raw);
                dataFileCacheMtime.put(fileName, file.lastModified());
                return new JSONObject(raw);
            } catch (Exception e) {
                LogUtils.e(TAG, "getDataFile error: " + e.getMessage());
                return new JSONObject();
            }
        }
    }

    public void saveDataFile(String fileName, JSONObject data) {
        synchronized (dataLock) {
            try {
                File file = resolveDataFile(fileName);
                String raw = data.toString(4);
                FileWriter writer = new FileWriter(file);
                writer.write(raw);
                writer.close();
                // 同步刷新缓存，避免刚写完又被自己的 mtime 判定为外部修改而重读
                dataFileCache.put(fileName, raw);
                dataFileCacheMtime.put(fileName, file.lastModified());
            } catch (Exception e) {
                LogUtils.e(TAG, "saveDataFile error: " + e.getMessage());
            }
        }
    }

    public java.util.Set<String> getAllConfigKeys() {
        java.util.Set<String> keys = new java.util.HashSet<>();
        synchronized (configLock) {
            checkAndReloadIfModified();
            if (configData == null) {
                return keys;
            }
            java.util.Iterator<String> it = configData.keys();
            while (it.hasNext()) {
                keys.add(it.next());
            }
        }
        return keys;
    }

    public void removeConfig(String key) {
        synchronized (configLock) {
            checkAndReloadIfModified();
            if (configData == null) {
                return;
            }
            configData.remove(key);
            saveConfig();
        }
    }

    private void initDefaultConfig() {
        if (!configData.has("master_enabled")) {
            setBoolean("master_enabled", false);
        }
        if (!configData.has("menu_name")) {
            setString("menu_name", "菜单");
        }
        for (String featureKey : features.keySet()) {
            if (!configData.has(featureKey)) {
                setBoolean(featureKey, true);
            }
        }
    }

    private void registerFeatures() {
        features.put("feature_status", new StatusFeature());
        features.put("feature_question", new QuestionFeature());
        features.put("feature_signin", new SignInFeature());
        features.put("feature_group_manager", new GroupManagerFeature());
        features.put("feature_black_white_list", new BlackWhiteListFeature());
        features.put("feature_welcome_join", new WelcomeJoinFeature());
        features.put("feature_welcome_quit", new WelcomeQuitFeature());
        features.put("feature_ban", new BanDetectionFeature());
        features.put("feature_query", new QueryFeature());
        features.put("feature_video_parse", new VideoParseFeature());
        features.put("feature_music", new MusicMenuFeature());
        features.put("feature_image", new ImageFeature());
        features.put("feature_weather", new WeatherFeature());
        features.put("feature_hourly", new HourlyChimeFeature());
        features.put("feature_title", new TitleFeature());
        features.put("feature_like", new LikeFeature());
        features.put("feature_autoadmin", new AutoAdminFeature());
        features.put("feature_avatar_menu", new AvatarMenuFeature());
        features.put("feature_at", new AtFeature());
        features.put("feature_admin_manage", new AdminManageFeature());
    }

    private void setupMessageListener() {
        OnReceiveMsg.registerListener(new OnReceiveMsg.ReceiveMsgListener() {
            @Override
            public void onReceive(Object msgRecord) {
                try {
                    boolean isMasterOn = isMasterEnabled();
                    if (!isMasterOn) {
                        return;
                    }
                    handleMessage(msgRecord);
                } catch (Throwable e) {
                    LogUtils.e(TAG, "handleMessage error: " + e.getMessage());
                }
            }
        });
    }

    private void handleMessage(Object msgRecord) {
        try {
            if (!initialized) {
                return;
            }
            
            MsgData msgData = new MsgData(msgRecord);

            String text = msgData.msg.trim();
            if (text.isEmpty()) return;

            // Q群管家 token 捕获：监听 Q群管家(2854196310)发送的 JSON 卡片
            if (msgData.type == 2 && "2854196310".equals(msgData.userUin) &&
                msgData.msgType == 11 && text.contains("\"token\"")) {
                handleGuanjiaTokenMessage(msgData);
                return;
            }

            if (text.equals("开机")) {
                if (!isAdminOrSelf(msgData)) {
                    return;
                }
                String effectiveKey = (msgData.type == 2) ? msgData.peerUin : "friend_global";
                setBoolean("group_master_enabled_" + effectiveKey, true);
                reply(msgData, (msgData.type == 2 ? "本群已开机" : "好友聊天已开机") + "！\n发送【" + getMenuName() + "】查看菜单");
                return;
            }

            if (text.equals("关机")) {
                if (!isAdminOrSelf(msgData)) {
                    return;
                }
                String effectiveKey = (msgData.type == 2) ? msgData.peerUin : "friend_global";
                setBoolean("group_master_enabled_" + effectiveKey, false);
                reply(msgData, msgData.type == 2 ? "本群已关机" : "好友聊天已关机");
                return;
            }

            if (isAdminOrSelf(msgData)) {
                String groupFeature = matchGroupFeatureCommand(text);
                if (groupFeature != null) {
                    handleGroupFeatureToggle(msgData, groupFeature, text.startsWith("开启"));
                    return;
                }
            }

            String menuName = getMenuName();
            if (text.equals(menuName)) {
                if (isMenuRestricted() && !isAdminOrSelf(msgData)) {
                    return;
                }
                boolean isMasterOn = isMasterEnabled();
                String effectiveKey = (msgData.type == 2) ? msgData.peerUin : "friend_global";
                boolean isGroupOn = getBoolean("group_master_enabled_" + effectiveKey, false);

                if (!isMasterOn || !isGroupOn) {
                    if (!isAdminOrSelf(msgData)) {
                        return;
                    }
                    if (!isMasterOn) {
                        return;
                    }
                    if (!isGroupOn) {
                        reply(msgData, msgData.type == 2 ? "本群未开机" : "好友聊天未开机");
                        return;
                    }
                }
                new MenuFeature().handle(msgData, this);
                return;
            }

            for (Map.Entry<String, ColdRainFeature> entry : features.entrySet()) {
                try {
                    String featureKey = entry.getKey();
                    ColdRainFeature feature = entry.getValue();

                    if (!feature.shouldHandle(msgData)) continue;
                    if (!canTriggerFeature(featureKey, msgData)) continue;

                    feature.handle(msgData, this);
                    break;
                } catch (Throwable e) {
                    LogUtils.e(TAG, "Feature handle error: " + e.getMessage());
                }
            }
        } catch (Throwable e) {
            LogUtils.e(TAG, "handleMessage error: " + e.getMessage());
        }
    }

    private boolean canTriggerFeature(String featureKey, MsgData msgData) {
        if (!isMasterEnabled()) {
            return false;
        }

        // 菜单限制：只有主人/管理员/自己可以触发
        if (isMenuRestricted() && !isAdminOrSelf(msgData)) {
            return false;
        }

        // 群聊专属功能在好友聊天中不可用
        if (msgData.type != 2 && isGroupOnlyFeature(featureKey)) {
            return false;
        }

        // 好友聊天使用全局key，群聊使用群号
        String effectiveKey = (msgData.type == 2 && msgData.peerUin != null && !msgData.peerUin.isEmpty())
            ? msgData.peerUin : "friend_global";

        // 菜单命令不受功能开关和群功能开关限制
        if (isMenuCommand(msgData.msg)) {
            return getBoolean("group_master_enabled_" + effectiveKey, false);
        }

        if (!isFeatureEnabled(featureKey) && !featureKey.equals("feature_status")) {
            return false;
        }
        if (isPersonalFeature(featureKey)) {
            // 个人功能不受「功能开关」和「群功能开关」限制，但仍需本群/好友会话已开机
            return getBoolean("group_master_enabled_" + effectiveKey, false);
        }
        if (!getBoolean("group_master_enabled_" + effectiveKey, false)) {
            return false;
        }
        return isGroupFeatureEnabled(featureKey, effectiveKey);
    }
    
    private boolean isMenuCommand(String text) {
        if (text == null) return false;
        text = text.trim();
        return text.equals("赞我点赞") ||
            text.equals("查询系统") ||
            text.equals("音乐菜单") ||
            text.equals("签到系统") ||
            text.equals("问答功能") ||
            text.equals("视频解析") ||
            text.equals("解析菜单") ||
            text.equals("天气菜单") ||
            text.equals("头衔功能") ||
            text.equals("自助上管") ||
            text.equals("整点报时") ||
            text.equals("艾特处理") ||
            text.equals("群管菜单") ||
            text.equals("提示系统") ||
            text.equals("进群欢迎") ||
            text.equals("退群提示") ||
            text.startsWith("设置进群欢迎") ||
            text.startsWith("设置退群提示") ||
            text.equals("违禁系统") ||
            text.equals("冷雨菜单") ||
            text.equals("菜单");
    }

    public boolean isPersonalFeature(String featureKey) {
        for (String f : PERSONAL_FEATURES) {
            if (f.equals(featureKey)) return true;
        }
        return false;
    }

    public boolean isGroupOnlyFeature(String featureKey) {
        for (String f : GROUP_ONLY_FEATURES) {
            if (f.equals(featureKey)) return true;
        }
        return false;
    }

    public boolean isGroupFeatureEnabled(String featureKey, String groupUin) {
        // 页面层的「功能开关」是主开关：没开时，群级开关一律不生效
        if (!isFeatureEnabled(featureKey)) return false;
        return getBoolean("group_" + featureKey + "_" + groupUin, false);
    }

    public void setGroupFeatureEnabled(String featureKey, String groupUin, boolean enabled) {
        setBoolean("group_" + featureKey + "_" + groupUin, enabled);
    }

    public boolean isGroupMasterEnabled(String groupUin) {
        return getBoolean("group_master_enabled_" + groupUin, false);
    }

    public void setGroupMasterEnabled(String groupUin, boolean enabled) {
        setBoolean("group_master_enabled_" + groupUin, enabled);
    }

    private static final String[][] FEATURE_NAME_MAP = {
        {"进群欢迎", "feature_welcome_join"},
        {"退群提示", "feature_welcome_quit"},
        {"违禁系统", "feature_ban"},
        {"黑白名单", "feature_black_white_list"},
        {"签到系统", "feature_signin"},
        {"问答功能", "feature_question"},
        {"查询系统", "feature_query"},
        {"天气系统", "feature_weather"},
        {"整点报时", "feature_hourly"},
        {"视频解析", "feature_video_parse"},
        {"音乐菜单", "feature_music"},
        {"图片功能", "feature_image"},
        {"自助上管", "feature_autoadmin"},
        {"头衔功能", "feature_title"},
        {"赞我点赞", "feature_like"}
    };

    private String matchGroupFeatureCommand(String text) {
        for (String[] mapping : FEATURE_NAME_MAP) {
            String name = mapping[0];
            if (text.equals("开启" + name) || text.equals("关闭" + name)) {
                return mapping[1];
            }
        }
        return null;
    }

    private void handleGroupFeatureToggle(MsgData msgData, String featureKey, boolean enable) {
        if (msgData.type != 2 && isGroupOnlyFeature(featureKey)) {
            if (isMenuCommand(msgData.msg)) {
                reply(msgData, "此功能仅支持群聊");
            }
            return;
        }
        String effectiveKey = (msgData.type == 2) ? msgData.peerUin : "friend_global";
        setGroupFeatureEnabled(featureKey, effectiveKey, enable);
        String featureName = "";
        for (String[] mapping : FEATURE_NAME_MAP) {
            if (mapping[1].equals(featureKey)) {
                featureName = mapping[0];
                break;
            }
        }
        String tip = "";
        // 页面层「功能开关」是主开关：没开时，本群开启也不会触发
        if (enable && !isFeatureEnabled(featureKey)) {
            tip = "（页面「" + featureName + "」总开关未开启，暂不会触发）";
        }
        reply(msgData, (enable ? "已开启" : "已关闭") + (msgData.type == 2 ? "本群" : "好友") + featureName + tip);
    }

    public boolean isInitialized() {
        return initialized;
    }

    public boolean isMasterEnabled() {
        checkAndReloadIfModified();
        return getBoolean("master_enabled", false);
    }

    public void setMasterEnabled(boolean enabled) {
        setBoolean("master_enabled", enabled);
    }

    private void checkAndReloadIfModified() {
        synchronized (configLock) {
            if (configFile == null) {
                return;
            }
            // 有未落盘/正在落盘的改动时，内存才是最新数据，不能被磁盘旧内容覆盖
            if (pendingSave || saveScheduled) {
                return;
            }
            if (configFile.exists() && configFile.lastModified() > lastFileModified) {
                loadConfig();
            }
        }
    }

    public boolean isFeatureEnabled(String key) {
        checkAndReloadIfModified();
        return getBoolean(key, true);
    }

    public String getMenuName() {
        checkAndReloadIfModified();
        return getString("menu_name", "菜单");
    }

    public String getReplyMode() {
        checkAndReloadIfModified();
        return getString("reply_mode", "text");
    }

    public Context getContext() {
        return context;
    }

    public String getMyUin() {
        try {
            return QQCurrentEnv.getCurrentUin();
        } catch (Throwable e) {
            return "";
        }
    }

    public boolean isMenuRestricted() {
        return getBoolean("menu_restricted", false);
    }

    public String getGlobalAdmins() {
        return getString("global_admins", "");
    }

    public String getGroupAdmins(String groupUin) {
        return getString("group_admins_" + groupUin, "");
    }

    public boolean isAdminOrSelf(MsgData msgData) {
        if (msgData == null) return false;
        if (msgData.sendType == 1) return true;

        String myUin = getMyUin();
        String globalAdmins = getGlobalAdmins();
        String groupAdmins = null;
        if (msgData.type == 2 && msgData.peerUin != null && !msgData.peerUin.isEmpty()) {
            groupAdmins = getGroupAdmins(msgData.peerUin);
        }

        for (String uin : resolveUins(msgData)) {
            if (!myUin.isEmpty() && uin.equals(myUin)) return true;
            if (matchesAdminList(globalAdmins, uin)) return true;
            if (groupAdmins != null && matchesAdminList(groupAdmins, uin)) return true;
        }
        return false;
    }

    /**
     * AI 代管等级：2=主人/全局代管，1=本群代管，0=普通群友。
     * 用于外部 MCP 工具按服务限制最低使用权限。
     */
    public int aiPermissionLevel(MsgData msgData) {
        if (msgData == null) return 0;
        if (msgData.sendType == 1) return 2;

        String myUin = getMyUin();
        String globalAdmins = getGlobalAdmins();
        String groupAdmins = null;
        if (msgData.type == 2 && msgData.peerUin != null && !msgData.peerUin.isEmpty()) {
            groupAdmins = getGroupAdmins(msgData.peerUin);
        }

        int level = 0;
        for (String uin : resolveUins(msgData)) {
            if (!myUin.isEmpty() && uin.equals(myUin)) return 2;
            if (matchesAdminList(globalAdmins, uin)) return 2;
            if (groupAdmins != null && matchesAdminList(groupAdmins, uin)) level = 1;
        }
        return level;
    }

    /**
     * 还原消息里能代表「这个人」的 QQ 号。
     * 私聊只认 userUin：peerUin 在私聊里是对方的 UID，不是 QQ 号，拿它比权限永远比不到。
     */
    public ArrayList<String> resolveUins(MsgData msgData) {
        ArrayList<String> out = new ArrayList<>();
        if (msgData == null) return out;
        addUin(out, msgData.userUin);
        addUin(out, toUin(msgData.userUid));
        return out;
    }

    /** 发送者 QQ 号：私聊用 userUin，取不到再用 uid 反查 */
    public String resolveSenderUin(MsgData msgData) {
        if (msgData == null) return "";
        if (FriendTool.isValidUin(msgData.userUin)) return msgData.userUin;
        return toUin(msgData.userUid);
    }

    /**
     * 私聊会话标识：收到的私聊用 userUin（QQ 号）；自己发的消息 userUin 是本机号，
     * 这时用 peerUin 当会话标识（可能是 UID，只用于区分会话，不作 QQ 号使用）。
     */
    public String resolvePrivateTarget(MsgData msgData) {
        if (msgData == null) return "";
        String myUin = getMyUin();
        boolean selfSent = msgData.sendType == 1
                || (!myUin.isEmpty() && myUin.equals(msgData.userUin));
        String target = selfSent ? msgData.peerUin : msgData.userUin;
        if (target == null || target.isEmpty()) {
            target = selfSent ? msgData.userUin : msgData.peerUin;
        }
        return target == null ? "" : target.trim();
    }

    /** 只收合法 QQ 号，过滤 0 / 空 / uid */
    private static void addUin(ArrayList<String> out, String raw) {
        if (!FriendTool.isValidUin(raw)) return;
        if (!out.contains(raw)) out.add(raw);
    }

    private static String toUin(String uid) {
        if (uid == null || uid.isEmpty()) return "";
        try {
            String uin = FriendTool.getUinFromUid(uid);
            return FriendTool.isValidUin(uin) ? uin : "";
        } catch (Throwable e) {
            return "";
        }
    }

    public boolean isAdminOrSelfForUin(String groupUin, String uin) {
        if (uin == null || uin.isEmpty()) return false;

        String myUin = getMyUin();
        if (!myUin.isEmpty() && uin.equals(myUin)) return true;

        String globalAdmins = getGlobalAdmins();
        if (matchesAdminList(globalAdmins, uin)) return true;

        if (groupUin != null && !groupUin.isEmpty()) {
            String groupAdmins = getGroupAdmins(groupUin);
            if (matchesAdminList(groupAdmins, uin)) return true;
        }

        return false;
    }

    /** 代管QQ列表支持中英文逗号、顿号、分号与空白分隔 */
    private static boolean matchesAdminList(String list, String uin) {
        if (list == null || list.isEmpty()) return false;
        for (String admin : list.split("[,，、;；\\s]+")) {
            if (admin.equals(uin)) return true;
        }
        return false;
    }

    public void reply(MsgData msgData, String text) {
        try {
            if (msgData.contact == null) return;

            String mode = getString("reply_mode", "text");
            String qun = msgData.peerUin;
            int mtype = msgData.type;

            text = getStandardMsg(msgData, text);

            switch (mode) {
                case "text":
                case "文字":
                    MsgTool.sendMsg(msgData.contact, text);
                    break;
                case "card":
                case "卡片":
                    sendCardReply(qun, text, mtype);
                    break;
                case "forward":
                case "转发":
                    sendForwardReply(msgData, text);
                    break;
                case "markdown":
                case "MarkDown":
                    sendMarkdownReply(qun, text, mtype);
                    break;
                case "reply":
                case "回复":
                    if (msgData.msgId > 0) {
                        MsgTool.sendReplyMsg(msgData.contact, msgData.msgId, text);
                    } else {
                        MsgTool.sendMsg(msgData.contact, text);
                    }
                    break;
                case "guanjia":
                case "管家":
                    sendGuanjiaReply(qun, text, mtype);
                    break;
                default:
                    MsgTool.sendMsg(msgData.contact, text);
            }
        } catch (Throwable e) {
            LogUtils.e(TAG, "reply error: " + e.getMessage());
        }
    }

    public void reply(String peerUin, int type, String text) {
        try {
            String mode = getString("reply_mode", "text");
            Contact contact = new Contact(type, peerUin, "");

            switch (mode) {
                case "text":
                case "文字":
                    MsgTool.sendMsg(contact, text);
                    break;
                case "card":
                case "卡片":
                    sendCardReply(peerUin, text, type);
                    break;
                case "markdown":
                case "MarkDown":
                    sendMarkdownReply(peerUin, text, type);
                    break;
                case "guanjia":
                case "管家":
                    sendGuanjiaReply(peerUin, text, type);
                    break;
                default:
                    MsgTool.sendMsg(contact, text);
            }
        } catch (Throwable e) {
            LogUtils.e(TAG, "reply error: " + e.getMessage());
        }
    }

    private String getStandardMsg(MsgData data, String text) {
        if (text == null || text.isEmpty()) return "";
        String msg = text.replace("[at]", "[atUin=" + data.userUin + "]");
        msg = msg.replace("[qq]", QQCurrentEnv.getCurrentUin());
        msg = msg.replace("[uin]", data.userUin);
        msg = msg.replace("[qun]", data.peerUin);
        if (msg.contains("[time]")) {
            msg = msg.replace("[time]", new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.getDefault()).format(new java.util.Date()));
        }
        if (msg.contains("[图片")) {
            msg = msg.replace("[图片", "\n[pic=");
        }
        if (msg.contains("[Name]")) {
            msg = msg.replace("[Name]", getUserName(data.userUin, data.peerUin));
        }
        return msg;
    }

    private String getUserName(String uin, String qun) {
        try {
            if (qun != null && !qun.isEmpty()) {
                try {
                    MemberInfo memberInfo = me.lengyu.qedge.utils.qq.TroopTool.INSTANCE.getMemberInfo(qun, uin);
                    if (memberInfo != null && memberInfo.uinName != null && !memberInfo.uinName.isEmpty()) {
                        return memberInfo.uinName;
                    }
                } catch (Throwable ignored) {}
            }
            try {
                String uid = me.lengyu.qedge.utils.qq.FriendTool.getUidFromUin(uin);
                com.tencent.qqnt.ntrelation.friendsinfo.api.IFriendsInfoService service =
                    me.lengyu.qedge.utils.qq.QQServiceHelper.getApi(com.tencent.qqnt.ntrelation.friendsinfo.api.IFriendsInfoService.class);
                if (service != null) {
                    String nick = service.getNickWithUid(uid, "");
                    if (nick != null && !nick.isEmpty()) {
                        return nick;
                    }
                }
            } catch (Throwable ignored) {}
        } catch (Throwable ignored) {}
        return uin;
    }

    private void sendCardReply(String qun, String text, int mtype) {
        try {
            String dd = "冷雨Java";
            String card = "{\"app\":\"com.tencent.bot.task.deblock\",\"desc\":\"\",\"bizsrc\":\"\",\"view\":\"index\",\"ver\":\"2.0.4.0\",\"prompt\":\"冷雨Java\",\"appID\":\"\",\"sourceName\":\"\",\"actionData\":\"\",\"actionData_A\":\"\",\"sourceUrl\":\"\",\"meta\":{\"detail\":{\"appID\":\"\",\"botName\":\"冷雨Java\",\"cmdTitle\":\"" + dd + "\",\"content\":\"" + text.replace("\"", "") + "\",\"guildID\":\"\",\"iconLeft\":[{\"num\":\"10\"}],\"iconRight\":[],\"receiverName\":\"\"}},\"config\":{\"autosize\":1,\"ctime\":1661659096,\"token\":\"卡片模式仅自己可见\"},\"text\":\"\",\"extraApps\":[],\"sourceAd\":\"\",\"extra\":\"\"}";
            MsgTool.sendCard(qun, card, mtype);
        } catch (Throwable e) {
            LogUtils.e(TAG, "sendCardReply error: " + e.getMessage());
            MsgTool.sendMsg(qun, text, mtype);
            Toasts.showToast("发送卡片失败");
        }
    }

    private void sendForwardReply(MsgData msgData, String text) {
        try {
            String qun = msgData.peerUin;
            int mtype = msgData.type;
            String myUin = QQCurrentEnv.getCurrentUin();

            org.json.JSONObject json = new org.json.JSONObject();
            org.json.JSONArray zf = new org.json.JSONArray();
            org.json.JSONArray yh = new org.json.JSONArray();
            zf.put(msgData.msg);
            zf.put(text);
            yh.put(msgData.userUin);
            yh.put(myUin);
            json.put("zf", zf);
            json.put("yh", yh);
            json.put("ms", "冷雨Java");
            json.put("type", "text");
            org.json.JSONObject config = new org.json.JSONObject();
            config.put("source", "聊天记录");
            config.put("waixian", "[聊天记录]点击查看");
            config.put("summary", "冷雨Java");
            config.put("qpid", 2079307);
            json.put("config", config);

            String result = HttpUtils.post("https://api.s01s.cn/API/lt_zf/", json.toString());
            if (result == null || result.isEmpty() || result.equals("访问网页失败")) {
                MsgTool.sendMsg(qun, text, mtype);
            } else {
                MsgTool.sendCard(qun, result, mtype);
            }
        } catch (Throwable e) {
            LogUtils.e(TAG, "sendForwardReply error: " + e.getMessage());
            MsgTool.sendMsg(msgData.peerUin, text, msgData.type);
            Toasts.showToast("发送聊天记录失败");
        }
    }

    private void sendMarkdownReply(String qun, String text, int mtype) {
        try {
            String[] texts = text.split("\n");
            StringBuilder result = new StringBuilder();
            for (String info : texts) {
                if (info.contains("[pic=")) {
                    String picUrl = info.replace("[pic=", "").replace("]", "");
                    result.append("\n[图片消息，点我查看] (mqqapi://openhalfscreenweb/?height=1920&url=" +
                        java.net.URLEncoder.encode(picUrl, "UTF-8") + ")");
                } else {
                    result.append("\n[" + info + "] (mqqapi://aio/inlinecmd?command=" +
                        java.net.URLEncoder.encode(info, "UTF-8") + "&enter=false&reply=false)");
                }
            }
            sendMarkDown(qun, result.toString(), mtype);
        } catch (Throwable e) {
            LogUtils.e(TAG, "sendMarkdownReply error: " + e.getMessage());
            MsgTool.sendMsg(qun, text, mtype);
            Toasts.showToast("发送Markdown失败");
        }
    }

    private void sendGuanjiaReply(String qun, String text, int mtype) {
        try {
            if (mtype != 2) {
                MsgTool.sendMsg(qun, text, mtype);
                return;
            }

            String myUin = QQCurrentEnv.getCurrentUin();

            // 检查机器人是否是群主或管理员
            TroopInfo troopInfo = me.lengyu.qedge.utils.qq.TroopTool.INSTANCE.getGroupInfo(qun);
            if (troopInfo == null) {
                MsgTool.sendMsg(qun, text, mtype);
                return;
            }
            boolean isOwner = troopInfo.isTroopOwner(myUin);
            boolean isAdmin = troopInfo.isTroopAdmin(myUin);
            if (!isOwner && !isAdmin) {
                MsgTool.sendMsg(qun, text, mtype);
                return;
            }

            String pskey = CookieTool.getPskey("qun.qq.com");
            String skey = CookieTool.getSkey();
            if (pskey == null || skey == null) {
                MsgTool.sendMsg(qun, text, mtype);
                return;
            }
            long bkn = CookieTool.getBkn(skey);
            String cookie = "p_uin=" + QQCurrentEnv.getCookieUin() + ";uin=" + QQCurrentEnv.getCookieUin() +
                ";skey=" + skey + ";p_skey=" + pskey;

            // 获取已保存的 token
            String token = getString("guanjia_token_" + qun, "");

            // 生成随机短字符串作为问题和关键词，answer 为实际要发送的内容
            String randomQ = generateRandomQuestion();

            // 添加问答
            String addResult = guanjiaAddQna(qun, bkn, cookie, randomQ, text);
            if (addResult.startsWith("添加失败") || addResult.equals("你不是管理") || addResult.equals("访问频率过快，稍后再试")) {
                MsgTool.sendMsg(qun, text, mtype);
                return;
            }

            if (token.isEmpty()) {
                // 无 token：艾特 Q群管家获取 token
                MsgTool.sendMsg(qun, "Come on![atUin=2854196310]", mtype);
                setString("guanjia_trigger_question_" + qun, randomQ);
                setString("guanjia_trigger_uin_" + qun, myUin);
            } else {
                // 有 token：触发问答
                String triggerResult = guanjiaTriggerQna(qun, bkn, cookie, randomQ, token);
                if (triggerResult.equals("会话过期")) {
                    // token 过期，重新艾特 Q群管家
                    MsgTool.sendMsg(qun, "Come on![atUin=2854196310]", mtype);
                    setString("guanjia_trigger_question_" + qun, randomQ);
                    setString("guanjia_trigger_uin_" + qun, myUin);
                } else if (triggerResult.equals("成功")) {
                    guanjiaDeleteQna(qun, bkn, cookie, "1");
                    guanjiaDeleteQna(qun, bkn, cookie, "2");
                } else {
                    MsgTool.sendMsg(qun, text, mtype);
                }
            }
        } catch (Throwable e) {
            LogUtils.e(TAG, "sendGuanjiaReply error: " + e.getMessage());
            MsgTool.sendMsg(qun, text, mtype);
            Toasts.showToast("发送管家问答失败");
        }
    }

    private void handleGuanjiaTokenMessage(MsgData msgData) {
        try {
            String qun = msgData.peerUin;
            String triggerUin = getString("guanjia_trigger_uin_" + qun, "");
            String triggerQuestion = getString("guanjia_trigger_question_" + qun, "");
            if (triggerUin.isEmpty() || triggerQuestion.isEmpty()) return;

            // 解析 JSON 卡片提取 token
            String jsonStr = msgData.msg.replace("}\n", "}");
            JSONObject json = new JSONObject(jsonStr);
            String token = json.getJSONObject("meta").getJSONObject("metadata").getString("token");
            setString("guanjia_token_" + qun, token);

            // 用新 token 触发问答
            String pskey = CookieTool.getPskey("qun.qq.com");
            String skey = CookieTool.getSkey();
            if (pskey == null || skey == null) return;
            long bkn = CookieTool.getBkn(skey);
            String cookie = "p_uin=" + QQCurrentEnv.getCookieUin() + ";uin=" + QQCurrentEnv.getCookieUin() +
                ";skey=" + skey + ";p_skey=" + pskey;

            String result = guanjiaTriggerQna(qun, bkn, cookie, triggerQuestion, token);
            if (result.equals("成功")) {
                // 撤回 Q群管家的卡片消息
                if (msgData.msgId > 0) {
                    MsgTool.recallMsg(2, qun, msgData.msgId);
                }
                guanjiaDeleteQna(qun, bkn, cookie, "1");
                guanjiaDeleteQna(qun, bkn, cookie, "2");
            } else {
                MsgTool.sendMsg(qun, result, 2);
                Toasts.showToast("触发管家问答失败：" + result);
            }

            // 清理触发状态
            setString("guanjia_trigger_uin_" + qun, "");
            setString("guanjia_trigger_question_" + qun, "");
        } catch (Throwable e) {
            LogUtils.e(TAG, "handleGuanjiaTokenMessage error: " + e.getMessage());
            Toasts.showToast("处理管家问答失败");
        }
    }

    private String escapeJson(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length() + 16);
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': sb.append("\\\""); break;
                case '\\': sb.append("\\\\"); break;
                case '\n': sb.append("\\n"); break;
                case '\r': sb.append("\\r"); break;
                case '\t': sb.append("\\t"); break;
                case '\b': sb.append("\\b"); break;
                case '\f': sb.append("\\f"); break;
                default:
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
            }
        }
        return sb.toString();
    }

    private String generateRandomQuestion() {
        String chars = "abcdefghijklmnopqrstuvwxyz0123456789";
        java.util.Random rnd = new java.util.Random();
        StringBuilder sb = new StringBuilder(6);
        for (int i = 0; i < 6; i++) {
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        }
        return sb.toString();
    }

    private String guanjiaAddQna(String qun, long bkn, String cookie, String question, String answer) {
        try {
            String url = "https://web.qun.qq.com/qunrobot/proxy/domain/app.qun.qq.com/cgi-bin/guanjia_robot/qna_setting/set_qna?bkn=" + bkn;
            String q = escapeJson(question);
            String a = escapeJson("\n" + answer);
            String body = "{\"bkn\":" + bkn + ",\"group_id\":" + qun +
                ",\"qna_item\":{\"slot\":0,\"question\":\"" + q + "\",\"answer\":\"" + a +
                "\",\"keyword\":[\"" + q + "\"]}}";
            HashMap<String, String> headers = new HashMap<>();
            headers.put("Content-Type", "application/json");
            headers.put("Cookie", cookie);
            headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            headers.put("qname-service", "976321:131072");
            headers.put("qname-space", "Production");
            String result = HttpUtils.post(url, body, headers);
            if (result == null) return "添加失败";
            JSONObject json = new JSONObject(result);
            int retcode = json.optInt("retcode", -1);
            if (retcode == 0) return "成功";
            if (retcode == 100106) return "添加失败，问答已存在";
            if (retcode == 100302) return "你不是管理";
            if (retcode == 1009) return "访问频率过快，稍后再试";
            return "添加失败，原因:" + json.optString("msg", "未知");
        } catch (Throwable e) {
            return "添加失败，原因:" + e.getMessage();
        }
    }

    private String guanjiaDeleteQna(String qun, long bkn, String cookie, String slot) {
        try {
            String url = "https://web.qun.qq.com/qunrobot/proxy/domain/app.qun.qq.com/cgi-bin/guanjia_robot/qna_setting/set_qna?bkn=" + bkn;
            String body = "{\"bkn\":" + bkn + ",\"group_id\":" + qun +
                ",\"qna_item\":{\"slot\":" + slot + ",\"question\":\"\",\"answer\":\"\",\"keyword\":[]}}";
            HashMap<String, String> headers = new HashMap<>();
            headers.put("Content-Type", "application/json");
            headers.put("Cookie", cookie);
            headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            headers.put("qname-service", "976321:131072");
            headers.put("qname-space", "Production");
            String result = HttpUtils.post(url, body, headers);
            if (result == null) return "删除失败";
            JSONObject json = new JSONObject(result);
            int retcode = json.optInt("retcode", -1);
            if (retcode == 0) return "成功";
            return "删除失败";
        } catch (Throwable e) {
            return "删除失败";
        }
    }

    private String guanjiaTriggerQna(String qun, long bkn, String cookie, String question, String token) {
        try {
            String url = "https://app.qun.qq.com/cgi-bin/guanjia_robot/qna_callback/get_answer?bkn=" + bkn;
            String q = escapeJson(question);
            String t = escapeJson(token);
            String body = "{\"anonymous\":1,\"question\":\"" + q + "\",\"token\":\"" + t + "\"}";
            HashMap<String, String> headers = new HashMap<>();
            headers.put("Content-Type", "application/json");
            headers.put("Cookie", cookie);
            headers.put("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            headers.put("qname-service", "976321:131072");
            headers.put("qname-space", "Production");
            String result = HttpUtils.post(url, body, headers);
            if (result == null) return "触发失败";
            JSONObject json = new JSONObject(result);
            int ec = json.optInt("ec", -1);
            if (ec == 0) return "成功";
            if (ec == 70000) return "会话过期";
            if (ec == 70003) return "访问频率过快，稍后再试";
            return "触发失败，原因:" + json.optString("em", "未知");
        } catch (Throwable e) {
            return "触发失败，原因:" + e.getMessage();
        }
    }

    private void sendMarkDown(String qun, String text, int mtype) {
        try {
            MsgTool.sendMarkDown(qun, text, mtype);
        } catch (Throwable e) {
            LogUtils.e(TAG, "sendMarkDown error: " + e.getMessage());
            MsgTool.sendMsg(qun, text, mtype);
        }
    }

}
