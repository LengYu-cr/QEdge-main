package me.lengyu.qedge.coldrain.features;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLEncoder;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

import me.lengyu.qedge.coldrain.ColdRainCore;
import me.lengyu.qedge.coldrain.ColdRainFeature;
import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.plugin.bean.MsgData;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.HttpUtils;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.Toasts;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;
import me.lengyu.qedge.utils.qq.ExtraTool;
import me.lengyu.qedge.utils.qq.MsgTool;
/**
 * @Author 冷雨
 * @Description 音乐菜单处理
 */
public class MusicMenuFeature implements ColdRainFeature {

    /** 音源接口：平台是路径段，鉴权走 X-API-Key 请求头 */
    private static final String MUSIC_API = "https://m.yuafeng.cn/api/music/";

    /**
     * 接口 401/403 时的统一提示。
     * 接口自身只会返回"请输入 api key"，用户看不懂，这里直接写清注册地址、价格和配置命令。
     */
    private static final String API_KEY_HINT =
            "音乐接口未授权（HTTP 401）：当前音源 Key 无效或已过期。\n"
                    + "解决：到 m.yuafeng.cn 注册（20元/年），在用户后台生成「音乐接口 API Key」，"
                    + "然后在群里发送：配置音源密钥 mk_xxxxx";

    /** 本地压根没配置 Key 时的提示，此时直接拒绝，不再请求接口 */
    private static final String API_KEY_MISSING =
            "音乐接口还没有配置音源 Key，点歌功能暂不可用。\n"
                    + "解决：到 m.yuafeng.cn 注册（20元/年），在用户后台生成「音乐接口 API Key」，"
                    + "然后在群里发送：配置音源密钥 mk_xxxxx";

    private static final Map<String, MusicSearchResult> searchMusicList = new HashMap<>();

    /** 平台别名 -> 音质配置 key */
    private static final Map<String, String> QUALITY_ALIAS = new LinkedHashMap<>();
    /** 平台 key -> 显示名 */
    private static final Map<String, String> QUALITY_NAME = new LinkedHashMap<>();
    /** 平台 key -> 音质表（音质值 -> 说明） */
    private static final Map<String, LinkedHashMap<String, String>> QUALITY_TABLE = new LinkedHashMap<>();
    /** 未主动设置时使用的音质（保持原有默认行为），为空表示用接口默认音质 */
    private static final Map<String, String> QUALITY_DEFAULT = new LinkedHashMap<>();

    static {
        QUALITY_ALIAS.put("QQ", "qq");
        QUALITY_ALIAS.put("qq", "qq");
        QUALITY_ALIAS.put("网易云", "wy");
        QUALITY_ALIAS.put("网易", "wy");
        QUALITY_ALIAS.put("酷狗", "kg");
        QUALITY_ALIAS.put("酷我", "kw");
        QUALITY_ALIAS.put("咪咕", "mg");
        QUALITY_ALIAS.put("波点", "bd");
        QUALITY_ALIAS.put("汽水", "qs");
        QUALITY_ALIAS.put("JOOX", "joox");
        QUALITY_ALIAS.put("joox", "joox");
        QUALITY_ALIAS.put("哔哩哔哩", "bili");
        QUALITY_ALIAS.put("B站", "bili");

        QUALITY_NAME.put("qq", "QQ");
        QUALITY_NAME.put("wy", "网易云");
        QUALITY_NAME.put("kg", "酷狗");
        QUALITY_NAME.put("kw", "酷我");
        QUALITY_NAME.put("mg", "咪咕");
        QUALITY_NAME.put("bd", "波点");
        QUALITY_NAME.put("qs", "汽水");
        QUALITY_NAME.put("joox", "JOOX");
        QUALITY_NAME.put("bili", "哔哩哔哩");

        QUALITY_TABLE.put("qq", quality(
                "1", "OGG 96k",
                "2", "OGG 192k",
                "3", "OGG 320k",
                "4", "OGG 640k",
                "5", "OGG 臻品全景声 3.0",
                "6", "M4A 48k",
                "7", "M4A 96k",
                "8", "M4A 192k",
                "9", "MP3 128k",
                "10", "MP3 320k",
                "12", "无损 FLAC",
                "13", "Hi-Res FLAC",
                "14", "臻品母带",
                "15", "臻品全景声 1.0",
                "16", "臻品全景声 2.0"));
        QUALITY_TABLE.put("wy", quality(
                "standard", "MP3 128k",
                "higher", "MP3 192k",
                "exhigh", "MP3 320k",
                "lossless", "无损 FLAC",
                "hires", "Hi-Res FLAC",
                "jyeffect", "高清环绕声",
                "sky", "沉浸环绕声",
                "vivid", "臻音全景声",
                "dolby", "杜比全景声",
                "jymaster", "超清母带"));
        QUALITY_TABLE.put("kg", quality(
                "128", "MP3 128k",
                "320", "MP3 320k",
                "flac", "无损 FLAC",
                "hires", "Hi-Res FLAC",
                "super", "DSD 母带",
                "dolby_768", "杜比全景声 768k",
                "dolby_640", "杜比全景声 640k",
                "dolby_448", "杜比全景声 448k",
                "viper_tape", "蝰蛇母带",
                "viper_clear", "蝰蛇超清",
                "viper_hifi", "蝰蛇 Hifi",
                "viper_atmos", "蝰蛇全景声",
                "dolby", "杜比全景声"));
        // 酷我加密档（mflac/mgg/mmp4 系列）无法直接播放，直接不提供
        QUALITY_TABLE.put("kw", quality(
                "100kogg", "OGG 96k",
                "192kogg", "OGG 192k",
                "300kogg", "OGG 320k",
                "48kaac", "M4A 48k",
                "128kmp3", "MP3 128k",
                "320kmp3", "MP3 320k",
                "2000kflac", "无损 FLAC"));
        QUALITY_TABLE.put("mg", quality(
                "128k", "MP3 128k",
                "320k", "MP3 320k",
                "flac", "无损 FLAC",
                "flac24bit", "Hi-Res FLAC",
                "hires", "Hi-Res FLAC",
                "atmos", "全景声 WAV",
                "master", "母带 WAV"));
        // 波点为酷我系音源，音质档位与酷我一致
        QUALITY_TABLE.put("bd", QUALITY_TABLE.get("kw"));
        // 汽水用 quality 参数，不是 type
        QUALITY_TABLE.put("qs", quality(
                "highest", "最高可用（默认）",
                "hi_res", "Hi-Res",
                "spatial", "沉浸环绕声",
                "higher", "高音质",
                "medium", "中等音质",
                "lossless", "无损"));
        // JOOX 用音质编号 1~12，默认 7
        QUALITY_TABLE.put("joox", quality(
                "7", "MP3 320k（默认）",
                "1", "M4A 24k",
                "2", "M4A 48k",
                "3", "M4A 96k",
                "4", "MP3 128k",
                "5", "M4A 192k",
                "6", "OGG 192k",
                "8", "OGG 320k",
                "9", "FLAC 无损",
                "10", "FLAC Hi-Res",
                "11", "FLAC 臻品全景声",
                "12", "FLAC 臻品母带"));

        QUALITY_DEFAULT.put("kw", "320kmp3");
    }

    private static LinkedHashMap<String, String> quality(String... pairs) {
        LinkedHashMap<String, String> map = new LinkedHashMap<>();
        for (int i = 0; i + 1 < pairs.length; i += 2) {
            map.put(pairs[i], pairs[i + 1]);
        }
        return map;
    }

    static class MusicSearchResult {
        String qun;
        String uin;
        String type;
        JSONArray json;

        MusicSearchResult(String qun, String uin, String type, JSONArray json) {
            this.qun = qun;
            this.uin = uin;
            this.type = type;
            this.json = json;
        }
    }

