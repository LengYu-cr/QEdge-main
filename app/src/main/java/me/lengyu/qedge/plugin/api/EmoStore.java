package me.lengyu.qedge.plugin.api;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Random;

import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;

/**
 * @Author 冷雨
 * @Description 表情包元数据（AI 自己收藏的表情），顶层是 JSON 数组：
 * [{path, md5, url, desc, type, createTime}, ...]
 * 存到 /emo/meta.json。只有带 desc 的条目才算「有描述」，才会出现在 AI 的表情库里。
 */
public final class EmoStore {

    private static final String TAG = "EmoStore";
    private static final String DIR = "emo";
    private static final String FILE = "meta.json";

    private static final Random RANDOM = new Random();

    private EmoStore() {
    }

    /** 全部条目（含没有描述的），顺序为写入顺序 */
    public static synchronized List<JSONObject> all() {
        return load();
    }

    /** AI 表情库：只返回有描述的条目，新的在前 */
    public static synchronized List<JSONObject> listed() {
        List<JSONObject> out = new ArrayList<>();
        for (JSONObject item : load()) {
            if (!item.optString("desc", "").trim().isEmpty()) {
                out.add(item);
            }
        }
        Collections.sort(out, new Comparator<JSONObject>() {
            @Override
            public int compare(JSONObject a, JSONObject b) {
                return Long.compare(b.optLong("createTime", 0L), a.optLong("createTime", 0L));
            }
        });
        return out;
    }

    /** 不存在则新增，存在（md5 或 path 相同）则覆盖描述和类型 */
    public static synchronized JSONObject save(JSONObject item) {
        if (item == null) {
            return null;
        }
        String md5 = item.optString("md5", "").trim();
        String path = item.optString("path", "").trim();
        List<JSONObject> list = load();
        JSONObject target = null;
        for (JSONObject old : list) {
            if (!md5.isEmpty() && md5.equalsIgnoreCase(old.optString("md5", ""))) {
                target = old;
                break;
            }
            if (md5.isEmpty() && !path.isEmpty() && path.equals(old.optString("path", ""))) {
                target = old;
                break;
            }
        }
        if (target == null) {
            target = new JSONObject();
            list.add(target);
        }
        copy(item, target, "path");
        copy(item, target, "md5");
        copy(item, target, "url");
        copy(item, target, "desc");
        copy(item, target, "type");
        copy(item, target, "createTime");
        persist(list);
        return target;
    }

    /** 按 md5 / 路径 / 文件名删除，返回被删掉的条目，没有则返回 null */
    public static synchronized JSONObject remove(JSONObject item) {
        if (item == null) {
            return null;
        }
        String md5 = item.optString("md5", "").trim();
        String path = item.optString("path", "").trim();
        String name = path.isEmpty() ? "" : new File(path).getName();
        List<JSONObject> list = load();
        for (int i = 0; i < list.size(); i++) {
            JSONObject old = list.get(i);
            String oldPath = old.optString("path", "");
            boolean hit = (!md5.isEmpty() && md5.equalsIgnoreCase(old.optString("md5", "")))
                    || (!path.isEmpty() && path.equals(oldPath))
                    || (!name.isEmpty() && oldPath.endsWith("/" + name));
            if (hit) {
                list.remove(i);
                persist(list);
                return old;
            }
        }
        return null;
    }

    /** 按描述关键词 / 类型挑一个表情，描述优先，同类里随机，避免每次都用同一张 */
    public static synchronized JSONObject match(String desc, String type) {
        String keyword = desc == null ? "" : desc.trim();
        String kind = type == null ? "" : type.trim();
        if (keyword.isEmpty() && kind.isEmpty()) {
            return null;
        }
        List<JSONObject> byDesc = new ArrayList<>();
        List<JSONObject> byType = new ArrayList<>();
        for (JSONObject item : listed()) {
            String text = item.optString("desc", "");
            String itemType = item.optString("type", "");
            if (!keyword.isEmpty() && text.contains(keyword)) {
                byDesc.add(item);
            }
            if (!kind.isEmpty() && (itemType.equals(kind) || itemType.contains(kind)
                    || (!text.isEmpty() && text.contains(kind)))) {
                byType.add(item);
            }
        }
        if (!byDesc.isEmpty()) {
            return byDesc.get(RANDOM.nextInt(byDesc.size()));
        }
        if (!byType.isEmpty()) {
            return byType.get(RANDOM.nextInt(byType.size()));
        }
        return null;
    }

    // ---------------------------------------------------------------- 读写

    private static File file() {
        File dir = new File(QQCurrentEnv.getCurrentDir(), DIR);
        if (!dir.exists() && !dir.mkdirs()) {
            LogUtils.e(TAG, "创建表情元数据目录失败: " + dir.getAbsolutePath());
        }
        return new File(dir, FILE);
    }

    private static List<JSONObject> load() {
        List<JSONObject> out = new ArrayList<>();
        File file = file();
        if (!file.exists()) {
            return out;
        }
        FileInputStream in = null;
        try {
            in = new FileInputStream(file);
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int len;
            while ((len = in.read(chunk)) != -1) {
                buffer.write(chunk, 0, len);
            }
            String text = new String(buffer.toByteArray(), StandardCharsets.UTF_8).trim();
            if (text.isEmpty()) {
                return out;
            }
            JSONArray array = new JSONArray(text);
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.optJSONObject(i);
                if (item != null) {
                    out.add(item);
                }
            }
        } catch (Throwable e) {
            LogUtils.e(TAG, "读取表情元数据失败: " + e.getMessage());
        } finally {
            close(in);
        }
        return out;
    }

    private static void persist(List<JSONObject> list) {
        File target = file();
        File tmp = new File(target.getParentFile(), FILE + ".tmp");
        JSONArray array = new JSONArray();
        for (JSONObject item : list) {
            array.put(item);
        }
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(tmp);
            out.write(array.toString().getBytes(StandardCharsets.UTF_8));
            out.flush();
            close(out);
            out = null;
            if (target.exists() && !target.delete()) {
                LogUtils.e(TAG, "删除旧表情元数据失败: " + target.getAbsolutePath());
            }
            if (!tmp.renameTo(target)) {
                LogUtils.e(TAG, "写入表情元数据失败: " + target.getAbsolutePath());
            }
        } catch (Throwable e) {
            LogUtils.e(TAG, "保存表情元数据失败: " + e.getMessage());
        } finally {
            close(out);
        }
    }

    private static void copy(JSONObject from, JSONObject to, String key) {
        try {
            Object value = from.opt(key);
            if (value != null && value != JSONObject.NULL) {
                to.put(key, value);
            }
        } catch (Throwable ignored) {
        }
    }

    private static void close(java.io.Closeable closeable) {
        if (closeable == null) {
            return;
        }
        try {
            closeable.close();
        } catch (Throwable ignored) {
        }
    }
}
