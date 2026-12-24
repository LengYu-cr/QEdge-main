package me.lengyu.qedge.utils;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Member;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import me.lengyu.qedge.hook.base.HookRegistry;

/**
 * @Author 冷雨
 * @Description XposedHook工具类（唯一的底层实现，Kotlin 侧的 HookExtensions 只是语法糖）
 */
public class HookUtils {

    private static ClassLoader hookClassLoader;

    /** 普通功能 Hook：账号被拉黑时全部卸载 */
    private static final Set<XC_MethodHook.Unhook> TRACKED_UNHOOKS = ConcurrentHashMap.newKeySet();
    /** 模块入口 Hook：拉黑后仍保留，用于点击时提示已被拉黑 */
    private static final Set<XC_MethodHook.Unhook> ENTRY_UNHOOKS = ConcurrentHashMap.newKeySet();
    private static final ThreadLocal<Boolean> ENTRY_SCOPE = new ThreadLocal<>();

    public static void setHookClassLoader(ClassLoader classLoader) {
        hookClassLoader = classLoader;
    }

    public static ClassLoader getHookClassLoader() {
        return hookClassLoader;
    }

    private static boolean isEntryScope() {
        return Boolean.TRUE.equals(ENTRY_SCOPE.get());
    }

    /** 在入口 Hook 作用域内安装的 Hook 会豁免全局禁用，且拉黑时不卸载 */
    public static void runInEntryScope(Runnable block) {
        Boolean previous = ENTRY_SCOPE.get();
        ENTRY_SCOPE.set(Boolean.TRUE);
        try {
            block.run();
        } finally {
            if (previous == null) {
                ENTRY_SCOPE.remove();
            } else {
                ENTRY_SCOPE.set(previous);
            }
        }
    }

    private static XC_MethodHook.Unhook track(XC_MethodHook.Unhook unhook, boolean entryHook) {
        if (unhook != null) {
            if (entryHook) {
                ENTRY_UNHOOKS.add(unhook);
            } else {
                TRACKED_UNHOOKS.add(unhook);
            }
        }
        return unhook;
    }

    private static boolean isDisabled(boolean entryHook) {
        return !entryHook && HookRegistry.isAllDisabled();
    }

    /** 卸载所有普通功能 Hook（全局禁用时调用）；入口 Hook 保留 */
    public static void unhookAll() {
        for (XC_MethodHook.Unhook unhook : TRACKED_UNHOOKS) {
            try {
                unhook.unhook();
            } catch (Throwable ignored) {
            }
        }
        TRACKED_UNHOOKS.clear();
    }

    public interface HookCallback {
        void onHook(XC_MethodHook.MethodHookParam param);
    }

    public static XC_MethodHook.Unhook hookAfter(Member member, HookCallback callback) {
        final boolean entryHook = isEntryScope();
        return track(XposedBridge.hookMethod(member, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (isDisabled(entryHook)) return;
                callback.onHook(param);
            }
        }), entryHook);
    }

    public static XC_MethodHook.Unhook hookBefore(Member member, HookCallback callback) {
        final boolean entryHook = isEntryScope();
        return track(XposedBridge.hookMethod(member, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (isDisabled(entryHook)) return;
                callback.onHook(param);
            }
        }), entryHook);
    }

    /**
     * 方法完全替换（XC_MethodReplacement）
     */
    public interface ReplaceCallback {
        Object replaceHookedMethod(XC_MethodHook.MethodHookParam param) throws Throwable;
    }

    public static XC_MethodHook.Unhook hookReplace(Member member, ReplaceCallback callback) {
        final boolean entryHook = isEntryScope();
        return track(XposedBridge.hookMethod(member, new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                if (isDisabled(entryHook)) {
                    return invokeOriginalMethod(param);
                }
                return callback.replaceHookedMethod(param);
            }
        }), entryHook);
    }

    /**
     * 调用原方法（用于方法替换场景下需要执行原逻辑时）
     * 对应 Kotlin HookExtensions.kt 的 invokeOriginal 扩展
     */
    public static Object invokeOriginalMethod(XC_MethodHook.MethodHookParam param) throws Throwable {
        // 部分框架(如 FPA)的原方法直呼最终走反射 Method.invoke，私有成员未放开访问权限时会抛
        // IllegalAccessException(例：QLog.addLogItem 为 private static)；这里统一放开后再调用。
        if (param.method instanceof AccessibleObject) {
            try {
                ((AccessibleObject) param.method).setAccessible(true);
            } catch (Throwable ignored) {
            }
        }
        return XposedBridge.invokeOriginalMethod(param.method, param.thisObject, param.args);
    }

    /**
     * 按类名+方法名+参数类型 hook（支持 before/after），对应 XposedHelpers.findAndHookMethod
     */
    public static XC_MethodHook.Unhook hookClassMethod(Class<?> clazz, String methodName, Class<?>[] paramTypes, HookCallback beforeCallback, HookCallback afterCallback) {
        final boolean entryHook = isEntryScope();
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (!isDisabled(entryHook) && beforeCallback != null) beforeCallback.onHook(param);
            }
            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (!isDisabled(entryHook) && afterCallback != null) afterCallback.onHook(param);
            }
        };
        if (paramTypes != null && paramTypes.length > 0) {
            Object[] args = new Object[paramTypes.length + 1];
            System.arraycopy(paramTypes, 0, args, 0, paramTypes.length);
            args[paramTypes.length] = hook;
            return track(XposedHelpers.findAndHookMethod(clazz, methodName, args), entryHook);
        } else {
            return track(XposedHelpers.findAndHookMethod(clazz, methodName, hook), entryHook);
        }
    }

    public static Set<XC_MethodHook.Unhook> hookAllMethods(Class<?> clazz, String methodName, HookCallback afterCallback) {
        return hookAllMethods(clazz, methodName, null, afterCallback);
    }

    /**
     * hook 指定类中同名方法的全部重载（对应 XposedBridge.hookAllMethods）。
     * 注意：不是 XposedHelpers.findAndHookMethod，那个只按参数类型匹配单个方法。
     */
    public static Set<XC_MethodHook.Unhook> hookAllMethods(Class<?> clazz, String methodName, HookCallback beforeCallback, HookCallback afterCallback) {
        final boolean entryHook = isEntryScope();
        Set<XC_MethodHook.Unhook> unhooks = XposedBridge.hookAllMethods(clazz, methodName, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (!isDisabled(entryHook) && beforeCallback != null) {
                    beforeCallback.onHook(param);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (!isDisabled(entryHook) && afterCallback != null) {
                    afterCallback.onHook(param);
                }
            }
        });
        if (unhooks != null) {
            for (XC_MethodHook.Unhook unhook : unhooks) {
                track(unhook, entryHook);
            }
        }
        return unhooks;
    }

    /**
     * hook 指定类的全部构造方法（对应 XposedBridge.hookAllConstructors）
     */
    public static Set<XC_MethodHook.Unhook> hookAllConstructors(Class<?> clazz, HookCallback beforeCallback, HookCallback afterCallback) {
        final boolean entryHook = isEntryScope();
        Set<XC_MethodHook.Unhook> unhooks = XposedBridge.hookAllConstructors(clazz, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (!isDisabled(entryHook) && beforeCallback != null) {
                    beforeCallback.onHook(param);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (!isDisabled(entryHook) && afterCallback != null) {
                    afterCallback.onHook(param);
                }
            }
        });
        if (unhooks != null) {
            for (XC_MethodHook.Unhook unhook : unhooks) {
                track(unhook, entryHook);
            }
        }
        return unhooks;
    }
}
