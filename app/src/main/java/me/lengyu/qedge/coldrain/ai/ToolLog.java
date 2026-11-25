package me.lengyu.qedge.coldrain.ai;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.LogUtils;

/**
 * AI 工具调用日志：写在 QEdge/log/tools/日期.log，按天一个文件，最多留 14 天。
 * 面板里的「工具调用日志」直接读这里，可以一键清空。
 */
public final class ToolLog {

    private static final String TAG = "ToolLog";
    private static final int MAX_FILES = 14;
    private static final int MAX_READ_BYTES = 200 * 1024;

    private ToolLog() {
    }

    public static File dir() {
        try {
            String base = HostInfo.getModuleDataPath();
            if (base == null || base.trim().isEmpty()) return null;
            return new File(base, "log/tools");
        } catch (Throwable e) {
            return null;
        }
    }

    public static String dirPath() {
        File dir = dir();
        return dir == null ? "" : dir.getAbsolutePath();
    }

    public static synchronized void write(String target, String tool, String args, String result) {
        File dir = dir();
        if (dir == null) return;
        if (!dir.exists() && !dir.mkdirs()) {
            LogUtils.e(TAG, "创建日志目录失败: " + dir.getAbsolutePath());
            return;
        }
        Date now = new Date();
        File file = new File(dir, new SimpleDateFormat("yyyy-MM-dd", Locale.ROOT).format(now) + ".log");
        StringBuilder sb = new StringBuilder();
        sb.append('[').append(new SimpleDateFormat("HH:mm:ss", Locale.ROOT).format(now)).append("] ");
        if (target != null && !target.isEmpty()) sb.append("会话=").append(target).append(' ');
        sb.append("工具=").append(tool == null ? "" : tool).append('\n');
        sb.append("  参数: ").append(oneLine(truncate(args, 2000))).append('\n');
        sb.append("  结果: ").append(oneLine(truncate(result, 3000))).append("\n\n");
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(file, true);
            out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        } catch (Throwable e) {
            LogUtils.e(TAG, "写日志失败: " + e.getMessage());
        } finally {
            if (out != null) {
                try {
                    out.close();
                } catch (IOException ignored) {
                }
            }
        }
        prune(dir);
    }

    /** 日志文件名，新的在前 */
    public static String[] listFiles() {
        File dir = dir();
        if (dir == null || !dir.isDirectory()) return new String[0];
        File[] files = dir.listFiles((d, name) -> name.endsWith(".log"));
        if (files == null || files.length == 0) return new String[0];
        List<File> list = new ArrayList<>(Arrays.asList(files));
        list.sort(Comparator.comparing(File::getName).reversed());
        String[] names = new String[list.size()];
        for (int i = 0; i < list.size(); i++) names[i] = list.get(i).getName();
        return names;
    }

    /** 读取日志尾部（最多 200KB），文件不存在返回空串 */
    public static String read(String name) {
        File dir = dir();
        if (dir == null || name == null || name.isEmpty()) return "";
        if (name.contains("/") || name.contains("\\") || name.contains("..")) return "";
        File file = new File(dir, name);
        if (!file.isFile()) return "";
        long length = file.length();
        long start = Math.max(0, length - MAX_READ_BYTES);
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            long skipped = 0;
            while (skipped < start) {
                long n = in.skip(start - skipped);
                if (n <= 0) break;
                skipped += n;
            }
            byte[] buf = new byte[(int) Math.min(length - start, MAX_READ_BYTES)];
            int read = 0;
            while (read < buf.length) {
                int n = in.read(buf, read, buf.length - read);
                if (n < 0) break;
                read += n;
            }
            String text = new String(buf, 0, read, StandardCharsets.UTF_8);
            if (start > 0) text = "……（只显示最后 200KB）\n" + text;
            return text;
        } catch (Throwable e) {
            LogUtils.e(TAG, "读日志失败: " + e.getMessage());
            return "";
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (IOException ignored) {
                }
            }
        }
    }

    /** 一键清空所有工具日志 */
    public static synchronized int clear() {
        File dir = dir();
        if (dir == null || !dir.isDirectory()) return 0;
        File[] files = dir.listFiles((d, name) -> name.endsWith(".log"));
        if (files == null) return 0;
        int count = 0;
        for (File file : files) {
            if (file.delete()) count++;
        }
        return count;
    }

    private static void prune(File dir) {
        String[] names = listFiles();
        if (names.length <= MAX_FILES) return;
        for (int i = MAX_FILES; i < names.length; i++) {
            File old = new File(dir, names[i]);
            if (!old.delete()) break;
        }
    }

    private static String truncate(String text, int max) {
        if (text == null) return "";
        return text.length() <= max ? text : text.substring(0, max) + "…";
    }

    private static String oneLine(String text) {
        return text.replace("\r", "").replace("\n", " ");
    }
}
