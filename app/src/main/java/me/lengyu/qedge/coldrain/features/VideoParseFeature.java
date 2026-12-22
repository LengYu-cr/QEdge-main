package me.lengyu.qedge.coldrain.features;

import org.json.JSONArray;
import org.json.JSONObject;

import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.coldrain.ColdRainCore;
import me.lengyu.qedge.coldrain.ColdRainFeature;
import me.lengyu.qedge.plugin.bean.MsgData;
import me.lengyu.qedge.utils.HttpUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.qq.MsgTool;
/**
 * @Author 冷雨
 * @Description 视频解析功能处理
 */
public class VideoParseFeature implements ColdRainFeature {

    /** 单次解析超过这个数量就不再逐条发媒体，改为提示去网页手动解析，防止刷屏 */
    private static final int MAX_MEDIA = 10;

    private static final String ANALYZE_URL = "https://v.yuafeng.cn/analyze/";

    private static boolean tooMany(int count) {
        return count > MAX_MEDIA;
    }

    private static String tooManyTip(int count) {
        return "\n内容较多（共 " + count + " 条），为避免刷屏未逐条发送，"
            + "请用浏览器打开以下网址手动解析保存：\n" + ANALYZE_URL;
    }

    @Override
    public boolean shouldHandle(MsgData msgData) {
        if (msgData.msg == null || msgData.msg.isEmpty()) return false;
        String text = msgData.msg.trim();
        if (text.equals("视频解析") || text.equals("解析菜单")) {
            return true;
        }
        if (text.contains("https://v.douyin.com/")) return true;
        if (text.contains("https://qishui.douyin.com/s/")) return true;
        if (text.contains("https://www.douyin.com/user/")) return true;
        if (text.contains("https://v.kuaishou.com/")) return true;
        if (isBiliUrl(text)) return true;
        if (text.contains("https://pd.qq.com/s/")) return true;
        if (text.contains("https://mp.weixin.qq.com/s/")) return true;
        if (text.contains("https://s.viviv.com/")) return true;
        if (text.contains("xhslink.cn") || text.contains("xhslink.com")
            || text.contains("xiaohongshu.com") || text.contains("xhs.link")) return true;
        return false;
    }

    @Override
    public void handle(MsgData msgData, ColdRainCore core) {
        String text = msgData.msg.trim();
        String qun = msgData.peerUin;
        int mtype = msgData.type;

        if (text.equals("视频解析") || text.equals("解析菜单")) {
            boolean enabled;
            if (mtype == 2 && qun != null && !qun.isEmpty()) {
                enabled = core.isGroupFeatureEnabled("feature_video_parse", qun);
            } else {
                enabled = core.isFeatureEnabled("feature_video_parse");
            }
            if (enabled) {
                String menu = "解析菜单:\nTips:1.开启后直接发链接(可加文字)\n" +
                    "仅支持快手，抖音，哔哩哔哩，西瓜视频，小红书的视频/图集解析\n" +
                    "2.支持QQ小世界解析(转发卡片)\n" +
                    "3.支持微信公众号/QQ频道图集/视频解析\n" +
                    "4.支持抖音用户主页解析";
                sendMsg(msgData, menu);
                return;
            } else {
                sendMsg(msgData, "本聊天未开启视频解析");
                return;
            }
        }

        if (!core.isFeatureEnabled("feature_video_parse")) {
            if (mtype == 2 && qun != null && !qun.isEmpty()) {
                if (!core.isGroupFeatureEnabled("feature_video_parse", qun)) {
                    return;
                }
            } else {
                return;
            }
        }

        ModuleScope.launchIOJava("VideoParse", () -> {
            try {
                parseVideo(msgData, text);
            } catch (Throwable e) {
                sendMsg(msgData, "解析出错: " + e.getMessage());
            }
        });
    }

