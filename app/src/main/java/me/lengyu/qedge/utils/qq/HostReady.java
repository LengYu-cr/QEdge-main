package me.lengyu.qedge.utils.qq;

import android.os.SystemClock;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;

import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.ReflectUtils;

/**
 * 宿主（QQ 运行时）就绪检测。
 * 启动早期 QQAppInterface / QMMKV 尚未初始化，此时安装会被 QQ 启动流程调用的 Hook，
 * 容易提前触发宿主类初始化或与启动流程产生竞态（曾导致卡启动页、Pine 分发空对象原生崩溃）。
 */
public final class HostReady {

    /** 单轮等待宿主就绪的超时时间；超时后 awaitReadyRetry 会带诊断日志继续重试 */
    public static final long DEFAULT_TIMEOUT_MS = 60_000L;
    private static final long POLL_INTERVAL_MS = 500L;

    /**
     * 非主进程（:MSF 等）没有 QQAppInterface，永远等不到主进程的就绪条件（曾导致 60s 超时后功能被永久放弃）；
     * 改用「模块加载后启动竞争窗口过去」作为就绪判据——启动早期（约1.6s 内）安装曾引爆 Pine 分发崩溃
     */
    private static final long NON_MAIN_STABLE_DELAY_MS = 15_000L;
    /** 类加载时刻 ≈ 进程启动早期（模块随进程加载） */
    private static final long MODULE_LOAD_UPTIME = SystemClock.uptimeMillis();

    private HostReady() {
    }

    /** 宿主运行时就绪；非主进程按启动稳定窗口判定 */
    public static boolean isReady() {
        if (!isMainProcess()) {
            return SystemClock.uptimeMillis() - MODULE_LOAD_UPTIME >= NON_MAIN_STABLE_DELAY_MS;
        }
        if (QQCurrentEnv.getQQAppInterface() == null) return false;
        return isThemeReadable();
    }

    /** 非主进程（:MSF 等）判定；进程名取不到时按主进程处理（宁可多等，不可过早安装） */
    public static boolean isMainProcess() {
        String processName = HostInfo.processName;
        if (processName == null) return true;
        return processName.equals(HostInfo.packageName);
    }

    /** 阻塞轮询等待宿主就绪，仅允许在后台线程调用（如 ModuleScope.launchIOJava） */
    public static boolean awaitReady(long timeoutMs) {
        long deadline = System.currentTimeMillis() + timeoutMs;
        while (System.currentTimeMillis() < deadline) {
            if (isReady()) return true;
            try {
                Thread.sleep(POLL_INTERVAL_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }

    /**
     * 持续等待直到就绪：每轮 timeoutMs 未就绪打一条诊断日志后继续重试，
     * 避免「冷启动 + 手动登录耗时超过超时」时功能被永久放弃；协程取消（interrupt）时返回 false。
     */
    public static boolean awaitReadyRetry(String tag, long timeoutMs) {
        while (!Thread.currentThread().isInterrupted()) {
            if (awaitReady(timeoutMs)) return true;
            if (Thread.currentThread().isInterrupted()) break;
            LogUtils.e(tag, "host not ready after " + timeoutMs + "ms, retry; " + describe());
        }
        return false;
    }

    /** 超时诊断：区分「主进程等登录就绪」与「非主进程等启动窗口」 */
    private static String describe() {
        if (isMainProcess()) {
            return "process=" + HostInfo.processName
                    + ", appInterface=" + (QQCurrentEnv.getQQAppInterface() != null)
                    + ", themeReadable=" + isThemeReadable();
        }
        long left = NON_MAIN_STABLE_DELAY_MS - (SystemClock.uptimeMillis() - MODULE_LOAD_UPTIME);
        return "process=" + HostInfo.processName + ", stableDelayLeftMs=" + Math.max(0L, left);
    }

    /** 探针：主题偏好依赖 QMMKV，mmkvHandler 未注入时读取会 NPE，此时说明宿主尚未就绪 */
    private static boolean isThemeReadable() {
        try {
            Class<?> themeClass = ReflectUtils.findClassIfExists("com.tencent.mobileqq.utils.QQTheme");
            if (themeClass == null) return true;
            Method method = null;
            for (Method m : themeClass.getDeclaredMethods()) {
                if ("isNowThemeIsSuperTheme".equals(m.getName())
                        && m.getParameterTypes().length == 0
                        && Modifier.isStatic(m.getModifiers())) {
                    method = m;
                    break;
                }
            }
            if (method == null) return true;
            method.setAccessible(true);
            method.invoke(null);
            return true;
        } catch (InvocationTargetException e) {
            return !(e.getCause() instanceof NullPointerException);
        } catch (Throwable e) {
            return true;
        }
    }
}
