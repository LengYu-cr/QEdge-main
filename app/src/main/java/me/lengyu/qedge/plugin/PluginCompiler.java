package me.lengyu.qedge.plugin;

import java.io.File;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import me.lengyu.rbsh.engine.BshEngine;
import me.lengyu.rbsh.engine.BshHost;
import me.lengyu.qedge.hook.MainHook;
import me.lengyu.qedge.hook.api.OnFriendRequest;
import me.lengyu.qedge.hook.api.OnMenuBuild;
import me.lengyu.qedge.hook.api.OnPaiYiPai;
import me.lengyu.qedge.hook.api.OnReceiveMsg;
import me.lengyu.qedge.hook.api.OnSendMsg;
import me.lengyu.qedge.hook.api.OnTroopJoin;
import me.lengyu.qedge.hook.api.OnTroopJoinRequest;
import me.lengyu.qedge.hook.api.OnTroopQuit;
import me.lengyu.qedge.hook.api.OnTroopShutUp;
import me.lengyu.qedge.lifecycle.DynamicActivityRegistry;
import me.lengyu.qedge.plugin.api.PluginMethod;
import me.lengyu.qedge.plugin.bean.MsgData;
import me.lengyu.qedge.plugin.bean.PluginInfo;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ModuleConfig;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;
import me.lengyu.qedge.utils.ReflectUtils;

/**
 * @Author 冷雨
 * @Description 插件编译器
 */
public class PluginCompiler {
    /** 只给宿主用的 PluginMethod 方法，不注册成脚本函数 */
    private static final Set<String> INTERNAL_API_METHODS = new HashSet<>(
            java.util.Arrays.asList("releaseHooks"));

    public final PluginInfo info;
    private BshEngine engine;
    private JsRuntime jsRuntime;
    private final Map<String, String> menuItems = new LinkedHashMap<>();
    private final List<String> msgMenuItem = new ArrayList<>();
    /** menuKey -> 自定义图标绝对路径 */
    private final Map<String, String> msgMenuItemIcons = new LinkedHashMap<>();
    private final List<String> registedActivitys = new ArrayList<>();
    private final PluginMethod api;
    private final PluginCallback callback;
    private final FixClassLoader loader;

    /** 最近一次 eval 的错误文本：rbsh 的返回码不含原因，具体信息只经 onError 回调 */
    private final StringBuilder lastError = new StringBuilder();

    /** 解释器输出回调：print/println 与语法、运行时错误统一写进模块日志 */
    private final BshHost host = new BshHost() {
        @Override
        public void onOutput(String text) {
            LogUtils.e("[PLUGIN-OUT][" + info.getId() + "]", text);
        }

        @Override
        public void onError(String text) {
            synchronized (lastError) {
                lastError.append(text).append('\n');
            }
            LogUtils.e("[PLUGIN-ERR][" + info.getId() + "]", text);
        }

        @Override
        public void onResult(String text) {
            // 脚本返回值：只有开调试开关时才记，平时没有诊断价值
            if (ModuleConfig.getBoolean("debug_plugin_result", false)) {
                LogUtils.d("[PLUGIN-RESULT][" + info.getId() + "]", text);
            }
        }
    };

    private OnReceiveMsg.ReceiveMsgListener receiveMsgListener;
    private OnSendMsg.SendMsgListener sendMsgListener;
    private OnTroopJoin.TroopJoinListener troopJoinListener;
    private OnTroopQuit.TroopQuitListener troopQuitListener;
    private OnTroopJoinRequest.TroopJoinRequestListener troopJoinRequestListener;
    private OnFriendRequest.FriendRequestListener friendRequestListener;
    private OnTroopShutUp.TroopShutUpListener troopShutUpListener;
    private OnPaiYiPai.PaiYiPaiListener paiYiPaiListener;

    public PluginCompiler(PluginInfo info) {
        this.info = info;
        this.api = new PluginMethod(this);
        this.callback = new PluginCallback(this);
        this.loader = new FixClassLoader();
    }

