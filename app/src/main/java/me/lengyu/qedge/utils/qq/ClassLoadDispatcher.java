package me.lengyu.qedge.utils.qq;

import java.lang.reflect.Method;
import java.util.concurrent.CopyOnWriteArrayList;

import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.utils.HookUtils;
import me.lengyu.qedge.utils.LogUtils;

/**
 * ClassLoader.loadClass 的统一桥接：全模块只挂一次 loadClass Hook，
 * 避免多个功能重复 hook 同一方法（重复 hook 会触发 Pine 分发空对象崩溃）。
 * 延后到宿主就绪后再安装。
 */
public final class ClassLoadDispatcher {

    private static final String TAG = "ClassLoadDispatcher";

    public interface Listener {
        /**
         * @param name  请求加载的类名
         * @param clazz 加载结果（保证 clazz.getName().equals(name)，父类委托加载的中间态已被过滤）
         */
        void onClassLoaded(String name, Class<?> clazz);
    }

    private static final CopyOnWriteArrayList<Listener> LISTENERS = new CopyOnWriteArrayList<>();
    private static final Object INSTALL_LOCK = new Object();
    private static boolean installScheduled = false;

    private ClassLoadDispatcher() {
    }

    public static void registerListener(Listener listener) {
        if (listener == null || LISTENERS.contains(listener)) return;
        LISTENERS.add(listener);
        scheduleInstall();
    }

    public static void unregisterListener(Listener listener) {
        if (listener != null) {
            LISTENERS.remove(listener);
        }
    }

    private static void scheduleInstall() {
        synchronized (INSTALL_LOCK) {
            if (installScheduled) return;
            installScheduled = true;
        }
        ModuleScope.launchIOJava(TAG, () -> {
            // 收藏（Fav*）相关类仅在主进程加载；:MSF 等子进程安装 loadClass Hook
            // 曾在进程启动早期（约1.6s）引爆 Pine 分发空对象崩溃，子进程直接不装
            if (!HostReady.isMainProcess()) {
                return;
            }
            if (!HostReady.awaitReadyRetry(TAG, HostReady.DEFAULT_TIMEOUT_MS)) {
                LogUtils.e(TAG, "interrupted, skip loadClass hook");
                resetInstallState();
                return;
            }
            try {
                Method loadClass = ClassLoader.class.getDeclaredMethod("loadClass", String.class, boolean.class);
                HookUtils.hookAfter(loadClass, param -> {
                    if (param.args.length == 0) return;
                    Object nameObj = param.args[0];
                    if (!(nameObj instanceof String)) return;
                    String name = (String) nameObj;
                    Object result = param.getResult();
                    if (!(result instanceof Class)) return;
                    Class<?> clazz = (Class<?>) result;
                    // 父类委托加载时返回的类名不一致，只认真正命中请求名的加载
                    if (!name.equals(clazz.getName())) return;
                    for (Listener listener : LISTENERS) {
                        try {
                            listener.onClassLoaded(name, clazz);
                        } catch (Throwable e) {
                            LogUtils.e(TAG, "listener error: " + e.getMessage());
                        }
                    }
                });
            } catch (Throwable e) {
                LogUtils.e(TAG, "hook loadClass error: " + e.getMessage());
                resetInstallState();
            }
        });
    }

    private static void resetInstallState() {
        synchronized (INSTALL_LOCK) {
            installScheduled = false;
        }
    }
}
