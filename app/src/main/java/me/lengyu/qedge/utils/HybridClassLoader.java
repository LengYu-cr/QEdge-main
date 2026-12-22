package me.lengyu.qedge.utils;

import android.content.Context;

/**
 * @Author 冷雨
 * @Description 混合类加载器
 */
public class HybridClassLoader extends ClassLoader {

    public static final HybridClassLoader INSTANCE = new HybridClassLoader();
    private static final ClassLoader sBootClassLoader = Context.class.getClassLoader();
    private static ClassLoader sLoaderParentClassLoader;
    private static ClassLoader sHostClassLoader;

    /** 当前线程正在查找的类名：同一线程对同一个类重入只可能是 loader 成环，直接抛出而不是继续递归 */
    private static final ThreadLocal<String> sLookingUp = new ThreadLocal<>();

    private HybridClassLoader() {
        super(sBootClassLoader);
    }

    public static void setLoaderParentClassLoader(ClassLoader loaderClassLoader) {
        // 回退 loader 绝不能是模块自身 loader、HybridClassLoader 自己或以它为祖先的 loader，
        // 否则查不到的类会在 findClass 里自己调自己，直到主线程卡死在 QQ 启动页
        if (loaderClassLoader == HybridClassLoader.class.getClassLoader()
                || loaderClassLoader == INSTANCE
                || hasAncestor(loaderClassLoader, INSTANCE)) {
            return;
        }
        sLoaderParentClassLoader = loaderClassLoader;
    }

    private static boolean hasAncestor(ClassLoader loader, ClassLoader target) {
        ClassLoader current = loader;
        while (current != null) {
            if (current == target) return true;
            current = current.getParent();
        }
        return false;
    }

    public static void setHostClassLoader(ClassLoader hostClassLoader) {
        sHostClassLoader = hostClassLoader;
    }

    public static boolean isHostClass(String name) {
        return name.startsWith("com.tencent.")
                || name.startsWith("com.qq.")
                || name.startsWith("mqq.")
                || name.startsWith("NS_")
                || name.startsWith("oicq.")
                || name.startsWith("QQService.")
                || name.startsWith("tencent.")
                || name.startsWith("cooperation.")
                || name.startsWith("dov.")
                || name.startsWith("com.tenpay");
    }

    public static boolean isConflictingClass(String name) {
        return name.startsWith("androidx.") || name.startsWith("android.support.")
                || name.startsWith("kotlin.") || name.startsWith("kotlinx.")
                || name.startsWith("com.tencent.mmkv.")
                || name.startsWith("com.android.tools.r8.")
                || name.startsWith("com.google.android.")
                || name.startsWith("com.google.gson.")
                || name.startsWith("com.google.common.")
                || name.startsWith("com.google.protobuf.")
                || name.startsWith("com.microsoft.appcenter.")
                || name.startsWith("org.intellij.lang.annotations.")
                || name.startsWith("org.jetbrains.annotations.")
                || name.startsWith("com.bumptech.glide.")
                || name.startsWith("com.google.errorprone.annotations.")
                || name.startsWith("org.jf.dexlib2.")
                || name.startsWith("org.jf.util.")
                || name.startsWith("javax.annotation.")
                || name.startsWith("_COROUTINE.");
    }

    @Override
    protected Class<?> findClass(String name) throws ClassNotFoundException {
        if (name.equals(sLookingUp.get())) {
            throw new ClassNotFoundException(name);
        }
        sLookingUp.set(name);
        try {
            return findClassInternal(name);
        } finally {
            sLookingUp.remove();
        }
    }

    private Class<?> findClassInternal(String name) throws ClassNotFoundException {
        try {
            return sBootClassLoader.loadClass(name);
        } catch (ClassNotFoundException ignored) {
        }

        if (sLoaderParentClassLoader != null && name.startsWith("me.lengyu.qedge.loader.")) {
            return sLoaderParentClassLoader.loadClass(name);
        }

        if (isConflictingClass(name)) {
            throw new ClassNotFoundException(name);
        }

        if (sLoaderParentClassLoader != null) {
            try {
                return sLoaderParentClassLoader.loadClass(name);
            } catch (ClassNotFoundException ignored) {
            }
        }

        if (sHostClassLoader != null && isHostClass(name)) {
            try {
                return sHostClassLoader.loadClass(name);
            } catch (ClassNotFoundException ignored) {
            }
        }

        throw new ClassNotFoundException(name);
    }
}
