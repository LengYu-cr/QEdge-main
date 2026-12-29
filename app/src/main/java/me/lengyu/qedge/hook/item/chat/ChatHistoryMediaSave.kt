package me.lengyu.qedge.hook.item.chat

import com.tencent.qqnt.kernel.nativeinterface.MsgElement
import com.tencent.qqnt.kernel.nativeinterface.MsgRecord
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.plugin.bean.MsgData
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.HttpUtils
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.qq.ExtraTool
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import java.io.File
import java.lang.reflect.Proxy
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * @Author 冷雨
 * @Description 接管聊天记录「保存媒体」。
 *
 * QQ 的保存入口是 ChatHistoryMultiActionApiImpl.saveMedia(Activity, List<MsgRecord>)，
 * 里面会走相册/QQ 自己的保存流程。这里在方法体前拦截并 return，改成自己下载保存。
 *
 * 本地文件大概率还没下载，所以全部走「拿链接 → 下载」的方式（与 RepeatMsg 的长按菜单一致）：
 * - 图片：MsgData.picList（originImageUrl + rkey）
 * - 视频：RichMediaService.getVideoPlayUrlV2 异步取播放地址
 * - 语音：ExtraTool.getFriendPttUrl / getGroupPttUrl
 * - 文件：ExtraTool.getGroupFileUrl / getC2CFileUrl
 *
 * 保存目录：Download/QQ/（TIM 为 Download/TIM/）。
 * 命名：图片/视频/语音 = 时间 + 扩展名；文件 = 原文件名。重名自动加序号。
 */
@HookItemAnnotation(
    value = "聊天记录媒体另存",
    category = "item",
    tag = "聊天记录媒体另存",
    desc = "接管聊天记录「保存媒体」，通过链接下载并按时间命名保存到 Download/QQ（TIM 为 Download/TIM）",
    process = "Main"
)
object ChatHistoryMediaSave : BaseSwitchHookItem() {

    private const val TAG = "ChatHistoryMediaSave"
    private const val IMPL_CLASS = "com.tencent.qqnt.chathistory.api.impl.ChatHistoryMultiActionApiImpl"
    private const val KEY_ENABLE = "chat_history_media_save"

    /** 长按分享面板里「保存到手机/相册」的 action id，QQ 里对应 i2 == 39 的分支 */
    private const val ACTION_SAVE_TO_ALBUM = 39
    private const val SHARE_SHEET_CLASS =
        "com.tencent.qqnt.aio.helper.multiselect.NtAIOShareActionSheet"

    /** 视频地址是异步回调，最多等这么久 */
    private const val VIDEO_URL_TIMEOUT_SEC = 10L

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ || HostInfo.isTIM

