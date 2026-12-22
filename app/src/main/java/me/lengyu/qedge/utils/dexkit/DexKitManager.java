package me.lengyu.qedge.utils.dexkit;

import android.content.Context;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;

import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.LogUtils;

/**
 * DexKit 原生库加载管理器。
 *
 * <p>问题背景：Hook 运行在宿主的寄生 ClassLoader（如 {@code fpa.core.FPAClassLoader}）上下文中，
 * 该 ClassLoader 的 nativeLibraryDirectories 不含模块 APK 的 lib 目录，直接
 * {@code System.loadLibrary("dexkit")} 会抛 {@code UnsatisfiedLinkError: couldn't find "libdexkit.so"}。
 *
 * <p>本类提供全局幂等的加载入口：优先把模块 APK 中的 so 复制到宿主私有目录，
 * 再用该路径 {@code System.load()}，这样进程的 maps 中只出现宿主自己的路径，不暴露模块包路径；
 * 复制不可用时退化到常规 {@code loadLibrary}。加载结果缓存，全进程只真正加载一次。
 *
 * <p>模块的其他原生库（如 librbsh.so）通过 [#loadFromHostPrivateDir] 复用同一条复制加载路径。
 */
public final class DexKitManager {

    private static final String TAG = "DexKitManager";
    private static final String LIB_NAME = "dexkit";

    private static volatile boolean loaded = false;

    private DexKitManager() {
    }

    /**
     * 确保 libdexkit.so 已加载。幂等、线程安全。
     *
     * @return 是否加载成功；失败时调用方应放弃 DexKit 逻辑（回退到硬编码/扫描）。
     */
    public static boolean ensureLibrary() {
        if (loaded) {
            return true;
        }
        synchronized (DexKitManager.class) {
            if (loaded) {
                return true;
            }
            // 1) 优先：从宿主私有目录加载，maps 中不出现模块 APK 的路径。
            if (loadFromHostPrivateDir(LIB_NAME)) {
                loaded = true;
                return true;
            }

            // 2) 兜底：常规 loadLibrary（模块未独立安装等无法复制的场景）。
            try {
                System.loadLibrary(LIB_NAME);
                loaded = true;
                return true;
            } catch (Throwable e) {
                LogUtils.e(TAG, "loadLibrary failed: " + e.getMessage());
            }
            return false;
        }
    }

    /**
     * 把模块 APK 中名为 {@code libName} 的 so 复制到宿主私有目录后加载，供模块其他原生库复用。
     *
     * <p>不做加载结果缓存，由调用方自行处理；复制或加载任一步不可用都返回 false，
     * 调用方可再退回 {@code System.loadLibrary}。
     */
    public static boolean loadFromHostPrivateDir(String libName) {
        File so = prepareInHostPrivateDir(libName);
        if (so == null) {
            return false;
        }
        try {
            System.load(so.getAbsolutePath());
            return true;
        } catch (Throwable e) {
            LogUtils.w(TAG, "System.load(" + so.getName() + ") failed: " + e.getMessage());
            return false;
        }
    }

    /**
     * 把模块 APK 中名为 {@code libName} 的 so 复制到宿主私有目录，返回可供 {@code System.load} 的文件。
     *
     * <p>目标文件仅在缺失、长度变化或模块重新安装后重新复制；复制经临时文件加原子重命名完成，
     * 避免多进程并发写入产生半个文件。宿主上下文、模块 native 目录或源文件任一不可用时返回 null。
     */
    private static File prepareInHostPrivateDir(String libName) {
        Context context = HostInfo.getHostContext();
        if (context == null) {
            return null;
        }
        String dir = HostInfo.moduleNativeLibraryDir;
        if (dir == null || dir.isEmpty()) {
            return null;
        }
        File src = new File(dir, System.mapLibraryName(libName));
        if (!src.isFile()) {
            return null;
        }

        File dstDir = context.getCodeCacheDir();
        if (dstDir == null) {
            dstDir = context.getFilesDir();
        }
        if (dstDir == null) {
            return null;
        }
        File dst = new File(dstDir, System.mapLibraryName(libName));
        if (dst.isFile() && dst.length() == src.length() && dst.lastModified() >= src.lastModified()) {
            return dst;
        }

        File tmp = null;
        try {
            tmp = File.createTempFile(libName, ".tmp", dstDir);
            try (InputStream in = new FileInputStream(src);
                 OutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) {
                    out.write(buf, 0, n);
                }
            }
            if (tmp.renameTo(dst)) {
                return dst;
            }
            LogUtils.e(TAG, "rename failed: " + dst.getName());
            return null;
        } catch (Throwable e) {
            LogUtils.e(TAG, "copy " + src.getName() + " failed: " + e.getMessage());
            return null;
        } finally {
            if (tmp != null && tmp.exists()) {
                tmp.delete();
            }
        }
    }

    public static boolean isLoaded() {
        return loaded;
    }
}
