package me.lengyu.qedge.utils.qq;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

import me.lengyu.qedge.utils.HttpUtils;
import me.lengyu.qedge.utils.LogUtils;

/**
 * @Author 冷雨
 * @Description 视频分享链接解析：调用原 VideoParseFeature 的接口，把结果整理成
 * 图片/视频/音频列表，供 RepeatMsg 的解析面板展示与按需发送。
 */
public final class VideoParseTool {

    public static final class Result {
        public String title = "";
        public String author = "";
        public String desc = "";
        public String cover = "";
        public String stats = "";
        public final List<String> images = new ArrayList<>();
        public final List<String> videos = new ArrayList<>();
        public final List<String> audios = new ArrayList<>();

        public boolean hasMedia() {
            return !images.isEmpty() || !videos.isEmpty() || !audios.isEmpty();
        }
    }

    private VideoParseTool() {
    }

    /** 消息里是否包含支持的分享链接 */
    public static boolean containsSupportedLink(String text) {
        if (text == null || text.isEmpty()) return false;
        return text.contains("https://v.douyin.com/")
            || text.contains("https://qishui.douyin.com/s/")
            || text.contains("https://www.douyin.com/user/")
            || text.contains("https://v.kuaishou.com/")
            || isBiliLink(text)
            || text.contains("https://pd.qq.com/s/")
            || text.contains("https://mp.weixin.qq.com/s/")
            || text.contains("https://s.viviv.com/")
            || isXhsLink(text);
    }

    /** 小红书分享链接（短链 xhslink.cn / xhslink.com，或站内链接） */
    private static boolean isXhsLink(String text) {
        return text.contains("xhslink.cn") || text.contains("xhslink.com")
            || text.contains("xiaohongshu.com") || text.contains("xhs.link");
    }

    /** 哔哩哔哩：短链 b23.tv / bili2233.cn，以及视频 /video/、图文 /opus/、合集 /list/ 链接 */
    private static boolean isBiliLink(String text) {
        return text.contains("b23.tv/") || text.contains("bili2233.")
            || text.contains("bilibili.com/video/") || text.contains("bilibili.com/opus/")
            || text.contains("bilibili.com/list/");
    }

    /** 短链需要跟随 302 拿到完整链接；已是完整链接则原样返回 */
    private static String resolveBiliUrl(String urlStr) {
        String current = urlStr;
        for (int i = 0; i < 5; i++) {
            if (current.contains("bilibili.com/video/") || current.contains("bilibili.com/opus/")
                || current.contains("bilibili.com/list/")) {
                return current;
            }
            String redirect = fetchRedirectUrl(current);
            if (redirect == null || redirect.isEmpty()) return current;
            try {
                redirect = new URL(new URL(current), redirect).toString();
            } catch (Exception ignored) {
            }
            if (redirect.equals(current)) return current;
            current = redirect;
        }
        return current;
    }

    /** 解析链接；不支持的链接返回 null，解析失败抛异常 */
    public static Result parse(String text) throws Exception {
        if (text == null || text.isEmpty()) return null;
        String link = findRealUrl(text);
        Result r = null;
        if (text.contains("https://v.douyin.com/")
            || text.contains("https://qishui.douyin.com/s/")
            || text.contains("https://www.douyin.com/user/")) {
            r = parseDouyin(link);
        } else if (text.contains("https://v.kuaishou.com/")) {
            r = parseKuaishou(link);
        } else if (isBiliLink(text)) {
            r = parseBilibili(link);
        } else if (text.contains("https://pd.qq.com/s/")) {
            r = parsePdjx(link);
        } else if (text.contains("https://mp.weixin.qq.com/s/")) {
            r = parseWeixin(link);
        } else if (text.contains("https://s.viviv.com/")) {
            r = parseViviv(link);
        } else if (isXhsLink(text)) {
            r = parseXhs(link);
        }
        return r == null ? null : sanitize(r);
    }

    /**
     * 接口返回的链接有时被 Markdown 反引号包住（`https://...`），
     * 直接拿去下载会失败，这里统一清掉首尾的反引号/引号/空白。
     */
    private static String cleanUrl(String value) {
        if (value == null) return "";
        String v = value.trim();
        while (!v.isEmpty()) {
            char c = v.charAt(0);
            if (c == '`' || c == '"' || c == '\'' || Character.isWhitespace(c)) {
                v = v.substring(1).trim();
            } else {
                break;
            }
        }
        while (!v.isEmpty()) {
            char c = v.charAt(v.length() - 1);
            if (c == '`' || c == '"' || c == '\'' || Character.isWhitespace(c)) {
                v = v.substring(0, v.length() - 1).trim();
            } else {
                break;
            }
        }
        return v;
    }

