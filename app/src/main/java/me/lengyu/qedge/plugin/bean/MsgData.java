package me.lengyu.qedge.plugin.bean;

import android.os.Looper;
import com.tencent.qqnt.kernel.nativeinterface.MsgElement;
import com.tencent.qqnt.kernel.nativeinterface.MsgRecord;
import com.tencent.qqnt.kernelpublic.nativeinterface.Contact;
import de.robv.android.xposed.XposedHelpers;
import me.lengyu.qedge.common.ModuleScope;
import me.lengyu.qedge.utils.ReflectUtils;
import me.lengyu.qedge.utils.qq.CookieTool;
import me.lengyu.qedge.utils.qq.ExtraTool;
import me.lengyu.qedge.utils.qq.FriendTool;
import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.LogUtils;
import me.lengyu.qedge.utils.qq.QQCurrentEnv;

import java.io.File;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * @Author 冷雨
 * @Description 消息数据
 */
public class MsgData {

    public final MsgRecord data;

    public final int type;
    public final int msgType;
    public final int subMsgType;
    public final int sendType;
    public final int sendStatus;
    public final boolean editable;
    public final String peerUin;
    public final String peerUid;
    public final String userUin;
    public final String userUid;
    public final String userName;
    public final String peerName;
    public final long time;
    public final long msgId;
    public final long msgSeq;
    public final long msgRandom;
    public final String guildId;
    public final String channelId;
    public final Contact contact;

    public String msg = "";
    public final ArrayList<String> atList = new ArrayList<>();
    public final HashMap<String, String> atMap = new HashMap<>();
    public final ArrayList<String> picList = new ArrayList<>();
    public final ArrayList<String> videoList = new ArrayList<>();
    public final ArrayList<String> pttList = new ArrayList<>();
    /** 语音条数、语音时长（秒）、语音转出来的文字（没转出来就是空） */
    public int pttCount = 0;
    public int pttDuration = 0;
    public String pttText = "";
    /** 视频条数、视频时长（秒），时长来自 fileTime */
    public int videoCount = 0;
    public int videoDuration = 0;
    /** 戳一戳条数（FaceElement 里带 pokeType/pokeFlag 的就是戳一戳） */
    public int pokeCount = 0;
    public String path = "";
    public String replySenderUin = "";
    public String replySenderUid = "";
    public long replyMsgId = 0;

    public MsgData(Object msgRecord) {
        this.data = (MsgRecord) msgRecord;

        this.type = data.chatType;
        this.msgType = data.msgType;
        this.subMsgType = data.subMsgType;
        this.sendType = data.sendType;
        this.sendStatus = data.sendStatus;
        this.editable = data.editable;
        this.peerUin = String.valueOf(data.peerUin);
        this.peerUid = data.peerUid != null ? data.peerUid : "";
        this.userUin = String.valueOf(data.senderUin);
        this.userUid = data.senderUid != null ? data.senderUid : "";
        this.userName = data.sendNickName != null ? data.sendNickName : "";
        this.peerName = data.peerName != null ? data.peerName : "";
        this.time = data.msgTime;
        this.msgId = data.msgId;
        this.msgSeq = data.msgSeq;
        this.msgRandom = data.msgRandom;
        this.guildId = data.guildId != null ? data.guildId : "";
        this.channelId = data.channelId != null ? data.channelId : "";
        this.contact = new Contact(data.chatType, data.peerUid, data.guildId);

        if (data.elements != null) {
            processElements(data.elements);
        }
        resolveMediaUrls();
    }

    public MsgData() {
        this.data = null;
        this.type = 0;
        this.msgType = 0;
        this.subMsgType = 0;
        this.sendType = 0;
        this.sendStatus = 0;
        this.editable = false;
        this.peerUin = "";
        this.peerUid = "";
        this.userUin = "";
        this.userUid = "";
        this.userName = "";
        this.peerName = "";
        this.time = 0;
        this.msgId = 0;
        this.msgSeq = 0;
        this.msgRandom = 0;
        this.guildId = "";
        this.channelId = "";
        this.contact = null;
        this.msg = "";
        this.atList.clear();
        this.atMap.clear();
        this.picList.clear();
        this.videoList.clear();
        this.pttList.clear();
        this.path = "";
    }

