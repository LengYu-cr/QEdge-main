package me.lengyu.qedge.hook.item

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.view.View
import android.widget.ImageView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.R
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.lifecycle.Parasitics
import me.lengyu.qedge.ui.components.dialogs.RepeatMsgAction
import me.lengyu.qedge.ui.components.dialogs.RepeatMsgActionDialog
import me.lengyu.qedge.ui.components.dialogs.showVideoParseSheet
import me.lengyu.qedge.ui.components.dialogs.RawTextDialog
import me.lengyu.qedge.utils.HookUtils
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.reflect.ClassUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.plugin.bean.MsgData
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.utils.qq.ExtraTool
import me.lengyu.qedge.utils.qq.MsgTool
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.utils.qq.VideoParseTool
import com.tencent.qqnt.kernel.nativeinterface.MsgElement
import com.tencent.qqnt.kernel.nativeinterface.MsgRecord
import com.tencent.qqnt.kernelpublic.nativeinterface.Contact
import java.io.File
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.ArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
/**
 * @Author 冷雨
 * @Description 消息复读
 */
@HookItemAnnotation(value = "消息复读", category = "item", tag = "消息复读", desc = "在消息旁显示复读按钮，点击快速复读消息")
class RepeatMsg : BaseSwitchHookItem() {

    companion object {
        private const val TAG = "RepeatMsg"
        private const val SP_KEY = "repeat_msg"
        private const val ICON_SP_KEY = "repeat_msg_icon"
        // setTag(int, Object) 的 key 必须是本应用资源 id，否则会抛
        // "The key must be an application-specific resource id."
        private val ICON_TAG_KEY = R.id.repeat_icon_tag

        /** 自定义图标路径/修改时间的校验间隔：高频回调里不每次都碰文件系统 */
        private const val ICON_CHECK_INTERVAL_MS = 1000L

        @Volatile
        private var cachedTargetMethod: Method? = null
        @Volatile
        private var hasSearched = false

        /** 按 Class 缓存 kotlin.Lazy 字段，避免每次气泡更新都扫全部字段 */
        private val lazyFieldCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Any>()
        private val FIELD_NOT_FOUND = Any()

        // 自定义图标按 路径+修改时间 缓存：换图时文件被原地覆盖（路径不变），靠 lastModified 失效
        @Volatile
        private var cachedIconKey: String? = null
        @Volatile
        private var cachedIconBitmap: Bitmap? = null
        @Volatile
        private var lastIconCheckMs = 0L

        /**
         * 读取用户在首页选择的自定义图标（路径存 ModuleConfig）。
         * 未设置、文件不存在或解码失败均返回 null，回退到默认图标。
         * 大图按 256px 采样解码，避免整张照片解进内存（按钮只有几十 dp）。
         *
         * 路径与 lastModified 的校验按 [ICON_CHECK_INTERVAL_MS] 节流，避免每个气泡都做文件 IO。
         */
        fun loadCustomIcon(): Bitmap? {
            val now = SystemClock.elapsedRealtime()
            if (now - lastIconCheckMs < ICON_CHECK_INTERVAL_MS) return cachedIconBitmap
            lastIconCheckMs = now

            val path = ModuleConfig.getString(ICON_SP_KEY, "")
            if (path.isEmpty()) {
                cachedIconKey = null
                cachedIconBitmap = null
                return null
            }

            val file = java.io.File(path)
            if (!file.exists()) return null
            val key = "$path:${file.lastModified()}"
            if (key == cachedIconKey) return cachedIconBitmap

            val bitmap = try {
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                var sample = 1
                while (bounds.outWidth / sample > 256 || bounds.outHeight / sample > 256) {
                    sample *= 2
                }
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
            } catch (_: Throwable) {
                null
            }
            cachedIconKey = key
            cachedIconBitmap = bitmap
            return bitmap
        }

        /** 按 Class 取得缓存中的 kotlin.Lazy 字段，找不到返回 null（负结果同样缓存） */
        internal fun getLazyField(clazz: Class<*>): java.lang.reflect.Field? {
            val cached = lazyFieldCache[clazz]
            if (cached != null) return if (cached === FIELD_NOT_FOUND) null else cached as java.lang.reflect.Field

            val found = clazz.declaredFields.firstOrNull { it.type.name == "kotlin.Lazy" }
                ?.apply { isAccessible = true }
            lazyFieldCache[clazz] = found ?: FIELD_NOT_FOUND
            return found
        }

        /** 反射方法缓存：Lazy.getValue / AIOMsgItem.getMsgRecord 每个宿主类只解析一次 */
        private val lazyValueMethodCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Any>()
        private val msgRecordMethodCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Any>()

        /** 缓存方法查找结果（含“没找到”），高频回调里只剩一次哈希查表 */
        private fun resolveMethod(
            clazz: Class<*>,
            cache: java.util.concurrent.ConcurrentHashMap<Class<*>, Any>,
            name: String
        ): Method? {
            var cached = cache[clazz]
            if (cached == null) {
                cached = ClassUtils.findMethodOrNull(clazz, name, null) ?: FIELD_NOT_FOUND
                cache[clazz] = cached
            }
            return if (cached === FIELD_NOT_FOUND) null else cached as Method
        }

        /** 调用宿主无参方法：找不到或调用失败都返回 null */
        private fun invokeNoArg(
            target: Any,
            cache: java.util.concurrent.ConcurrentHashMap<Class<*>, Any>,
            name: String
        ): Any? {
            val method = resolveMethod(target.javaClass, cache, name) ?: return null
            return try {
                method.invoke(target)
            } catch (e: Throwable) {
                LogUtils.e(TAG, "invoke $name failed: ${e.message}")
                null
            }
        }

        /** 复读按钮上一次绑定的内容，用于跳过列表刷新带来的重复回调 */
        private class RepeatTag(
            val record: MsgRecord,
            val icon: android.graphics.drawable.Drawable?,
            val customIcon: Bitmap?
        )

        fun isEnabled(): Boolean {
            return ModuleConfig.getBoolean(SP_KEY, false)
        }

        @Synchronized
        private fun getTargetMethod(hostCL: ClassLoader): Method? {
            cachedTargetMethod?.let { return it }
            if (hasSearched) return null
            hasSearched = true

            return try {
                val componentClass = XposedHelpers.findClass(
                    "com.tencent.mobileqq.aio.msglist.holder.component.msgfollow.AIOMsgFollowComponent",
                    hostCL
                )
                val method = componentClass.declaredMethods.firstOrNull { m ->
                    m.parameterCount == 3 &&
                    m.returnType == Void.TYPE &&
                    m.parameterTypes[0] == Int::class.java &&
                    List::class.java.isAssignableFrom(m.parameterTypes[2])
                }?.also { it.isAccessible = true }

                cachedTargetMethod = method
                if (method == null) {
                    LogUtils.e(TAG, "repeatMsgComponent method not found")
                }
                method
            } catch (e: Exception) {
                LogUtils.e(TAG, "getTargetMethod repeatMsgComponent failed: ${e.message}")
                null
            }
        }
    }