    /** 统一清洗所有链接字段，并去掉清洗后为空的条目 */
    private static Result sanitize(Result r) {
        r.cover = cleanUrl(r.cover);
        cleanList(r.images);
        cleanList(r.videos);
        cleanList(r.audios);
        return r;
    }

    private static void cleanList(List<String> list) {
        List<String> cleaned = new ArrayList<>();
        for (String item : list) {
            String v = cleanUrl(item);
            if (!v.isEmpty()) cleaned.add(v);
        }
        list.clear();
        list.addAll(cleaned);
    }

    private static Result parseDouyin(String link) throws Exception {
        JSONObject json = request("https://v.yuafeng.cn/api/douyin?url=" + urlEncode(link));
        String type = json.optString("type");
        JSONObject data = dataOf(json);
        Result r = new Result();
        r.cover = data.optString("cover");
        r.title = data.optString("desc");
        r.author = optString(optJson(data, "author"), "name", "");
        r.stats = statsOf(optJson(data, "count"), false);

        if ("视频".equals(type)) {
            addIfNotEmpty(r.videos, data.optString("url"));
        } else if ("图集".equals(type)) {
            addAll(r.images, data.optJSONArray("images"));
        } else if ("视频集合".equals(type)) {
            addAll(r.videos, data.optJSONArray("videos"));
        } else if ("视频集合 and 图集".equals(type)) {
            addAll(r.videos, data.optJSONArray("video"));
            addAll(r.videos, data.optJSONArray("videos"));
            addAll(r.images, data.optJSONArray("images"));
        } else if ("主页".equals(type)) {
            JSONObject author = optJson(data, "author");
            JSONObject stats = optJson(data, "statistics");
            if (author != null) {
                r.cover = author.optString("avatar", "");
                r.author = author.optString("name", "未知");
                r.title = author.optString("name", "抖音主页");
                r.desc = author.optString("signature", "");
            }
            if (stats != null) {
                r.stats = "关注 " + stats.optLong("following_count", 0)
                    + " · 粉丝 " + stats.optLong("follower_count", 0)
                    + " · 获赞 " + stats.optLong("total_favorited", 0)
                    + " · 作品 " + stats.optLong("aweme_count", 0);
            }
        } else if ("音乐".equals(type)) {
            JSONObject music = optJson(data, "music");
            r.title = music != null
                ? music.optString("title", data.optString("desc", ""))
                : data.optString("desc", "");
            r.author = music != null ? music.optString("author", "") : "";
            String musicUrl = data.optString("url", "");
            if (musicUrl.isEmpty() && music != null) musicUrl = music.optString("url", "");
            addIfNotEmpty(r.audios, musicUrl);
        }
        // 抖音视频/图集/合集/主页基本都带背景音乐，统一补一条
        addMusic(r, data);
        return r;
    }

    private static Result parseKuaishou(String link) throws Exception {
        JSONObject json = request("https://v.yuafeng.cn/api/ksjx?url=" + urlEncode(link));
        String type = json.optString("type");
        JSONObject data = dataOf(json);
        Result r = new Result();
        r.cover = data.optString("cover");
        r.title = data.optString("desc");
        r.author = optString(optJson(data, "author"), "name", "");
        r.stats = statsOf(optJson(data, "count"), false);
        if ("视频".equals(type)) {
            addIfNotEmpty(r.videos, data.optString("url"));
        } else if ("图集".equals(type)) {
            addAll(r.images, data.optJSONArray("images"));
        }
        addMusic(r, data);
        return r;
    }