    @Override
    public boolean shouldHandle(MsgData msgData) {
        String text = msgData.msg.trim();
        if (text.equals("音乐菜单")) return true;
        if (text.equals("取消点歌")) return true;
        if (text.equals("切换卡片点歌")) return true;
        if (text.equals("切换语音点歌")) return true;
        if (text.equals("切换链接点歌")) return true;
        if (text.equals("切换文件点歌")) return true;
        if (text.equals("切换下载点歌")) return true;
        if (text.equals("切换空间点歌")) return true;
        if (text.equals("切换播放点歌")) return true;
        if (text.startsWith("QQ点歌")) return true;
        if (text.startsWith("网易点歌")) return true;
        if (text.startsWith("酷狗点歌")) return true;
        if (text.startsWith("酷我点歌")) return true;
        if (text.startsWith("咪咕点歌")) return true;
        if (text.startsWith("汽水点歌")) return true;
        if (text.startsWith("波点点歌")) return true;
        if (text.startsWith("JOOX点歌")) return true;
        if (text.startsWith("joox点歌")) return true;
        if (text.startsWith("哔哩哔哩点歌")) return true;
        if (text.startsWith("B站点歌")) return true;
        if (text.startsWith("点歌")) return true;
        if (text.startsWith("设置") && text.contains("音质")) return true;
        if (text.startsWith("查看") && text.contains("音质")) return true;
        if (text.startsWith("配置音源密钥")) return true;
        if (text.matches("[0-9]+") && text.length() <= 2) {
            String key = msgData.peerUin + "_" + msgData.userUin;
            return searchMusicList.containsKey(key);
        }
        return false;
    }