    private var lastClickTime = 0L

    override fun onInit(): Boolean {
        return true
    }

    override fun onHook() {
        val hostCL = ReflectUtils.hostClassLoader ?: return
        try {
            val targetMethod = getTargetMethod(hostCL)
            if (targetMethod == null) {
                LogUtils.e(TAG, "repeatMsg method not found")
                return
            }
            HookUtils.hookAfter(targetMethod) { param ->
                onHandleIntent(param)
            }
        } catch (e: Exception) {
            LogUtils.e(TAG, "onHook failed: ${e.message}")
        }
    }

    private fun onHandleIntent(param: XC_MethodHook.MethodHookParam) {
        try {
            if (!isEnabled()) return

            val lazyField = getLazyField(param.thisObject.javaClass) ?: return
            val lazy = lazyField.get(param.thisObject) ?: return

            val repeatView = invokeNoArg(lazy, lazyValueMethodCache, "getValue") as? ImageView ?: return

            // 会话上下文取一次，避免后面重复走 View.getContext
            val viewContext = repeatView.context
            if (viewContext.javaClass.name.contains("MultiForwardActivity")) return

            val aioMsgItem = param.args.getOrNull(1) ?: return
            val msgRecord = invokeNoArg(aioMsgItem, msgRecordMethodCache, "getMsgRecord") as? MsgRecord ?: return

            if (repeatView.visibility != View.VISIBLE) {
                repeatView.visibility = View.VISIBLE
            }

            val customIcon = loadCustomIcon()
            val applied = repeatView.getTag(ICON_TAG_KEY) as? RepeatTag
            val iconChanged = applied == null ||
                    applied.icon !== repeatView.drawable ||
                    applied.customIcon !== customIcon

            // 同一条消息、图标也没变：列表刷新/滚动会重复回调，这里直接跳过，
            // 不再重建监听器与重新设置图标
            if (applied != null && !iconChanged && applied.record === msgRecord) {
                return
            }

            // 图标没变就不重设，避免每次 UI 更新都触发资源解析/重绘
            if (iconChanged) {
                if (customIcon != null) {
                    repeatView.setImageBitmap(customIcon)
                } else {
                    repeatView.setImageResource(R.drawable.repeat)
                }
            }
            repeatView.setOnClickListener {
                if (isDoubleClick()) return@setOnClickListener
                performRepeat(msgRecord)
            }
            repeatView.setOnLongClickListener {
                showActionDialog(msgRecord, viewContext)
                true
            }
            repeatView.setTag(ICON_TAG_KEY, RepeatTag(msgRecord, repeatView.drawable, customIcon))
        } catch (e: Exception) {
            LogUtils.e(TAG, "onHandleIntent: ${e.message}")
        }
    }