    private static Result parseBilibili(String link) throws Exception {
        JSONObject json = request("https://v.yuafeng.cn/api/blilibli_jx?url="
            + urlEncode(resolveBiliUrl(link)));
        JSONObject data = dataOf(json);
        String type = json.optString("type", "");
        Result r = new Result();
        r.cover = data.optString("cover", "");
        r.title = data.optString("title", "");
        JSONObject author = json.optJSONObject("author");
        r.author = author != null ? author.optString("name", "未知") : "未知";
        r.stats = data.optString("publish_time", "");
        if (r.stats.isEmpty()) r.stats = data.optString("time", "");
        if (r.stats.isEmpty()) r.stats = data.optString("ctime", "");
        JSONArray images = data.optJSONArray("images");
        if (type.isEmpty()) {
            type = images != null && images.length() > 0 ? "图集" : "视频";
        }
        if ("图集".equals(type) || "图文".equals(type)) {
            r.desc = data.optString("desc", "");
            addAll(r.images, images);
        } else if ("视频".equals(type)) {
            String video = data.optString("video", "");
            if (video.isEmpty()) video = data.optString("url", "");
            String duration = data.optString("duration_format", "");
            JSONArray pages = data.optJSONArray("pages");
            if (pages != null && pages.length() > 0) {
                JSONObject firstPage = pages.optJSONObject(0);
                if (firstPage != null) {
                    if (duration.isEmpty()) duration = firstPage.optString("duration_format", "");
                    if (video.isEmpty()) video = firstPage.optString("video_url", "");
                }
            }
            addIfNotEmpty(r.videos, video);
            if (!duration.isEmpty()) {
                r.stats = (r.stats.isEmpty() ? "" : r.stats + " · ") + "时长 " + duration;
            }
        }
        addMusic(r, data);
        return r;
    }

    private static Result parsePdjx(String link) throws Exception {
        JSONObject json = request("https://v.yuafeng.cn/api/pdjx?url=" + urlEncode(link));
        String type = json.optString("type");
        JSONObject data = dataOf(json);
        Result r = new Result();
        r.cover = data.optString("cover", "");
        r.title = data.optString("desc", "");
        r.author = optString(optJson(data, "author"), "name", "");
        r.stats = statsOf(optJson(data, "count"), true);
        if ("视频".equals(type)) {
            addIfNotEmpty(r.videos, data.optString("video", ""));
        } else if ("图集".equals(type)) {
            addAll(r.images, data.optJSONArray("images"));
        }
        addMusic(r, data);
        return r;
    }

    private static Result parseWeixin(String link) throws Exception {
        JSONObject json = request("https://v.yuafeng.cn/api/wxgjx?url=" + urlEncode(link));
        String type = json.optString("type");
        JSONObject data = dataOf(json);
        Result r = new Result();
        r.title = data.optString("title", "");
        r.desc = data.optString("desc", "");
        if ("视频".equals(type)) {
            addAll(r.videos, data.optJSONArray("video"));
        } else if ("图集".equals(type)) {
            addAll(r.images, data.optJSONArray("images"));
        } else if ("图集and视频".equals(type)) {
            addAll(r.images, data.optJSONArray("images"));
            addAll(r.videos, data.optJSONArray("video"));
        }
        addMusic(r, data);
        return r;
    }

    private static Result parseViviv(String link) throws Exception {
        JSONObject json = request("https://v.yuafeng.cn/api/hsjx?url=" + urlEncode(link));
        String type = json.optString("type");
        JSONObject data = dataOf(json);
        Result r = new Result();
        r.cover = data.optString("cover", "");
        r.title = data.optString("desc", "");
        r.author = optString(optJson(data, "author"), "name", "");
        r.stats = statsOf(optJson(data, "count"), true);
        if ("视频".equals(type)) {
            addIfNotEmpty(r.videos, data.optString("video", ""));
            JSONObject music = data.optJSONObject("origin_music");
            if (music != null) r.desc = music.optString("lyric", r.desc);
        } else if ("语音".equals(type)) {
            addIfNotEmpty(r.audios, data.optString("audio", ""));
            r.desc = data.optString("lyric", data.optString("desc", ""));
        } else if ("文字".equals(type)) {
            r.desc = data.optString("desc", r.desc);
        }
        addMusic(r, data);
        return r;
    }

    private static Result parseXhs(String link) throws Exception {
        JSONObject json = request("https://v.yuafeng.cn/api/xhsjx?url=" + urlEncode(link));
        String type = json.optString("type");
        JSONObject data = dataOf(json);
        Result r = new Result();
        r.cover = data.optString("cover", "");
        r.desc = data.optString("desc", "");
        r.title = data.optString("title", "");
        // 小红书笔记常常只有正文没有标题，标题空着就退回正文首段
        if (r.title.isEmpty()) r.title = r.desc;
        r.author = optString(optJson(data, "author"), "name", "");
        r.stats = statsOf(optJson(data, "count"), false);
        String time = data.optString("time", "");
        if (!time.isEmpty()) r.stats = (r.stats.isEmpty() ? "" : r.stats + " · ") + time;
        if ("视频".equals(type)) {
            String video = data.optString("url", "");
            if (video.isEmpty()) video = data.optString("video", "");
            addIfNotEmpty(r.videos, video);
            int duration = (int) data.optDouble("duration", 0);
            if (duration > 0) {
                r.stats += (r.stats.isEmpty() ? "" : " · ") + "时长 "
                    + String.format(java.util.Locale.ROOT, "%02d:%02d", duration / 60, duration % 60);
            }
        } else {
            addAll(r.images, data.optJSONArray("images"));
            // 实况图的视频与 images 下标一一对应，非实况位置是空字符串（addAll 会跳过）
            addAll(r.videos, data.optJSONArray("lives"));
        }
        addMusic(r, data);
        return r;
    }