    public void processElements(ArrayList<MsgElement> elements) {
        StringBuilder msgBuilder = new StringBuilder();
        for (MsgElement element : elements) {
            int elementType = element.elementType;
            try {
                switch (elementType) {
                    case 1: {
                        com.tencent.qqnt.kernel.nativeinterface.TextElement textElement = element.textElement;
                        if (textElement != null) {
                            msgBuilder.append(textElement.content);
                            if (textElement.atType == 2) {
                                String atUin = "";
                                try {
                                    if (textElement.atNtUid != null && !textElement.atNtUid.isEmpty()) {
                                        atUin = FriendTool.getUinFromUid(textElement.atNtUid);
                                    }
                                    if (atUin.isEmpty()) {
                                        atUin = String.valueOf(textElement.atUid);
                                    }
                                } catch (Throwable e) {
                                    atUin = String.valueOf(textElement.atUid);
                                }
                                atList.add(atUin);
                                atMap.put(atUin, textElement.content);
                            }
                        }
                        break;
                    }
                    case 2: {
                        String rkey = type == 1 ? CookieTool.getFriendRKey() : CookieTool.getGroupRKey();
                        com.tencent.qqnt.kernel.nativeinterface.PicElement picElement = element.picElement;
                        if (picElement != null) {
                            String url = picElement.originImageUrl;
                            if (url != null && !url.isEmpty()) {
                                String fullUrl = "https://multimedia.nt.qq.com.cn" + url + (rkey != null ? rkey : "");
                                msgBuilder.append("[pic=").append(fullUrl).append("]");
                                picList.add(fullUrl);
                            }
                        }
                        break;
                    }
                    case 3: {
                        com.tencent.qqnt.kernel.nativeinterface.FileElement fileElement = element.fileElement;
                        if (fileElement != null && fileElement.filePath != null) {
                            path = fileElement.filePath;
                            pathKind = PATH_FILE;
                        }
                        break;
                    }
                    case 4: {
                        com.tencent.qqnt.kernel.nativeinterface.PttElement pttElement = element.pttElement;
                        if (pttElement != null) {
                            pttCount++;
                            if (pttElement.duration > 0) pttDuration = pttElement.duration;
                            if (pttElement.text != null && !pttElement.text.trim().isEmpty()) {
                                pttText = pttElement.text.trim();
                            }
                        }
                        if (pttElement != null && pttElement.fileName != null) {
                            String pttPath = pttElement.filePath;
                            if (pttPath != null && !pttPath.isEmpty() && new File(pttPath).exists()) {
                                path = pttPath;
                            } else {
                                path = getPttPath(pttElement.fileName);
                            }
                            if (path != null && !path.isEmpty()) {
                                pttList.add(path);
                                pathKind = PATH_PTT;
                            }
                        }
                        break;
                    }
                    case 5: {
                        com.tencent.qqnt.kernel.nativeinterface.VideoElement videoElement = element.videoElement;
                        if (videoElement != null) {
                            videoCount++;
                            if (videoElement.fileTime > 0) videoDuration = videoElement.fileTime;
                        }
                        if (videoElement != null && (videoElement.originVideoMd5 != null || videoElement.videoMd5 != null)) {
                            String videoPath = videoElement.filePath;
                            if (videoPath != null && !videoPath.isEmpty() && new File(videoPath).exists()) {
                                path = videoPath;
                            } else {
                                if (videoElement.originVideoMd5 != null && !videoElement.originVideoMd5.isEmpty()) {
                                    path = getVideoPath(videoElement.originVideoMd5);
                                } else if (videoElement.videoMd5 != null && !videoElement.videoMd5.isEmpty()) {
                                    path = getVideoPath(videoElement.videoMd5);
                                }
                            }
                            if (path != null && !path.isEmpty()) {
                                videoList.add(path);
                                pathKind = PATH_VIDEO;
                            }
                        }
                        break;
                    }
                    case 6: {
                        // 表情 / 戳一戳：戳一戳是带 pokeType / pokeFlag 的 FaceElement，其余按表情文字插入
                        com.tencent.qqnt.kernel.nativeinterface.FaceElement faceElement = element.faceElement;
                        if (faceElement == null) break;
                        if (faceElement.pokeFlag != null
                                || (faceElement.pokeType != null && faceElement.pokeType > 0)) {
                            pokeCount++;
                        } else if (faceElement.faceText != null && !faceElement.faceText.trim().isEmpty()) {
                            // 保持元素顺序，紧接着前面的文字插入
                            msgBuilder.append("[Emoji]").append(faceElement.faceText.trim());
                        }
                        break;
                    }
                    case 7: {
                        com.tencent.qqnt.kernel.nativeinterface.ReplyElement replyElement = element.replyElement;
                        if (replyElement != null) {
                            replyMsgId = replyElement.replayMsgId;
                            if (replyElement.senderUidStr != null && !replyElement.senderUidStr.isEmpty()) {
                                replySenderUid = replyElement.senderUidStr;
                                try {
                                    String uin = FriendTool.getUinFromUid(replyElement.senderUidStr);
                                    if (uin != null && !uin.isEmpty()) {
                                        replySenderUin = uin;
                                    }
                                } catch (Throwable ignored) {
                                    if (replyElement.senderUid != null) {
                                        replySenderUin = String.valueOf(replyElement.senderUid);
                                    }
                                }
                            } else if (replyElement.senderUid != null) {
                                replySenderUin = String.valueOf(replyElement.senderUid);
                            }
                        }
                        break;
                    }
                    case 10: {
                        com.tencent.qqnt.kernel.nativeinterface.ArkElement arkElement = element.arkElement;
                        if (arkElement != null && arkElement.bytesData != null) {
                            msgBuilder.append(arkElement.bytesData);
                        }
                        break;
                    }
                    case 11: {
                        // 商城表情（大表情）：拼出表情图 URL，尺寸取 supportSize 里最大的一档
                        com.tencent.qqnt.kernel.nativeinterface.MarketFaceElement marketFaceElement = element.marketFaceElement;
                        if (marketFaceElement != null && marketFaceElement.emojiId != null && !marketFaceElement.emojiId.isEmpty()) {
                            String emojiId = marketFaceElement.emojiId;
                            int width = marketFaceElement.imageWidth;
                            int height = marketFaceElement.imageHeight;
                            ArrayList<com.tencent.qqnt.kernel.nativeinterface.MarketFaceSupportSize> supportSizes = marketFaceElement.supportSize;
                            if (supportSizes != null && !supportSizes.isEmpty()) {
                                for (com.tencent.qqnt.kernel.nativeinterface.MarketFaceSupportSize size : supportSizes) {
                                    if (size == null || size.width <= 0 || size.height <= 0) continue;
                                    if ((long) size.width * size.height > (long) width * height) {
                                        width = size.width;
                                        height = size.height;
                                    }
                                }
                            }
                            if (width > 0 && height > 0) {
                                // 路径规则：item/<emojiId 前2位>/<emojiId>/<宽>x<高>.png
                                String url = "https://i.gtimg.cn/club/item/parcel/item/"
                                        + emojiId.substring(0, 2) + "/" + emojiId + "/" + width + "x" + height + ".png";
                                msgBuilder.append("[pic=").append(url).append("]");
                                picList.add(url);
                            }
                            // mediaType=1 的商城表情带音效（如[早]），音频固定为 ring.mp3，同样加入 pttList
                            if (marketFaceElement.mediaType == 1) {
                                // 与普通语音保持一致：计数 +1，只看 pttCount 的消费方才能识别到
                                pttCount++;
                                pttList.add("https://gxh.vip.qq.com/club/item/parcel/item/"
                                        + emojiId.substring(0, 2) + "/" + emojiId + "/ring.mp3?max_age=31536000");
                            }
                        }
                        break;
                    }
                    case 49: {
                        // 泡泡消息是 QQ 专属，TIM 没有 FilterMsgElement 字段，直接跳过解析
                        if (!HostInfo.INSTANCE.isQQ()) break;
                        // 富媒体 / 泡泡视频 (FilterMsgElement, busiType=1 且 subBusiType=1 就是泡泡视频,其他也是 Filter 视频,都加到 videoList 让它可保存)
                        com.tencent.qqnt.kernel.nativeinterface.FilterMsgElement filterMsgElement = element.filterMsgElement;
                        if (filterMsgElement != null) {
                            videoCount++;
                            if (filterMsgElement.fileTime > 0) videoDuration = filterMsgElement.fileTime;
                            if (filterMsgElement.videoMd5 != null && !filterMsgElement.videoMd5.isEmpty()) {
                                String fp = filterMsgElement.filePath;
                                if (fp != null && !fp.isEmpty() && new File(fp).exists()) {
                                    path = fp;
                                } else {
                                    path = getVideoPath(filterMsgElement.videoMd5);
                                }
                                if (path != null && !path.isEmpty()) {
                                    videoList.add(path);
                                    pathKind = PATH_VIDEO;
                                }
                            }
                        }
                        break;
                    }
                }
            } catch (Throwable e) {
                LogUtils.e(e);
            }
        }
        msg = msgBuilder.toString();
    }

