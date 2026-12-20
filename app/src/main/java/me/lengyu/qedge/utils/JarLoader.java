package me.lengyu.qedge.utils;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.net.URL;
import java.util.ArrayList;
import java.util.Enumeration;
import java.util.List;
import java.util.jar.JarEntry;
import java.util.jar.JarFile;

import dalvik.system.DexClassLoader;
import dalvik.system.PathClassLoader;
import me.lengyu.qedge.utils.LogUtils;

/**
 * @Author 冷雨
 * @Description Jar加载工具类
 */
public class JarLoader {

    public static ClassLoader loadJar(String path) throws IOException {
        File src = new File(path);
        if (!src.exists()) {
            throw new IOException("Jar文件不存在: " + path);
        }
        File jarFile = readOnlyDexCopy(src);

        File optimizedDirectory = new File(HostInfo.getContext().getCacheDir(), "dex_opt");
        if (!optimizedDirectory.exists()) {
            optimizedDirectory.mkdirs();
        }

        DexClassLoader dexClassLoader = new DexClassLoader(
                jarFile.getAbsolutePath(),
                optimizedDirectory.getAbsolutePath(),
                null,
                pluginParent()
        );

        return dexClassLoader;
    }

    /**
     * 系统不允许动态加载可写的 dex（Android 14 起，宿主 targetSdk 34 及以上生效），
     * 否则抛 {@code SecurityException: Writable dex file ... is not allowed}。
     *
     * 外部存储上的插件目录由系统固定为可写，chmod 不生效，只能复制到宿主私有目录再设只读。
     * 副本按「文件名 + 长度 + 修改时间」命名，文件没变就直接复用，不重复复制。
     * 本身已是只读的文件原样返回。
     */
    private static File readOnlyDexCopy(File src) throws IOException {
        if (!src.canWrite()) {
            return src;
        }
        File dir = new File(HostInfo.getContext().getCodeCacheDir(), "dex_ro");
        File dst = new File(dir, src.getName() + "." + src.length() + "-" + src.lastModified());
        if (dst.isFile() && dst.length() == src.length()) {
            return dst;
        }
        if (!dir.isDirectory() && !dir.mkdirs()) {
            throw new IOException("无法创建目录: " + dir);
        }
        File tmp = new File(dir, dst.getName() + "." + android.os.Process.myPid() + ".tmp");
        try {
            try (InputStream in = new java.io.FileInputStream(src);
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = in.read(buffer)) != -1) {
                    out.write(buffer, 0, len);
                }
            }
            if (!tmp.setReadOnly()) {
                throw new IOException("无法设为只读: " + tmp);
            }
            // 目标文件本身只读不影响被 rename 替换（只看目录权限），失败时删旧文件再试一次
            if (!tmp.renameTo(dst) && (dst.delete() || !dst.exists())) {
                if (!tmp.renameTo(dst)) {
                    throw new IOException("无法写入: " + dst);
                }
            }
            return dst;
        } finally {
            tmp.delete();
        }
    }

    /**
     * 插件 dex 的 parent 链：宿主 loader → 模块自身 loader → 系统 loader。
     *
     * 只传 {@code PathClassLoader.getSystemClassLoader()} 时，插件 dex 能引用宿主类
     * （{@code com.tencent.*}），但看不到模块自己的类（{@code me.lengyu.qedge.*}）。
     * 这里显式串一条链补上模块 loader，插件 dex 里就能直接 import / extends 模块类。
     *
     * 注意：绝不能把 FixClassLoader 传进来 —— 它随后会 {@code addClassLoader} 这个
     * DexClassLoader，parent 再指回去就成环（loadClass → parent → 自己 → 递归）。
     */
    private static ClassLoader pluginParent() {
        ClassLoader host = ReflectUtils.hostClassLoader;
        ClassLoader module = JarLoader.class.getClassLoader();
        ClassLoader system = PathClassLoader.getSystemClassLoader();
        List<ClassLoader> chain = new ArrayList<>(3);
        if (host != null) chain.add(host);
        if (module != null && !chain.contains(module)) chain.add(module);
        if (system != null && !chain.contains(system)) chain.add(system);
        if (chain.isEmpty()) {
            return PathClassLoader.getSystemClassLoader();
        }
        return chain.size() == 1 ? chain.get(0) : new ChainClassLoader(chain);
    }

    /** 按顺序逐个尝试的 ClassLoader 链（parent 固定为 boot，避免二次委托成环） */
    private static final class ChainClassLoader extends ClassLoader {
        private final List<ClassLoader> chain;

        ChainClassLoader(List<ClassLoader> chain) {
            super(null);
            this.chain = chain;
        }

        @Override
        protected Class<?> findClass(String name) throws ClassNotFoundException {
            for (ClassLoader loader : chain) {
                try {
                    return loader.loadClass(name);
                } catch (ClassNotFoundException ignored) {
                }
            }
            throw new ClassNotFoundException(name);
        }

        @Override
        protected URL findResource(String name) {
            for (ClassLoader loader : chain) {
                URL url = loader.getResource(name);
                if (url != null) {
                    return url;
                }
            }
            return null;
        }
    }

    public static ClassLoader loadJarFromAssets(Context context, String assetPath) throws IOException {
        File jarFile = new File(context.getCacheDir(), "plugin_" + assetPath.hashCode() + ".jar");
        if (!jarFile.exists()) {
            try (InputStream is = context.getAssets().open(assetPath);
                 FileOutputStream fos = new FileOutputStream(jarFile)) {
                byte[] buffer = new byte[8192];
                int len;
                while ((len = is.read(buffer)) != -1) {
                    fos.write(buffer, 0, len);
                }
            }
        }
        return loadJar(jarFile.getAbsolutePath());
    }

    public static Class<?> loadClassFromJar(String jarPath, String className) throws IOException, ClassNotFoundException {
        ClassLoader classLoader = loadJar(jarPath);
        return classLoader.loadClass(className);
    }

    public static void loadJarToSystem(String jarPath) throws IOException {
        ClassLoader classLoader = loadJar(jarPath);
        PathClassLoader systemClassLoader = (PathClassLoader) PathClassLoader.getSystemClassLoader();
        try {
            Method addDexPathMethod = PathClassLoader.class.getDeclaredMethod("addDexPath", String.class);
            addDexPathMethod.setAccessible(true);
            addDexPathMethod.invoke(systemClassLoader, jarPath);
        } catch (Exception e) {
            LogUtils.e(e);
        }
    }

    public static boolean isValidJar(String path) {
        try {
            JarFile jarFile = new JarFile(path);
            Enumeration<JarEntry> entries = jarFile.entries();
            boolean hasClasses = false;
            while (entries.hasMoreElements()) {
                JarEntry entry = entries.nextElement();
                if (entry.getName().endsWith(".class")) {
                    hasClasses = true;
                    break;
                }
            }
            jarFile.close();
            return hasClasses;
        } catch (IOException e) {
            return false;
        }
    }
}