    /** 统一请求：msg 不是「获取成功」时抛出可读错误 */
    private static JSONObject request(String url) throws Exception {
        String sj = HttpUtils.get(url);
        if (sj == null || sj.isEmpty()) throw new IllegalStateException("请求服务器出错");
        JSONObject json = new JSONObject(sj);
        if (!"获取成功".equals(json.optString("msg"))) {
            throw new IllegalStateException(json.optString("msg", "解析失败"));
        }
        return json;
    }

    private static JSONObject dataOf(JSONObject json) throws Exception {
        JSONObject data = json.optJSONObject("data");
        if (data == null) throw new IllegalStateException("解析结果为空");
        return data;
    }

    private static JSONObject optJson(JSONObject json, String key) {
        return json != null ? json.optJSONObject(key) : null;
    }

    private static String optString(JSONObject json, String key, String def) {
        return json != null ? json.optString(key, def) : def;
    }

    private static String statsOf(JSONObject count, boolean useView) {
        if (count == null) return "";
        StringBuilder sb = new StringBuilder();
        sb.append("喜欢 ").append(count.optLong("like", 0));
        sb.append(" · 评论 ").append(count.optLong("comment", 0));
        sb.append(" · 分享 ").append(count.optLong("share", 0));
        if (useView) {
            sb.append(" · 浏览 ").append(count.optLong("view", 0));
        } else {
            sb.append(" · 收藏 ").append(count.optLong("collect", 0));
        }
        return sb.toString();
    }

    private static void addAll(List<String> target, JSONArray array) {
        if (array == null) return;
        for (int i = 0; i < array.length(); i++) {
            addIfNotEmpty(target, array.optString(i));
        }
    }

    private static void addIfNotEmpty(List<String> target, String value) {
        if (value != null && !value.isEmpty()) target.add(value);
    }

    /**
     * 背景音乐：抖音各类解析结果基本都带 music 对象，其他平台也可能返回
     * music / origin_music。字段名各平台不完全一致，这里按常见 key 依次尝试，
     * 拿到有效链接就放进音频列表（不重复添加）。
     */
    private static void addMusic(Result r, JSONObject data) {
        if (data == null) return;
        addMusicUrl(r, data.optJSONObject("music"));
        addMusicUrl(r, data.optJSONObject("origin_music"));
    }

    private static void addMusicUrl(Result r, JSONObject music) {
        if (music == null) return;
        String url = cleanUrl(music.optString("url", ""));
        if (url.isEmpty()) url = cleanUrl(music.optString("play_url", ""));
        if (url.isEmpty()) url = cleanUrl(music.optString("audio", ""));
        if (url.isEmpty() || r.audios.contains(url)) return;
        r.audios.add(url);
    }

    private static String findRealUrl(String text) {
        try {
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(https?://[-A-Za-z0-9+&@#/%?=~_|!:,.;]+[-A-Za-z0-9+&@#/%=~_|])")
                .matcher(text);
            if (matcher.find()) {
                return matcher.group(1);
            }
        } catch (Exception e) {
            LogUtils.e(e);
        }
        return text;
    }

    private static String fetchRedirectUrl(String urlStr) {
        try {
            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setInstanceFollowRedirects(false);
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(10000);
            conn.setRequestProperty("User-Agent",
                "Mozilla/5.0 (Linux; Android 10; MI 9 Build/QKQ1.190825.002; wv) " +
                    "AppleWebKit/537.36 (KHTML, like Gecko) Version/4.0 Chrome/87.0.4280.101 " +
                    "Mobile Safari/537.36");
            conn.connect();
            String redirect = conn.getHeaderField("Location");
            conn.disconnect();
            if (redirect != null && !redirect.isEmpty()) return redirect;
        } catch (Exception e) {
            LogUtils.e(e);
        }
        return urlStr;
    }

    private static String urlEncode(String str) {
        try {
            return URLEncoder.encode(str, "UTF-8");
        } catch (Exception e) {
            return str;
        }
    }
}
