package me.lengyu.qedge.utils;

import de.robv.android.xposed.XC_MethodHook;
import de.robv.android.xposed.XC_MethodReplacement;
import de.robv.android.xposed.XposedBridge;
import de.robv.android.xposed.XposedHelpers;

import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Member;
import java.util.Set;

/**
 * @Author 冷雨
 * @Description XposedHook工具类（唯一的底层实现，Kotlin 侧的 HookExtensions 只是语法糖）
 */
public class HookUtils {

    private static ClassLoader hookClassLoader;

    public static void setHookClassLoader(ClassLoader classLoader) {
        hookClassLoader = classLoader;
    }

    public static ClassLoader getHookClassLoader() {
        return hookClassLoader;
    }

    public interface HookCallback {
        void onHook(XC_MethodHook.MethodHookParam param);
    }

    public static XC_MethodHook.Unhook hookAfter(Member member, HookCallback callback) {
        return XposedBridge.hookMethod(member, new XC_MethodHook() {
            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                callback.onHook(param);
            }
        });
    }

    public static XC_MethodHook.Unhook hookBefore(Member member, HookCallback callback) {
        return XposedBridge.hookMethod(member, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                callback.onHook(param);
            }
        });
    }

    /**
     * 方法完全替换（XC_MethodReplacement）
     */
    public interface ReplaceCallback {
        Object replaceHookedMethod(XC_MethodHook.MethodHookParam param) throws Throwable;
    }
    public static XC_MethodHook.Unhook hookReplace(Member member, ReplaceCallback callback) {
        return XposedBridge.hookMethod(member, new XC_MethodReplacement() {
            @Override
            protected Object replaceHookedMethod(MethodHookParam param) throws Throwable {
                return callback.replaceHookedMethod(param);
            }
        });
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
        XC_MethodHook hook = new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (beforeCallback != null) beforeCallback.onHook(param);
            }
            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (afterCallback != null) afterCallback.onHook(param);
            }
        };
        if (paramTypes != null && paramTypes.length > 0) {
            Object[] args = new Object[paramTypes.length + 1];
            System.arraycopy(paramTypes, 0, args, 0, paramTypes.length);
            args[paramTypes.length] = hook;
            return XposedHelpers.findAndHookMethod(clazz, methodName, args);
        } else {
            return XposedHelpers.findAndHookMethod(clazz, methodName, hook);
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
        return XposedBridge.hookAllMethods(clazz, methodName, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (beforeCallback != null) {
                    beforeCallback.onHook(param);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (afterCallback != null) {
                    afterCallback.onHook(param);
                }
            }
        });
    }

    /**
     * hook 指定类的全部构造方法（对应 XposedBridge.hookAllConstructors）
     */
    public static Set<XC_MethodHook.Unhook> hookAllConstructors(Class<?> clazz, HookCallback beforeCallback, HookCallback afterCallback) {
        return XposedBridge.hookAllConstructors(clazz, new XC_MethodHook() {
            @Override
            protected void beforeHookedMethod(MethodHookParam param) throws Throwable {
                if (beforeCallback != null) {
                    beforeCallback.onHook(param);
                }
            }

            @Override
            protected void afterHookedMethod(MethodHookParam param) throws Throwable {
                if (afterCallback != null) {
                    afterCallback.onHook(param);
                }
            }
        });
    }
}