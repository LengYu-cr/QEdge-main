package me.lengyu.qedge.utils;

import java.lang.reflect.Method;

import me.lengyu.qedge.hook.base.BaseHookItem;
import me.lengyu.qedge.hook.base.BaseSwitchHookItem;

/**
 * @Author 冷雨
 * @Description Hook 项公共工具：统一类加载、方法查找、开关判断、异常兜底与日志，
 * 让 Hook 项内部只保留核心业务逻辑。
 */
public class HookItemHelper {

    private static final String TAG = "HookItemHelper";

    private HookItemHelper() {
    }

    /** 加载宿主类，失败返回 null 并记录日志；hostClassLoader 为空时回退到调用类 ClassLoader */
    public static Class<?> loadHostClass(String className) {
        if (className == null || className.isEmpty()) {
            return null;
        }
        ClassLoader loader = ReflectUtils.hostClassLoader;
        if (loader == null) {
            loader = HookItemHelper.class.getClassLoader();
        }
        if (loader == null) {
            LogUtils.e(TAG, "loadHostClass: classLoader is null, " + className);
            return null;
        }
        try {
            return Class.forName(className, false, loader);
        } catch (Throwable e) {
            LogUtils.e(TAG, "loadHostClass failed: " + className + ", " + e);
            return null;
        }
    }

    /** 查找无参声明方法并 setAccessible，找不到返回 null 并记录日志 */
    public static Method findDeclaredMethod(Class<?> clazz, String methodName) {
        return findDeclaredMethod(clazz, methodName, null);
    }

    /** 查找指定参数类型的声明方法并 setAccessible，找不到返回 null 并记录日志 */
    public static Method findDeclaredMethod(Class<?> clazz, String methodName, Class<?>[] paramTypes) {
        if (clazz == null || methodName == null) {
            return null;
        }
        try {
            Method method = paramTypes == null || paramTypes.length == 0
                    ? clazz.getDeclaredMethod(methodName)
                    : clazz.getDeclaredMethod(methodName, paramTypes);
            method.setAccessible(true);
            return method;
        } catch (Throwable e) {
            LogUtils.e(TAG, "findDeclaredMethod failed: " + clazz.getName() + "#" + methodName + ", " + e);
            return null;
        }
    }

    /**
     * 开关开启时让目标方法固定返回 constant；关闭时不干预。
     * Hook 始终安装，回调内实时读取 ModuleConfig，保证开关切换立即生效。
     */
    public static void hookReturnConstant(
            BaseHookItem owner,
            String configKey,
            String className,
            String methodName,
            Object constant
    ) {
        hookReturnConstant(owner, configKey, className, methodName, null, constant);
    }

    /** 同上，支持指定参数类型匹配重载方法 */
    public static void hookReturnConstant(
            BaseHookItem owner,
            String configKey,
            String className,
            String methodName,
            Class<?>[] paramTypes,
            Object constant
    ) {
        String tag = tagOf(owner);
        Class<?> clazz = loadHostClass(className);
        if (clazz == null) {
            LogUtils.e(tag, "hookReturnConstant: class not found: " + className);
            return;
        }
        Method method = findDeclaredMethod(clazz, methodName, paramTypes);
        if (method == null) {
            LogUtils.e(tag, "hookReturnConstant: method not found: " + className + "#" + methodName);
            return;
        }
        hookReturnConstant(owner, configKey, method, constant);
    }

    /** 直接对已找到的方法挂常量返回 Hook，供自定义扫描方法的 Hook 项复用开关与异常兜底 */
    public static void hookReturnConstant(
            BaseHookItem owner,
            String configKey,
            Method method,
            Object constant
    ) {
        String tag = tagOf(owner);
        if (method == null) {
            LogUtils.e(tag, "hookReturnConstant: method is null");
            return;
        }
        try {
            method.setAccessible(true);
            String desc = method.getDeclaringClass().getName() + "#" + method.getName();
            HookUtils.hookBefore(method, param -> {
                try {
                    if (ModuleConfig.getBoolean(configKey, false)) {
                        param.setResult(constant);
                    }
                } catch (Throwable e) {
                    LogUtils.e(tag, "hookReturnConstant callback error: " + desc + ", " + e);
                }
            });
        } catch (Throwable e) {
            LogUtils.e(tag, "hookReturnConstant error: " + method + ", " + e);
        }
    }

