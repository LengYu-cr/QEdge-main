package me.lengyu.qedge.hook;

import android.content.Context;
import dalvik.system.BaseDexClassLoader;
import de.robv.android.xposed.IXposedHookLoadPackage;
import de.robv.android.xposed.IXposedHookZygoteInit;
import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;
import de.robv.android.xposed.callbacks.XC_LoadPackage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import me.lengyu.qedge.BuildConfig;
import me.lengyu.qedge.activity.SettingActivity;
import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.lifecycle.DynamicActivityRegistry;
import me.lengyu.qedge.lifecycle.Parasitics;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.Toasts;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.dexkit.DexKitCache;
import me.lengyu.qedge.utils.dexkit.DexKitFinder;
import me.lengyu.qedge.utils.hook.HookStatusImpl;
import me.lengyu.qedge.hook.item.friend.DeleteFriendNotify;
import me.lengyu.qedge.hook.kk.KKHook;
import me.lengyu.qedge.hook.ifly.IFlyHook;
import me.lengyu.qedge.hook.kugou.KuGouHook;
import me.lengyu.qedge.hook.aoruan.AoRuanHook;
import me.lengyu.qedge.hook.deviceInfoX.DeviceInfoXHook;
import me.lengyu.qedge.hook.painlessword.PainlessWordHook;
import me.lengyu.qedge.hook.woodenletter.WoodenLetterHook;

/**
 * @Author 冷雨
 * @Description Xposed 入口类
 */
public class XposedEntry implements IXposedHookLoadPackage, IXposedHookZygoteInit {
    private static final AtomicBoolean initialized = new AtomicBoolean(false);
    /** 只保证"挂 Application.onCreate 这个动作"执行一次；不能占用 initialized，那是 onCreate 回调里抢初始化的闸门 */
    private static final AtomicBoolean startupHooked = new AtomicBoolean(false);
    private static final AtomicBoolean hasCapturedTinker = new AtomicBoolean(false);
    /** 尚未确定走哪条路时挂上的 hook，先命中的那条把另一个卸掉 */
    private static final List<XC_MethodHook.Unhook> temporaryUnhooks = new ArrayList<>();
    private static String modulePath = null;
    private static final String[] supportedPackages = {"com.tencent.mobileqq", "com.tencent.tim", "im.weshine.keyboard", "com.iflytek.inputmethod", "com.kugou.android", "com.apowersoft.backgrounderaser", "com.liuzh.deviceinfo", "tech.xiangzi.painless", "com.One.WoodenLetter"};

    public void initZygote(IXposedHookZygoteInit.StartupParam startupParam) throws Throwable {
        modulePath = startupParam.modulePath;
        initHookStatus();
    }

    private void initHookStatus() throws Throwable {
        HookStatusImpl.sZygoteHookMode = true;
        boolean dexObfsEnabled = !"de.robv.android.xposed.XposedBridge".equals(XposedBridge.class.getName());
        String hookProvider = null;
        if (dexObfsEnabled) {
            HookStatusImpl.sIsLsposedDexObfsEnabled = true;
            hookProvider = "LSPosed";
        } else {
            String bridgeTag = null;
            try {
                bridgeTag = (String) XposedBridge.class.getDeclaredField("TAG").get(null);
            } catch (ReflectiveOperationException ignored) {
            }
            if (bridgeTag != null) {
                if (bridgeTag.startsWith("LSPosed")) {
                    hookProvider = "LSPosed";
                } else if (bridgeTag.startsWith("EdXposed")) {
                    hookProvider = "EdXposed";
                } else if (bridgeTag.startsWith("PineXposed")) {
                    hookProvider = "Dreamland";
                }
            }
        }
        if (hookProvider != null) {
            HookStatusImpl.sZygoteHookProvider = hookProvider;
        }
    }

    private boolean isNameSupported(String packageName) {
        for (String supportedPackage : supportedPackages) {
            if (packageName.startsWith(supportedPackage)) {
                return true;
            }
        }
        return false;
    }