    private void parseVideo(MsgData msgData, String text) throws Exception {
        String peerUin = msgData.peerUin;
        int mtype = msgData.type;

        if (text.contains("https://v.douyin.com/") || text.contains("https://qishui.douyin.com/s/") || text.contains("https://www.douyin.com/user/")) {
            String sl = findRealUrl(text);
            String url = "https://v.yuafeng.cn/api/douyin?url=" + urlEncode(sl);
            String sj = HttpUtils.get(url);
            if (sj == null || sj.isEmpty()) {
                sendMsg(msgData, "请求服务器出错");
                return;
            }
            JSONObject json = new JSONObject(sj);
            String msg = json.optString("msg");
            if ("获取成功".equals(msg)) {
                String type = json.getString("type");
                JSONObject data1 = json.getJSONObject("data");
                if ("视频".equals(type)) {
                    String cover = data1.getString("cover");
                    String video = data1.getString("url");
                    String title = data1.getString("desc");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    sendMsg(msgData, "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n收藏数:" + count.getLong("collect") +
                        "\n视频发送中...");
                    sendVideo(msgData, video);
                } else if ("图集".equals(type)) {
                    String cover = data1.getString("cover");
                    JSONArray ttp = data1.getJSONArray("images");
                    String title = data1.getString("desc");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    int imgCount = ttp.length();
                    String base = "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n收藏数:" + count.getLong("collect");
                    if (tooMany(imgCount)) {
                        sendMsg(msgData, base + tooManyTip(imgCount));
                    } else {
                        sendMsg(msgData, base + "\n图集发送中...");
                        for (int i = 0; i < imgCount; i++) {
                            sendImg(msgData, ttp.getString(i));
                        }
                    }
                } else if ("视频集合".equals(type)) {
                    String cover = data1.getString("cover");
                    String title = data1.getString("desc");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    JSONArray ttp = data1.getJSONArray("videos");
                    int vCount = ttp.length();
                    String base = "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n收藏数:" + count.getLong("collect");
                    if (tooMany(vCount)) {
                        sendMsg(msgData, base + tooManyTip(vCount));
                    } else {
                        sendMsg(msgData, base + "\n视频集合发送中...(共" + vCount + "个视频)");
                        for (int i = 0; i < vCount; i++) {
                            sendVideo(msgData, ttp.getString(i));
                        }
                    }
                } else if ("视频集合 and 图集".equals(type)) {
                    String cover = data1.getString("cover");
                    String title = data1.getString("desc");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    JSONArray videos = data1.optJSONArray("video");
                    JSONArray images = data1.optJSONArray("images");
                    int vCount = videos != null ? videos.length() : 0;
                    int iCount = images != null ? images.length() : 0;
                    String base = "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n收藏数:" + count.getLong("collect");
                    if (tooMany(vCount + iCount)) {
                        sendMsg(msgData, base + tooManyTip(vCount + iCount));
                    } else {
                        sendMsg(msgData, base + "\n视频+图集发送中...(共" + vCount + "个视频," + iCount + "张图片)");
                        if (videos != null) {
                            for (int i = 0; i < videos.length(); i++) {
                                sendVideo(msgData, videos.getString(i));
                            }
                        }
                        if (images != null) {
                            for (int i = 0; i < images.length(); i++) {
                                sendImg(msgData, images.getString(i));
                            }
                        }
                    }
                } else if ("主页".equals(type)) {
                    JSONObject author = data1.getJSONObject("author");
                    JSONObject stats = data1.getJSONObject("statistics");
                    String avatar = author.optString("avatar", "");
                    String name = author.optString("name", "未知");
                    String gender = author.optString("gender", "未知");
                    String signature = author.optString("signature", "");
                    long following = stats.optLong("following_count", 0);
                    long follower = stats.optLong("follower_count", 0);
                    long totalFavorited = stats.optLong("total_favorited", 0);
                    long awemeCount = stats.optLong("aweme_count", 0);
                    StringBuilder sb = new StringBuilder();
                    if (!avatar.isEmpty()) {
                        sb.append("[pic=").append(avatar).append("]\n");
                    }
                    sb.append("昵称:").append(name).append("\n");
                    sb.append("性别:").append(gender).append("\n");
                    sb.append("关注:").append(following).append("\n");
                    sb.append("粉丝:").append(follower).append("\n");
                    sb.append("获赞:").append(totalFavorited).append("\n");
                    sb.append("作品:").append(awemeCount);
                    if (!signature.isEmpty()) {
                        sb.append("\n签名:").append(signature);
                    }
                    sendMsg(msgData, sb.toString());
                } else if ("音乐".equals(type)) {
                    JSONObject music = data1.optJSONObject("music");
                    String cover = data1.optString("cover", "");
                    String title = music != null ? music.optString("title", data1.optString("desc", "")) : data1.optString("desc", "");
                    String musicAuthor = music != null ? music.optString("author", "") : "";
                    int duration = music != null ? music.optInt("duration", 0) : 0;
                    String musicUrl = data1.optString("url", "");
                    if (musicUrl.isEmpty() && music != null) {
                        musicUrl = music.optString("url", "");
                    }
                    JSONObject count = data1.optJSONObject("count");
                    StringBuilder sb = new StringBuilder();
                    if (!cover.isEmpty()) sb.append("[pic=").append(cover).append("]\n");
                    sb.append("歌名:").append(title);
                    if (!musicAuthor.isEmpty()) sb.append("\n歌手:").append(musicAuthor);
                    if (duration > 0) sb.append("\n时长:").append(String.format("%02d:%02d", duration / 60, duration % 60));
                    if (count != null) {
                        sb.append("\n喜欢:").append(count.optLong("like", 0));
                        sb.append("\n评论:").append(count.optLong("comment", 0));
                        sb.append("\n分享:").append(count.optLong("share", 0));
                        sb.append("\n收藏:").append(count.optLong("collect", 0));
                    }
                    sb.append("\n音乐发送中...");
                    sendMsg(msgData, sb.toString());
                    if (!musicUrl.isEmpty()) {
                        sendPtt(msgData, musicUrl);
                    }
                }
            } else {
                sendMsg(msgData, sj);
            }
            return;
        }

        if (text.contains("https://v.kuaishou.com/")) {
            String sl = findRealUrl(text);
            String url = "https://v.yuafeng.cn/api/ksjx?url=" + urlEncode(sl);
            String sj = HttpUtils.get(url);
            if (sj == null || sj.isEmpty()) {
                sendMsg(msgData, "请求服务器出错");
                return;
            }
            JSONObject json = new JSONObject(sj);
            String msg = json.optString("msg");
            if ("获取成功".equals(msg)) {
                String type = json.getString("type");
                JSONObject data1 = json.getJSONObject("data");
                if ("视频".equals(type)) {
                    String cover = data1.getString("cover");
                    String video = data1.getString("url");
                    String title = data1.getString("desc");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    sendMsg(msgData, "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n收藏数:" + count.getLong("collect") +
                        "\n视频发送中...");
                    sendVideo(msgData, video);
                } else if ("图集".equals(type)) {
                    String cover = data1.getString("cover");
                    JSONArray ttp = data1.getJSONArray("images");
                    String title = data1.getString("desc");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    int imgCount = ttp.length();
                    String base = "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n收藏数:" + count.getLong("collect");
                    if (tooMany(imgCount)) {
                        sendMsg(msgData, base + tooManyTip(imgCount));
                    } else {
                        sendMsg(msgData, base + "\n图集发送中...");
                        for (int i = 0; i < imgCount; i++) {
                            sendImg(msgData, ttp.getString(i));
                        }
                    }
                }
            } else {
                sendMsg(msgData, sj);
            }
            return;
        }

        if (isBiliUrl(text)) {
            String msgs = resolveBiliUrl(findRealUrl(text));
            try {
                String url = HttpUtils.get("https://v.yuafeng.cn/api/blilibli_jx?url=" + urlEncode(msgs));
                if (url == null || url.isEmpty()) {
                    sendMsg(msgData, "请求服务器出错");
                    return;
                }
                JSONObject json = new JSONObject(url);
                String msg = json.optString("msg", "");
                if (json.optInt("code", -1) == 0 || "获取成功".equals(msg)) {
                    JSONObject data1 = json.optJSONObject("data");
                    if (data1 == null) data1 = json;
                    String type = json.optString("type", "");
                    String cover = data1.optString("cover", "");
                    String title = data1.optString("title", "");
                    JSONObject authorObj = data1.optJSONObject("author");
                    if (authorObj == null) authorObj = json.optJSONObject("author");
                    String author = authorObj != null ? authorObj.optString("name", "未知") : "未知";
                    String publishTime = data1.optString("time", "");
                    if (publishTime.isEmpty()) publishTime = data1.optString("publish_time", "");
                    if (publishTime.isEmpty()) publishTime = data1.optString("ctime", "");
                    JSONArray images = data1.optJSONArray("images");
                    if (type.isEmpty()) {
                        type = images != null && images.length() > 0 ? "图集" : "视频";
                    }
                    if ("图集".equals(type) || "图文".equals(type)) {
                        int imgCount = images != null ? images.length() : 0;
                        String desc = data1.optString("desc", "");
                        StringBuilder tagSb = new StringBuilder();
                        JSONArray tagArray = data1.optJSONArray("tags");
                        if (tagArray != null) {
                            for (int t = 0; t < tagArray.length(); t++) {
                                String tag = tagArray.optString(t, "");
                                if (tag.isEmpty()) continue;
                                if (tagSb.length() > 0) tagSb.append("、");
                                tagSb.append(tag);
                            }
                        }
                        StringBuilder sb = new StringBuilder();
                        if (!cover.isEmpty()) sb.append("[pic=").append(cover).append("]\n");
                        sb.append("标题:").append(title).append("\n作者:").append(author);
                        if (!publishTime.isEmpty()) sb.append("\n发布时间:").append(publishTime);
                        if (tagSb.length() > 0) sb.append("\n标签:").append(tagSb);
                        if (!desc.isEmpty()) sb.append("\n正文:").append(desc);
                        if (imgCount == 0) {
                            sendMsg(msgData, sb.toString());
                        } else if (tooMany(imgCount)) {
                            sendMsg(msgData, sb.append(tooManyTip(imgCount)).toString());
                        } else {
                            sb.append("\n图集发送中...(").append(imgCount).append("张图片)");
                            sendMsg(msgData, sb.toString());
                            if (images != null) {
                                for (int i = 0; i < images.length(); i++) {
                                    sendImg(msgData, images.getString(i));
                                }
                            }
                        }
                    } else if ("视频".equals(type)) {
                        String video = data1.optString("video", "");
                        if (video.isEmpty()) video = data1.optString("url", "");
                        String duration = data1.optString("duration_format", "");
                        JSONArray pages = data1.optJSONArray("pages");
                        if (pages != null && pages.length() > 0) {
                            JSONObject firstPage = pages.optJSONObject(0);
                            if (firstPage != null) {
                                if (duration.isEmpty()) {
                                    duration = firstPage.optString("duration_format", "");
                                }
                                if (video.isEmpty()) {
                                    video = firstPage.optString("video_url", "");
                                }
                            }
                        }
                        StringBuilder sb = new StringBuilder();
                        if (!cover.isEmpty()) sb.append("[pic=").append(cover).append("]\n");
                        sb.append("标题:").append(title).append("\n作者:").append(author);
                        if (!duration.isEmpty()) sb.append("\n时长:").append(duration);
                        if (!publishTime.isEmpty()) sb.append("\n发布时间:").append(publishTime);
                        sb.append("\n视频发送中...");
                        sendMsg(msgData, sb.toString());
                        if (!video.isEmpty()) {
                            sendVideo(msgData, video);
                        }
                    }
                } else {
                    sendMsg(msgData, "出现错误:" + json.optString("msg"));
                }
            } catch (Exception e) {
                sendMsg(msgData, "出现错误:" + e.getMessage());
            }
            return;
        }

        if (text.contains("https://pd.qq.com/s/")) {
            String sl = findRealUrl(text);
            String url = "https://v.yuafeng.cn/api/pdjx?url=" + urlEncode(sl);
            String sj = HttpUtils.get(url);
            if (sj == null || sj.isEmpty()) {
                sendMsg(msgData, "请求服务器出错");
                return;
            }
            JSONObject json = new JSONObject(sj);
            String msg = json.optString("msg");
            if ("获取成功".equals(msg)) {
                String type = json.getString("type");
                JSONObject data1 = json.getJSONObject("data");
                if ("视频".equals(type)) {
                    String cover = data1.getString("cover");
                    String video = data1.getString("video");
                    String title = data1.getString("desc");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    sendMsg(msgData, "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n浏览数:" + count.getLong("view") +
                        "\n视频发送中...");
                    sendVideo(msgData, video);
                } else if ("图集".equals(type)) {
                    String cover = data1.getString("cover");
                    JSONArray ttp = data1.getJSONArray("images");
                    String title = data1.getString("desc");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    int imgCount = ttp.length();
                    String base = "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n浏览数:" + count.getLong("view");
                    if (tooMany(imgCount)) {
                        sendMsg(msgData, base + tooManyTip(imgCount));
                    } else {
                        sendMsg(msgData, base + "\n图集发送中...");
                        for (int i = 0; i < imgCount; i++) {
                            sendImg(msgData, ttp.getString(i));
                        }
                    }
                }
            } else {
                sendMsg(msgData, sj);
            }
            return;
        }

        if (text.contains("https://s.viviv.com/")) {
            String sl = findRealUrl(text);
            String url = "https://v.yuafeng.cn/api/hsjx?url=" + urlEncode(sl);
            String sj = HttpUtils.get(url);
            if (sj == null || sj.isEmpty()) {
                sendMsg(msgData, "请求服务器出错");
                return;
            }
            JSONObject json = new JSONObject(sj);
            String msg = json.optString("msg");
            if ("获取成功".equals(msg)) {
                String type = json.getString("type");
                JSONObject data1 = json.getJSONObject("data");
                if ("视频".equals(type)) {
                    String cover = data1.getString("cover");
                    String video = data1.getString("video");
                    String title = data1.getString("desc");
                    String lyric = data1.getJSONObject("origin_music").optString("lyric");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    sendMsg(msgData, "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n浏览数:" + count.getLong("view") +
                        "\n歌词:" + lyric + "\n视频发送中...");
                    sendVideo(msgData, video);
                } else if ("语音".equals(type)) {
                    String cover = data1.getString("cover");
                    String audio = data1.getString("audio");
                    String title = data1.getString("desc");
                    String lyric = data1.optString("lyric");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    sendMsg(msgData, "[pic=" + cover + "]\n标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n浏览数:" + count.getLong("view") +
                        "\n歌词:" + lyric + "\n语音发送中...");
                    sendPtt(msgData, audio);
                } else if ("文字".equals(type)) {
                    String title = data1.getString("desc");
                    JSONObject count = data1.getJSONObject("count");
                    String author = data1.getJSONObject("author").getString("name");
                    sendMsg(msgData, "标题:" + title + "\n作者:" + author +
                        "\n喜欢数:" + count.getLong("like") + "\n评论数:" + count.getLong("comment") +
                        "\n分享数:" + count.getLong("share") + "\n浏览数:" + count.getLong("view")
                    );
                }
            } else {
                sendMsg(msgData, sj);
            }
            return;
        }

        if (text.contains("xhslink.cn") || text.contains("xhslink.com")
            || text.contains("xiaohongshu.com") || text.contains("xhs.cn") || text.contains("xhs.link")) {
            String sl = findRealUrl(text);
            String url = "https://v.yuafeng.cn/api/xhsjx?url=" + urlEncode(sl);
            String sj = HttpUtils.get(url);
            if (sj == null || sj.isEmpty()) {
                sendMsg(msgData, "请求服务器出错");
                return;
            }
            JSONObject json = new JSONObject(sj);
            String msg = json.optString("msg");
            if ("获取成功".equals(msg)) {
                String type = json.optString("type", "");
                JSONObject data1 = json.getJSONObject("data");
                String cover = data1.optString("cover", "");
                String title = data1.optString("title", "");
                if (title.isEmpty()) title = data1.optString("desc", "");
                String author = data1.optJSONObject("author") != null
                    ? data1.getJSONObject("author").optString("name", "未知") : "未知";
                JSONObject count = data1.optJSONObject("count");
                String time = data1.optString("time", "");
                StringBuilder sb = new StringBuilder();
                if (!cover.isEmpty()) sb.append("[pic=").append(cover).append("]\n");
                sb.append("标题:").append(title).append("\n作者:").append(author);
                if (count != null) {
                    sb.append("\n喜欢数:").append(count.optLong("like", 0));
                    sb.append("\n评论数:").append(count.optLong("comment", 0));
                    sb.append("\n分享数:").append(count.optLong("share", 0));
                    sb.append("\n收藏数:").append(count.optLong("collect", 0));
                }
                if (!time.isEmpty()) sb.append("\n发布时间:").append(time);
                if ("视频".equals(type)) {
                    int duration = (int) data1.optDouble("duration", 0);
                    if (duration > 0) {
                        sb.append("\n时长:").append(String.format("%02d:%02d", duration / 60, duration % 60));
                    }
                    sb.append("\n视频发送中...");
                    sendMsg(msgData, sb.toString());
                    String video = data1.optString("url", "");
                    if (video.isEmpty()) video = data1.optString("video", "");
                    sendVideo(msgData, video);
                } else {
                    JSONArray images = data1.optJSONArray("images");
                    // 实况图的视频与 images 下标一一对应，非实况位置是空字符串
                    JSONArray lives = data1.optJSONArray("lives");
                    int imgCount = images != null ? images.length() : 0;
                    int liveCount = 0;
                    if (lives != null) {
                        for (int i = 0; i < lives.length(); i++) {
                            if (!lives.optString(i, "").isEmpty()) liveCount++;
                        }
                    }
                    if (tooMany(imgCount + liveCount)) {
                        sendMsg(msgData, sb.append(tooManyTip(imgCount + liveCount)).toString());
                    } else {
                        sb.append("\n图集发送中...(共").append(imgCount).append("张)");
                        if (liveCount > 0) {
                            sb.append("\n实况视频发送中...(共").append(liveCount).append("段)");
                        }
                        sendMsg(msgData, sb.toString());
                        if (images != null) {
                            for (int i = 0; i < images.length(); i++) {
                                sendImg(msgData, images.getString(i));
                            }
                        }
                        if (lives != null) {
                            for (int i = 0; i < lives.length(); i++) {
                                String live = lives.optString(i, "");
                                if (!live.isEmpty()) sendVideo(msgData, live);
                            }
                        }
                    }
                }
            } else {
                sendMsg(msgData, sj);
            }
            return;
        }

        if (text.contains("https://mp.weixin.qq.com/s/")) {
            String sl = findRealUrl(text);
            String url = "https://v.yuafeng.cn/api/wxgjx?url=" + urlEncode(sl);
            String sj = HttpUtils.get(url);
            if (sj == null || sj.isEmpty()) {
                sendMsg(msgData, "请求服务器出错");
                return;
            }
            JSONObject json = new JSONObject(sj);
            String msg = json.optString("msg");
            if ("获取成功".equals(msg)) {
                String type = json.getString("type");
                JSONObject data1 = json.getJSONObject("data");
                String title = data1.getString("title");
                String desc = data1.getString("desc");
                if ("视频".equals(type)) {
                    JSONArray ttp = data1.getJSONArray("video");
                    if (tooMany(ttp.length())) {
                        sendMsg(msgData, "标题:" + title + "\n文章内容:\n" + desc + tooManyTip(ttp.length()));
                        return;
                    }
                    sendMsg(msgData, "标题:" + title + "\n文章内容:\n" + desc);
                    if (ttp.length() > 1 || !ttp.getString(0).contains(".mp4")) {
                        StringBuilder sb = new StringBuilder("视频列表:\n");
                        for (int i = 0; i < ttp.length(); i++) {
                            sb.append(ttp.getString(i)).append("\n");
                        }
                        sendMsg(msgData, sb.toString());
                    } else {
                        sendVideo(msgData, ttp.getString(0));
                    }
                } else if ("图集".equals(type)) {
                    JSONArray ttp = data1.getJSONArray("images");
                    if (tooMany(ttp.length())) {
                        sendMsg(msgData, "标题:" + title + "\n文章内容:\n" + desc + tooManyTip(ttp.length()));
                        return;
                    }
                    StringBuilder sb = new StringBuilder("图片来咯～");
                    for (int i = 0; i < ttp.length(); i++) {
                        sb.append("[pic=").append(ttp.getString(i)).append("]");
                    }
                    sb.append("标题:").append(title).append("\n文章内容:\n").append(desc);
                    sendMsg(msgData, sb.toString());
                } else if ("图集and视频".equals(type)) {
                    JSONArray ttp = data1.getJSONArray("images");
                    JSONArray ttp2 = data1.getJSONArray("video");
                    if (tooMany(ttp.length() + ttp2.length())) {
                        sendMsg(msgData, "标题:" + title + "\n文章内容:\n" + desc
                            + tooManyTip(ttp.length() + ttp2.length()));
                        return;
                    }
                    StringBuilder sb = new StringBuilder("图片来咯～");
                    for (int i = 0; i < ttp.length(); i++) {
                        sb.append("[pic=").append(ttp.getString(i)).append("]");
                    }
                    sb.append("标题:").append(title).append("\n文章内容:\n").append(desc);
                    sendMsg(msgData, sb.toString());
                    if (ttp2.length() > 1 || !ttp2.getString(0).contains(".mp4")) {
                        StringBuilder sb2 = new StringBuilder("视频列表:\n");
                        for (int i = 0; i < ttp2.length(); i++) {
                            sb2.append(ttp2.getString(i)).append("\n");
                        }
                        sendMsg(msgData, sb2.toString());
                    } else {
                        sendVideo(msgData, ttp2.getString(0));
                    }
                }
            } else {
                sendMsg(msgData, sj);
            }
            return;
        }
    }