    /** path 由哪类元素产生，决定用哪条链路换在线链接 */
    private static final int PATH_NONE = 0;
    private static final int PATH_FILE = 1;
    private static final int PATH_PTT = 2;
    private static final int PATH_VIDEO = 3;
    private static final String FILE_PREFIX = "file://";
    private int pathKind = PATH_NONE;
    private String videoUrl;
    private boolean videoUrlResolved;
    private String pttUrl;
    private boolean pttUrlResolved;
    private String fileUrl;
    private boolean fileUrlResolved;

    /** 去掉 file:// 前缀得到本地绝对路径；http(s) 链接原样返回 */
    public static String toLocalPath(String p) {
        return p != null && p.startsWith(FILE_PREFIX) ? p.substring(FILE_PREFIX.length()) : p;
    }

    private static boolean isHttp(String s) {
        return s != null && (s.startsWith("http://") || s.startsWith("https://"));
    }

    private static String toFileUrl(String localPath) {
        return localPath == null || localPath.isEmpty() ? "" : FILE_PREFIX + localPath;
    }

    /**
     * 视频/语音/文件优先换成在线链接，拿不到时退回 file:// + 本地绝对路径。
     * 换链接要请求服务器（视频最长等 8 秒），主线程上不能阻塞，改为后台补全。
     */
    private void resolveMediaUrls() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            ModuleScope.INSTANCE.launchIOJava("MsgData", this::resolveMediaUrlsSync);
        } else {
            resolveMediaUrlsSync();
        }
    }

    private void resolveMediaUrlsSync() {
        try {
            for (int i = 0; i < videoList.size(); i++) {
                String v = videoList.get(i);
                if (isHttp(v)) continue;
                String url = resolveVideoUrl();
                videoList.set(i, url != null ? url : toFileUrl(toLocalPath(v)));
            }
            for (int i = 0; i < pttList.size(); i++) {
                String v = pttList.get(i);
                if (isHttp(v)) continue;
                String url = resolvePttUrl();
                pttList.set(i, url != null ? url : toFileUrl(toLocalPath(v)));
            }
            if (pathKind != PATH_NONE && !isHttp(path)) {
                String url = pathKind == PATH_FILE ? resolveFileUrl()
                        : pathKind == PATH_PTT ? resolvePttUrl() : resolveVideoUrl();
                path = url != null ? url : toFileUrl(path);
            }
        } catch (Throwable e) {
            LogUtils.e(e);
        }
    }

    /** 视频在线播放地址（含 FilterMsg 泡泡视频），同步等待，失败返回 null，结果缓存 */
    public String resolveVideoUrl() {
        if (videoUrlResolved) return videoUrl;
        videoUrlResolved = true;
        videoUrl = requestVideoPlayUrl();
        return videoUrl;
    }

    /** 语音在线播放地址（走 PttCenterSvr），同步等待，失败返回 null，结果缓存 */
    public String resolvePttUrl() {
        if (pttUrlResolved) return pttUrl;
        pttUrlResolved = true;
        try {
            com.tencent.qqnt.kernel.nativeinterface.PttElement pttElement = firstElementByType(4) == null ? null
                    : firstElementByType(4).pttElement;
            if (pttElement == null) return null;
            // chatType==1 为好友(c2c)，其余按群处理
            pttUrl = type == 1
                    ? ExtraTool.getFriendPttUrl(peerUid, pttElement.md5HexStr, pttElement.fileUuid, pttElement.fileName, pttElement.filePath, time)
                    : ExtraTool.getGroupPttUrl(pttElement.md5HexStr, pttElement.fileUuid, pttElement.fileName, pttElement.fileSize, pttElement.filePath, time);
        } catch (Throwable e) {
            LogUtils.e(e);
        }
        return pttUrl;
    }

    /** 文件下载链接，群文件走 0x6d6_2，私聊文件走 0xe37_1200，同步等待，失败返回 null，结果缓存 */
    public String resolveFileUrl() {
        if (fileUrlResolved) return fileUrl;
        fileUrlResolved = true;
        try {
            MsgElement element = firstElementByType(3);
            if (element == null || element.fileElement == null) return null;
            com.tencent.qqnt.kernel.nativeinterface.FileElement fileElement = element.fileElement;
            if (fileElement.fileUuid == null || fileElement.fileUuid.isEmpty()) return null;
            if (type == 2) {
                long groupCode = toLong(peerUin);
                fileUrl = groupCode <= 0 ? null : ExtraTool.getGroupFileUrl(groupCode, fileElement.fileUuid, fileElement.fileName);
            } else {
                fileUrl = ExtraTool.getC2CFileUrl(fileElement.fileUuid, fileElement.fileSubId);
            }
        } catch (Throwable e) {
            LogUtils.e(e);
        }
        return fileUrl;
    }

    private MsgElement firstElementByType(int elementType) {
        if (data == null || data.elements == null) return null;
        for (MsgElement element : data.elements) {
            if (element != null && element.elementType == elementType) return element;
        }
        return null;
    }

    private static long toLong(String s) {
        try {
            return Long.parseLong(s);
        } catch (Throwable e) {
            return 0;
        }
    }

    private static Object getFilterMsgElement(MsgElement element) {
        try {
            return element.getClass().getField("filterMsgElement").get(element);
        } catch (Throwable e) {
            return null;
        }
    }

    /**
     * 同步等待视频在线播放地址，失败/超时返回 null。
     * 回调代理必须由宿主 ClassLoader 定义，模块自己的实现类宿主 JNI 认不出，
     * 异步回调阶段会在 native 层直接崩溃。
     */
    private String requestVideoPlayUrl() {
        try {
            Object richMediaService = QQCurrentEnv.getRichMediaService();
            if (richMediaService == null || contact == null || data == null || data.elements == null) return null;
            Long elementId = null;
            for (MsgElement element : data.elements) {
                if (element.videoElement != null) {
                    elementId = element.elementId;
                } else if (getFilterMsgElement(element) != null) {
                    elementId = element.elementId;
                }
                if (elementId != null) break;
            }
            if (elementId == null) return null;

            ClassLoader hostCL = richMediaService.getClass().getClassLoader();
            Class<?> codecClass = XposedHelpers.findClass("com.tencent.qqnt.kernel.nativeinterface.VideoCodecFormatType", hostCL);
            Class<?> rmParamsClass = XposedHelpers.findClass("com.tencent.qqnt.kernel.nativeinterface.RMReqExParams", hostCL);
            Class<?> callbackClass = XposedHelpers.findClass("com.tencent.qqnt.kernel.nativeinterface.IVideoPlayUrlCallback", hostCL);
            Object codecH264 = null;
            for (Object c : codecClass.getEnumConstants()) {
                if (c instanceof Enum && ((Enum<?>) c).name().equals("KCODECFORMATH264")) {
                    codecH264 = c;
                    break;
                }
            }
            if (codecH264 == null) codecH264 = codecClass.getEnumConstants()[0];
            Object rMReqExParams = XposedHelpers.newInstance(rmParamsClass, new Class<?>[]{Integer.TYPE, Integer.TYPE}, 1, 0);

            CountDownLatch latch = new CountDownLatch(1);
            String[] url = new String[1];
            Object callback = Proxy.newProxyInstance(hostCL, new Class<?>[]{callbackClass}, (proxy, m, args) -> {
                if (m.getName().equals("onResult")) {
                    int code = args != null && args.length > 0 && args[0] instanceof Integer ? (Integer) args[0] : -1;
                    if (code == 0) url[0] = extractVideoUrl(args != null && args.length > 2 ? args[2] : null);
                    latch.countDown();
                }
                return null;
            });
            XposedHelpers.findMethodExact(richMediaService.getClass(), "getVideoPlayUrlV2",
                            contact.getClass(), Long.TYPE, Long.TYPE, codecClass, rmParamsClass, callbackClass)
                    .invoke(richMediaService, contact, msgId, elementId, codecH264, rMReqExParams, callback);
            latch.await(8, TimeUnit.SECONDS);
            return url[0];
        } catch (Throwable e) {
            LogUtils.e(e);
            return null;
        }
    }

    private static String extractVideoUrl(Object result) {
        if (result == null) return null;
        for (String field : new String[]{"domainUrl", "v4IpUrl", "v6IpUrl"}) {
            try {
                Object list = ReflectUtils.getFieldValue(result, field);
                if (!(list instanceof ArrayList)) continue;
                ArrayList<?> items = (ArrayList<?>) list;
                if (items.isEmpty()) continue;
                String url = (String) ReflectUtils.getFieldValue(items.get(0), "url");
                if (url != null && !url.isEmpty()) return url;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }
    
    public MsgData clone() {
        return new MsgData(this);
    }

    public String getVideoPath(String videoMd5) {
        String path = QQCurrentEnv.getHostPath() + "Tencent/MobileQQ/shortvideo/" + videoMd5 + "/" + videoMd5 + ".mp4";
        return path;
    }

    public String getPttPath(String path) {
        String pttPath = QQCurrentEnv.getHostPath() + "Tencent/MobileQQ/" + QQCurrentEnv.getCurrentUin() + "/ptt/" + path;
        return pttPath;
    }

    public String toString() {
        StringBuilder sb = new StringBuilder();
        sb.append("MsgData{");
        sb.append("type=").append(type);
        sb.append(", msgType=").append(msgType);
        sb.append(", subMsgType=").append(subMsgType);
        sb.append(", sendType=").append(sendType);
        sb.append(", sendStatus=").append(sendStatus);
        sb.append(", editable=").append(editable);
        sb.append(", peerUin='").append(peerUin).append("'");
        sb.append(", peerUid='").append(peerUid).append("'");
        sb.append(", userUin='").append(userUin).append("'");
        sb.append(", userUid='").append(userUid).append("'");
        sb.append(", userName='").append(userName).append("'");
        sb.append(", peerName='").append(peerName).append("'");
        sb.append(", time=").append(time);
        sb.append(", msgId=").append(msgId);
        sb.append(", msgSeq=").append(msgSeq);
        sb.append(", msgRandom=").append(msgRandom);
        sb.append(", guildId='").append(guildId).append("'");
        sb.append(", channelId='").append(channelId).append("'");
        sb.append(", contact=").append(contact);
        sb.append(", msg='").append(msg).append("'");
        sb.append(", atList=").append(atList);
        sb.append(", atMap=").append(atMap);
        sb.append(", picList=").append(picList);
        sb.append(", videoList=").append(videoList);
        sb.append(", pttList=").append(pttList);
        sb.append(", path='").append(path).append("'");
        sb.append(", data='").append(data).append("'");
        sb.append("}");
        return sb.toString();
    }

    public String toMainString() {
        StringBuilder sb = new StringBuilder();
        sb.append("MsgData{");
        sb.append("type=").append(type);
        sb.append(", msgType=").append(msgType);
        sb.append(", subMsgType=").append(subMsgType);
        sb.append(", sendType=").append(sendType);
        sb.append(", sendStatus=").append(sendStatus);
        sb.append(", editable=").append(editable);
        sb.append(", peerUin='").append(peerUin).append("'");
        sb.append(", peerUid='").append(peerUid).append("'");
        sb.append(", userUin='").append(userUin).append("'");
        sb.append(", userUid='").append(userUid).append("'");
        sb.append(", userName='").append(userName).append("'");
        sb.append(", peerName='").append(peerName).append("'");
        sb.append(", time=").append(time);
        sb.append(", msgId=").append(msgId);
        sb.append(", msgSeq=").append(msgSeq);
        sb.append(", msgRandom=").append(msgRandom);
        sb.append(", guildId='").append(guildId).append("'");
        sb.append(", channelId='").append(channelId).append("'");
        sb.append(", contact=").append(contact);
        sb.append(", msg='").append(msg).append("'");
        sb.append(", atList=").append(atList);
        sb.append(", atMap=").append(atMap);
        sb.append(", picList=").append(picList);
        sb.append(", videoList=").append(videoList);
        sb.append(", pttList=").append(pttList);
        sb.append(", path='").append(path).append("'");
        sb.append("}");
        return sb.toString();
    }

}