    override fun onHook() {
        try {
            val cl = ReflectUtils.hostClassLoader ?: return
            val implClass = Class.forName(IMPL_CLASS, false, cl)
            val saveMedia = implClass.declaredMethods.firstOrNull {
                it.name == "saveMedia" &&
                    it.parameterTypes.size == 2 &&
                    it.parameterTypes[0] == android.app.Activity::class.java &&
                    it.parameterTypes[1] == List::class.java
            } ?: run {
                LogUtils.e(TAG, "saveMedia(Activity, List) 未找到")
                return
            }
            saveMedia.hookBefore { param ->
                if (!isEnabled()) return@hookBefore
                val list = param.args.getOrNull(1) as? List<*> ?: return@hookBefore
                val records = list.filterIsInstance<MsgRecord>()
                if (records.isEmpty()) return@hookBefore
                // 跳过 QQ 自己的保存流程，由我们自己下载
                param.result = null
                ModuleScope.launchIOJava(TAG) { saveAll(records) }
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hook saveMedia error: ${e.message}")
        }
        hookShareSheetSave()
    }

    /**
     * 长按消息的分享面板（NtAIOShareActionSheet）里点「保存」时，
     * 宿主只允许图片/视频，其他类型会弹「仅支持图片视频保存到相册」。
     * 这里把点击整体截下来，改成我们自己下载保存（语音/文件也能存）。
     */
    private fun hookShareSheetSave() {
        try {
            val cl = ReflectUtils.hostClassLoader ?: return
            val sheetClass = Class.forName(SHARE_SHEET_CLASS, false, cl)
            val onItemClick = sheetClass.declaredMethods.firstOrNull {
                it.name == "onItemClick" && it.parameterTypes.size == 2
            } ?: run {
                LogUtils.e(TAG, "onItemClick 未找到")
                return
            }
            onItemClick.hookBefore { param ->
                if (!isEnabled()) return@hookBefore
                val item = param.args.getOrNull(0) ?: return@hookBefore
                val action = (ReflectUtils.getFieldValue(item, "action") as? Number)?.toInt()
                    ?: return@hookBefore
                if (action != ACTION_SAVE_TO_ALBUM) return@hookBefore
                val records = collectRecords(param.thisObject)
                if (records.isEmpty()) return@hookBefore
                // 跳过宿主原本的保存分支，避免「仅支持图片视频保存到相册」提示
                param.result = null
                ModuleScope.launchIOJava(TAG) { saveAll(records) }
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookShareSheetSave error: ${e.message}")
        }
    }

    /**
     * 分享面板里的消息是 AIOMsgItem，需要转成 MsgRecord。
     * 字段名可能混淆，这里遍历字段找「元素带 getMsgRecord()」的 List。
     */
    private fun collectRecords(sheet: Any): List<MsgRecord> {
        var cls: Class<*>? = sheet.javaClass
        while (cls != null) {
            for (field in cls.declaredFields) {
                if (!List::class.java.isAssignableFrom(field.type)) continue
                val list = runCatching {
                    field.isAccessible = true
                    field.get(sheet) as? List<*>
                }.getOrNull() ?: continue
                if (list.isEmpty()) continue
                val first = list.firstOrNull() ?: continue
                if (first is MsgRecord) return list.filterIsInstance<MsgRecord>()
                val getter = runCatching { first.javaClass.getMethod("getMsgRecord") }.getOrNull()
                    ?: continue
                val records = list.mapNotNull {
                    runCatching { getter.invoke(it) as? MsgRecord }.getOrNull()
                }
                if (records.isNotEmpty()) return records
            }
            cls = cls.superclass
        }
        return emptyList()
    }

    // ====================================== 保存实现 ======================================

    private fun saveAll(records: List<MsgRecord>) {
        val dir = targetDir()
        if (!dir.exists() && !dir.mkdirs()) {
            Toasts.toast("保存失败：无法创建 ${dir.absolutePath}")
            return
        }
        var saved = 0
        var failed = 0
        Toasts.toast("开始保存 ${records.size} 个文件")
        fun download(url: String?, ext: String, rawName: String? = null) {
            // 拿不到链接（服务器未返回/素材过期）也算一次失败，方便提示
            if (url.isNullOrEmpty()) {
                failed++
                return
            }
            val dest = uniqueFile(dir, rawName ?: timeName(ext))
            val ok = runCatching { HttpUtils.downloadSync(url, dest.absolutePath) }.getOrDefault(false) &&
                dest.length() > 0
            if (ok) saved++ else {
                failed++
                runCatching { dest.delete() }
            }
        }

        for (record in records) {
            val data = runCatching { MsgData(record) }.getOrNull() ?: continue

            // 图片：MsgData 已经拼好了 originImageUrl + rkey 的直链
            for (url in data.picList) {
                download(url, extOfUrl(url, "jpg"))
            }

            val elements = record.elements ?: continue
            for (element in elements) {
                // 视频：先异步拿在线播放地址，再下载
                if (element.videoElement != null) {
                    val url = runCatching { fetchVideoUrl(data, element) }.getOrNull()
                    download(url, "mp4")
                }
                // 语音
                val ptt = element.pttElement
                if (ptt != null) {
                    val url = runCatching {
                        if (data.type == 1) {
                            ExtraTool.getFriendPttUrl(
                                data.peerUid, ptt.md5HexStr, ptt.fileUuid,
                                ptt.fileName, ptt.filePath, data.time
                            )
                        } else {
                            ExtraTool.getGroupPttUrl(
                                ptt.md5HexStr, ptt.fileUuid, ptt.fileName,
                                ptt.fileSize, ptt.filePath, data.time
                            )
                        }
                    }.getOrNull()
                    download(url, "amr")
                }
                // 文件：文件名沿用 fileElement.fileName
                val fileElement = element.fileElement
                if (fileElement != null) {
                    val uuid = fileElement.fileUuid
                    val url = if (uuid.isNullOrEmpty()) null else runCatching {
                        if (data.type == 2) {
                            val groupCode = data.peerUin.toLongOrNull() ?: 0L
                            if (groupCode <= 0) "" else ExtraTool.getGroupFileUrl(groupCode, uuid, fileElement.fileName)
                        } else {
                            ExtraTool.getC2CFileUrl(uuid, fileElement.fileSubId)
                        }
                    }.getOrNull()
                    val name = fileElement.fileName?.takeIf { it.isNotBlank() }
                    download(url, extOfUrl(name ?: url ?: "", "bin"), name?.let { sanitize(it) })
                }
            }
        }

        val label = if (HostInfo.isTIM) "Download/TIM" else "Download/QQ"
        Toasts.toast(
            when {
                saved == 0 && failed == 0 -> "没有可保存的媒体"
                failed == 0 -> "已保存 $saved 个到 $label"
                saved == 0 -> "保存失败（$failed 个），请确认已连接网络"
                else -> "已保存 $saved 个，失败 $failed 个"
            }
        )
    }

    /**
     * 视频在线播放地址：与 RepeatMsg 的「复制链接」逻辑一致。
     * 回调必须用宿主 ClassLoader 生成代理，否则内核 JNI 识别不了模块自己的类会直接崩。
     */
    private fun fetchVideoUrl(data: MsgData, element: MsgElement): String? {
        val service = QQCurrentEnv.getRichMediaService() ?: return null
        val contact = data.contact ?: return null
        val elementId = element.elementId
        val hostCL = service.javaClass.classLoader

        val codecClass = XposedHelpers.findClass(
            "com.tencent.qqnt.kernel.nativeinterface.VideoCodecFormatType", hostCL
        )
        val paramsClass = XposedHelpers.findClass(
            "com.tencent.qqnt.kernel.nativeinterface.RMReqExParams", hostCL
        )
        val callbackClass = XposedHelpers.findClass(
            "com.tencent.qqnt.kernel.nativeinterface.IVideoPlayUrlCallback", hostCL
        )
        val codecH264 = codecClass.enumConstants?.firstOrNull {
            (it as? Enum<*>)?.name == "KCODECFORMATH264"
        } ?: codecClass.enumConstants?.firstOrNull() ?: return null
        val params = XposedHelpers.newInstance(
            paramsClass, arrayOf<Class<*>>(Integer.TYPE, Integer.TYPE), 1, 0
        )

        val latch = CountDownLatch(1)
        val holder = arrayOfNulls<String>(1)
        val callback = Proxy.newProxyInstance(hostCL, arrayOf(callbackClass)) { _, m, args ->
            if (m.name == "onResult") {
                try {
                    val code = (args?.getOrNull(0) as? Int) ?: -1
                    if (code == 0) holder[0] = extractVideoUrl(args?.getOrNull(2))
                } catch (e: Throwable) {
                    LogUtils.e(TAG, "video onResult error: ${e.message}")
                } finally {
                    latch.countDown()
                }
            }
            null
        }

        val method = XposedHelpers.findMethodExact(
            service.javaClass, "getVideoPlayUrlV2",
            contact.javaClass, java.lang.Long.TYPE, java.lang.Long.TYPE,
            codecClass, paramsClass, callbackClass
        )
        method.invoke(service, contact, data.msgId, elementId, codecH264, params, callback)
        latch.await(VIDEO_URL_TIMEOUT_SEC, TimeUnit.SECONDS)
        return holder[0]
    }

    private fun extractVideoUrl(result: Any?): String? {
        if (result == null) return null
        try {
            for (field in arrayOf("domainUrl", "v4IpUrl", "v6IpUrl")) {
                val list = ReflectUtils.getFieldValue(result, field) as? List<*> ?: continue
                val first = list.firstOrNull() ?: continue
                val url = ReflectUtils.getFieldValue(first, "url") as? String
                if (!url.isNullOrEmpty()) return url
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "extractVideoUrl error: ${e.message}")
        }
        return null
    }

    // ====================================== 工具 ======================================

    private fun targetDir(): File =
        File(QQCurrentEnv.getLocalPath(), if (HostInfo.isTIM) "Download/TIM" else "Download/QQ")

    /** 图片/视频/语音：yyyyMMdd_HHmmss_SSS.ext */
    private fun timeName(ext: String): String {
        val ts = SimpleDateFormat("yyyyMMdd_HHmmss_SSS", Locale.getDefault()).format(Date())
        return "$ts.$ext"
    }

    private fun extOfUrl(path: String, default: String): String {
        val clean = path.substringBefore('?')
        val dot = clean.lastIndexOf('.')
        if (dot < 0 || dot == clean.length - 1) return default
        val ext = clean.substring(dot + 1).lowercase(Locale.ROOT)
        return if (ext.length in 1..5 && ext.all { it.isLetterOrDigit() }) ext else default
    }

    /** 去掉文件名里的非法字符，避免写文件失败 */
    private fun sanitize(name: String): String {
        val cleaned = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
        return cleaned.ifEmpty { "unnamed" }
    }

    /** 目录内重名时追加 (1)、(2)… */
    private fun uniqueFile(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (target.exists()) {
            target = File(dir, "$base ($index)$ext")
            index++
        }
        return target
    }
}