    /**
     * 长按复读按钮后，弹出 Compose 操作列表弹窗。
     * 操作项按消息内容动态显示：图片→复制链接，视频/语音→复制路径，
     * 始终提供：复制文本、原始消息(MsgRecord)、重构消息(MsgData)。
     */
    private fun showActionDialog(msgRecord: MsgRecord, viewContext: Context) {
        try {
            val elements = msgRecord.elements
            if (elements.isNullOrEmpty()) {
                LogUtils.e(TAG, "showActionDialog: elements is null")
                return
            }

            // 优先使用真实宿主 Activity，避免 view.context 已销毁导致 BadTokenException
            val hostActivity = QQCurrentEnv.getActivity() ?: (viewContext as? Activity)
            if (hostActivity == null || hostActivity.isFinishing || hostActivity.isDestroyed) {
                LogUtils.e(TAG, "showActionDialog: host activity invalid")
                Toasts.showCustomToast("当前页面状态异常，无法打开菜单")
                return
            }
            Parasitics.ensureInitialized(hostActivity)
            runCatching { Parasitics.injectModuleResources(hostActivity.resources) }

            val msgData = MsgData(msgRecord)
            val actions = mutableListOf<RepeatMsgAction>()

            // 复制链接：仅图片消息
            if (msgData.picList.size > 0) {
                actions.add(
                    RepeatMsgAction("复制链接", "共 ${msgData.picList.size} 张图片") {
                        copyToClipboard(hostActivity, msgData.picList.joinToString("\n"))
                        Toasts.showCustomToast("已复制图片链接到剪贴板")
                    }
                )
            }

            // 复制外显：图片元素自带的 summary 字段（QQ 里图片旁那行文字）。
            // 普通照片通常为空，表情包/自定义过外显的图片才有内容
            val picElements = msgRecord.elements?.filter { it.picElement != null } ?: emptyList()
            if (picElements.isNotEmpty()) {
                val picSummaries = picElements.mapNotNull { element ->
                    element.picElement?.summary?.trim()?.takeIf { it.isNotEmpty() }
                }
                actions.add(
                    RepeatMsgAction(
                        "复制外显",
                        if (picSummaries.isEmpty()) "该图片没有外显" else "共 ${picSummaries.size} 条外显"
                    ) {
                        if (picSummaries.isEmpty()) {
                            Toasts.showCustomToast("我超威，该图片没有外显，你点个屁啊")
                        } else {
                            copyToClipboard(hostActivity, picSummaries.joinToString("\n"))
                            Toasts.showCustomToast("已复制图片外显")
                        }
                    }
                )
            }

            // 复制路径：视频（异步获取在线播放地址）
            if (msgData.videoList.size > 0) {
                actions.add(
                    RepeatMsgAction("复制链接", "视频(获取在线播放地址)") {
                        try {
                            val richMediaService = QQCurrentEnv.getRichMediaService()
                            if (richMediaService == null) {
                                Toasts.showCustomToast("富媒体服务不可用")
                                return@RepeatMsgAction
                            }

                            val contact = msgData.contact ?: return@RepeatMsgAction
                            val videoElement = msgData.data.elements?.firstOrNull { it.videoElement != null }
                            val filterMsgElement = msgData.data.elements?.firstOrNull { it.filterMsgElement != null }   
                            if (videoElement == null && filterMsgElement == null) {
                                Toasts.showCustomToast("未找到视频元素")
                                return@RepeatMsgAction
                            }
                            val elementId = videoElement?.elementId ?: filterMsgElement?.elementId ?: return@RepeatMsgAction

                            // 关键：枚举/参数/回调类都必须用宿主 ClassLoader 的类。模块 stub 是
                            // compileOnly 不打包，运行时若用模块自己的接口实现类做 callback，宿主内核
                            // 的 JNI 环境无法识别该类，异步回调阶段会在 native 层直接崩溃（进程 abort，
                            // 无 Java 日志可捕获）。故 callback 用宿主接口的动态代理生成。
                            val hostCL = richMediaService.javaClass.classLoader
                            val codecClass = XposedHelpers.findClass(
                                "com.tencent.qqnt.kernel.nativeinterface.VideoCodecFormatType", hostCL
                            )
                            val rmParamsClass = XposedHelpers.findClass(
                                "com.tencent.qqnt.kernel.nativeinterface.RMReqExParams", hostCL
                            )
                            val callbackClass = XposedHelpers.findClass(
                                "com.tencent.qqnt.kernel.nativeinterface.IVideoPlayUrlCallback", hostCL
                            )
                            // 宿主的 VideoCodecFormatType.KCODECFORMATH264 枚举实例
                            val codecH264 = codecClass.enumConstants?.firstOrNull {
                                (it as? Enum<*>)?.name == "KCODECFORMATH264"
                            } ?: codecClass.enumConstants?.get(0)
                            // 用宿主类构造 RMReqExParams(downSourceType=1, triggerType=0)
                            val rMReqExParams = XposedHelpers.newInstance(
                                rmParamsClass,
                                arrayOf<Class<*>>(Integer.TYPE, Integer.TYPE),
                                1, 0
                            )

                            // 用宿主 ClassLoader + 宿主接口生成回调代理，代理类由宿主 CL 定义，
                            // 内核 JNI 可正常识别；结果对象是宿主 VideoPlayUrlResult，通过反射读字段。
                            val callback = Proxy.newProxyInstance(
                                hostCL, arrayOf(callbackClass)
                            ) { _, m, args ->
                                if (m.name == "onResult") {
                                    val code = (args?.getOrNull(0) as? Int) ?: -1
                                    val msg = args?.getOrNull(1) as? String
                                    val result = args?.getOrNull(2)
                                    hostActivity.runOnUiThread {
                                        runCatching {
                                            val url = if (code == 0) extractVideoUrl(result) else null
                                            if (!url.isNullOrEmpty()) {
                                                copyToClipboard(hostActivity, url)
                                                Toasts.showCustomToast("已复制视频地址到剪贴板")
                                            } else {
                                                Toasts.showCustomToast(msg ?: "获取视频地址失败")
                                            }
                                        }.onFailure { LogUtils.e(TAG, "video onResult error: ${it.message}") }
                                    }
                                }
                                // onResult 返回 void
                                null
                            }

                            val method = XposedHelpers.findMethodExact(
                                richMediaService.javaClass, "getVideoPlayUrlV2",
                                contact.javaClass, java.lang.Long.TYPE, java.lang.Long.TYPE,
                                codecClass, rmParamsClass, callbackClass
                            )
                            method.invoke(
                                richMediaService, contact, msgData.msgId, elementId,
                                codecH264, rMReqExParams, callback
                            )
                        } catch (e: Throwable) {
                            LogUtils.e(TAG, "video copy error: ${e.message}")
                            Toasts.showCustomToast("获取视频地址失败: ${e.message}")
                        }
                    }
                )

                actions.add(
                    RepeatMsgAction("提取音频", "提取视频音轨，作为语音发送") {
                        if (msgData.contact == null) {
                            Toasts.showCustomToast("当前会话不支持发送消息")
                            return@RepeatMsgAction
                        }
                        Toasts.showCustomToast("正在提取音频...")
                        ModuleScope.launchIOJava(TAG) {
                            val audioPath = runCatching { extractVideoAudio(msgData) }.getOrNull()
                            hostActivity.runOnUiThread {
                                if (audioPath == null) {
                                    Toasts.showCustomToast("提取音频失败")
                                } else {
                                    MsgTool.sendPtt(msgData.contact, audioPath)
                                    Toasts.showCustomToast("已提取音频并发送语音")
                                }
                            }
                        }
                    }
                )
            }
            if (msgData.pttList.size > 0) {
                actions.add(
                    RepeatMsgAction("复制链接", "语音(获取在线播放地址)") {
                        val pttElement = msgData.data.elements
                            ?.firstOrNull { it.pttElement != null }?.pttElement
                        if (pttElement == null) {
                            Toasts.showCustomToast("未找到语音元素")
                            return@RepeatMsgAction
                        }
                        Toasts.showCustomToast("正在获取语音地址...")
                        // fetchPacket 会阻塞等待回包，必须放到 IO 线程执行
                        ModuleScope.launchIOJava(TAG) {
                            val url = runCatching {
                                // chatType==1 为好友(c2c)，其余按群处理
                                if (msgData.type == 1) {
                                    ExtraTool.getFriendPttUrl(
                                        msgData.peerUid,
                                        pttElement.md5HexStr,
                                        pttElement.fileUuid,
                                        pttElement.fileName,
                                        pttElement.filePath,
                                        msgData.time
                                    )
                                } else {
                                    ExtraTool.getGroupPttUrl(
                                        pttElement.md5HexStr,
                                        pttElement.fileUuid,
                                        pttElement.fileName,
                                        pttElement.fileSize,
                                        pttElement.filePath,
                                        msgData.time
                                    )
                                }
                            }.getOrNull()
                            hostActivity.runOnUiThread {
                                if (!url.isNullOrEmpty()) {
                                    copyToClipboard(hostActivity, url)
                                    Toasts.showCustomToast("已复制语音地址到剪贴板")
                                } else {
                                    Toasts.showCustomToast("获取语音地址失败")
                                }
                            }
                        }
                    }
                )
            }

            // 复制链接：文件消息(msgType==3)，通过 kernel 反查下载直链
            if (msgData.msgType == 3) {
                actions.add(
                    RepeatMsgAction("复制链接", "文件(获取下载链接)") {
                        try {
                            val fileElement = msgData.data.elements
                                ?.firstOrNull { it.fileElement != null }?.fileElement
                            // FileElement 是宿主类，field 已在 MsgData/MsgTool 使用过，可直接访问
                            val fileUuid = fileElement?.fileUuid
                            val fileName = fileElement?.fileName
                            if (fileUuid.isNullOrEmpty()) {
                                Toasts.showCustomToast("未找到文件标识(uuid)")
                                return@RepeatMsgAction
                            }
                            Toasts.showCustomToast("正在获取文件下载链接...")

                            val fileAssistantService = QQCurrentEnv.getFileAssistantService()
                            if (fileAssistantService == null) {
                                Toasts.showCustomToast("文件助手服务不可用")
                                return@RepeatMsgAction
                            }
                            // getFileAssistantService 返回的是 api 层包装类(com.tencent.qqnt.kernel.api.impl.hl)，
                            // 它继承自 BaseService，私有字段 service 持有真正的 native
                            // IKernelFileAssistantService(getFileAssistantModelByUUIDs 等方法在其上)，反射读取。
                            val nativeService = readFieldViaHierarchy(fileAssistantService, "service")
                            if (nativeService == null) {
                                Toasts.showCustomToast("未找到文件助手内核服务")
                                return@RepeatMsgAction
                            }

                            // 枚举/参数/回调类都必须用宿主 ClassLoader 的类。模块 stub 是
                            // compileOnly 不打包，运行时若用模块自己的接口实现类做 callback，宿主内核
                            // 的 JNI 环境无法识别该类，异步回调阶段会在 native 层直接崩溃。故 callback
                            // 用宿主接口的动态代理生成。
                            val hostCL = ReflectUtils.hostClassLoader
                            val faInfoCallbackClass = XposedHelpers.findClass(
                                "com.tencent.qqnt.kernel.nativeinterface.IGetFAInfoCallback", hostCL
                            )

                            val nativeServiceClass = nativeService.javaClass
                            // getFileAssistantModelByUUIDs(ArrayList<String>, IGetFAInfoCallback)
                            val method = nativeServiceClass.declaredMethods.firstOrNull { m ->
                                m.parameterCount == 2 &&
                                m.parameterTypes[0] == ArrayList::class.java &&
                                m.name.contains("getFileAssistantModelByUUIDs")
                            } ?: XposedHelpers.findMethodExact(
                                nativeServiceClass, "getFileAssistantModelByUUIDs",
                                ArrayList::class.java, faInfoCallbackClass
                            )
                            method.isAccessible = true

                            val uuidList = ArrayList<String>().apply { add(fileUuid) }
                            val callback = Proxy.newProxyInstance(
                                hostCL, arrayOf(faInfoCallbackClass)
                            ) { _, m, args ->
                                if (m.name == "onResult") {
                                    val code = (args?.getOrNull(0) as? Int) ?: -1
                                    val msg = args?.getOrNull(1) as? String
                                    val modelList = args?.getOrNull(2) as? List<*>
                                    LogUtils.i(TAG, "file onResult code=$code msg=$msg listSize=${modelList?.size}")
                                    hostActivity.runOnUiThread {
                                        runCatching {
                                            var diag = ""
                                            val url = if (code == 0 && modelList != null) {
                                                modelList.firstNotNullOfOrNull { model ->
                                                    // FileAssistantModel 是宿主类，不能 cast，反射读 extModel.fileUrl
                                                    val extModel = ReflectUtils.getFieldValue(model, "extModel")
                                                    val extModelNull = extModel == null
                                                    val fileUrl = if (extModelNull) null else ReflectUtils.getFieldValue(extModel, "fileUrl") as? String
                                                    diag += ";extNull=$extModelNull;fileUrl=[$fileUrl];remoteFileId=[${ReflectUtils.getFieldValue(model, "remoteFileId")}]"
                                                    fileUrl?.takeIf { it.isNotEmpty() }
                                                }
                                            } else {
                                                diag += ";code=$code"
                                                null
                                            }
                                            LogUtils.i(TAG, "file diag$diag")
                                            if (!url.isNullOrEmpty()) {
                                                copyToClipboard(hostActivity, url)
                                                Toasts.showCustomToast(if (fileName.isNullOrEmpty()) "已复制文件下载链接" else "已复制文件下载链接: $fileName")
                                            } else {
                                                Toasts.showCustomToast(msg ?: "获取文件下载链接失败$diag")
                                            }
                                        }.onFailure { LogUtils.e(TAG, "file onResult error: ${it.message}") }
                                    }
                                }
                                null
                            }

                            method.invoke(nativeService, uuidList, callback)
                        } catch (e: Throwable) {
                            LogUtils.e(TAG, "file copy error: ${e.message}")
                            Toasts.showCustomToast("获取文件下载链接失败: ${e.message}")
                        }
                    }
                )
            }

            // 视频解析：消息里带支持的分享链接时，解析后从底部滑出选择面板
            if (VideoParseTool.containsSupportedLink(msgData.msg)) {
                actions.add(
                    RepeatMsgAction("视频解析", "解析分享链接，选择要发送的图片/视频/音频") {
                        val contact = msgData.contact
                        if (contact == null) {
                            Toasts.showCustomToast("当前会话不支持发送消息")
                            return@RepeatMsgAction
                        }
                        Toasts.showCustomToast("正在解析链接...")
                        ModuleScope.launchIOJava(TAG) {
                            val result = runCatching { VideoParseTool.parse(msgData.msg) }
                                .getOrNull()
                            hostActivity.runOnUiThread {
                                if (result == null ||
                                    (!result.hasMedia() && result.desc.isEmpty() && result.title.isEmpty())
                                ) {
                                    Toasts.showCustomToast("解析失败，暂不支持该链接")
                                    return@runOnUiThread
                                }
                                showVideoParseSheet(
                                    hostActivity,
                                    result,
                                    { url -> sendParsedMedia(hostActivity, contact, url, "pic") },
                                    { url -> sendParsedMedia(hostActivity, contact, url, "video") },
                                    { url -> sendParsedMedia(hostActivity, contact, url, "ptt") }
                                )
                            }
                        }
                    }
                )
            }

            // 复制文本：始终提供
            actions.add(
                RepeatMsgAction("复制文本") {
                    copyToClipboard(hostActivity, msgData.msg)
                    Toasts.showCustomToast("已复制消息到剪贴板")
                }
            )

            // 原始消息：完整展示 MsgRecord 原始内容（不格式化、不省略，可选中复制）
            actions.add(
                RepeatMsgAction("原始消息", "查看 MsgRecord 原始内容") {
                    RawTextDialog(hostActivity, "原始消息 (MsgRecord)", msgRecord.toString()).show()
                }
            )

            // 重构消息：完整展示 MsgData 原始内容（不格式化、不省略，可选中复制）
            actions.add(
                RepeatMsgAction("重构消息", "查看 MsgData 原始内容") {
                    RawTextDialog(hostActivity, "重构消息 (MsgData)", msgData.toString()).show()
                }
            )

            RepeatMsgActionDialog(hostActivity, "消息操作", actions).show()
        } catch (e: Exception) {
            LogUtils.e(TAG, "showActionDialog failed: ${e.message}")
            Toasts.showCustomToast("打开菜单失败: ${e.message}")
        }
    }