    @Override
    public void handle(MsgData msgData, ColdRainCore core) {
        final ColdRainCore finalCore = core;
        final MsgData finalMsgData = msgData;
        ModuleScope.launchIOJava("MusicMenuFeature", () -> {
                try {
                    String text = finalMsgData.msg.trim();
                    String qun = finalMsgData.peerUin;
                    String uin = finalMsgData.userUin;
                    int mtype = finalMsgData.type;

                    if (text.equals("音乐菜单")) {
                        boolean enabled;
                        if (mtype == 2 && qun != null && !qun.isEmpty()) {
                            enabled = finalCore.isGroupFeatureEnabled("feature_music", qun);
                        } else {
                            enabled = finalCore.isFeatureEnabled("feature_music");
                        }
                        if (enabled) {
                            String menu = "音乐菜单:\n取消点歌\n点歌+歌曲(直接出第一首)\nQQ点歌+歌曲(vip)\n网易点歌+歌曲(vip)\n酷狗点歌+歌曲(vip)\n酷我点歌+歌曲(vip)\n咪咕点歌+歌曲(vip)\n汽水点歌+歌曲\n波点点歌+歌曲\nJOOX点歌+歌曲\n哔哩哔哩点歌+歌曲(无音质档位)\n设置(QQ/网易/酷狗/酷我/咪咕/波点/JOOX/汽水)音质10\n查看(QQ/网易/酷狗/酷我/咪咕/波点/JOOX/汽水)音质列表\n切换卡片/语音/链接/文件/下载/空间/播放点歌\n配置音源密钥xxxx";
                            finalCore.reply(finalMsgData, menu);
                        } else {
                            finalCore.reply(finalMsgData, "本聊天未开启音乐菜单");
                        }
                        return;
                    }

                    if (!finalCore.isFeatureEnabled("feature_music")) {
                        if (mtype == 2 && qun != null && !qun.isEmpty()) {
                            if (!finalCore.isGroupFeatureEnabled("feature_music", qun)) {
                                return;
                            }
                        } else {
                            return;
                        }
                    }

                    if (text.startsWith("配置音源密钥")) {
                        String key = text.substring("配置音源密钥".length()).trim();
                        if (key.isEmpty()) {
                            finalCore.reply(finalMsgData, "格式：配置音源密钥xxxxx\n"
                                    + "Key 请到 m.yuafeng.cn 注册（20元/年），在用户后台生成「音乐接口 API Key」（mk_ 开头）");
                            return;
                        }
                        setMusicApiKey(key, finalCore, finalMsgData);
                        return;
                    }

                    String yyms = getMusicMode(qun);
                    if (yyms.isEmpty()) yyms = "卡片";

                    if (text.startsWith("设置") && text.contains("音质")) {
                        setMusicQuality(qun, text, finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("查看") && text.contains("音质")) {
                        showMusicQuality(qun, text, finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("QQ点歌")) {
                        searchQQMusic(qun, uin, text.substring(4), mtype, finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("网易点歌")) {
                        searchNeteaseMusic(qun, uin, text.substring(4), mtype, finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("酷狗点歌")) {
                        searchKugouMusic(qun, uin, text.substring(4), mtype, finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("酷我点歌")) {
                        searchKuwoMusic(qun, uin, text.substring(4), mtype, finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("咪咕点歌")) {
                        searchMiguMusic(qun, uin, text.substring(4), mtype, finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("汽水点歌")) {
                        searchQishuiMusic(qun, uin, text.substring(4), mtype, finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("波点点歌")) {
                        searchMusicByApi("bd", "波点", qun, uin, text.substring(4), finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("JOOX点歌")) {
                        searchMusicByApi("joox", "JOOX", qun, uin, text.substring(6), finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("joox点歌")) {
                        searchMusicByApi("joox", "JOOX", qun, uin, text.substring(6), finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("哔哩哔哩点歌")) {
                        searchMusicByApi("bili", "哔哩哔哩", qun, uin, text.substring(6), finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("B站点歌")) {
                        searchMusicByApi("bili", "哔哩哔哩", qun, uin, text.substring(4), finalCore, finalMsgData);
                        return;
                    }

                    if (text.startsWith("点歌")) {
                        directPlayQQ(qun, uin, text.substring(2).trim(), mtype, yyms, finalCore, finalMsgData);
                        return;
                    }

                    if (text.matches("[0-9]+") && text.length() <= 2) {
                        selectMusic(qun, uin, Integer.parseInt(text), mtype, yyms, finalCore, finalMsgData);
                        return;
                    }

                    if (text.equals("取消点歌")) {
                        searchMusicList.remove(qun + "_" + uin);
                        finalCore.reply(finalMsgData, "已清除您的所有点歌缓存数据");
                        return;
                    }

                    if (text.startsWith("切换")) {
                        String mode = text.replace("切换", "").replace("点歌", "");
                        setMusicMode(qun, mode);
                        finalCore.reply(finalMsgData, "已切换为" + mode + "点歌");
                    }
                } catch (Throwable e) {
                    LogUtils.e("MusicMenuFeature", "error: " + e.getMessage());
                }
        });
    }

    /** 快捷点歌支持查询音质的音源（与接口路径一致） */
    private static final String[] QUICK_PLATFORMS = {"qq", "wy", "kg", "kw", "mg", "bd", "qs", "joox", "bili"};

    /** 快捷点歌音源列表，供弹窗渲染音源 Tab */
    public static String[] quickPlatforms() {
        return QUICK_PLATFORMS.clone();
    }

    /** 音源显示名 */
    public static String quickPlatformName(String platform) {
        String name = QUALITY_NAME.get(platform);
        return name == null ? platform : name;
    }

    /** 快捷点歌搜索结果（供聊天页弹窗使用） */
    public static class QuickSong {
        public final String id;
        public final String title;
        public final String singer;
        public final String cover;

        public QuickSong(String id, String title, String singer, String cover) {
            this.id = id;
            this.title = title;
            this.singer = singer;
            this.cover = cover == null ? "" : cover;
        }
    }

    /** 快捷点歌：按音源搜索，失败时抛异常由调用方提示 */
    public static java.util.List<QuickSong> quickSearch(String platform, String keyword) throws Exception {
        String url = musicGet(platform, "select=search&msg="
                + URLEncoder.encode(keyword, "UTF-8") + "&num=15");
        if (url == null || url.isEmpty() || isApiMessage(url)) {
            throw new Exception(url == null || url.isEmpty() ? "搜索失败" : url);
        }
        JSONObject json = new JSONObject(url);
        if (json.getInt("code") != 0) {
            throw new Exception(json.optString("msg", "搜索失败"));
        }
        JSONArray data = json.getJSONArray("data");
        java.util.List<QuickSong> songs = new java.util.ArrayList<>();
        for (int i = 0; i < data.length(); i++) {
            JSONObject item = data.getJSONObject(i);
            String cover = item.optString("cover", "");
            if (cover.isEmpty()) {
                // QQ 搜索接口只有专辑 mid 时按 QQ 音乐封面规则拼接
                String albumMid = item.optString("albummid", item.optString("albumMid", ""));
                if (!albumMid.isEmpty()) {
                    cover = "https://y.gtimg.cn/music/photo_new/T002R300x300M000" + albumMid + ".jpg";
                }
            }
            songs.add(new QuickSong(quickSongId(platform, item),
                    item.optString("title", item.optString("song")),
                    item.optString("singer"), cover));
        }
        return songs;
    }

    /** 搜索结果主键：QQ 用 mid，酷狗用 hash，其余用 id */
    private static String quickSongId(String platform, JSONObject item) {
        if ("qq".equals(platform)) return item.optString("mid");
        if ("kg".equals(platform)) return item.optString("hash");
        return item.optString("id");
    }

    /** 快捷点歌：指定音源的音质表（音质值 -> 说明），各音源档位不同 */
    public static LinkedHashMap<String, String> quickQualityTable(String platform) {
        LinkedHashMap<String, String> table = QUALITY_TABLE.get(platform);
        return table == null ? new LinkedHashMap<>() : new LinkedHashMap<>(table);
    }

    /** 点歌耗时阶段回调：percent 为 0~100，-1 表示无法确定进度 */
    public interface ProgressListener {
        void onProgress(String stage, int percent);
    }

    /** 音频超过上传通道上限时询问用户是否继续，返回 true 表示继续上传 */
    public interface ConfirmListener {
        boolean confirmLargeUpload(long sizeBytes);
    }

    /** 快捷点歌：按指定音质取直链并以音乐卡片发送到当前聊天 */
    public static void quickSend(String platform, String peerUin, int chatType,
                                 QuickSong song, String quality) throws Exception {
        quickSend(platform, peerUin, chatType, song, quality, null, "", null);
    }

    /**
     * 带进度/失败兜底/大文件确认的快捷点歌，供弹窗调用。
     *
     * @param progress 进度回调，可为 null
     * @param fallback 卡片发送失败时的兜底方式："文件"/"语音"/"链接"，为空表示不兜底
     * @param confirm  音频超过 30MB 时询问用户，可为 null（此时直接失败）
     */
    public static void quickSend(String platform, String peerUin, int chatType,
                                 QuickSong song, String quality,
                                 ProgressListener progress, String fallback,
                                 ConfirmListener confirm) throws Exception {
        try {
            notifyProgress(progress, "正在获取播放直链…", -1);
            // JOOX 的 id 里含 +/==，必须编码后再拼进 query
            String songId = "joox".equals(platform)
                    ? URLEncoder.encode(song.id, "UTF-8") : song.id;
            String idParam;
            if ("qq".equals(platform)) {
                idParam = "mid=" + songId;
            } else if ("kg".equals(platform)) {
                idParam = "hash=" + songId;
            } else {
                idParam = "id=" + songId;
            }
            // 酷狗/汽水/JOOX 接口内部会自动降级，其余音源用 adaptive 降一级兜底
            boolean adaptive = "qq".equals(platform) || "wy".equals(platform)
                    || "kw".equals(platform) || "mg".equals(platform) || "bd".equals(platform);
            // 汽水用 quality 参数，其余音源用 type；哔哩哔哩固定 audio，没有音质档位
            String qualityPart;
            if ("bili".equals(platform)) {
                qualityPart = "&type=audio";
            } else {
                String qualityName = "qs".equals(platform) ? "quality" : "type";
                qualityPart = (quality == null || quality.isEmpty())
                        ? "" : "&" + qualityName + "=" + quality;
            }
            String url = musicGet(platform, "select=play&" + idParam
                    + (adaptive ? "&adaptive=1" : "") + qualityPart);
            if (url == null || url.isEmpty() || isApiMessage(url)) {
                throw new Exception(url == null || url.isEmpty() ? "获取音乐直链失败" : url);
            }
            JSONObject json = new JSONObject(url);
            if (json.getInt("code") != 0) {
                throw new Exception(json.optString("msg", "获取音乐直链失败"));
            }
            JSONObject data = json.getJSONObject("data");
            String music = data.optString("music", "").replace("&API=ly.aa.cab", "");
            if (music.isEmpty()) {
                throw new Exception("获取音乐直链失败");
            }
            // 汽水带 Cookie 时返回 CENC 加密整曲：必须下载解密后再换成 QQ 直链，否则只能听到噪音
            if ("qs".equals(platform) && data.optJSONObject("encrypt") != null) {
                music = decryptQishuiAudio(music, data, progress, confirm);
            }
            if ("kw".equals(platform)) {
                // 酷我签名直链里的 $ 需要还原成 =
                music = music.replace("$", "=");
            }
            if (music.isEmpty()) {
                throw new Exception("获取音乐直链失败");
            }
            String title = data.optString("title", data.optString("song", song.title));
            String singer = data.optString("singer", song.singer);
            String cover = data.optString("cover", "");
            String link = data.optString("link", "");
            if (link.isEmpty()) {
                link = quickSongLink(platform, song.id);
            }
            notifyProgress(progress, "正在发送音乐卡片…", -1);
            final String fTitle = title;
            final String fSinger = singer;
            final String fLink = link;
            final String fMusic = music;
            final String fCover = cover;
            Runnable onCardFailure = null;
            if (fallback != null && !fallback.isEmpty()) {
                final String mode = fallback;
                onCardFailure = () -> ModuleScope.launchIOJava("MusicMenuFeature", () -> {
                    notifyProgress(progress, "卡片发送失败，改用" + mode + "发送…", -1);
                    sendFallback(mode, peerUin, chatType, fTitle, fSinger, fLink, fMusic, fCover);
                });
            }
            // 酷我卡片发不出去，酷我/波点/汽水统一用波点卡片；JOOX 没有独立卡商，用 QQ 卡片
            String cardPlatform;
            if ("kw".equals(platform) || "bd".equals(platform) || "qs".equals(platform)) {
                cardPlatform = "bd";
            } else if ("joox".equals(platform) || "bili".equals(platform)) {
                cardPlatform = "qq";
            } else {
                cardPlatform = platform;
            }
            ExtraTool.sendMusic(cardPlatform, peerUin, title, singer, link, music, cover,
                    chatType == 2 ? 2 : 1, onCardFailure);
        } catch (Exception e) {
            // 取直链/解密等前置步骤失败：选了链接兜底就直接发链接，其余原样抛出
            if ("链接".equals(fallback)) {
                sendFallback("链接", peerUin, chatType, song.title, song.singer,
                        quickSongLink(platform, song.id), "", song.cover);
                return;
            }
            throw e;
        }
    }

    /** 快捷点歌：当前是否已配置音源 Key */
    public static boolean quickHasApiKey() {
        return !getMusicApiKey().isEmpty();
    }

    /** 快捷点歌：判断错误信息是否属于未配置/失效 Key */
    public static boolean quickIsApiKeyError(String message) {
        if (message == null) return false;
        return message.equals(API_KEY_MISSING) || message.equals(API_KEY_HINT)
                || message.contains("HTTP 401") || message.contains("api key");
    }

    /** 快捷点歌：保存音源 Key（弹窗内直接输入） */
    public static void quickSaveApiKey(String key) throws Exception {
        String k = key == null ? "" : key.trim();
        if (k.isEmpty()) throw new Exception("请输入音源 Key");
        java.io.File dataDir = new java.io.File(QQCurrentEnv.getCurrentDir() + "/data");
        if (!dataDir.exists() && !dataDir.mkdirs()) {
            throw new Exception("创建配置目录失败");
        }
        java.io.FileWriter writer = new java.io.FileWriter(getMusicApiKeyFile());
        try {
            writer.write(k);
        } finally {
            writer.close();
        }
        musicApiKeyCache = k;
    }

    /** 卡片发送失败时的兜底：文件 / 语音 / 链接（MsgTool 内部会自行下载直链） */
    private static void sendFallback(String mode, String peerUin, int chatType,
                                     String title, String singer, String link,
                                     String music, String cover) {
        try {
            if ("文件".equals(mode)) {
                MsgTool.sendFile(peerUin, music, chatType);
            } else if ("语音".equals(mode)) {
                MsgTool.sendPtt(peerUin, music, chatType);
            } else {
                String text = title + "——" + singer + "\n" + (link.isEmpty() ? music : link);
                MsgTool.sendMsgByType(peerUin, chatType, text, "text");
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "兜底发送失败(" + mode + "): " + e.getMessage());
            Toasts.toast("兜底发送失败: " + e.getMessage());
        }
    }

    /** 上传通道（图片接口）单文件上限约 30MB，音频同样走这个通道 */
    private static final long MAX_UPLOAD_BYTES = 30L * 1024 * 1024;

    /**
     * 汽水整曲解密：下载 CENC 加密流 → 本地 AES-CTR 解密 → 走图片上传通道换 QQ 直链。
     * 音频文件也能用 uploadImage 上传，QQ 侧不校验文件格式。
     */
    private static String decryptQishuiAudio(String encryptedUrl, JSONObject data,
                                             ProgressListener progress,
                                             ConfirmListener confirm) throws Exception {
        JSONObject encrypt = data.optJSONObject("encrypt");
        String hexKey = QsCencDecryptor.resolveKey(
                encrypt == null ? "" : encrypt.optString("key", ""),
                encrypt == null ? "" : encrypt.optString("spade_a", ""));
        if (hexKey == null) {
            throw new Exception("汽水解密失败：接口未返回有效密钥");
        }
        long size = data.optLong("size", 0);
        boolean allowLarge = false;
        if (size > MAX_UPLOAD_BYTES) {
            // 超过上传通道上限：有确认回调时交给用户决定（上传有概率失败）
            if (confirm == null || !confirm.confirmLargeUpload(size)) {
                throw new Exception(confirm == null ? "汽水音频超过 30MB，无法上传" : "已取消上传");
            }
            allowLarge = true;
        }
        String base = HostInfo.getModuleDataPath();
        if (base == null || base.isEmpty()) {
            base = QQCurrentEnv.getMediaPath();
        }
        File moduleDir = new File(base);
        // 汽水临时文件统一放 cache 目录，避免污染模块数据目录；复用前先清掉上次残留
        File dir = new File(moduleDir, "cache/qishui");
        clearDir(dir);
        if (!dir.exists() && !dir.mkdirs()) {
            throw new Exception("创建汽水临时目录失败");
        }
        // 兼容旧版本遗留在模块目录下的 qs_tmp
        deleteRecursively(new File(moduleDir, "qs_tmp"));
        String stamp = System.currentTimeMillis() + "_"
                + data.optString("id").replaceAll("[^0-9A-Za-z_-]", "");
        File raw = new File(dir, "qs_" + stamp + ".mp4");
        File out = new File(dir, "qs_" + stamp + ".m4a");
        File upload = out;
        try {
            // 整曲要下载 + 解密 + 上传，耗时较长，逐阶段上报进度
            notifyProgress(progress, "正在下载汽水音频…", 0);
            downloadAudio(encryptedUrl, raw, progress, allowLarge);
            notifyProgress(progress, "正在解密汽水音频…", -1);
            String ext = QsCencDecryptor.decrypt(raw, out, hexKey);
            if (!".m4a".equals(ext)) {
                // 无损音质还原出来的是原生 FLAC，后缀要跟着换
                File renamed = new File(dir, "qs_" + stamp + ext);
                if (out.renameTo(renamed)) {
                    out = renamed;
                    upload = renamed;
                }
            }
            if (!upload.isFile() || upload.length() == 0) {
                throw new Exception("汽水解密失败");
            }
            notifyProgress(progress, "汽水解密完成，正在上传音频…", -1);
            String link = ExtraTool.uploadImage(upload.getAbsolutePath());
            if (link == null || link.isEmpty()) {
                throw new Exception("汽水音频上传失败");
            }
            return link;
        } finally {
            if (raw.exists()) raw.delete();
            if (out.exists()) out.delete();
            if (upload != out && upload.exists()) upload.delete();
            // 用完即删目录，不留空壳
            dir.delete();
        }
    }

    /** 清空目录内容（保留目录本身），用于复用 cache 前清理残留 */
    private static void clearDir(File dir) {
        if (dir == null || !dir.isDirectory()) return;
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            deleteRecursively(f);
        }
    }

    private static void deleteRecursively(File file) {
        if (file == null || !file.exists()) return;
        if (file.isDirectory()) {
            File[] files = file.listFiles();
            if (files != null) {
                for (File f : files) {
                    deleteRecursively(f);
                }
            }
        }
        file.delete();
    }

    /** 文字指令没有进度回调时用 Toast 顶替，下载/上传进度会高频回调，这里限制最多 3 秒一次 */
    private static volatile long lastProgressToastTime = 0;

    /** 有进度回调（弹窗）走回调，否则退化为 Toast 提示（文字指令） */
    private static void notifyProgress(ProgressListener progress, String stage, int percent) {
        if (progress != null) {
            try {
                progress.onProgress(stage, percent);
            } catch (Throwable ignored) {
            }
            return;
        }
        long now = System.currentTimeMillis();
        if (now - lastProgressToastTime < 3000) return;
        lastProgressToastTime = now;
        if (percent >= 0 && percent < 100) {
            Toasts.toast(stage + " " + percent + "%");
        } else {
            Toasts.toast(stage);
        }
    }

    /** 下载到本地文件；未确认大文件时超过上传上限直接中断 */
    private static void downloadAudio(String url, File out, ProgressListener progress,
                                      boolean allowLarge) throws Exception {
        java.net.HttpURLConnection connection = null;
        InputStream input = null;
        FileOutputStream output = null;
        try {
            connection = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(60000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            int code = connection.getResponseCode();
            if (code != 200) {
                throw new Exception("下载汽水音频失败（HTTP " + code + "）");
            }
            input = connection.getInputStream();
            output = new FileOutputStream(out);
            byte[] buffer = new byte[64 * 1024];
            int len;
            long total = 0;
            long expected = connection.getContentLength();
            int lastPercent = -1;
            while ((len = input.read(buffer)) != -1) {
                total += len;
                if (!allowLarge && total > MAX_UPLOAD_BYTES) {
                    throw new Exception("汽水音频超过 30MB，无法上传");
                }
                output.write(buffer, 0, len);
                if (expected > 0) {
                    // 100% 留给后面的解密/上传阶段，这里最多报 99
                    int percent = (int) Math.min(99, total * 100 / expected);
                    if (percent >= lastPercent + 5) {
                        lastPercent = percent;
                        notifyProgress(progress, "正在下载汽水音频…", percent);
                    }
                }
            }
            output.flush();
        } finally {
            if (output != null) {
                try {
                    output.close();
                } catch (IOException ignored) {
                }
            }
            if (input != null) {
                try {
                    input.close();
                } catch (IOException ignored) {
                }
            }
            if (connection != null) {
                try {
                    connection.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 播放页地址兜底（接口没返回 link 时） */
    private static String quickSongLink(String platform, String id) {
        switch (platform) {
            case "wy": return "https://music.163.com/#/song?id=" + id;
            case "kg": return "https://h5.kugou.com/v2/v-share/index.html?hash=" + id;
            case "kw": return "https://www.kuwo.cn/play_detail/" + id;
            case "bd": return "https://www.kuwo.cn/play_detail/" + id;
            case "mg": return "https://music.migu.cn/v3/music/song/" + id;
            case "qs": return "https://www.qishui.com/share/track?track_id=" + id;
            case "joox": return "https://www.joox.com/hk/single/" + id;
            case "bili": return "https://www.bilibili.com/video/" + id;
            default: return "https://i.y.qq.com/v8/playsong.html?songmid=" + id;
        }
    }

    /** 点歌+歌曲：QQ音乐取搜索结果第一首直接发，不回复列表、不接受序号 */
    private void directPlayQQ(String qun, String uin, String keyword, int mtype, String yyms, ColdRainCore core, MsgData msgData) {
        try {
            if (keyword.isEmpty()) {
                core.reply(msgData, "格式：点歌+歌曲名");
                return;
            }
            String key = qun + "_" + uin;
            String url = musicGet("qq", "select=search&msg=" + URLEncoder.encode(keyword, "UTF-8") + "&num=15");
            if (url == null || url.isEmpty() || isApiMessage(url)) {
                core.reply(msgData, url != null ? url : "搜索失败");
                return;
            }
            JSONObject json = new JSONObject(url);
            if (json.getInt("code") != 0) {
                core.reply(msgData, json.optString("msg"));
                return;
            }
            JSONArray data = json.getJSONArray("data");
            if (data.length() == 0) {
                core.reply(msgData, "没找到相关歌曲");
                return;
            }
            // 复用选歌逻辑：结果临时入缓存取第 1 首，取完立刻清掉，避免用户还能发序号选歌
            searchMusicList.put(key, new MusicSearchResult(qun, uin, "QQ", data));
            selectMusic(qun, uin, 1, mtype, yyms, core, msgData);
            searchMusicList.remove(key);
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "directPlayQQ error: " + e.getMessage());
        }
    }

    private void searchQQMusic(String qun, String uin, String keyword, int mtype, ColdRainCore core, MsgData msgData) {
        try {
            String key = qun + "_" + uin;
            searchMusicList.remove(key);
            String url = musicGet("qq", "select=search&msg=" + URLEncoder.encode(keyword, "UTF-8") + "&num=15");
            if (url == null || url.isEmpty() || isApiMessage(url)) {
                core.reply(msgData, url != null ? url : "搜索失败");
                return;
            }
            JSONObject json = new JSONObject(url);
            if (json.getInt("code") == 0) {
                JSONArray data = json.getJSONArray("data");
                StringBuilder result = new StringBuilder();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject item = data.getJSONObject(i);
                    String songname = item.getString("title");
                    String singer = item.getString("singer");
                    result.append((i + 1)).append("、").append(songname).append("——").append(singer).append("\n");
                }
                searchMusicList.put(key, new MusicSearchResult(qun, uin, "QQ", data));
                core.reply(msgData, result.toString() + "请发送序号选择\n不想点歌请发\"取消点歌\"");
            } else {
                core.reply(msgData, json.optString("msg"));
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "searchQQMusic error: " + e.getMessage());
        }
    }

    private void searchNeteaseMusic(String qun, String uin, String keyword, int mtype, ColdRainCore core, MsgData msgData) {
        try {
            String key = qun + "_" + uin;
            searchMusicList.remove(key);
            String url = musicGet("wy", "select=search&msg=" + URLEncoder.encode(keyword, "UTF-8") + "&num=15");
            if (url == null || url.isEmpty() || isApiMessage(url)) {
                core.reply(msgData, url != null ? url : "搜索失败");
                return;
            }
            JSONObject json = new JSONObject(url);
            if (json.getInt("code") == 0) {
                JSONArray data = json.getJSONArray("data");
                StringBuilder result = new StringBuilder();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject item = data.getJSONObject(i);
                    String songname = item.getString("song");
                    String singer = item.getString("singer");
                    result.append((i + 1)).append("、").append(songname).append("——").append(singer).append("\n");
                }
                searchMusicList.put(key, new MusicSearchResult(qun, uin, "网易", data));
                core.reply(msgData, result.toString() + "请发送序号选择\n不想点歌请发\"取消点歌\"");
            } else {
                core.reply(msgData, json.optString("msg"));
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "searchNeteaseMusic error: " + e.getMessage());
        }
    }

    private void searchKugouMusic(String qun, String uin, String keyword, int mtype, ColdRainCore core, MsgData msgData) {
        try {
            String key = qun + "_" + uin;
            searchMusicList.remove(key);
            String url = musicGet("kg", "select=search&msg=" + URLEncoder.encode(keyword, "UTF-8") + "&num=15");
            if (url == null || url.isEmpty() || isApiMessage(url)) {
                core.reply(msgData, url != null ? url : "搜索失败");
                return;
            }
            JSONObject json = new JSONObject(url);
            if (json.getInt("code") == 0) {
                JSONArray data = json.getJSONArray("data");
                StringBuilder result = new StringBuilder();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject item = data.getJSONObject(i);
                    String songname = item.getString("song");
                    String singer = item.getString("singer");
                    result.append((i + 1)).append("、").append(songname).append("——").append(singer).append("\n");
                }
                searchMusicList.put(key, new MusicSearchResult(qun, uin, "酷狗", data));
                core.reply(msgData, result.toString() + "请发送序号选择\n不想点歌请发\"取消点歌\"");
            } else {
                core.reply(msgData, json.optString("msg"));
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "searchKugouMusic error: " + e.getMessage());
        }
    }

    private void searchKuwoMusic(String qun, String uin, String keyword, int mtype, ColdRainCore core, MsgData msgData) {
        try {
            String key = qun + "_" + uin;
            searchMusicList.remove(key);
            String url = HttpUtils.get("https://search.kuwo.cn/r.s?client=kt&all=" + URLEncoder.encode(keyword, "UTF-8") + "&pn=0&rn=20&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1&issubtitle=1&_=" + System.currentTimeMillis());
            if (url == null || url.isEmpty() || isApiMessage(url)) {
                core.reply(msgData, url != null ? url : "搜索失败");
                return;
            }
            JSONObject json = new JSONObject(url);
            String code = json.optString("HIT_BUT_OFFLINE");
            if (code.equals("0")) {
                JSONArray data = json.getJSONArray("abslist");
                StringBuilder result = new StringBuilder();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject item = data.getJSONObject(i);
                    String songname = item.getString("NAME");
                    String singer = item.getString("ARTIST");
                    result.append((i + 1)).append("、").append(songname).append("——").append(singer).append("\n");
                }
                searchMusicList.put(key, new MusicSearchResult(qun, uin, "酷我", data));
                core.reply(msgData, result.toString() + "请发送序号选择\n不想点歌请发\"取消点歌\"");
            } else {
                core.reply(msgData, "搜索不到，请重试");
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "searchKuwoMusic error: " + e.getMessage());
        }
    }

    /** 汽水点歌：音乐文档接口（qsmusic.php，无音质档位） */
    private void searchQishuiMusic(String qun, String uin, String keyword, int mtype, ColdRainCore core, MsgData msgData) {
        try {
            String key = qun + "_" + uin;
            searchMusicList.remove(key);
            String url = musicGet("qs", "select=search&msg=" + URLEncoder.encode(keyword, "UTF-8") + "&num=15");
            if (url == null || url.isEmpty() || isApiMessage(url)) {
                core.reply(msgData, url != null ? url : "搜索失败");
                return;
            }
            JSONObject json = new JSONObject(url);
            if (json.getInt("code") == 0) {
                JSONArray data = json.getJSONArray("data");
                StringBuilder result = new StringBuilder();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject item = data.getJSONObject(i);
                    String songname = item.getString("song");
                    String singer = item.getString("singer");
                    result.append((i + 1)).append("、").append(songname).append("——").append(singer).append("\n");
                }
                searchMusicList.put(key, new MusicSearchResult(qun, uin, "汽水", data));
                core.reply(msgData, result.toString() + "请发送序号选择\n不想点歌请发\"取消点歌\"");
            } else {
                core.reply(msgData, json.optString("msg"));
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "searchQishuiMusic error: " + e.getMessage());
        }
    }

    /** 咪咕点歌：音乐文档接口（mgmusic.php） */
    private void searchMiguMusic(String qun, String uin, String keyword, int mtype, ColdRainCore core, MsgData msgData) {
        try {
            String key = qun + "_" + uin;
            searchMusicList.remove(key);
            String url = musicGet("mg", "select=search&msg=" + URLEncoder.encode(keyword, "UTF-8") + "&num=15");
            if (url == null || url.isEmpty() || isApiMessage(url)) {
                core.reply(msgData, url != null ? url : "搜索失败");
                return;
            }
            JSONObject json = new JSONObject(url);
            if (json.getInt("code") == 0) {
                JSONArray data = json.getJSONArray("data");
                StringBuilder result = new StringBuilder();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject item = data.getJSONObject(i);
                    String songname = item.getString("song");
                    String singer = item.getString("singer");
                    result.append((i + 1)).append("、").append(songname).append("——").append(singer).append("\n");
                }
                searchMusicList.put(key, new MusicSearchResult(qun, uin, "咪咕", data));
                core.reply(msgData, result.toString() + "请发送序号选择\n不想点歌请发\"取消点歌\"");
            } else {
                core.reply(msgData, json.optString("msg"));
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "searchMiguMusic error: " + e.getMessage());
        }
    }

    /**
     * 通用音源点歌搜索：接口返回结构统一的音源（波点/JOOX/哔哩哔哩）共用。
     * @param platform 接口路径，如 bd/joox/bili
     * @param type     写入点歌缓存的平台名，selectMusic 按它分流
     */
    private void searchMusicByApi(String platform, String type, String qun, String uin,
                                  String keyword, ColdRainCore core, MsgData msgData) {
        try {
            String key = qun + "_" + uin;
            searchMusicList.remove(key);
            String url = musicGet(platform, "select=search&msg=" + URLEncoder.encode(keyword, "UTF-8") + "&num=15");
            if (url == null || url.isEmpty() || isApiMessage(url)) {
                core.reply(msgData, url != null ? url : "搜索失败");
                return;
            }
            JSONObject json = new JSONObject(url);
            if (json.getInt("code") == 0) {
                JSONArray data = json.getJSONArray("data");
                StringBuilder result = new StringBuilder();
                for (int i = 0; i < data.length(); i++) {
                    JSONObject item = data.getJSONObject(i);
                    String songname = item.optString("song", item.optString("title"));
                    String singer = item.optString("singer");
                    result.append((i + 1)).append("、").append(songname).append("——").append(singer).append("\n");
                }
                searchMusicList.put(key, new MusicSearchResult(qun, uin, type, data));
                core.reply(msgData, result.toString() + "请发送序号选择\n不想点歌请发\"取消点歌\"");
            } else {
                core.reply(msgData, json.optString("msg"));
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "searchMusicByApi error: " + e.getMessage());
        }
    }

    private void selectMusic(String qun, String uin, int index, int mtype, String yyms, ColdRainCore core, MsgData msgData) {
        try {
            String key = qun + "_" + uin;
            MusicSearchResult result = searchMusicList.get(key);
            if (result == null || index <= 0) return;
            index--;
            if (index >= result.json.length()) return;

            if ("QQ".equals(result.type)) {
                String mid = result.json.getJSONObject(index).optString("mid");
                String url = musicGet("qq", "select=play&mid=" + mid + "&adaptive=1" + qualityParam(qun, "qq"));
                if (url != null && isApiMessage(url)) {
                    core.reply(msgData, url);
                } else if (url != null && !url.isEmpty() && !isApiMessage(url)) {
                    JSONObject json = new JSONObject(url);
                    if (json.getInt("code") == 0) {
                        JSONObject data = json.getJSONObject("data");
                        String music = data.getString("music");
                        String song = data.getString("title");
                        String singer = data.getString("singer");
                        String cover = data.getString("cover");
                        String link = "https://i.y.qq.com/v8/playsong.html?songmid=" + data.get("mid");
                        sendMusic(qun, song, singer, link, music, cover, "QQ", yyms, mtype, core, msgData);
                    } else {
                        core.reply(msgData, json.optString("msg"));
                    }
                }
            } else if ("网易".equals(result.type)) {
                String id = result.json.getJSONObject(index).optString("id");
                String url = musicGet("wy", "select=play&id=" + id + "&adaptive=1" + qualityParam(qun, "wy"));
                if (url != null && isApiMessage(url)) {
                    core.reply(msgData, url);
                } else if (url != null && !url.isEmpty() && !isApiMessage(url)) {
                    JSONObject json = new JSONObject(url);
                    if (json.getInt("code") == 0) {
                        JSONObject data = json.getJSONObject("data");
                        String music = data.getString("music");
                        String song = data.getString("song");
                        String singer = data.getString("singer");
                        String cover = data.getString("cover");
                        String link = "https://y.music.163.com/m/song?id=" + data.get("id");
                        sendMusic(qun, song, singer, link, music, cover, "网易", yyms, mtype, core, msgData);
                    } else {
                        core.reply(msgData, json.optString("msg"));
                    }
                }
            } else if ("酷狗".equals(result.type)) {
                String hash = result.json.getJSONObject(index).optString("hash");
                String url = musicGet("kg", "select=play&hash=" + hash + qualityParam(qun, "kg"));
                if (url != null && isApiMessage(url)) {
                    core.reply(msgData, url);
                } else if (url != null && !url.isEmpty() && !isApiMessage(url)) {
                    JSONObject json = new JSONObject(url);
                    if (json.getInt("code") == 0) {
                        JSONObject data = json.getJSONObject("data");
                        String music = data.getString("music");
                        String song = data.getString("song");
                        String singer = data.getString("singer");
                        String cover = data.getString("cover");
                        String link = data.getString("link");
                        sendMusic(qun, song, singer, link, music, cover, "酷狗", yyms, mtype, core, msgData);
                    } else {
                        core.reply(msgData, json.optString("msg"));
                    }
                }
            } else if ("酷我".equals(result.type)) {
                String id = result.json.getJSONObject(index).optString("DC_TARGETID");
                String url = musicGet("kw", "select=play&id=" + id + "&adaptive=1" + qualityParam(qun, "kw"));
                if (url != null && isApiMessage(url)) {
                    core.reply(msgData, url);
                } else if (url != null && !url.isEmpty() && !isApiMessage(url)) {
                    JSONObject json = new JSONObject(url);
                    if (json.getInt("code") == 0) {
                        JSONObject data = json.getJSONObject("data");
                        String music = data.getString("music").replace("$", "=");
                        String song = data.getString("song");
                        String singer = data.getString("singer");
                        String cover = data.getString("cover");
                        String link = "http://m.kuwo.cn/newh5app/play_detail/" + id;
                        sendMusic(qun, song, singer, link, music, cover, "酷我", yyms, mtype, core, msgData);
                    } else {
                        core.reply(msgData, json.optString("msg"));
                    }
                }
            } else if ("咪咕".equals(result.type)) {
                String id = result.json.getJSONObject(index).optString("id");
                String url = musicGet("mg", "select=play&id=" + id + "&adaptive=1" + qualityParam(qun, "mg"));
                if (url != null && isApiMessage(url)) {
                    core.reply(msgData, url);
                } else if (url != null && !url.isEmpty() && !isApiMessage(url)) {
                    JSONObject json = new JSONObject(url);
                    if (json.getInt("code") == 0) {
                        JSONObject data = json.getJSONObject("data");
                        String music = data.getString("music");
                        String song = data.getString("song");
                        String singer = data.getString("singer");
                        String cover = data.getString("cover");
                        String link = "https://music.migu.cn/v3/music/song/" + id;
                        sendMusic(qun, song, singer, link, music, cover, "咪咕", yyms, mtype, core, msgData);
                    } else {
                        core.reply(msgData, json.optString("msg"));
                    }
                }
            } else if ("汽水".equals(result.type)) {
                String id = result.json.getJSONObject(index).optString("id");
                String url = musicGet("qs", "select=play&id=" + id + qualityParam(qun, "qs"));
                if (url != null && isApiMessage(url)) {
                    core.reply(msgData, url);
                } else if (url != null && !url.isEmpty() && !isApiMessage(url)) {
                    JSONObject json = new JSONObject(url);
                    if (json.getInt("code") == 0) {
                        JSONObject data = json.getJSONObject("data");
                        String music = data.getString("music").replace("&API=ly.aa.cab", "");
                        // 接口带 Cookie 时返回 CENC 加密整曲：文字点歌同样要解密上传，
                        // 否则把加密直链塞进卡片只能听到噪音
                        if (data.optJSONObject("encrypt") != null) {
                            try {
                                music = decryptQishuiAudio(music, data, null, null);
                            } catch (Throwable e) {
                                core.reply(msgData, "汽水解密失败：" + e.getMessage());
                                music = "";
                            }
                        }
                        if (!music.isEmpty()) {
                            String song = data.optString("song", data.optString("title"));
                            String singer = data.optString("singer");
                            String cover = data.optString("cover");
                            String link = data.optString("link", "https://www.qishui.com/share/track?track_id=" + id);
                            sendMusic(qun, song, singer, link, music, cover, "汽水", yyms, mtype, core, msgData);
                        }
                    } else {
                        core.reply(msgData, json.optString("msg"));
                    }
                }
            } else if ("波点".equals(result.type)) {
                String id = result.json.getJSONObject(index).optString("id");
                String url = musicGet("bd", "select=play&id=" + id + "&adaptive=1" + qualityParam(qun, "bd"));
                if (url != null && isApiMessage(url)) {
                    core.reply(msgData, url);
                } else if (url != null && !url.isEmpty() && !isApiMessage(url)) {
                    JSONObject json = new JSONObject(url);
                    if (json.getInt("code") == 0) {
                        JSONObject data = json.getJSONObject("data");
                        String music = data.getString("music");
                        String song = data.optString("song", data.optString("title"));
                        String singer = data.optString("singer");
                        String cover = data.optString("cover");
                        String link = data.optString("link", "https://m.kuwo.cn/newh5app/play_detail/" + id);
                        sendMusic(qun, song, singer, link, music, cover, "波点", yyms, mtype, core, msgData);
                    } else {
                        core.reply(msgData, json.optString("msg"));
                    }
                }
            } else if ("JOOX".equals(result.type)) {
                String id = result.json.getJSONObject(index).optString("id");
                // JOOX 的 id 里含 +/==，必须编码后再拼进 query
                String url = musicGet("joox", "select=play&id=" + URLEncoder.encode(id, "UTF-8") + qualityParam(qun, "joox"));
                if (url != null && isApiMessage(url)) {
                    core.reply(msgData, url);
                } else if (url != null && !url.isEmpty() && !isApiMessage(url)) {
                    JSONObject json = new JSONObject(url);
                    if (json.getInt("code") == 0) {
                        JSONObject data = json.getJSONObject("data");
                        String music = data.getString("music");
                        String song = data.optString("title", data.optString("song"));
                        String singer = data.optString("singer");
                        String cover = data.optString("cover");
                        String link = data.optString("link", "https://www.joox.com/hk/single/" + id);
                        sendMusic(qun, song, singer, link, music, cover, "JOOX", yyms, mtype, core, msgData);
                    } else {
                        core.reply(msgData, json.optString("msg"));
                    }
                }
            } else if ("哔哩哔哩".equals(result.type)) {
                String id = result.json.getJSONObject(index).optString("id");
                // 哔哩哔哩固定 audio 音质，没有档位参数
                String url = musicGet("bili", "select=play&id=" + id + "&type=audio");
                if (url != null && isApiMessage(url)) {
                    core.reply(msgData, url);
                } else if (url != null && !url.isEmpty() && !isApiMessage(url)) {
                    JSONObject json = new JSONObject(url);
                    if (json.getInt("code") == 0) {
                        JSONObject data = json.getJSONObject("data");
                        String music = data.getString("music");
                        String song = data.optString("title", data.optString("song"));
                        String singer = data.optString("singer");
                        String cover = data.optString("cover");
                        String link = data.optString("link", "https://www.bilibili.com/video/" + id);
                        sendMusic(qun, song, singer, link, music, cover, "哔哩哔哩", yyms, mtype, core, msgData);
                    } else {
                        core.reply(msgData, json.optString("msg"));
                    }
                }
            }
            searchMusicList.remove(key);
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "selectMusic error: " + e.getMessage());
        }
    }

    private void sendMusic(String qun, String song, String singer, String link, String music, String cover, String app, String type, int mtype, ColdRainCore core, MsgData msgData) {
        try {
            music = music.replace("&API=ly.aa.cab", "");
            
            if ("文件".equals(type)) {
                String filePath = QQCurrentEnv.getCurrentDir() + "下载/" + song + ".m4a";
                downloadAndSendFile(qun, music, filePath, song, singer, cover, mtype, core, msgData);
            } else if ("卡片".equals(type) || type.isEmpty()) {
                String platform = getPlatformCode(app);
                if (mtype == 2) {
                    switch (platform) {
                        case "qq": ExtraTool.qqsendTroopMusic(qun, song, singer, link, music, cover); break;
                        case "wy": ExtraTool.wysendTroopMusic(qun, song, singer, link, music, cover); break;
                        case "kg": ExtraTool.kgsendTroopMusic(qun, song, singer, link, music, cover); break;
                        // 酷我卡片发不出去，酷我/波点统一用波点卡片
                        case "kw": ExtraTool.bdsendTroopMusic(qun, song, singer, link, music, cover); break;
                        case "bd": ExtraTool.bdsendTroopMusic(qun, song, singer, link, music, cover); break;
                        case "mg": ExtraTool.mgsendTroopMusic(qun, song, singer, link, music, cover); break;
                        case "QQ": ExtraTool.qqsendTroopMusic(qun, song, singer, link, music, cover); break;
                        default: ExtraTool.qqsendTroopMusic(qun, song, singer, link, music, cover);
                    }
                } else {
                    switch (platform) {
                        case "qq": ExtraTool.qqsendFriendMusic(qun, song, singer, link, music, cover); break;
                        case "wy": ExtraTool.wysendFriendMusic(qun, song, singer, link, music, cover); break;
                        case "kg": ExtraTool.kgsendFriendMusic(qun, song, singer, link, music, cover); break;
                        case "kw": ExtraTool.bdsendFriendMusic(qun, song, singer, link, music, cover); break;
                        case "bd": ExtraTool.bdsendFriendMusic(qun, song, singer, link, music, cover); break;
                        case "mg": ExtraTool.mgsendFriendMusic(qun, song, singer, link, music, cover); break;
                        case "QQ": ExtraTool.qqsendFriendMusic(qun, song, singer, link, music, cover); break;
                        default: ExtraTool.qqsendFriendMusic(qun, song, singer, link, music, cover);
                    }
                }
            } else if ("语音".equals(type)) {
                MsgTool.sendPtt(qun, music, mtype);
            } else if ("链接".equals(type)) {
                core.reply(msgData, "[pic=" + cover + "]\n" + song + "——" + singer + "\n" + music.replace("\\/", "/"));
            } else if ("下载".equals(type)) {
                String filePath = QQCurrentEnv.getCurrentDir() + "下载/" + song + ".m4a";
                downloadAndSendFile(qun, music, filePath, song, singer, cover, mtype, core, msgData);
            } else {
                core.reply(msgData, "『" + song + "——" + singer + "』\n" + music);
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "sendMusic error: " + e.getMessage());
            core.reply(msgData, "音乐发送失败: " + e.getMessage());
        }
    }
    
    private String getPlatformCode(String app) {
        if ("QQ".equals(app) || "qq".equals(app)) return "qq";
        if ("网易".equals(app) || "wy".equals(app)) return "wy";
        if ("酷狗".equals(app) || "kg".equals(app)) return "kg";
        if ("酷我".equals(app) || "kw".equals(app)) return "kw";
        if ("汽水".equals(app) || "bd".equals(app)) return "bd";
        if ("波点".equals(app)) return "bd";
        if ("咪咕".equals(app) || "mg".equals(app)) return "mg";
        // JOOX/哔哩哔哩没有独立卡商，统一用 QQ 音乐卡片
        return "qq";
    }
    
    private void downloadAndSendFile(String qun, String url, String filePath, String song, String singer, String cover, int mtype, ColdRainCore core, MsgData msgData) {
        ModuleScope.launchIOJava("MusicMenuFeature", () -> {
                try {
                    String resultPath = HttpUtils.download(url, filePath);
                    if (resultPath != null && new java.io.File(resultPath).exists()) {
                        core.reply(msgData, "[pic=" + cover + "]\n" + song + "——" + singer + "\n\n已下载到" + resultPath);
                    } else {
                        core.reply(msgData, "下载失败");
                    }
                } catch (Throwable e) {
                    LogUtils.e("MusicMenuFeature", "downloadAndSendFile error: " + e.getMessage());
                    core.reply(msgData, "下载失败");
                }
        });
    }

    private String getMusicMode(String qun) {
        try {
            String dir = QQCurrentEnv.getCurrentDir();
            java.io.File file = new java.io.File(dir + "/data/" + qun + "点歌模式.txt");
            if (file.exists()) {
                java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file));
                String mode = reader.readLine();
                reader.close();
                return mode != null ? mode : "";
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "getMusicMode error: " + e.getMessage());
        }
        return "";
    }

    private void setMusicMode(String qun, String mode) {
        try {
            String dir = QQCurrentEnv.getCurrentDir() + "/data";
            java.io.File dataDir = new java.io.File(dir);
            if (!dataDir.exists()) dataDir.mkdirs();
            java.io.FileWriter writer = new java.io.FileWriter(dir + "/" + qun + "点歌模式.txt");
            writer.write(mode);
            writer.close();
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "setMusicMode error: " + e.getMessage());
        }
    }

    /** 音质配置文件：每个聊天一个，存各平台已设置的音质 */
    private java.io.File getQualityFile(String qun) {
        return new java.io.File(QQCurrentEnv.getCurrentDir() + "/data/" + qun + "音质.txt");
    }

    private JSONObject loadQualityConfig(String qun) {
        try {
            java.io.File file = getQualityFile(qun);
            if (!file.exists()) return new JSONObject();
            java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();
            String text = sb.toString().trim();
            return text.isEmpty() ? new JSONObject() : new JSONObject(text);
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "loadQualityConfig error: " + e.getMessage());
            return new JSONObject();
        }
    }

    private void saveQualityConfig(String qun, JSONObject config) {
        try {
            java.io.File dataDir = new java.io.File(QQCurrentEnv.getCurrentDir() + "/data");
            if (!dataDir.exists()) dataDir.mkdirs();
            java.io.FileWriter writer = new java.io.FileWriter(getQualityFile(qun));
            writer.write(config.toString());
            writer.close();
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "saveQualityConfig error: " + e.getMessage());
        }
    }

    /** 音源接口密钥：全局保存一份，请求时放进 X-API-Key 请求头 */
    private static java.io.File getMusicApiKeyFile() {
        return new java.io.File(QQCurrentEnv.getCurrentDir() + "/data/music_api_key.txt");
    }

    private static volatile String musicApiKeyCache = null;

    private static String getMusicApiKey() {
        String cached = musicApiKeyCache;
        if (cached != null) return cached;
        String key = "";
        try {
            java.io.File file = getMusicApiKeyFile();
            if (file.exists()) {
                java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.FileReader(file));
                String line = reader.readLine();
                reader.close();
                if (line != null) key = line.trim();
            }
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "getMusicApiKey error: " + e.getMessage());
        }
        musicApiKeyCache = key;
        return key;
    }

    /**
     * 请求音源接口：平台拼进路径，Key 走 X-API-Key。
     * 非 200（401 未鉴权、402 余额不足、429 限流）也把响应体读出来，
     * 让上层照样按 code/msg 提示用户，而不是一律报"搜索失败"。
     */
    private static String musicGet(String platform, String query) {
        // 没配置 Key 直接拒绝，不打接口：接口只会回"请输入 api key"，白等一次超时
        String key = getMusicApiKey();
        if (key.isEmpty()) {
            return API_KEY_MISSING;
        }
        String url = MUSIC_API + platform + (query == null || query.isEmpty() ? "" : "?" + query);
        java.net.HttpURLConnection connection = null;
        try {
            connection = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36");
            connection.setRequestProperty("X-API-Key", key);
            int code = connection.getResponseCode();
            // 401/403 说明 Key 失效：接口原文是"请输入 api key"，对用户没有指导意义，换成可照做的提示
            if (code == 401 || code == 403) {
                return API_KEY_HINT;
            }
            java.io.InputStream stream = code == java.net.HttpURLConnection.HTTP_OK
                    ? connection.getInputStream() : connection.getErrorStream();
            if (stream == null) return null;
            java.io.BufferedReader reader = new java.io.BufferedReader(
                    new java.io.InputStreamReader(stream, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                sb.append(line);
            }
            reader.close();
            String body = sb.toString();
            return body.isEmpty() ? null : body;
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "musicGet error: " + e.getMessage());
            return null;
        } finally {
            if (connection != null) connection.disconnect();
        }
    }

    /** 接口返回的非 JSON 提示（网络失败 / 未配置 / 未授权），调用方应直接展示而不是尝试解析 */
    private static boolean isApiMessage(String body) {
        return "访问网页失败".equals(body) || API_KEY_HINT.equals(body) || API_KEY_MISSING.equals(body);
    }

    /** 配置音源密钥xxxxx */
    private void setMusicApiKey(String key, ColdRainCore core, MsgData msgData) {
        try {
            quickSaveApiKey(key);
            core.reply(msgData, "音源密钥已保存");
        } catch (Throwable e) {
            LogUtils.e("MusicMenuFeature", "setMusicApiKey error: " + e.getMessage());
            core.reply(msgData, "音源密钥保存失败");
        }
    }

    /** 取已设置音质；未设置时回落平台默认（保持原有默认行为），都没有则返回空 */
    private String getQuality(String qun, String key) {
        String value = loadQualityConfig(qun).optString(key, "");
        if (!value.isEmpty()) return value;
        String def = QUALITY_DEFAULT.get(key);
        return def == null ? "" : def;
    }

    /** 拼到 play 请求上的音质参数 */
    private String qualityParam(String qun, String key) {
        // 哔哩哔哩固定 audio，没有音质档位
        if ("bili".equals(key)) return "";
        String value = getQuality(qun, key);
        if (value.isEmpty()) return "";
        // 旧配置里可能存过已下线的 QQ 试听档，忽略它，走接口默认音质
        if ("qq".equals(key) && "-1".equals(value)) return "";
        // 汽水用 quality 参数，其余音源用 type
        return ("qs".equals(key) ? "&quality=" : "&type=") + value;
    }

    /** 设置XX音质YY */
    private void setMusicQuality(String qun, String text, ColdRainCore core, MsgData msgData) {
        String rest = text.substring(2);
        int idx = rest.indexOf("音质");
        String platform = idx > 0 ? rest.substring(0, idx).trim() : "";
        String value = idx > 0 ? rest.substring(idx + 2).trim() : "";
        if (platform.isEmpty() || value.isEmpty()) {
            core.reply(msgData, "格式：设置QQ音质10\n可设置平台：QQ、网易云、酷狗、酷我、咪咕、波点、JOOX、汽水（哔哩哔哩无音质档位）");
            return;
        }
        String key = QUALITY_ALIAS.get(platform);
        if (key == null) {
            core.reply(msgData, "暂不支持该平台，可设置：QQ、网易云、酷狗、酷我、咪咕、波点、JOOX、汽水");
            return;
        }
        if ("bili".equals(key)) {
            core.reply(msgData, "哔哩哔哩固定 audio 音质，无档位可选");
            return;
        }
        LinkedHashMap<String, String> table = QUALITY_TABLE.get(key);
        if (table == null || !table.containsKey(value)) {
            core.reply(msgData, "音质值不正确\n发送\"查看" + platform + "音质列表\"查看可选音质");
            return;
        }
        JSONObject config = loadQualityConfig(qun);
        try {
            config.put(key, value);
        } catch (Throwable ignored) {
        }
        saveQualityConfig(qun, config);
        core.reply(msgData, "已将" + QUALITY_NAME.get(key) + "音质设置为 " + value + "——" + table.get(value));
    }

    /** 查看XX音质列表 */
    private void showMusicQuality(String qun, String text, ColdRainCore core, MsgData msgData) {
        String rest = text.substring(2);
        int idx = rest.indexOf("音质");
        String platform = idx > 0 ? rest.substring(0, idx).trim() : "";
        String key = QUALITY_ALIAS.get(platform);
        if (key == null) {
            core.reply(msgData, "格式：查看QQ音质列表\n可查看平台：QQ、网易云、酷狗、酷我、咪咕、波点、JOOX、汽水");
            return;
        }
        if ("bili".equals(key)) {
            core.reply(msgData, "哔哩哔哩固定 audio 音质，无档位可选");
            return;
        }
        LinkedHashMap<String, String> table = QUALITY_TABLE.get(key);
        if (table == null) return;
        String current = loadQualityConfig(qun).optString(key, "");
        StringBuilder result = new StringBuilder(QUALITY_NAME.get(key));
        result.append("音质列表（当前：");
        if (current.isEmpty()) {
            String def = QUALITY_DEFAULT.get(key);
            result.append(def == null ? "接口默认" : def + " " + table.get(def));
        } else {
            result.append(current).append(" ").append(table.get(current));
        }
        result.append("）:\n");
        for (Map.Entry<String, String> entry : table.entrySet()) {
            result.append(entry.getKey()).append("——").append(entry.getValue()).append("\n");
        }
        result.append("发送\"设置").append(QUALITY_NAME.get(key)).append("音质<音质值>\"可切换");
        core.reply(msgData, result.toString());
    }
}