    /** 哔哩哔哩：短链 bili2233.cn / b23.tv，以及视频 /video/、图文 /opus/、合集 /list/ 链接 */
    private static boolean isBiliUrl(String text) {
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
                redirect = new java.net.URL(new java.net.URL(current), redirect).toString();
            } catch (Exception ignored) {
            }
            if (redirect.equals(current)) return current;
            current = redirect;
        }
        return current;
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
            java.net.URL url = new java.net.URL(urlStr);
            java.net.HttpURLConnection conn = (java.net.HttpURLConnection) url.openConnection();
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
            if (redirect != null && !redirect.isEmpty()) {
                return redirect;
            }
        } catch (Exception e) {
            LogUtils.e(e);
        }
        return urlStr;
    }

    private static String urlEncode(String str) {
        try {
            return java.net.URLEncoder.encode(str, "UTF-8");
        } catch (Exception e) {
            return str;
        }
    }

    private static void sendMsg(MsgData msgData, String text) {
        ColdRainCore.getInstance().reply(msgData, text);
    }

    private static void sendImg(MsgData msgData, String imgUrl) {
        try {
            if (imgUrl == null || imgUrl.isEmpty()) return;
            MsgTool.sendPic(msgData.peerUin, imgUrl, msgData.type);
        } catch (Throwable e) {
            LogUtils.e(e);
        }
    }

    private static void sendVideo(MsgData msgData, String videoUrl) {
        try {
            if (videoUrl == null || videoUrl.isEmpty()) return;
            MsgTool.sendVideo(msgData.peerUin, videoUrl, msgData.type);
        } catch (Throwable e) {
            LogUtils.e(e);
        }
    }

    private static void sendPtt(MsgData msgData, String pttUrl) {
        try {
            if (pttUrl == null || pttUrl.isEmpty()) return;
            MsgTool.sendPtt(msgData.peerUin, pttUrl, msgData.type);
        } catch (Throwable e) {
            LogUtils.e(e);
        }
    }
}