    private fun copyToClipboard(context: Context, text: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard != null) {
            val clip = ClipData.newPlainText("repeat_msg", text)
            clipboard.setPrimaryClip(clip)
        }
    }

    /**
     * 从宿主 VideoPlayUrlResult 中反射取出视频在线地址。
     * result 是宿主 ClassLoader 的类，模块 stub 与之不是同一个 Class，不能直接 cast，
     * 故按字段名反射读取：优先 domainUrl，退回 v4IpUrl / v6IpUrl；再取列表首元素的 url 字段。
     * 字段名为 QQ 内核公开数据类的稳定字段，方法名混淆不影响字段访问。
     */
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




    /**
     * 解析面板里点击发送：网络下载 + 发送全部放到 IO 线程，
     * 并按真实发送结果提示（避免下载失败时也弹「已发送」）。
     */
    private fun sendParsedMedia(activity: Activity, contact: Contact, url: String, type: String) {
        val label = when (type) {
            "pic" -> "图片"
            "video" -> "视频"
            else -> "音频"
        }
        Toasts.showCustomToast("正在发送$label...")
        ModuleScope.launchIOJava(TAG) {
            val ok = runCatching { MsgTool.sendMsgByType(contact, url, type) }.getOrDefault(false)
            activity.runOnUiThread {
                Toasts.showCustomToast(if (ok) "${label}已发送" else "${label}发送失败")
            }
        }
    }

    /**
     * 视频消息的「提取音频」：先尝试拿在线播放地址（拿到就下载），
     * 拿不到就退回本地路径（元素 filePath 或按 md5 拼出的 shortvideo 路径），
     * 再用 ffmpeg 抽取音轨，返回生成的音频文件路径。
     */
    private fun extractVideoAudio(msgData: MsgData): String? {
        val videoPath = resolveVideoFile(msgData) ?: run {
            LogUtils.e(TAG, "extractVideoAudio: video file not found")
            return null
        }
        val outputDir = File(QQCurrentEnv.getCurrentDir() + "cache/audio/")
        if (!outputDir.exists() && !outputDir.mkdirs()) {
            LogUtils.e(TAG, "extractVideoAudio: mkdirs failed")
            return null
        }
        // 清掉 1 天前的提取结果，避免 cache/audio 越积越多
        val expire = System.currentTimeMillis() - 24L * 60 * 60 * 1000
        outputDir.listFiles()?.forEach { if (it.isFile && it.lastModified() < expire) it.delete() }
        val output = File(outputDir, "video_audio_" + System.currentTimeMillis() + ".m4a")
        val context = HostInfo.getHostContext() ?: return null
        ExtraTool.extractAudio(context, videoPath, output.absolutePath)
        // ffmpeg 异步执行且没有完成回调，只能等输出文件写完
        if (!waitFileStable(output, 30_000L)) {
            LogUtils.e(TAG, "extractVideoAudio: ffmpeg timeout, " + output.absolutePath)
            return null
        }
        return output.absolutePath
    }

    /** 优先拿在线地址并下载；拿不到链接就直接用本地路径。 */
    private fun resolveVideoFile(msgData: MsgData): String? {
        val elements = msgData.data.elements
        val videoMsgElement = elements?.firstOrNull { it.videoElement != null }
        val filterMsgElement = elements?.firstOrNull { it.filterMsgElement != null }
        val elementId = videoMsgElement?.elementId ?: filterMsgElement?.elementId
        val contact = msgData.contact

        if (contact != null && elementId != null) {
            val url = requestVideoPlayUrl(contact, msgData.msgId, elementId)
            if (!url.isNullOrEmpty()) {
                val downloaded = MsgTool.handleVideoPath(url)
                if (!downloaded.isNullOrEmpty() && File(downloaded).exists()) {
                    return downloaded
                }
            }
        }
        return resolveLocalVideoFile(msgData)
    }

    /** 本地 video 文件：元素 filePath 优先，其次按 md5 拼接出的 shortvideo 路径。 */
    private fun resolveLocalVideoFile(msgData: MsgData): String? {
        val elements = msgData.data.elements
        val videoElement = elements?.firstOrNull { it.videoElement != null }?.videoElement
        val filterElement = elements?.firstOrNull { it.filterMsgElement != null }?.filterMsgElement
        val candidates = ArrayList<String?>()
        candidates.add(videoElement?.filePath)
        candidates.add(filterElement?.filePath)
        val md5 = videoElement?.originVideoMd5?.takeIf { it.isNotEmpty() }
            ?: videoElement?.videoMd5?.takeIf { it.isNotEmpty() }
            ?: filterElement?.videoMd5?.takeIf { it.isNotEmpty() }
        if (!md5.isNullOrEmpty()) {
            candidates.add(msgData.getVideoPath(md5))
        }
        candidates.addAll(msgData.videoList)
        return candidates.firstOrNull { !it.isNullOrEmpty() && File(it).exists() }
    }

    /**
     * 同步等待视频在线播放地址，失败/超时返回 null。
     * 回调代理必须由宿主 ClassLoader 定义，模块自己的实现类宿主 JNI 认不出，
     * 异步回调阶段会在 native 层直接崩溃。
     */
    private fun requestVideoPlayUrl(contact: Any, msgId: Long, elementId: Long): String? {
        return try {
            val richMediaService = QQCurrentEnv.getRichMediaService() ?: return null
            val hostCL = richMediaService.javaClass.classLoader
            val codecClass = XposedHelpers.findClass(
                "com.tencent.qqnt.kernel.nativeinterface.VideoCodecFormatType", hostCL
            )
            val rmParamsClass = XposedHelpers.findClass(
                "com.tencent.qqnt.kernel.nativeinterface.RMReqExParams", hostCL
            )
            val callbackClass = XposedHelpers.findClass(
                "com.tencent.qqnt.kernel.nativeinterface.IVideoPlayUrlCallback", hostCL
            )
            val codecH264 = codecClass.enumConstants?.firstOrNull {
                (it as? Enum<*>)?.name == "KCODECFORMATH264"
            } ?: codecClass.enumConstants?.get(0)
            val rMReqExParams = XposedHelpers.newInstance(
                rmParamsClass, arrayOf<Class<*>>(Integer.TYPE, Integer.TYPE), 1, 0
            )

            val latch = CountDownLatch(1)
            var url: String? = null
            val callback = Proxy.newProxyInstance(hostCL, arrayOf(callbackClass)) { _, m, args ->
                if (m.name == "onResult") {
                    val code = (args?.getOrNull(0) as? Int) ?: -1
                    if (code == 0) url = extractVideoUrl(args?.getOrNull(2))
                    latch.countDown()
                }
                null
            }
            val method = XposedHelpers.findMethodExact(
                richMediaService.javaClass, "getVideoPlayUrlV2",
                contact.javaClass, java.lang.Long.TYPE, java.lang.Long.TYPE,
                codecClass, rmParamsClass, callbackClass
            )
            method.invoke(
                richMediaService, contact, msgId, elementId,
                codecH264, rMReqExParams, callback
            )
            latch.await(8, TimeUnit.SECONDS)
            url
        } catch (e: Throwable) {
            LogUtils.e(TAG, "requestVideoPlayUrl error: " + e.message)
            null
        }
    }

    /** 轮询输出文件大小，连续 3 次（约 1.5s）不变即视为 ffmpeg 写完。 */
    private fun waitFileStable(file: File, timeoutMs: Long): Boolean {
        val deadline = SystemClock.uptimeMillis() + timeoutMs
        var lastSize = -1L
        var stable = 0
        while (SystemClock.uptimeMillis() < deadline) {
            Thread.sleep(500)
            val size = if (file.exists()) file.length() else 0L
            if (size > 0 && size == lastSize) {
                if (++stable >= 3) return true
            } else {
                stable = 0
            }
            lastSize = size
        }
        return file.exists() && file.length() > 0
    }

    private fun performRepeat(msgRecord: MsgRecord) {
        val msgType = msgRecord.msgType
        val subMsgType = msgRecord.subMsgType

        val elements = msgRecord.elements
        val refreshedElements = refreshMsgElements(msgType, elements)

        if (refreshedElements != null) {

            if (isNeedForward(msgType, subMsgType)) {
                // LogUtils.d(TAG, "performRepeat forward: $msgRecord")
                forwardSend(msgRecord)
            } else {
                directSend(msgRecord, refreshedElements)
            }
        }
    }

    private fun isNeedForward(msgType: Int, subMsgType: Int): Boolean {
        return msgType == 3 || msgType == 7 || msgType == 19 || msgType == 10 || subMsgType == 3 || subMsgType == 4096 || subMsgType == 2
    }

    private fun refreshMsgElements(msgType: Int, elements: ArrayList<MsgElement>?): ArrayList<MsgElement>? {
        if (elements.isNullOrEmpty()) return elements

        return when (msgType) {
            2 -> {
                elements.forEach { element ->
                    runCatching {
                        element.textElement?.let { 
                            if(it.atType == 1){
                            it.atType = 0 
                            }
                        }
                    }
                }
                elements
            }

            else -> elements
        }
    }

    private fun directSend(msgRecord: MsgRecord, elements: ArrayList<MsgElement>) {
        val peerUid = msgRecord.peerUid ?: return
        val contact = MsgTool.makeContact(peerUid, msgRecord.chatType)
        MsgTool.sendMsgInternal(contact, elements)
    }

    private fun forwardSend(msgRecord: MsgRecord) {
        val peerUid = msgRecord.peerUid ?: return
        val contact = MsgTool.makeContact(peerUid, msgRecord.chatType)
        MsgTool.forwardMsg(contact, msgRecord.msgId)
    }

    /**
     * 沿继承链向上查找并读取字段值(含父类私有字段)。
     * ReflectUtils.findField 不遍历父类，而 BaseService.service 等私有字段在父类上，
     * 故此处单独实现。
     */
    private fun readFieldViaHierarchy(obj: Any?, fieldName: String): Any? {
        if (obj == null) return null
        var clazz: Class<*>? = obj.javaClass
        while (clazz != null) {
            try {
                val field = clazz.getDeclaredField(fieldName)
                field.isAccessible = true
                return field.get(obj)
            } catch (e: NoSuchFieldException) {
                clazz = clazz.superclass
            } catch (e: Throwable) {
                LogUtils.e(TAG, "readFieldViaHierarchy($fieldName) error: ${e.message}")
                return null
            }
        }
        return null
    }

    private fun isDoubleClick(): Boolean {
        val now = System.currentTimeMillis()
        val time = now - lastClickTime
        lastClickTime = now
        return time < 500
    }
}