    /** 带开关的 before Hook：开关开启时执行 callback；关闭时不干预 */
    public static void hookBeforeIfEnabled(
            BaseHookItem owner,
            String configKey,
            String className,
            String methodName,
            HookUtils.HookCallback callback
    ) {
        hookBeforeIfEnabled(owner, configKey, className, methodName, null, callback);
    }

    /**
     * 带开关的 before Hook：开关开启时执行 callback；关闭时不干预。
     * 工具内部统一兜底异常并记录 owner tag，不向宿主抛出。
     */
    public static void hookBeforeIfEnabled(
            BaseHookItem owner,
            String configKey,
            String className,
            String methodName,
            Class<?>[] paramTypes,
            HookUtils.HookCallback callback
    ) {
        String tag = tagOf(owner);
        if (callback == null) {
            LogUtils.e(tag, "hookBeforeIfEnabled: callback is null: " + className + "#" + methodName);
            return;
        }
        try {
            Class<?> clazz = loadHostClass(className);
            if (clazz == null) {
                LogUtils.e(tag, "hookBeforeIfEnabled: class not found: " + className);
                return;
            }
            Method method = findDeclaredMethod(clazz, methodName, paramTypes);
            if (method == null) {
                LogUtils.e(tag, "hookBeforeIfEnabled: method not found: " + className + "#" + methodName);
                return;
            }
            HookUtils.hookBefore(method, param -> {
                try {
                    if (ModuleConfig.getBoolean(configKey, false)) {
                        callback.onHook(param);
                    }
                } catch (Throwable e) {
                    LogUtils.e(tag, "hookBeforeIfEnabled callback error: " + className + "#" + methodName + ", " + e);
                }
            });
        } catch (Throwable e) {
            LogUtils.e(tag, "hookBeforeIfEnabled error: " + className + "#" + methodName + ", " + e);
        }
    }

    /** 带开关的 after Hook：开关开启时执行 callback；关闭时不干预 */
    public static void hookAfterIfEnabled(
            BaseHookItem owner,
            String configKey,
            String className,
            String methodName,
            HookUtils.HookCallback callback
    ) {
        hookAfterIfEnabled(owner, configKey, className, methodName, null, callback);
    }

    /**
     * 带开关的 after Hook：开关开启时执行 callback；关闭时不干预。
     * 工具内部统一兜底异常并记录 owner tag，不向宿主抛出。
     */
    public static void hookAfterIfEnabled(
            BaseHookItem owner,
            String configKey,
            String className,
            String methodName,
            Class<?>[] paramTypes,
            HookUtils.HookCallback callback
    ) {
        String tag = tagOf(owner);
        if (callback == null) {
            LogUtils.e(tag, "hookAfterIfEnabled: callback is null: " + className + "#" + methodName);
            return;
        }
        try {
            Class<?> clazz = loadHostClass(className);
            if (clazz == null) {
                LogUtils.e(tag, "hookAfterIfEnabled: class not found: " + className);
                return;
            }
            Method method = findDeclaredMethod(clazz, methodName, paramTypes);
            if (method == null) {
                LogUtils.e(tag, "hookAfterIfEnabled: method not found: " + className + "#" + methodName);
                return;
            }
            HookUtils.hookAfter(method, param -> {
                try {
                    if (ModuleConfig.getBoolean(configKey, false)) {
                        callback.onHook(param);
                    }
                } catch (Throwable e) {
                    LogUtils.e(tag, "hookAfterIfEnabled callback error: " + className + "#" + methodName + ", " + e);
                }
            });
        } catch (Throwable e) {
            LogUtils.e(tag, "hookAfterIfEnabled error: " + className + "#" + methodName + ", " + e);
        }
    }

    private static String tagOf(BaseHookItem owner) {
        if (owner == null) {
            return TAG;
        }
        if (owner instanceof BaseSwitchHookItem) {
            String tag = ((BaseSwitchHookItem) owner).getTag();
            if (tag != null && !tag.isEmpty()) {
                return tag;
            }
        }
        return owner.getClass().getSimpleName();
    }
}