    public void handleLoadPackage(XC_LoadPackage.LoadPackageParam lpparam) throws Throwable {
        if (!isNameSupported(lpparam.packageName)) {
            return;
        }

        // 仅打包 arm64(v8a)：若当前宿主进程为 32 位，不加载模块并提示系统版本不支持
        if (is32BitProcess()) {
            reject32BitProcess(lpparam);
            return;
        }

        try {
            if (modulePath == null) {
                modulePath = getModulePathFromClassLoader();
            }

            if (modulePath == null) {
                XposedBridge.log("[QEdge] ERROR: 模块路径为null，资源注入将失败！");
            }

            HostInfo.packageName = lpparam.packageName;
            HostInfo.processName = lpparam.processName;
            ReflectUtils.initClassLoader(lpparam.classLoader);
            Parasitics.INSTANCE.setModulePath(modulePath);

            if (lpparam.packageName.equals("com.tencent.mobileqq") || lpparam.packageName.equals("com.tencent.tim")) {
                // XposedBridge.log("[QEdge] 进入QQ分支");
                DynamicActivityRegistry dynamicActivityRegistry = DynamicActivityRegistry.INSTANCE;
                DynamicActivityRegistry.register(SettingActivity.class);
                hookBaseApplicationOnCreate(lpparam.classLoader);
            } else if (lpparam.packageName.equals("im.weshine.keyboard")) {
                hookKK(lpparam.classLoader);
            } else if (lpparam.packageName.equals("com.iflytek.inputmethod")) {
                hookIFly(lpparam.classLoader);
            } else if (lpparam.packageName.equals("com.kugou.android.elder")) {
                hookKuGouElder(lpparam.classLoader);
            } else if (lpparam.packageName.equals("com.kugou.android.lite")) {
                hookKuGouLite(lpparam.classLoader);
            } else if (lpparam.packageName.equals("com.apowersoft.backgrounderaser")) {
                hookAoRuan(lpparam.classLoader);
            } else if (lpparam.packageName.equals("com.liuzh.deviceinfo")) {
                hookDeviceInfoX(lpparam.classLoader);
            } else if (lpparam.packageName.equals("tech.xiangzi.painless")) {
                hookPainless(lpparam.classLoader);
            } else if (lpparam.packageName.equals("com.One.WoodenLetter")) {
                hookWoodenLetter(lpparam.classLoader);
            }
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook load failed: " + e.getMessage());
            XposedBridge.log(e);
        }
    }