    public synchronized void start() {

        if (info.isRunning()) {
            stop(false);
        }
        info.updateFromDisk();

        if (info.isJs()) {
            startJs();
            return;
        }

        File scriptFile = new File(info.getDirPath(), "main.java");
        if (!scriptFile.exists()) {
            LogUtils.e("[DEBUG-PLUGIN]", "DP-004 ERROR: main.java not found!");
            throw new IllegalStateException("main.java not found");
        }

        try {
            long tCreate0 = System.currentTimeMillis();
            engine = BshEngine.create(host);
            long tCreate1 = System.currentTimeMillis();
            if (engine == null) {
                LogUtils.e("[DEBUG-PLUGIN]", "DP-004 ERROR: librbsh.so 加载失败: " + BshEngine.loadError());
                throw new IllegalStateException("librbsh.so load failed: " + BshEngine.loadError());
            }
            // 先置 running：engine 建好之后任何一步失败，catch 里的 stop(false) 才会真正执行清理；
            // 否则 stop() 开头的 !isRunning() 守卫直接 return，nativeCreate 的句柄永远不会销毁。
            info.setRunning(true);

            Object hostContext = HostInfo.getHostContext();
            String currentUin = QQCurrentEnv.getCurrentUin();
            // classLoader 与 findClass / loadDex 走同一条链：模块自身 + 插件 loadDex 进来的 dex + 宿主
            Object classLoader = getLoader();

            engine.setGlobal("context", hostContext);
            engine.setGlobal("myUin", currentUin);
            engine.setGlobal("classLoader", classLoader);
            // 让脚本的类名解析 / 匿名子类生成能看到宿主类和 loadDex 进来的类
            me.lengyu.rbsh.engine.JavaBridge.installHostClassLoader(getLoader());
            engine.setGlobal("pluginPath", info.getDirPath());
            engine.setGlobal("pluginId", info.getId());
            registerApiMethods(engine);

            long tPrep1 = System.currentTimeMillis();

            synchronized (lastError) {
                lastError.setLength(0);
            }
            String scriptText = readScriptText(scriptFile);
            long tRead1 = System.currentTimeMillis();
            int rc = engine.eval(scriptText, scriptFile.getAbsolutePath(), info.getDirPath());
            long tEval1 = System.currentTimeMillis();
            // 加载耗时拆解：create 建引擎、prep 装宿主全局与 API、read 读脚本、eval 解析 + 执行。
            // 只在开调试开关时输出，避免每次加载都刷一行
            if (ModuleConfig.getBoolean("debug_plugin_timing", false)) {
                LogUtils.d("[TIMING][" + info.getId() + "]", "create=" + (tCreate1 - tCreate0)
                        + "ms prep=" + (tPrep1 - tCreate1) + "ms read=" + (tRead1 - tPrep1)
                        + "ms eval=" + (tEval1 - tRead1) + "ms bytes=" + scriptText.length());
            }
            if (rc != 0) {
                String detail = takeLastError();
                String message = "script eval failed: " + scriptFile.getAbsolutePath()
                        + (detail.isEmpty() ? "" : "\n" + detail);
                LogUtils.e("[DEBUG-PLUGIN]", "DP-004 ERROR: " + message);
                throw new IllegalStateException(message);
            }

            registerCallbacks();

        } catch (Throwable e) {
            LogUtils.e("[DEBUG-PLUGIN]", "DP-004 FATAL ERROR: " + e.getMessage());
            LogUtils.e("[DEBUG-PLUGIN]", e);
            stop(false);
            String message = e.getMessage();
            throw new RuntimeException(message != null ? message : e.toString(), e);
        }
    }

    /** 启动 JS 插件：用 Rhino 执行 main.js，菜单/回调注册逻辑与 Java 插件共用 */
    private void startJs() {
        File scriptFile = new File(info.getDirPath(), "main.js");
        if (!scriptFile.exists()) {
            throw new IllegalStateException("main.js not found");
        }
        try {
            jsRuntime = new JsRuntime(info, api);
            info.setRunning(true);
            // start() 内部会执行 main.js，脚本里的 addItem/addMenuItem 会填充 msgMenuItem
            jsRuntime.start();
            registerCallbacks();
        } catch (Throwable e) {
            LogUtils.e("[DEBUG-PLUGIN]", "DP-JS FATAL ERROR: " + e.getMessage());
            LogUtils.e("[DEBUG-PLUGIN]", e);
            stop(false);
            throw new RuntimeException(e);
        }
    }

    public synchronized void stop(boolean invokeCallback) {
        if (!info.isRunning()) return;

        if (invokeCallback && !info.isJs()) {
            // JS 的 unLoadPlugin 回调在 jsRuntime.destroy() 内部脚本线程里执行
            try {
                callback.unLoadPlugin();
            } catch (Exception e) {
                PluginError.evalError(e, info);
            }
        }

        try {
            for (String activityName : registedActivitys) {
                DynamicActivityRegistry.unregister(activityName);
            }
            removeCallbacks();
            // 脚本用 hookBefore/hookAfter 注册的 hook 必须先撤掉：会话销毁后回调仍会触发，
            // 那时 lambda 会带着已释放的会话指针进 nativeLambdaCall，几秒后直接闪退
            api.releaseHooks();
            if (jsRuntime != null) {
                try {
                    jsRuntime.destroy();
                } catch (Throwable e) {
                    PluginError.callError(new RuntimeException(e), info);
                }
                jsRuntime = null;
            }
            if (engine != null) {
                // 先停掉回调线程，再销毁会话，避免释放后仍有脚本在跑
                callback.shutdown();
                BshEngine e = engine;
                engine = null;
                try {
                    e.close();
                } catch (Throwable t) {
                    PluginError.callError(new RuntimeException(t), info);
                }
            }
            menuItems.clear();
            msgMenuItem.clear();
            msgMenuItemIcons.clear();
            registedActivitys.clear();
        } catch (Exception e) {
            PluginError.callError(e, info);
        } finally {
            // 释放 Java 插件专属回调线程，避免反复启停累积线程
            callback.shutdown();
            info.setRunning(false);
        }
    }

    private void registerCallbacks() {
        receiveMsgListener = callback.getReceiveMsgListener();
        sendMsgListener = callback.getSendMsgListener();
        troopJoinListener = callback.getTroopJoinListener();
        troopQuitListener = callback.getTroopQuitListener();
        troopJoinRequestListener = callback.getTroopJoinRequestListener();
        friendRequestListener = callback.getFriendRequestListener();
        troopShutUpListener = callback.getTroopShutUpListener();
        paiYiPaiListener = callback.getPaiYiPaiListener();

        try {
            OnReceiveMsg.registerListener(receiveMsgListener);
            OnSendMsg.registerListener(sendMsgListener);
            OnTroopJoin.registerListener(troopJoinListener);
            OnTroopQuit.registerListener(troopQuitListener);
            OnTroopJoinRequest.registerListener(troopJoinRequestListener);
            OnFriendRequest.registerListener(friendRequestListener);
            OnTroopShutUp.registerListener(troopShutUpListener);
            OnPaiYiPai.registerListener(paiYiPaiListener);
        } catch (Throwable e) {
            LogUtils.e(e);
        }

        for (String item : msgMenuItem) {
            String[] args = item.split(",");
            if (args.length >= 4) {
                String finalMethodName = args[3];
                String iconPath = msgMenuItemIcons.get(item);
                OnMenuBuild.addMenuListener(item, iconPath, () -> true,
                        (me.lengyu.qedge.plugin.bean.MsgData msgData, String menuKey) -> {
                    if (menuKey.equals(item)) {
                        callback.invokeMsgMenuItem(finalMethodName, msgData);
                    }
                    return null;
                });
            }
        }
    }