    private String getModulePathFromClassLoader() {
        Object pathList;
        Object[] dexElements;
        try {
            ClassLoader moduleClassLoader = XposedEntry.class.getClassLoader();
            if (moduleClassLoader != null && (pathList = ReflectUtils.getFieldValue(moduleClassLoader, "pathList")) != null && (dexElements = (Object[]) ReflectUtils.getFieldValue(pathList, "dexElements")) != null && dexElements.length > 0) {
                for (Object dexElement : dexElements) {
                    String path = (String) ReflectUtils.getFieldValue(dexElement, "path");
                    if (path != null && path.contains("me.lengyu.qedge") && path.endsWith(".apk")) {
                        return path;
                    }
                }
                return null;
            }
            return null;
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] 获取模块路径失败: " + e.getMessage());
            return null;
        }
    }

    /**
     * 仅打包 arm64 后，当前宿主进程为 32 位则判定为不支持。
     * 64 位设备上也可能运行 32 位宿主，因此必须看进程位数而非设备位数。
     */
    private boolean is32BitProcess() {
        return !android.os.Process.is64Bit();
    }

    /**
     * 32 位进程：不加载任何模块，仅 hook 宿主 Application.onCreate 提示系统版本不支持
     */
    private void reject32BitProcess(XC_LoadPackage.LoadPackageParam lpparam) {
        final String appClass;
        String pkg = lpparam.packageName;
        if (pkg.equals("com.tencent.mobileqq") || pkg.equals("com.tencent.tim")) {
            appClass = "com.tencent.common.app.BaseApplicationImpl";
        } else if (pkg.equals("im.weshine.keyboard")) {
            appClass = "im.weshine.foundation.base.delegate.BaseApplication";
        } else if (pkg.equals("com.iflytek.inputmethod")) {
            appClass = "com.iflytek.inputmethod.FlyApp";
        } else if (pkg.equals("com.kugou.android.elder")) {
            appClass = "com.kugou.common.app.KGTinkerApplication";
        } else if (pkg.equals("com.kugou.android.lite")) {
            appClass = "com.kugou.android.app.KGApplication";
        } else if (pkg.equals("com.apowersoft.backgrounderaser")) {
            appClass = "com.backgrounderaser.baselib.init.GlobalApplication";
        } else if (pkg.equals("com.liuzh.deviceinfo")) {
            appClass = "com.liuzh.deviceinfo.DeviceInfoApp";
        } else if (pkg.equals("tech.xiangzi.painless")) {
            appClass = "android.app.Application";
        } else if (pkg.equals("com.One.WoodenLetter")) {
            appClass = "android.app.Application";
        } else {
            return;
        }
        try {
            XposedHelpers.findAndHookMethod(appClass, lpparam.classLoader, "onCreate", new XC_MethodHook() {
                @Override
                protected void afterHookedMethod(MethodHookParam param) {
                    try {
                        if (param.thisObject instanceof Context) {
                            Toasts.toast("QEdge 不支持 32 位运行环境");
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] 32 位进程拦截提示失败: " + e.getMessage());
        }
    }

    /**
     * 两条路同时挂上，谁先命中谁负责启动，命中后立即把另一条卸掉：
     *  1) QFix 代理 attachBaseContext —— 跑补丁包时真正的宿主类在补丁 loader 上，靠它抢到补丁 loader；
     *  2) BaseApplicationImpl.onCreate —— 直接用 lpparam.classLoader，兼容没有 QFix 的老版本（如 9.1.67）。
     */
    private void hookBaseApplicationOnCreate(final ClassLoader classLoader) {
        // XposedBridge.log("[QEdge] 时代马戏团牛逼");

        // QQ：QFixApplicationImplProxy，TIM：QFixApplicationImpl（没有 Proxy 这一层），两个都尝试
        boolean proxyHooked = false;
        for (String proxyClass : new String[]{
                "com.tencent.common.app.QFixApplicationImplProxy",
                "com.tencent.common.app.QFixApplicationImpl"
        }) {
            try {
                Method attach = classLoader
                        .loadClass(proxyClass)
                        .getDeclaredMethod("attachBaseContext", Context.class);
                attach.setAccessible(true);
                addTemporaryHook(hookQFixAttach(attach, classLoader));
                proxyHooked = true;
                XposedBridge.log("[QEdge] " + proxyClass + " hook 安装成功");
            } catch (Throwable e) {
                XposedBridge.log("[QEdge] " + proxyClass + " 不可用: " + e.getMessage());
            }
        }
        // 两个具体实现类都没有时，再挂 QFixApplication 基类兜底（避免重复捕获 loader）
        if (!proxyHooked) {
            try {
                Method attach = classLoader
                        .loadClass("com.tencent.mobileqq.qfix.QFixApplication")
                        .getDeclaredMethod("attachBaseContext", Context.class);
                attach.setAccessible(true);
                addTemporaryHook(hookQFixAttach(attach, classLoader));
            } catch (Throwable e) {
                XposedBridge.log("[QEdge] QFixApplication 不可用: " + e.getMessage());
            }
        }
        for (XC_MethodHook.Unhook unhook : hookApplicationOnCreate(classLoader)) {
            addTemporaryHook(unhook);
        }
    }

    /** 临时 hook 统一登记：哪条路先命中，就由 unhookTemporaryHooks 把另一条卸掉 */
    private static synchronized void addTemporaryHook(XC_MethodHook.Unhook unhook) {
        if (unhook != null) {
            temporaryUnhooks.add(unhook);
        }
    }

    private static synchronized void unhookTemporaryHooks() {
        for (XC_MethodHook.Unhook unhook : temporaryUnhooks) {
            try {
                unhook.unhook();
            } catch (Throwable ignored) {
            }
        }
        temporaryUnhooks.clear();
    }

    /**
     * QQ 启用了热更补丁（QFix/Tinker），真正的宿主类挂在补丁自己的 ClassLoader 上，
     * 而不是 lpparam.classLoader。若直接拿 lpparam.classLoader 去 hook，会挂到宿主里的同名类上，
     * 表现就是"hook 安装成功但永远不触发"。这里在 attachBaseContext 执行期间拦截所有
     * BaseDexClassLoader 构造，捕获补丁 loader，附件结束后立即卸载临时 hook。
     */
    private XC_MethodHook.Unhook hookQFixAttach(final Method attach, final ClassLoader classLoader) {
        // 这个列表会被 attach 线程（beforeHookedMethod 里装 hook）与构造回调线程（摘 hook）并发访问，
        // 因此用同步列表 + 统一锁；并用 closed 标记保证"收尾之后新装的 hook 立刻摘掉"，避免残留。
        final List<XC_MethodHook.Unhook> constructorUnhooks =
                Collections.synchronizedList(new ArrayList<XC_MethodHook.Unhook>());
        final AtomicBoolean constructorHookClosed = new AtomicBoolean(false);

        final Runnable teardownConstructorHooks = new Runnable() {
            @Override
            public void run() {
                synchronized (constructorUnhooks) {
                    constructorHookClosed.set(true);
                    for (XC_MethodHook.Unhook unhook : constructorUnhooks) {
                        try {
                            unhook.unhook();
                        } catch (Throwable ignored) {
                        }
                    }
                    constructorUnhooks.clear();
                }
            }
        };

        return XposedBridge.hookMethod(attach, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) {
                // XposedBridge.log("[QEdge] startQfix");
                for (Constructor<?> constructor : BaseDexClassLoader.class.getDeclaredConstructors()) {
                    // XposedBridge.log("[QEdge] constructor List = " + constructor);
                    try {
                        XC_MethodHook.Unhook unhook = XposedBridge.hookMethod(constructor, new XC_MethodHook(){
                            // XposedBridge.log("[QEdge] constructor " + constructor +  " hook 安装成功");
                            @Override
                            protected void afterHookedMethod(MethodHookParam param) {
                                ClassLoader loader = (ClassLoader) param.thisObject;
                                String loaderStr = loader.toString();
                                if (loaderStr.contains(BuildConfig.APPLICATION_ID)) {
                                    // XposedBridge.log("[QEdge] constructor " + constructor +  " hook 安装成功，但不是补丁 loader, loader = " + loaderStr);
                                    return;
                                }

                                if ((loaderStr.contains("com.tencent.")
                                        || loaderStr.contains("TinkerClassLoader")
                                        || loaderStr.contains("DelegateLastClassLoader"))
                                        && hasCapturedTinker.compareAndSet(false, true)) {
                                    // XposedBridge.log("[QEdge] constructor " + constructor +  " hook 安装成功，抢到补丁 loader, loader = " + loaderStr);
                                    // 抢到补丁 loader 了，构造函数上的临时 hook 立刻摘掉
                                    teardownConstructorHooks.run();
                                    doRealStartup(loader);
                                }
                            }
                        });
                        if (unhook != null) {
                            synchronized (constructorUnhooks) {
                                // 已经收尾就立刻摘掉，否则入表等待统一卸载（检查与入表同锁，杜绝漏摘）
                                if (constructorHookClosed.get()) {
                                    unhook.unhook();
                                } else {
                                    constructorUnhooks.add(unhook);
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) {
                teardownConstructorHooks.run();

                // 补丁 loader 没抢到：QFix 这条路走不通，回退 BaseApplicationImpl + lpparam.classLoader
                if (!hasCapturedTinker.get()) {
                    XposedBridge.log("[QEdge] 未捕获热更 ClassLoader，回退 BaseApplicationImpl");
                    doRealStartup(classLoader);
                }
            }
        });
    }

    /** 拿到真实宿主 ClassLoader 后只执行一次：挂 Application.onCreate */
    private synchronized void doRealStartup(final ClassLoader realClassLoader) {
        // 这里绝不能用 initialized：真正的初始化在 hookApplicationOnCreate 的 onCreate 回调里做，
        // 若此处先把 initialized 抢掉，回调里的 CAS 恒为 false，整段初始化会被静默跳过（表现为打完日志后再无任何输出）。
        if (!startupHooked.compareAndSet(false, true)) {
            return;
        }
        // 已经有路先命中了，把另一条（含自己）临时 hook 全部卸掉，只留下面这次真正要挂的 onCreate
        unhookTemporaryHooks();
        // 两个需求必须分开满足：
        //  - 宿主类查找要用补丁 loader，否则会挂到基础包里的旧版同名类上（hook 装了不触发）；
        //  - 但绝不能改写模块自身 ClassLoader 的 parent（initClassLoader 会做这件事），
        //    补丁 loader 是 DelegateLastClassLoader，启动期正并发加载同一批类，会死锁（QQ 卡启动页）。
        // 所以这里只切换查找入口，不动 parent 链。
        ReflectUtils.setHostClassLoader(realClassLoader);
        for (XC_MethodHook.Unhook unhook : hookApplicationOnCreate(realClassLoader)) {
            addTemporaryHook(unhook);
        }
    }

    /**
     * 宿主启动入口：
     * QQ 走 BaseApplicationImpl.onCreate；
     * TIM 4.1.0 的 Application 是 QFixApplicationImpl，继承自 QFixApplication（直接继承 Application），
     * 不会再走 BaseApplicationImpl.onCreate，所以两个类都要挂。
     */
    private List<XC_MethodHook.Unhook> hookApplicationOnCreate(final ClassLoader classLoader) {
        List<XC_MethodHook.Unhook> unhooks = new ArrayList<>();
        unhooks.add(hookOnCreate("com.tencent.common.app.BaseApplicationImpl", classLoader));
        unhooks.add(hookOnCreate("com.tencent.mobileqq.qfix.QFixApplication", classLoader));
        return unhooks;
    }

    private XC_MethodHook.Unhook hookOnCreate(final String className, final ClassLoader classLoader) {
        try {
            XC_MethodHook.Unhook unhook = XposedHelpers.findAndHookMethod(className, classLoader, "onCreate", new Object[]{new XC_MethodHook() {
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
                    if (param.thisObject instanceof Context) {
                        ensureInitialized((Context) param.thisObject);
                    }
                }
            }});
            XposedBridge.log("[QEdge] " + className + ".onCreate hook 安装成功");
            return unhook;
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook " + className + ".onCreate 失败: " + e.getMessage());
            return null;
        }
    }

    /** 真正的初始化，只执行一次 */
    private void ensureInitialized(Context hostContext) {
        if (!initialized.compareAndSet(false, true)) {
            return;
        }
        // 拿到初始化权，另一条路的临时 hook 全部卸掉
        unhookTemporaryHooks();
        try {
            HostInfo hostInfo = HostInfo.INSTANCE;
            HostInfo.init(hostContext);
            HeartbeatManager.restoreBannedState();
            Parasitics.initForStubActivity(hostContext);
            if (!HeartbeatManager.isBanned()) {
                DeleteFriendNotify.INSTANCE.hookLaunchEntry(ReflectUtils.hostClassLoader);
            }

            boolean cacheValid = DexKitCache.initCache();
            // 必须先注册 Hook 项：DexKitCache.expectedKeys() 从 HookRegistry 收集任务，
            // 否则新加的 DexKitTask key 永远不会参与校验，缓存缺项也会被误判为完整。
            MainHook.registerHookItems();
            if (cacheValid && DexKitCache.validateAllTasks()) {
                MainHook.loadHook();
            } else {
                DexKitFinder.doFind();
            }
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] 延迟初始化失败: " + e.getMessage());
            XposedBridge.log(e);
        }
    }

    private void hookKuGouElder(final ClassLoader classLoader) {
        try {
            XposedHelpers.findAndHookMethod("com.kugou.common.app.KGTinkerApplication", classLoader, "onCreate", new Object[]{new XC_MethodHook() {
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
                    try {
                        Context hostContext = (Context) param.thisObject;
                        HostInfo hostInfo = HostInfo.INSTANCE;
                        HostInfo.init(hostContext);
                        // Hook 注册与 DexKit 扫描较重，交给后台调度器，不占用宿主主线程
                        ModuleScope.launchHookJava("KuGouHook", () -> KuGouHook.loadHook("com.kugou.android.elder"));
                        Toasts.toast("QEdge 注入成功");
                    } catch (Throwable e) {
                        XposedBridge.log("[QEdge] 酷狗大字版 Hook 失败: " + e.getMessage());
                        XposedBridge.log(e);
                    }
                }
            }});
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook KugouApplication.onCreate 失败: " + e.getMessage());
        }
    }

    private void hookKuGouLite(final ClassLoader classLoader) {
        try {
            XposedHelpers.findAndHookMethod("com.kugou.android.app.KGApplication", classLoader, "onCreate", new Object[]{new XC_MethodHook() {
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
                    try {
                        Context hostContext = (Context) param.thisObject;
                        HostInfo hostInfo = HostInfo.INSTANCE;
                        HostInfo.init(hostContext);
                        ModuleScope.launchHookJava("KuGouHook", () -> KuGouHook.loadHook("com.kugou.android.lite"));
                        Toasts.toast("QEdge 注入成功");
                    } catch (Throwable e) {
                        XposedBridge.log("[QEdge] 酷狗概念版 Hook 失败: " + e.getMessage());
                        XposedBridge.log(e);
                    }
                }
            }});
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook KugouApplication.onCreate 失败: " + e.getMessage());
        }
    }

    private void hookKK(final ClassLoader classLoader) {
        try {
            XposedHelpers.findAndHookMethod("im.weshine.foundation.base.delegate.BaseApplication", classLoader, "onCreate", new Object[]{new XC_MethodHook() {
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
                    if (XposedEntry.initialized.compareAndSet(false, true)) {
                        try {
                            Context hostContext = (Context) param.thisObject;
                            HostInfo hostInfo = HostInfo.INSTANCE;
                            HostInfo.init(hostContext);
                            Parasitics.initForStubActivity(hostContext);
                            // Hook 注册与 DexKit 扫描较重，交给后台调度器，不占用宿主主线程
                            ModuleScope.launchHookJava("KKHook", () -> KKHook.loadHook());
                            Toasts.toast("QEdge 注入成功");
                        } catch (Throwable e) {
                            XposedBridge.log("[QEdge] 延迟初始化失败: " + e.getMessage());
                            XposedBridge.log(e);
                        }
                    }
                }
            }});
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook BaseApplication.onCreate 失败: " + e.getMessage());
        }
    }

     private void hookIFly(final ClassLoader classLoader) {
        try {
            XposedHelpers.findAndHookMethod("com.iflytek.inputmethod.FlyApp", classLoader, "onCreate", new Object[]{new XC_MethodHook() {
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
                    if (XposedEntry.initialized.compareAndSet(false, true)) {
                        try {
                            Context hostContext = (Context) param.thisObject;
                            HostInfo hostInfo = HostInfo.INSTANCE;
                            HostInfo.init(hostContext);
                            ModuleScope.launchHookJava("IFlyHook", () -> IFlyHook.loadHook());
                            Toasts.toast("QEdge 注入成功");
                        } catch (Throwable e) {
                            XposedBridge.log("[QEdge] 讯飞输入法延迟初始化失败: " + e.getMessage());
                            XposedBridge.log(e);
                        }
                    }
                }
            }});
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook FlyApp.onCreate 失败: " + e.getMessage());
        }
    }

     private void hookAoRuan(final ClassLoader classLoader) {
        try {
            XposedHelpers.findAndHookMethod("com.backgrounderaser.baselib.init.GlobalApplication", classLoader, "onCreate", new Object[]{new XC_MethodHook() {
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
                    if (XposedEntry.initialized.compareAndSet(false, true)) {
                        try {
                            Context hostContext = (Context) param.thisObject;
                            HostInfo hostInfo = HostInfo.INSTANCE;
                            HostInfo.init(hostContext);
                            Parasitics.initForStubActivity(hostContext);
                            ModuleScope.launchHookJava("AoRuanHook", () -> AoRuanHook.loadHook());
                            Toasts.toast("QEdge 注入成功");
                        } catch (Throwable e) {
                            XposedBridge.log("[QEdge] 延迟初始化失败: " + e.getMessage());
                            XposedBridge.log(e);
                        }
                    }
                }
            }});
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook BaseApplication.onCreate 失败: " + e.getMessage());
        }
    }

    private void hookDeviceInfoX(final ClassLoader classLoader) {
        try {
            XposedHelpers.findAndHookMethod("com.liuzh.deviceinfo.DeviceInfoApp", classLoader, "onCreate", new Object[]{new XC_MethodHook() {
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
                    if (XposedEntry.initialized.compareAndSet(false, true)) {
                        try {
                            Context hostContext = (Context) param.thisObject;
                            HostInfo hostInfo = HostInfo.INSTANCE;
                            HostInfo.init(hostContext);
                            Parasitics.initForStubActivity(hostContext);
                            ModuleScope.launchHookJava("DeviceInfoXHook", () -> DeviceInfoXHook.loadHook());
                            Toasts.toast("QEdge 注入成功");
                        } catch (Throwable e) {
                            XposedBridge.log("[QEdge] 设备信息X延迟初始化失败: " + e.getMessage());
                            XposedBridge.log(e);
                        }
                    }
                }
            }});
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook DeviceInfoApp.onCreate 失败: " + e.getMessage());
        }
    }

    private void hookPainless(final ClassLoader classLoader) {
        try {
            XposedHelpers.findAndHookMethod("android.app.Application", classLoader, "onCreate", new Object[]{new XC_MethodHook() {
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
                    if (XposedEntry.initialized.compareAndSet(false, true)) {
                        try {
                            Context hostContext = (Context) param.thisObject;
                            HostInfo hostInfo = HostInfo.INSTANCE;
                            HostInfo.init(hostContext);
                            Toasts.toast("QEdge 注入成功");
                            ModuleScope.launchHookJava("PainlessWordHook", () -> PainlessWordHook.loadHook());
                        } catch (Throwable e) {
                            XposedBridge.log("[QEdge] 无痛单词延迟初始化失败: " + e.getMessage());
                            XposedBridge.log(e);
                        }
                    }
                }
            }});
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook Application.onCreate 失败: " + e.getMessage());
        }
    }

    private void hookWoodenLetter(final ClassLoader classLoader) {
        try {
            XposedHelpers.findAndHookMethod("android.app.Application", classLoader, "onCreate", new Object[]{new XC_MethodHook() {
                protected void afterHookedMethod(XC_MethodHook.MethodHookParam param) {
                    if (XposedEntry.initialized.compareAndSet(false, true)) {
                        try {
                            Context hostContext = (Context) param.thisObject;
                            HostInfo hostInfo = HostInfo.INSTANCE;
                            HostInfo.init(hostContext);
                            Toasts.toast("QEdge 注入成功");
                            ModuleScope.launchHookJava("WoodenLetterHook", () -> WoodenLetterHook.loadHook());
                        } catch (Throwable e) {
                            XposedBridge.log("[QEdge] 木函延迟初始化失败: " + e.getMessage());
                            XposedBridge.log(e);
                        }
                    }
                }
            }});
        } catch (Throwable e) {
            XposedBridge.log("[QEdge] Hook Application.onCreate 失败: " + e.getMessage());
        }
    }

}