     private void removeCallbacks() {
        try {
            OnReceiveMsg.unregisterListener(receiveMsgListener);
            OnSendMsg.unregisterListener(sendMsgListener);
            OnTroopJoin.unregisterListener(troopJoinListener);
            OnTroopQuit.unregisterListener(troopQuitListener);
            OnTroopJoinRequest.unregisterListener(troopJoinRequestListener);
            OnFriendRequest.unregisterListener(friendRequestListener);
            OnTroopShutUp.unregisterListener(troopShutUpListener);
            OnPaiYiPai.unregisterListener(paiYiPaiListener);
        } catch (Throwable e) {
            LogUtils.e(e);
        }
        OnMenuBuild.removeMenuListenersForItem(item -> {
            String[] args = item.split(",");
            return args.length >= 4 && msgMenuItem.contains(item);
        });
    }


    public BshEngine getEngine() {
        return engine;
    }

    /** 供 FunctionCalling 等模块获取插件 API */
    public PluginMethod getApi() {
        return api;
    }

    /** 取出并清空最近一次 eval 的错误文本，供抛错时带出具体原因 */
    public String takeLastError() {
        synchronized (lastError) {
            String text = lastError.toString().trim();
            lastError.setLength(0);
            return text;
        }
    }

    /** 读取脚本文本（UTF-8）：main.java 与 loadJava 共用 */
    public static String readScriptText(File file) throws java.io.IOException {
        java.io.InputStream in = new java.io.FileInputStream(file);
        try {
            java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
            }
            return out.toString("UTF-8");
        } finally {
            in.close();
        }
    }

    public JsRuntime getJsRuntime() {
        return jsRuntime;
    }

    public Map<String, String> getMenuItems() {
        return menuItems;
    }

    public List<String> getMsgMenuItem() {
        return msgMenuItem;
    }

    public List<String> getRegistedActivitys() {
        return registedActivitys;
    }

    public FixClassLoader getLoader() {
        return loader;
    }

    public PluginCallback getCallback() {
        return callback;
    }

    public void addMenuItem(String item) {
        addMenuItem(item, null);
    }

    public void addMenuItem(String item, String iconPath) {
        msgMenuItem.add(item);
        if (iconPath != null && !iconPath.trim().isEmpty()) {
            msgMenuItemIcons.put(item, iconPath.trim());
        } else {
            msgMenuItemIcons.remove(item);
        }
    }

    public void registerActivity(String activityClassName) {
        registedActivitys.add(activityClassName);
    }

    public Object getQqAppInterface() {
        return QQCurrentEnv.getQQAppInterface();
    }

    /** 把 PluginMethod 的 public 方法按名字注册成解释器里的顶层函数（同名重载交给运行时按实参分派） */
    private void registerApiMethods(BshEngine engine) {
        try {
            Set<String> registered = new HashSet<>();
            for (java.lang.reflect.Method method : PluginMethod.class.getDeclaredMethods()) {
                if (!Modifier.isPublic(method.getModifiers())) continue;
                if (method.isSynthetic() || method.getName().contains("$")) continue;
                // 宿主内部入口不暴露给脚本：误调会一次性撤掉本插件的全部 hook / 广播，
                // 而插件状态仍是 running，表现为「插件莫名失效」。
                if (INTERNAL_API_METHODS.contains(method.getName())) continue;
                if (!registered.add(method.getName())) continue;
                engine.defineFunction(method.getName(), api, method.getName());
            }
        } catch (Exception e) {
            LogUtils.e("[DEBUG-PLUGIN]", "DP-005 ERROR: registerApiMethods failed: " + e.getMessage());
            LogUtils.e("[DEBUG-PLUGIN]", e);
            LogUtils.e("PluginCompiler", "registerApiMethods failed: " + e.getMessage());
        }
    }
}