package me.lengyu.qedge.hook.item.chat

import android.view.View
import android.view.ViewGroup
import android.widget.ProgressBar
import android.widget.TextView
import com.tencent.qqnt.kernel.nativeinterface.FileElement
import de.robv.android.xposed.XC_MethodHook
import com.tencent.qqnt.kernel.nativeinterface.MsgRecord
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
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
import java.lang.reflect.Modifier
import java.util.Locale

/**
 * @Author 冷雨
 * @Description 匿名接收文件
 *
 * 文件气泡里的下载按钮点击后会走宿主的下载流程。这里只接管「下载按钮」的点击，
 * 文件气泡其他区域保持宿主原行为，改为自己通过 FileElement 拿下载直链，
 * 直接落到 QQ（TIM）的接收目录。
 *
 * 链接获取复用 ChatHistoryMediaSave 的做法：ExtraTool.getGroupFileUrl / getC2CFileUrl。
 *
 * 保存目录：/storage/emulated/0/Android/data/<宿主包名>/Tencent/QQfile_recv/
 *          TIM 为 .../<宿主包名>/Tencent/TIMfile_recv/
 *
 * 文件名：以 FileElement.fileName 为准；
 * - 形如 xxx.apk.1 的补丁后缀，去掉尾部的 .1 再判断后缀，最终落盘为 xxx.apk
 * - 目录内重名时在扩展名前递增：(1)、(2)…
 */
@HookItemAnnotation(
    value = "匿名接收文件",
    category = "item",
    tag = "匿名接收文件",
    desc = "拦截下载按钮点击，直接下载到 QQ 的 Tencent/QQfile_recv 目录，不弹确认",
    process = "Main"
)
object AnonymousFileReceive : BaseSwitchHookItem() {

    private const val TAG = "AnonymousFileReceive"
    private const val KEY_ENABLE = "anonymous_file_receive"

    /** 文件消息气泡视图，下载按钮由它创建 */
    private const val VIEWER_CLASS = "com.tencent.mobileqq.aio.msglist.holder.component.file.AIOFileViewer"

    /** 点文件气泡后进入的文件详情页；Activity 类名未混淆，作为结构定位的锚点（QQ 新版为 V2） */
    private val FILE_BROWSER_ACTIVITIES = arrayOf(
        "com.tencent.mobileqq.filebrowser.FileBrowserActivity",
        "com.tencent.mobileqq.filebrowser.FileBrowserActivityV2"
    )
    private const val FILE_MANAGER_ENTITY_TYPE = "com.tencent.mobileqq.filemanager.data.FileManagerEntity"

    /** 文件详情页背后的文件模型（类名未混淆）；从它们向上找统一的下载方法 */
    private val FILE_MODEL_CLASSES = arrayOf(
        "com.tencent.mobileqq.filemanager.fileviewer.model.C2CFileModel",
        "com.tencent.mobileqq.filemanager.fileviewer.model.TroopFileModel"
    )

    /** 我们接管过点击的视图标记（防重复装监听） */
    private val CLICK_TAG = Any()
    /**
     * setTag(int, Object) 的 key 最高字节必须 >= 2（应用资源 id 段），
     * 否则抛 "The key must be an application-specific resource id"；
     * 用 0x02 段既不触发校验，也不会和宿主/模块的真实资源 id 撞号。
     */
    private const val CLICK_TAG_KEY = 0x02293284
    /** 接管时保存原来的点击监听，方便还原 */
    private const val ORIGINAL_LISTENER_KEY = 0x02293285

    /** 宿主主线程：视图状态只能在主线程改 */
    private val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

    /** 正在接收的文件，防止快速连点重复下载；按消息 id 区分，失败后移除允许重试 */
    private val inFlight = java.util.concurrent.ConcurrentHashMap<String, Boolean>()

    /** 正在下载的线程，暂停时用来打断阻塞读取 */
    private val downloadThreads = java.util.concurrent.ConcurrentHashMap<String, Thread>()

    /** 用户点了暂停的文件：下个数据块到达时中断下载 */
    private val cancelledKeys = java.util.concurrent.ConcurrentHashMap.newKeySet<String>()

    /** 正在写入的临时文件，取消时直接删掉 */
    private val downloadDest = java.util.concurrent.ConcurrentHashMap<String, File>()

    /** 正在显示气泡进度的文件 -> AIOFileViewer，取消时用它同步清理气泡进度 */
    private val bubbleViewerByKey = java.util.concurrent.ConcurrentHashMap<String, Any>()

    /** 已经挂过暂停钩子的模型类 */
    private val hookedModelClasses = java.util.concurrent.ConcurrentHashMap.newKeySet<Class<*>>()

    /** 已经由我们接收过的文件：key -> 落盘绝对路径，避免重复下载，也用于回填宿主 */
    private val receivedFiles = java.util.concurrent.ConcurrentHashMap<String, String>()

    /**
     * 取我们接收过的文件路径；文件已被用户删掉就清掉记录，恢复成“可下载”。
     * 每次判断都看文件是否还在，不能只信内存里的记录。
     */
    private fun receivedFileOf(key: String): String? {
        val path = receivedFiles[key] ?: return null
        if (runCatching { File(path).exists() }.getOrDefault(false)) return path
        receivedFiles.remove(key)
        return null
    }

    /** 文件详情页动作按钮的点击包装：用它反过来定位按钮 TextView（字段名混淆） */
    private class FileBrowserActionListener(
        private val view: Any,
        private val original: View.OnClickListener
    ) : View.OnClickListener {
        override fun onClick(v: View) = onFileBrowserAction(view, original, v)
    }

    /** 一处界面（气泡按钮 / 文件详情页）对同一次接收的进度订阅 */
    private class ReceiveSink(
        val onProgress: (percent: Int, done: Long, total: Long) -> Unit,
        val onFinish: (success: Boolean) -> Unit
    )

    /** 同一文件的接收任务：多个界面共享一次下载、同一份进度 */
    private val receiveLock = Any()
    private val receiveSinks = java.util.concurrent.ConcurrentHashMap<String, MutableList<ReceiveSink>>()

    /** 为 key 绑定一个进度订阅；返回 true 表示本次调用负责真正开始下载 */
    private fun attachSink(key: String, sink: ReceiveSink): Boolean = synchronized(receiveLock) {
        val started = inFlight.putIfAbsent(key, true) == null
        receiveSinks.computeIfAbsent(key) { java.util.concurrent.CopyOnWriteArrayList() }.add(sink)
        started
    }

    private fun notifyReceiveProgress(key: String, percent: Int, done: Long, total: Long) {
        receiveSinks[key]?.forEach { runCatching { it.onProgress(percent, done, total) } }
    }

    private fun finishReceive(key: String, success: Boolean) {
        synchronized(receiveLock) {
            val sinks = receiveSinks.remove(key)
            inFlight.remove(key)
            sinks?.forEach { runCatching { it.onFinish(success) } }
        }
    }

    /** 标记当前线程正在执行宿主自己的点击逻辑（回退兜底），此时不要再拦宿主下载 */
    private val hostAction = ThreadLocal<Boolean>()

    /** 宿主点击触发的下载可能是异步投递的，给一个时间窗口，窗口内的宿主下载同样放行 */
    @Volatile
    private var hostActionAt = 0L

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ || HostInfo.isTIM

    override fun onHook() {
        hookDownloadButton()
        hookFileBrowserAction()
        hookFileBrowserPause()
        hookFileBrowserAutoDownload()
    }

    /**
     * 下载按钮：AIOFileViewer 里由私有方法创建（参数是 RelativeLayout、View，返回 Button）。
     * 方法名混淆会变，按「返回 Button + 两个参数」结构定位；创建完成后换成我们的监听。
     * 只动这个 Button，气泡其他视图保持宿主的点击逻辑。
     */
    private fun hookDownloadButton() {
        try {
            val cl = ReflectUtils.hostClassLoader ?: return
            val viewerClass = Class.forName(VIEWER_CLASS, false, cl)
            val creator = viewerClass.declaredMethods.firstOrNull {
                it.returnType == android.widget.Button::class.java &&
                    it.parameterTypes.size == 2 &&
                    it.parameterTypes[0] == android.widget.RelativeLayout::class.java &&
                    it.parameterTypes[1] == View::class.java
            } ?: return
            creator.isAccessible = true
            creator.hookAfter { param ->
                val button = param.result as? View ?: return@hookAfter
                installOnButton(param.thisObject, button)
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookDownloadButton error: ${e.message}")
        }
    }

    private fun installOnButton(viewer: Any, button: View) {
        try {
            if (button.getTag(CLICK_TAG_KEY) != null) return
            val click = View.OnClickListener { v ->
                val element = runCatching { fileElementOf(viewer) }.getOrNull()
                // 自己发的（上传方向）或拿不到元素时，交回宿主原逻辑
                if (!isEnabled() || element == null || isSelfMessage(viewer) ||
                    element.fileUuid.isNullOrEmpty()
                ) {
                    invokeOriginalListener(v)
                    return@OnClickListener
                }
                // 拦下原点击，走自己的下载；失败时会把点击交还宿主兜底
                // 同一文件只允许一次接收；不同界面共享这次下载的进度
                val key = receiveKey(viewer, element)
                receivedFileOf(key)?.let {
                    Toasts.showCustomToast("已接收：${File(it).name}")
                    return@OnClickListener
                }
                val sink = showBubbleProgress(viewer, key)
                if (!attachSink(key, sink)) return@OnClickListener
                ModuleScope.launchIOJava(TAG) {
                    var success = false
                    try {
                        success = receiveFile(viewer, element, v, key)
                    } finally {
                        finishReceive(key, success)
                    }
                }
            }
            val previous = currentClickListener(button)
            // 记下原监听：我们挡掉点击后还能原样交还宿主
            button.setTag(ORIGINAL_LISTENER_KEY, previous)
            button.setTag(CLICK_TAG_KEY, CLICK_TAG)
            button.setOnClickListener(click)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "installOnButton error: ${e.message}")
        }
    }

    /**
     * 文件详情页 FileBrowserActivity：
     * 下载按钮的文案和监听由视图类里的一个 (String, OnClickListener) 方法设置（类名/方法名都混淆）。
     * 这里不硬编码混淆类名：以未混淆的 FileBrowserActivity 为锚点，在它的字段类型里
     * 找声明了这个方法的类；在该方法执行前把监听包一层：真正点击时如果文件还没下载，
     * 就改走我们的匿名下载；已下载/下载中/拿不到信息时仍交回宿主原监听。
     */
    private fun hookFileBrowserAction() {
        try {
            val cl = ReflectUtils.hostClassLoader ?: return
            val setter = findFileBrowserActionSetter(cl) ?: return
            setter.isAccessible = true
            setter.hookBefore { param ->
                val original = param.args.getOrNull(1) as? View.OnClickListener ?: return@hookBefore
                val view = param.thisObject
                val listener = FileBrowserActionListener(view, original)
                param.args[1] = listener
                fileBrowserSetters[view] = setter to listener
                // 正在接收时把按钮文案改成“正在下载”，接收完成后改成“下载完成”
                runCatching { rewriteFileBrowserActionText(view, param.args) }
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookFileBrowserAction error: ${e.message}")
        }
    }

    /**
     * 详情页暂停/取消按钮（那个 X）：宿主通过视图类的 h(OnClickListener) 给暂停按钮设监听
     * （TIM 里最终落在字段 f 上）。这里同样包一层：正在接收就取消我们自己的下载。
     * 不硬编码混淆方法名，按「void + 一个 View.OnClickListener 参数」定位。
     */
    private fun hookFileBrowserPause() {
        try {
            val cl = ReflectUtils.hostClassLoader ?: return
            val type = fileBrowserViewType(cl) ?: return
            var cur: Class<*>? = type
            var target: java.lang.reflect.Method? = null
            while (cur != null && target == null) {
                target = cur.declaredMethods.firstOrNull {
                    it.returnType == Void.TYPE &&
                        it.parameterTypes.size == 1 &&
                        it.parameterTypes[0] == View.OnClickListener::class.java
                }
                cur = cur.superclass
            }
            val method = target ?: return
            method.isAccessible = true
            method.hookBefore { param ->
                val original = param.args.getOrNull(0) as? View.OnClickListener ?: return@hookBefore
                param.args[0] = FileBrowserPauseListener(param.thisObject, original)
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookFileBrowserPause error: ${e.message}")
        }
    }

    /** 详情页暂停按钮的点击包装：正在接收就取消我们自己的下载，否则交回宿主 */
    private class FileBrowserPauseListener(
        private val fileView: Any,
        private val original: View.OnClickListener
    ) : View.OnClickListener {
        override fun onClick(v: View) {
            val key = runCatching {
                fileEntityOf(fileView)?.let { receiveKey(it) }
            }.getOrNull()
            if (key != null && inFlight.containsKey(key)) {
                cancelPageReceive(fileView)
                return
            }
            original.onClick(v)
        }
    }

    /**
     * FileBrowserActivity 自己的字段类型中，声明了
     * (String, View.OnClickListener) -> void 的那个类就是文件视图类。
     * 候选不止一个时优先取与 Activity 同包（filebrowser）的类型，避免误选控件工具类。
     */
    private fun findFileBrowserActionSetter(cl: ClassLoader): java.lang.reflect.Method? =
        fileBrowserViewType(cl)?.let { actionSetterOf(it) }

    /** 文件视图类（类名混淆）：按「声明了动作按钮 setter」从 Activity 字段类型里反查，查一次缓存 */
    @Volatile
    private var FILE_VIEW_TYPE: Class<*>? = null

    private fun fileBrowserViewType(cl: ClassLoader): Class<*>? {
        FILE_VIEW_TYPE?.let { return it }
        val activity = fileBrowserActivityClass(cl) ?: return null
        val candidates = activity.declaredFields.asSequence()
            .filter { !Modifier.isStatic(it.modifiers) }
            .map { it.type }
            .filter { isHostType(it) }
            .distinct()
            .filter { actionSetterOf(it) != null }
            .toList()
        if (candidates.isEmpty()) return null
        val packagePrefix = activity.name.substringBeforeLast('.') + "."
        val target = candidates.firstOrNull { it.name.startsWith(packagePrefix) } ?: candidates.first()
        FILE_VIEW_TYPE = target
        return target
    }

    private fun fileBrowserActivityClass(cl: ClassLoader): Class<*>? {
        for (name in FILE_BROWSER_ACTIVITIES) {
            runCatching { Class.forName(name, false, cl) }.getOrNull()?.let { return it }
        }
        return null
    }

    private fun actionSetterOf(type: Class<*>): java.lang.reflect.Method? {
        var cur: Class<*>? = type
        while (cur != null) {
            val method = cur.declaredMethods.firstOrNull { isActionSetter(it) }
            if (method != null) return method
            cur = cur.superclass
        }
        return null
    }

    private fun isActionSetter(method: java.lang.reflect.Method): Boolean =
        method.returnType == Void.TYPE &&
            method.parameterTypes.size == 2 &&
            method.parameterTypes[0] == String::class.java &&
            method.parameterTypes[1] == View.OnClickListener::class.java

    /** 只看宿主自己的类，跳过 java/android 等框架类型 */
    private fun isHostType(type: Class<*>): Boolean {
        if (type.isPrimitive || type.isArray) return false
        val name = type.name
        return !(name.startsWith("java.") || name.startsWith("javax.") ||
            name.startsWith("android.") || name.startsWith("androidx.") ||
            name.startsWith("kotlin.") || name.startsWith("dalvik."))
    }

    /**
     * 详情页动作按钮文案：
     * - 同一文件正在接收 -> “正在下载”，并顺带把页面进度订阅上（不重新下载）
     * - 我们已经接收完成 -> “下载完成”
     * 通过再调一次宿主的 setter 来刷新，避免依赖混淆的 TextView 字段。
     */
    private fun rewriteFileBrowserActionText(view: Any, args: Array<Any?>) {
        if (!isEnabled()) return
        val entity = runCatching { fileEntityOf(view) }.getOrNull() ?: return
        val key = receiveKey(entity)
        when {
            inFlight.containsKey(key) -> {
                val text = args[0]?.toString()
                if (text != null && text != "正在下载" && text != "下载完成") {
                    lastActionTexts[view] = text
                }
                args[0] = "正在下载"
                if (!fileProgressUi.containsKey(view) && receivedFileOf(key) == null) {
                    attachSink(key, filePageSink(view))
                }
            }
            receivedFileOf(key) != null -> args[0] = "下载完成"
        }
    }

    /** 文件视图 -> (动作按钮 setter, 我们包装后的点击监听) */
    private val fileBrowserSetters =
        java.util.concurrent.ConcurrentHashMap<Any, Pair<java.lang.reflect.Method, View.OnClickListener>>()

    /** 文件视图 -> 宿主原本想显示的按钮文案 */
    private val lastActionTexts = java.util.concurrent.ConcurrentHashMap<Any, String>()

    /** 直接再调一次宿主的动作按钮 setter，刷新按钮文案 */
    private fun setFileBrowserActionText(view: Any, text: String) {
        val entry = fileBrowserSetters[view] ?: return
        mainHandler.post {
            runCatching { entry.first.invoke(view, text, entry.second) }
                .onFailure { LogUtils.e(TAG, "setFileBrowserActionText: ${it.message}") }
        }
    }

    private fun onFileBrowserAction(
        view: Any,
        original: View.OnClickListener,
        clicked: View
    ) {
        val entity = runCatching { fileEntityOf(view) }.getOrNull()
        if (!isEnabled() || entity == null || !shouldReceiveEntity(entity)) {
            runHostAction(clicked, original)
            return
        }

        val key = receiveKey(entity)
        receivedFileOf(key)?.let {
            Toasts.showCustomToast("已接收：${File(it).name}")
            return
        }
        val sink = filePageSink(view)
        if (!attachSink(key, sink)) return

        ModuleScope.launchIOJava(TAG) {
            var success = false
            try {
                success = receiveEntity(entity, key, clicked, original)
            } finally {
                finishReceive(key, success)
            }
        }
    }

    /**
     * 文件详情页「进页面就自动下载」：
     * 部分类型（zip/doc/视频等）由 presenter 直接调模型的下载方法，不经过按钮点击。
     * 这里按参数形状（void：(boolean, 对象, long, FMDialogUtil$c)，FMDialogUtil 未混淆）
     * 在模型类继承链上定位下载方法：命中且文件未下载时跳过宿主下载，改走匿名接收。
     * QQ 没有这个签名，自然不生效（QQ 本身正常）。
     */
    private fun hookFileBrowserAutoDownload() {
        try {
            val cl = ReflectUtils.hostClassLoader ?: return
            val methods = LinkedHashSet<java.lang.reflect.Method>()
            for (name in FILE_MODEL_CLASSES) {
                val clazz = runCatching { Class.forName(name, false, cl) }.getOrNull() ?: continue
                var cur: Class<*>? = clazz
                while (cur != null) {
                    for (m in cur.declaredMethods) {
                        val p = m.parameterTypes
                        if (m.returnType == Void.TYPE && p.size == 4 &&
                            p[0] == Boolean::class.javaPrimitiveType &&
                            !p[1].isPrimitive &&
                            p[2] == Long::class.javaPrimitiveType &&
                            p[3].name == "com.tencent.mobileqq.filemanager.util.FMDialogUtil\$c"
                        ) {
                            methods.add(m)
                        }
                    }
                    cur = cur.superclass
                }
            }
            if (methods.isEmpty()) return
            for (m in methods) {
                m.isAccessible = true
                m.hookBefore { param -> handleModelDownload(param) }
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookFileBrowserAutoDownload error: ${e.message}")
        }
    }

    private fun handleModelDownload(param: XC_MethodHook.MethodHookParam) {
        if (!isEnabled() || inHostAction()) return
        val model = param.thisObject ?: return
        val entity = runCatching { modelEntity(model) }.getOrNull() ?: return
        if (!shouldReceiveEntity(entity)) return

        val key = receiveKey(entity)
        // 已经接收过：跳过宿主下载，并把落盘路径回填给宿主，让页面直接认作已下载
        receivedFileOf(key)?.let { path ->
            param.result = null
            setEntityFilePath(entity, path)
            return
        }
        // 拦下宿主下载（void 方法，直接给空返回值）
        param.result = null
        val fileView = runCatching { fileBrowserViewOf(model) }.getOrNull()
        // 聊天气泡里的下载还在进行时，这里只是订阅同一进度，不会再下载一次
        val sink = filePageSink(fileView)
        if (!attachSink(key, sink)) return
        ModuleScope.launchIOJava(TAG) {
            var success = false
            try {
                success = receiveEntity(entity, key, null, null)
            } finally {
                finishReceive(key, success)
            }
        }
    }

    /**
     * 从模型取文件详情页视图实例：
     * 模型基类字段上有 Activity（未混淆），Activity 上挂着文件视图类（类名混淆，已结构定位）。
     */
    private fun fileBrowserViewOf(model: Any): Any? {
        val cl = ReflectUtils.hostClassLoader ?: return null
        val activity = rawTypeFieldValue(model, "android.app.Activity") ?: return null
        val viewType = fileBrowserViewType(cl) ?: return null
        return rawTypeFieldValue(activity, viewType.name)
    }

    /** 模型里取 FileManagerEntity：优先直接字段，否则找持有者字段并调用它的 getEntity() */
    private fun modelEntity(model: Any): Any? {
        rawTypeFieldValue(model, FILE_MANAGER_ENTITY_TYPE)?.let { return it }
        val entityClass = runCatching { Class.forName(FILE_MANAGER_ENTITY_TYPE, false, ReflectUtils.hostClassLoader) }
            .getOrNull() ?: return null
        var holderClass: Class<*>? = model.javaClass
        while (holderClass != null) {
            for (field in holderClass.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                val holderType = field.type
                if (!isHostType(holderType)) continue
                // 持有者接口名混淆，但 getEntity() 返回 FileManagerEntity，按结构取
                val getter = runCatching { holderType.getMethod("getEntity") }.getOrNull() ?: continue
                if (!entityClass.isAssignableFrom(getter.returnType)) continue
                field.isAccessible = true
                val holder = runCatching { field.get(model) }.getOrNull() ?: continue
                val value = runCatching { getter.invoke(holder) }.getOrNull() ?: continue
                return value
            }
            holderClass = holderClass.superclass
        }
        return null
    }

    private fun inHostAction(): Boolean =
        hostAction.get() == true ||
            android.os.SystemClock.uptimeMillis() - hostActionAt < 2000L

    private fun runHostAction(clicked: View, original: View.OnClickListener) {
        hostActionAt = android.os.SystemClock.uptimeMillis()
        hostAction.set(true)
        try {
            original.onClick(clicked)
        } finally {
            hostAction.remove()
        }
    }

    /** 文件详情页里的文件是否该由我们匿名接收（未下载、非自己发送、非下载中） */
    private fun shouldReceiveEntity(entity: Any): Boolean {
        if (fieldBoolean(entity, "bSend")) return false
        val path = fieldString(entity, "strFilePath")
        if (!path.isNullOrEmpty() && File(path).exists()) return false
        val progress = (rawField(entity, "fProgress") as? Number)?.toFloat() ?: 0f
        if (progress > 0f) return false
        return !fieldString(entity, "Uuid").isNullOrEmpty()
    }

    private fun receiveEntity(
        entity: Any,
        key: String,
        anchor: View?,
        original: View.OnClickListener?
    ): Boolean {
        val name = resolveFileName(fieldString(entity, "fileName"))
        val dir = targetDir()
        if (!dir.exists() && !dir.mkdirs()) {
            Toasts.showCustomToast("保存失败：无法创建 ${dir.absolutePath}")
            return false
        }

        val url = entityFileUrl(entity)
        if (url.isEmpty()) {
            Toasts.showCustomToast(
                if (anchor != null) "接收失败：拿不到下载链接，已交给 QQ 处理"
                else "接收失败：拿不到下载链接"
            )
            fallbackOriginal(anchor, original)
            return false
        }

        Toasts.showCustomToast("开始接收：$name")
        // 直链响应可能没有 Content-Length，用文件实体里的大小兜底
        val expectSize = (rawField(entity, "fileSize") as? Number)?.toLong() ?: 0L
        val dest = uniqueFile(dir, name)
        var lastPercent = -1
        var lastTick = 0L
        downloadThreads[key] = Thread.currentThread()
        downloadDest[key] = dest
        val ok = try {
            runCatching {
                HttpUtils.downloadSync(url, dest.absolutePath, expectSize) { done, total ->
                    if (key in cancelledKeys) throw java.io.InterruptedIOException("cancelled")
                    val length = if (total > 0L) total else expectSize
                    if (length > 0L) {
                        val percent = (done * 100 / length).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            notifyReceiveProgress(key, percent, done, length)
                        }
                    } else {
                        // 总大小完全未知：显示已下载量，节流刷新
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - lastTick >= 200L) {
                            lastTick = now
                            notifyReceiveProgress(key, -1, done, 0L)
                        }
                    }
                }
            }.getOrDefault(false) && dest.length() > 0 &&
                (expectSize <= 0L || dest.length() >= expectSize)
        } finally {
            downloadThreads.remove(key)
            downloadDest.remove(key)
        }
        if (cancelledKeys.remove(key)) {
            // 已取消：半截文件用不了，删掉；不提示、也不回退宿主
            runCatching { dest.delete() }
            return false
        }
        if (ok) {
            makeAccessible(dest)
            receivedFiles[key] = dest.absolutePath
            setEntityFilePath(entity, dest.absolutePath)
            Toasts.showCustomToast("已接收：${dest.name}")
            return true
        }
        runCatching { dest.delete() }
        Toasts.showCustomToast(
            if (anchor != null) "接收失败：下载出错，已交给 QQ 重试"
            else "接收失败：下载出错"
        )
        fallbackOriginal(anchor, original)
        return false
    }

    /** 把落盘路径写回 FileManagerEntity，宿主据此认为文件已下载 */
    private fun setEntityFilePath(entity: Any, path: String) {
        runCatching {
            var current: Class<*>? = entity.javaClass
            while (current != null) {
                val field = runCatching { current.getDeclaredField("strFilePath") }.getOrNull()
                if (field != null) {
                    field.isAccessible = true
                    field.set(entity, path)
                    return
                }
                current = current.superclass
            }
        }.onFailure { LogUtils.e(TAG, "setEntityFilePath: ${it.message}") }
    }

    // ====================================== 文件详情页内置进度条 ======================================

    /** 详情页下载区被我们临时改动前的状态，结束后还原 */
    private class FileProgressUi(
        val bar: ProgressBar,
        val text: TextView?,
        val originalProgress: Int,
        val originalText: CharSequence?,
        val barVisibility: Int,
        val textVisibility: Int,
        /** 为显示下载区临时改成 VISIBLE 的祖先容器及原可见性 */
        val changedParents: MutableList<Pair<View, Int>>,
        /** 百分比 TextView 原本的点击（结束时要还原，别把宿主的监听吃掉） */
        val originalTextClick: View.OnClickListener? = null
    )

    /** 保证进度条整条祖先链可见；新改成可见的容器记录一次，结束时还原 */
    private fun ensureVisibleChain(start: View, changed: MutableList<Pair<View, Int>>) {
        var ancestor: View? = start
        while (ancestor != null) {
            if (ancestor.visibility != View.VISIBLE) {
                if (changed.none { it.first === ancestor }) {
                    changed.add(ancestor to ancestor.visibility)
                }
                ancestor.visibility = View.VISIBLE
            }
            ancestor = ancestor.parent as? View
        }
    }

    /** 文件视图实例 -> 正在驱动的详情页进度 UI */
    private val fileProgressUi = java.util.concurrent.ConcurrentHashMap<Any, FileProgressUi>()

    /** 宿主详情页自带的进度条字段（类型 ProgressBar，字段名混淆），按类型查一次后缓存 */
    @Volatile
    private var HOST_BAR_FIELD: java.lang.reflect.Field? = null

    private fun hostProgressBarOf(fileView: Any): ProgressBar? {
        val cached = HOST_BAR_FIELD
        val field = cached
            ?: findFieldByType(fileView.javaClass, ProgressBar::class.java)?.also { HOST_BAR_FIELD = it }
        val fromField = field?.let { runCatching { it.get(fileView) as? ProgressBar }.getOrNull() }
        return fromField ?: findProgressBarInRoot(fileView)
    }

    /** 字段还没初始化时，退化为在详情页根视图里找第一个 ProgressBar */
    private fun findProgressBarInRoot(fileView: Any): ProgressBar? {
        val root = rawTypeFieldValue(fileView, "android.view.View") as? View ?: return null
        return firstProgressBar(root)
    }

    private fun firstProgressBar(view: View): ProgressBar? {
        if (view is ProgressBar) return view
        if (view !is ViewGroup) return null
        for (i in 0 until view.childCount) {
            firstProgressBar(view.getChildAt(i))?.let { return it }
        }
        return null
    }

    /**
     * 宿主下载区里的百分比/状态文案（TextView 字段名混淆）。
     * 进度条和它在同一个容器里，取「和进度条同一父容器」的那个 TextView。
     */
    private fun progressTextOf(fileView: Any, bar: View): TextView? {
        var current: Class<*>? = fileView.javaClass
        while (current != null) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (!TextView::class.java.isAssignableFrom(field.type)) continue
                field.isAccessible = true
                val value = runCatching { field.get(fileView) as? TextView }.getOrNull() ?: continue
                if (value.parent === bar.parent) return value
            }
            current = current.superclass
        }
        return null
    }

    /**
     * 接管下载后直接驱动详情页自带的进度条和百分比文案：
     * 宿主自己不会再更新它们，这里手工设置并保证整个下载区可见。
     */
    private fun showFileProgress(fileView: Any?) {
        if (fileView == null) return
        mainHandler.post {
            runCatching {
                if (fileProgressUi.containsKey(fileView)) return@runCatching
                val bar = hostProgressBarOf(fileView) ?: return@runCatching
                val parent = bar.parent as? View ?: return@runCatching
                val text = progressTextOf(fileView, bar)

                val changedParents = ArrayList<Pair<View, Int>>()
                ensureVisibleChain(parent, changedParents)

                val barVisibility = bar.visibility
                val originalProgress = bar.progress
                val originalText = text?.text
                val textVisibility = text?.visibility ?: View.GONE

                bar.visibility = View.VISIBLE
                bar.isIndeterminate = false
                bar.max = 100
                bar.progress = 0
                text?.visibility = View.VISIBLE
                text?.text = "接收中 0%"
                // QQ 自己的百分比/暂停文案就在这个 TextView 上，点击即暂停我们的下载
                val originalTextClick = text?.let { currentClickListener(it) }
                text?.apply {
                    isClickable = true
                    setOnClickListener { cancelPageReceive(fileView) }
                }

                // 动作按钮“下载” -> “正在下载”
                setFileBrowserActionText(fileView, "正在下载")

                fileProgressUi[fileView] = FileProgressUi(
                    bar, text, originalProgress, originalText, barVisibility, textVisibility, changedParents,
                    originalTextClick
                )
            }.onFailure { LogUtils.e(TAG, "showFileProgress: ${it.message}") }
        }
    }

    /**
     * 更新进度：百分比 + 已下载/总大小都写到宿主自己的文案上。
     * percent < 0 表示总大小未知，显示不确定性滚动并只显示已下载量。
     */
    private fun updateFileProgress(fileView: Any?, percent: Int, done: Long, total: Long) {
        if (fileView == null) return
        mainHandler.post {
            val ui = fileProgressUi[fileView] ?: return@post
            // 宿主的其他回调可能把下载区又藏起来，每次进度都重新保证可见
            ui.bar.visibility = View.VISIBLE
            ui.text?.visibility = View.VISIBLE
            (ui.bar.parent as? View)?.let { ensureVisibleChain(it, ui.changedParents) }
            if (percent < 0) {
                ui.bar.isIndeterminate = true
                ui.text?.text = "接收中 ${formatSize(done)}"
            } else {
                ui.bar.isIndeterminate = false
                ui.bar.progress = percent.coerceIn(0, 100)
                ui.text?.text = buildString {
                    append("接收中 ").append(percent).append('%')
                    if (total > 0L) {
                        append(" (").append(formatSize(done)).append('/')
                            .append(formatSize(total)).append(')')
                    }
                }
            }
        }
    }

    private fun hideFileProgress(fileView: Any?, success: Boolean) {
        if (fileView == null) return
        mainHandler.post {
            val ui = fileProgressUi.remove(fileView) ?: return@post
            runCatching { ui.bar.progress = ui.originalProgress }
            runCatching { ui.bar.isIndeterminate = false }
            runCatching { ui.bar.visibility = ui.barVisibility }
            runCatching {
                ui.text?.text = ui.originalText
                ui.text?.visibility = ui.textVisibility
                ui.text?.setOnClickListener(ui.originalTextClick)
            }
            // 成功后按钮保持“下载完成”；失败还原宿主原来的文案
            setFileBrowserActionText(
                fileView,
                if (success) "下载完成" else (lastActionTexts[fileView] ?: "下载")
            )
            for ((view, visibility) in ui.changedParents.asReversed()) {
                runCatching { view.visibility = visibility }
            }
        }
    }

    private fun formatSize(bytes: Long): String {
        if (bytes <= 0L) return "0B"
        val kb = bytes / 1024.0
        return when {
            kb < 1024 -> String.format(Locale.ROOT, "%.1fK", kb)
            kb < 1024 * 1024 -> String.format(Locale.ROOT, "%.1fM", kb / 1024)
            else -> String.format(Locale.ROOT, "%.2fG", kb / 1024 / 1024)
        }
    }

    /** 文件详情页的下载直链：群文件用群号 + uuid，私聊用 uuid + fileIdCrc */
    private fun entityFileUrl(entity: Any): String {
        val fileName = fieldString(entity, "fileName") ?: ""
        val uuid = fieldString(entity, "Uuid") ?: ""
        val troopUin = (rawField(entity, "TroopUin") as? Number)?.toLong() ?: 0L
        if (troopUin > 0L) {
            val troopFileUuid = fieldString(entity, "strTroopFileUuid")
            val fileUuid = if (!troopFileUuid.isNullOrEmpty()) troopFileUuid else uuid
            return if (fileUuid.isEmpty()) "" else ExtraTool.getGroupFileUrl(troopUin, fileUuid, fileName)
        }
        val subId = fieldString(entity, "fileIdCrc") ?: ""
        return if (uuid.isEmpty()) "" else ExtraTool.getC2CFileUrl(uuid, subId)
    }

    /** 自己的接收链路失败时交还宿主点击；自动下载路径没有按钮可点，仅提示失败 */
    private fun fallbackOriginal(anchor: View?, original: View.OnClickListener?) {
        if (anchor == null || original == null) return
        mainHandler.post {
            runCatching { runHostAction(anchor, original) }
                .onFailure { LogUtils.e(TAG, "fallbackOriginal: ${it.message}") }
        }
    }

    /** 从文件详情页视图取它绑定的 Activity，再取 Activity 上挂的文件信息和 FileManagerEntity */
    private fun fileEntityOf(view: Any): Any? {
        val activity = rawTypeFieldValue(view, "android.app.Activity") ?: return null
        val infoType = fileInfoType() ?: return null
        val info = rawTypeFieldValue(activity, infoType.name) ?: return null
        return rawTypeFieldValue(info, FILE_MANAGER_ENTITY_TYPE)
    }

    /** 文件信息接口类（类名混淆）：按未混淆的 getFileName / getFilePath 方法定位 */
    @Volatile
    private var FILE_INFO_TYPE: Class<*>? = null

    private fun fileInfoType(): Class<*>? {
        FILE_INFO_TYPE?.let { return it }
        val cl = ReflectUtils.hostClassLoader ?: return null
        val activity = fileBrowserActivityClass(cl) ?: return null
        val type = activity.declaredFields.asSequence()
            .filter { !Modifier.isStatic(it.modifiers) }
            .map { it.type }
            .firstOrNull { candidate ->
                isHostType(candidate) &&
                    hasNoArgMethod(candidate, "getFileName") &&
                    hasNoArgMethod(candidate, "getFilePath")
            } ?: return null
        FILE_INFO_TYPE = type
        return type
    }

    private fun hasNoArgMethod(type: Class<*>, name: String): Boolean =
        type.declaredMethods.any { it.name == name && it.parameterTypes.isEmpty() }

    private fun rawTypeFieldValue(instance: Any, typeName: String): Any? {
        var current: Class<*>? = instance.javaClass
        while (current != null) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (field.type.name != typeName) continue
                field.isAccessible = true
                return runCatching { field.get(instance) }.getOrNull()
            }
            current = current.superclass
        }
        return null
    }

    private fun rawField(instance: Any, name: String): Any? {
        var current: Class<*>? = instance.javaClass
        while (current != null) {
            val field = runCatching { current.getDeclaredField(name) }.getOrNull()
            if (field != null) {
                return runCatching { field.apply { isAccessible = true }.get(instance) }.getOrNull()
            }
            current = current.superclass
        }
        return null
    }

    private fun fieldString(instance: Any, name: String): String? = rawField(instance, name) as? String

    private fun fieldBoolean(instance: Any, name: String): Boolean =
        rawField(instance, name) as? Boolean ?: false

    /** 在类继承链上找第一个非静态、类型匹配的字段（跳过基本类型/静态常量） */
    private fun findFieldByType(clazz: Class<*>, target: Class<*>): java.lang.reflect.Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (!target.isAssignableFrom(field.type)) continue
                field.isAccessible = true
                return field
            }
            current = current.superclass
        }
        return null
    }

    /**
     * 取视图当前的点击监听。
     * 直接读 View.mListenerInfo.mOnClickListener 字段，不调用 getOnClickListener()（API 15+ 才有且是隐藏的）。
     */
    private fun currentClickListener(view: View): View.OnClickListener? {
        return runCatching {
            val infoField = View::class.java.getDeclaredField("mListenerInfo").apply {
                isAccessible = true
            }
            val info = infoField.get(view) ?: return null
            val listenerField = info.javaClass.getDeclaredField("mOnClickListener").apply {
                isAccessible = true
            }
            listenerField.get(info) as? View.OnClickListener
        }.getOrNull()
    }

    /** 触发原监听（宿主自己的下载/暂停逻辑）：自身没有就向上找祖先视图上的原监听 */
    private fun invokeOriginalListener(v: View) {
        var current: View? = v
        while (current != null) {
            val original = current.getTag(ORIGINAL_LISTENER_KEY) as? View.OnClickListener
            if (original != null) {
                runCatching { original.onClick(current) }
                    .onFailure { LogUtils.e(TAG, "调用原点击失败: ${it.message}") }
                return
            }
            current = current.parent as? View
        }
    }

    /** 是否是自己发的文件（上传方向）：这类消息原样交给宿主 */
    private fun isSelfMessage(viewer: Any): Boolean {
        val record = recordOf(viewer) ?: return false
        return record.sendType == 1 || record.sendType == 4
    }

    private fun recordOf(viewer: Any): MsgRecord? {
        val msgItem = msgItemOf(viewer) ?: return null
        return runCatching { msgItem.javaClass.getMethod("getMsgRecord").invoke(msgItem) }
            .getOrNull() as? MsgRecord
    }

    /**
     * AIOFileViewer 里保存 FileMsgItem 的字段。
     * 字段名混淆会变，这里按类型查找：找第一个「不是 ViewGroup/Context」且带 getMsgRecord 的字段。
     */
    private fun msgItemOf(viewer: Any): Any? {
        val cacheField = MSG_ITEM_FIELD
        val field = cacheField ?: findMsgItemField(viewer.javaClass)?.also {
            MSG_ITEM_FIELD = it
        } ?: return null
        return runCatching { field.get(viewer) }.getOrNull()
    }

    @Volatile
    private var MSG_ITEM_FIELD: java.lang.reflect.Field? = null

    private fun findMsgItemField(clazz: Class<*>): java.lang.reflect.Field? {
        var current: Class<*>? = clazz
        while (current != null) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (View::class.java.isAssignableFrom(field.type)) continue
                if (android.content.Context::class.java.isAssignableFrom(field.type)) continue
                val hasMsgRecord = runCatching {
                    field.type.getMethod("getMsgRecord")
                }.isSuccess
                if (!hasMsgRecord) continue
                field.isAccessible = true
                return field
            }
            current = current.superclass
        }
        return null
    }

    /** 从 AIOFileViewer 里取 FileElement：同名字段可能变，按「含 fileElement 字段」的对象查找 */
    private fun fileElementOf(viewer: Any): FileElement? {
        // 优先直接找 MsgElement：任意非 View/Context 字段里带有 fileElement 的那个
        var current: Class<*>? = viewer.javaClass
        while (current != null) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (View::class.java.isAssignableFrom(field.type)) continue
                if (android.content.Context::class.java.isAssignableFrom(field.type)) continue
                val hasFile = runCatching { field.type.getField("fileElement") }.isSuccess
                if (!hasFile) continue
                field.isAccessible = true
                val value = runCatching { field.get(viewer) }.getOrNull() ?: continue
                val element = runCatching {
                    ReflectUtils.getFieldValue(value, "fileElement") as? FileElement
                }.getOrNull()
                if (element != null) return element
            }
            current = current.superclass
        }
        return null
    }

    // ====================================== 下载 ======================================

    /** 接收 key：统一用文件 uuid，聊天气泡与文件详情页因此共享同一个下载 */
    private fun receiveKey(viewer: Any, element: FileElement): String =
        "uuid:${element.fileUuid}"

    private fun receiveKey(entity: Any): String =
        "uuid:" + (fieldString(entity, "Uuid") ?: System.identityHashCode(entity))

    private fun receiveFile(viewer: Any, element: FileElement, anchor: View, key: String): Boolean {
        val name = resolveFileName(element.fileName)
        val dir = targetDir()
        if (!dir.exists() && !dir.mkdirs()) {
            Toasts.showCustomToast("保存失败：无法创建 ${dir.absolutePath}")
            return false
        }

        val url = fileUrl(viewer, element) ?: ""
        if (url.isEmpty()) {
            // 自己拿不到直链（素材过期/接口异常）：交还宿主原点击，让 QQ 自己兜底下载
            Toasts.showCustomToast("接收失败：拿不到下载链接，已交给 QQ 处理")
            fallbackToHost(anchor)
            return false
        }

        Toasts.showCustomToast("开始接收：$name")
        val dest = uniqueFile(dir, name)
        var lastPercent = -1
        var lastTick = 0L
        downloadThreads[key] = Thread.currentThread()
        downloadDest[key] = dest
        val ok = try {
            runCatching {
                HttpUtils.downloadSync(url, dest.absolutePath, element.fileSize) { done, total ->
                    if (key in cancelledKeys) throw java.io.InterruptedIOException("cancelled")
                    val length = if (total > 0L) total else element.fileSize
                    if (length > 0L) {
                        val percent = (done * 100 / length).toInt().coerceIn(0, 100)
                        if (percent != lastPercent) {
                            lastPercent = percent
                            notifyReceiveProgress(key, percent, done, length)
                        }
                    } else {
                        val now = android.os.SystemClock.uptimeMillis()
                        if (now - lastTick >= 200L) {
                            lastTick = now
                            notifyReceiveProgress(key, -1, done, 0L)
                        }
                    }
                }
            }.getOrDefault(false) && dest.length() > 0 &&
                (element.fileSize <= 0L || dest.length() >= element.fileSize)
        } finally {
            downloadThreads.remove(key)
            downloadDest.remove(key)
        }
        if (cancelledKeys.remove(key)) {
            // 已取消：半截文件用不了，删掉
            runCatching { dest.delete() }
            return false
        }
        if (ok) {
            makeAccessible(dest)
            receivedFiles[key] = dest.absolutePath
            Toasts.showCustomToast("已接收：${dest.name}")
            return true
        }
        runCatching { dest.delete() }
        Toasts.showCustomToast("接收失败：下载出错，已交给 QQ 重试")
        fallbackToHost(anchor)
        return false
    }

    /** 自己的接收链路失败时，在主线程触发宿主的原点击，走 QQ 自己的下载流程兜底 */
    private fun fallbackToHost(anchor: View) {
        mainHandler.post {
            runCatching { invokeOriginalListener(anchor) }
                .onFailure { LogUtils.e(TAG, "fallbackToHost: ${it.message}") }
        }
    }

    /**
     * FileOutputStream 建文件时进程 umask 是 0077，落盘默认是 0600（仅本应用可读），
     * 表现出来就是「文件无法读取」。这里把文件与父目录补上其它应用可读权限，
     * 和 QQ 自己下载器的行为保持一致。
     */
    private fun makeAccessible(file: File) {
        runCatching {
            file.setReadable(true, false)
            file.setWritable(true, false)
            file.parentFile?.let { parent ->
                parent.setReadable(true, false)
                parent.setExecutable(true, false)
            }
        }.onFailure { LogUtils.e(TAG, "设置文件权限失败: ${it.message}") }
    }

    /**
     * 下载按钮（AIOFileViewer 的私有 Button 字段）。
     * 不按字段名取，按类型 Button 查找并缓存。
     */
    @Volatile
    private var DOWNLOAD_BUTTON_FIELD: java.lang.reflect.Field? = null

    private fun downloadButtonOf(viewer: Any): View? {
        val field = DOWNLOAD_BUTTON_FIELD
            ?: findFieldByType(viewer.javaClass, android.widget.Button::class.java)
                ?.also { DOWNLOAD_BUTTON_FIELD = it } ?: return null
        return runCatching { field.get(viewer) as? View }.getOrNull()
    }

    /** 下载按钮 → 宿主气泡自带的 ProgressBar */
    private val progressViews = java.util.concurrent.ConcurrentHashMap<View, ProgressBar>()

    /** 按钮 → 进度条原本的可见性，结束后还原 */
    private val progressBarVisibility = java.util.concurrent.ConcurrentHashMap<View, Int>()

    /**
     * 下载开始：直接驱动 QQ 气泡自带的 ProgressBar（AIOFileViewer 的 ViewBinding 字段），
     * 不额外加 View，避免气泡被撑开/带偏。同一次下载详情页也订阅同一进度。
     */
    private fun showBubbleProgress(viewer: Any, key: String): ReceiveSink {
        val button = downloadButtonOf(viewer)
        mainHandler.post {
            runCatching {
                if (button == null) return@runCatching
                if (progressViews.containsKey(button)) return@runCatching
                val bar = bubbleProgressBarOf(viewer) ?: return@runCatching
                progressViews[button] = bar
                progressBarVisibility[button] = bar.visibility
                bubbleViewerByKey[key] = viewer
                button.visibility = View.INVISIBLE
                bar.progress = 0
                bar.visibility = View.VISIBLE
            }.onFailure { LogUtils.e(TAG, "showBubbleProgress: ${it.message}") }
        }
        return ReceiveSink(
            onProgress = { percent, _, _ ->
                val bar = button?.let { progressViews[it] }
                if (bar != null && percent >= 0) mainHandler.post { bar.progress = percent }
            },
            onFinish = { success -> finishProgress(viewer, success) }
        )
    }

    /**
     * 取气泡自带的进度条：AIOFileViewer 的 ViewBinding（kotlin.Lazy 字段）里唯一的 ProgressBar。
     * 注意模块与宿主的 kotlin.Lazy 不是同一个 ClassLoader，不能直接 as Lazy，
     * 这里按类型名找字段、用反射调 getValue()。
     */
    private fun bubbleProgressBarOf(viewer: Any): ProgressBar? {
        var current: Class<*>? = viewer.javaClass
        while (current != null) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (field.type.name != "kotlin.Lazy") continue
                field.isAccessible = true
                val lazy = runCatching { field.get(viewer) }.getOrNull() ?: continue
                val binding = lazyValueOf(lazy) ?: continue
                val barField = findFieldByType(binding.javaClass, ProgressBar::class.java)
                    ?: continue
                runCatching { barField.get(binding) as? ProgressBar }.getOrNull()?.let { return it }
            }
            current = current.superclass
        }
        return null
    }

    /** 反射读 Kotlin Lazy 的值（宿主与模块的 kotlin.Lazy 不是同一个类） */
    private fun lazyValueOf(lazy: Any): Any? {
        var current: Class<*>? = lazy.javaClass
        while (current != null) {
            for (method in current.declaredMethods) {
                if (method.name != "getValue" || method.parameterTypes.isNotEmpty()) continue
                method.isAccessible = true
                return runCatching { method.invoke(lazy) }.getOrNull()
            }
            current = current.superclass
        }
        return null
    }

    /**
     * 页面上的暂停（那个 X / 百分比）：宿主暂停自己的下载时会调模型上的无参方法，
     * 把模型实例的无参 void 方法挂上，命中时取消我们的匿名下载。
     */
    private fun hookPagePause(fileView: Any) {
        runCatching {
            val activity = rawTypeFieldValue(fileView, "android.app.Activity") ?: return@runCatching
            val presenter = rawTypeFieldValue(
                activity, "com.tencent.mobileqq.filebrowser.FileBrowserPresenterBase"
            ) ?: return@runCatching
            val modelField = findPageModelField(presenter.javaClass) ?: return@runCatching
            modelField.isAccessible = true
            val model = modelField.get(presenter) ?: return@runCatching
            val modelClass = model.javaClass
            if (!hookedModelClasses.add(modelClass)) return@runCatching
            for (method in modelClass.declaredMethods) {
                if (method.returnType != Void.TYPE) continue
                if (method.parameterTypes.isNotEmpty()) continue
                if (Modifier.isStatic(method.modifiers)) continue
                method.isAccessible = true
                method.hookBefore { runCatching { cancelPageReceive(fileView) } }
            }
        }.onFailure { LogUtils.e(TAG, "hookPagePause: ${it.message}") }
    }

    /** 页面的模型字段：接口类型且没有 getFileName 的那个（有 getFileName 的是文件信息接口） */
    private fun findPageModelField(cls: Class<*>): java.lang.reflect.Field? {
        var current: Class<*>? = cls
        while (current != null) {
            for (field in current.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                val type = field.type
                if (!type.isInterface) continue
                if (type.name.startsWith("android.") || type.name.startsWith("java.")) continue
                if (runCatching { type.getMethod("getFileName") }.isSuccess) continue
                return field
            }
            current = current.superclass
        }
        return null
    }

    /** 命中页面暂停：交给统一的取消逻辑处理 */
    private fun cancelPageReceive(fileView: Any) {
        val entity = runCatching { fileEntityOf(fileView) }.getOrNull() ?: return
        cancelReceive(receiveKey(entity), fileView)
    }

    /** 取消接收：删掉半截文件、还原按钮文案、清掉气泡和预览页的进度 */
    private fun cancelReceive(key: String, pageFileView: Any?) {
        if (!inFlight.containsKey(key)) return
        cancelledKeys.add(key)
        downloadThreads[key]?.interrupt()
        downloadDest.remove(key)?.let { runCatching { it.delete() } }
        Toasts.showCustomToast("已取消下载")
        if (pageFileView != null) hideFileProgress(pageFileView, false)
        bubbleViewerByKey.remove(key)?.let { viewer ->
            if (viewer !== pageFileView) finishProgress(viewer, false)
        }
    }

    /** 详情页的进度订阅：立即可见，之后持续接收同一任务的进度 */
    private fun filePageSink(fileView: Any?): ReceiveSink {
        if (fileView != null) hookPagePause(fileView)
        showFileProgress(fileView)
        return ReceiveSink(
            onProgress = { percent, done, total -> updateFileProgress(fileView, percent, done, total) },
            onFinish = { success -> hideFileProgress(fileView, success) }
        )
    }

    /** 下载结束：移除进度条；成功保持按钮隐藏，失败恢复按钮方便重试 */
    private fun finishProgress(viewer: Any, success: Boolean) {
        val button = downloadButtonOf(viewer) ?: return
        bubbleViewerByKey.entries.removeAll { it.value === viewer }
        mainHandler.post {
            val bar = progressViews.remove(button)
            val original = progressBarVisibility.remove(button)
            if (bar != null) {
                bar.progress = 0
                bar.visibility = original ?: View.GONE
            }
            button.visibility = if (success) View.INVISIBLE else View.VISIBLE
        }
    }

    /** 复制按钮的布局参数，让进度条出现在按钮原来的位置（保留对齐规则） */
    private fun copyLayoutParams(button: View): ViewGroup.LayoutParams {
        val lp = button.layoutParams ?: return ViewGroup.LayoutParams(
            ViewGroup.LayoutParams.WRAP_CONTENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        )
        return when (lp) {
            is android.widget.RelativeLayout.LayoutParams ->
                android.widget.RelativeLayout.LayoutParams(lp)
            is android.widget.FrameLayout.LayoutParams ->
                android.widget.FrameLayout.LayoutParams(lp)
            is android.widget.LinearLayout.LayoutParams ->
                android.widget.LinearLayout.LayoutParams(lp)
            is ViewGroup.MarginLayoutParams -> ViewGroup.MarginLayoutParams(lp)
            else -> ViewGroup.LayoutParams(lp.width, lp.height)
        }
    }

    /** 按消息所属会话取群文件/私聊文件链接 */
    private fun fileUrl(viewer: Any, element: FileElement): String? {
        val uuid = element.fileUuid
        if (uuid.isNullOrEmpty()) return null
        val record = recordOf(viewer) ?: return null
        return if (record.chatType == 2) {
            val groupCode = groupUinOf(record).toLongOrNull() ?: 0L
            if (groupCode <= 0) "" else ExtraTool.getGroupFileUrl(groupCode, uuid, element.fileName)
        } else {
            ExtraTool.getC2CFileUrl(uuid, element.fileSubId)
        }
    }

    /** 群号：MsgRecord.peerUin 本身就是群号 */
    private fun groupUinOf(record: MsgRecord): String {
        val raw = record.peerUin.toString()
        if (raw.isNotEmpty() && raw.all { ch: Char -> ch in '0'..'9' }) return raw
        return me.lengyu.qedge.utils.qq.FriendTool.getUinFromUidWithCache(raw)
            .ifEmpty { raw }
    }

    // ====================================== 命名 ======================================

    /**
     * 落盘文件名：
     * - 去掉 QQ 为 APK 加上的 .1（xxx.apk.1 -> xxx.apk）
     * - 清理非法字符，空文件名回退 unnamed
     */
    private fun resolveFileName(raw: String?): String {
        var name = (raw ?: "").trim()
        if (name.isEmpty()) return "unnamed"
        val lower = name.lowercase(Locale.ROOT)
        // QQ 会把 apk 改名成 xxx.apk.1（本地重名还会落成 xxx.apk (1).1），统一还原
        if (lower.endsWith(".1") && lower.substring(0, lower.length - 2).endsWithAny("apk", "apks", "xapk")) {
            name = name.substring(0, name.length - 2)
        }
        name = name.replace(Regex("[\\\\/:*?\"<>|\\r\\n\\t]"), "_").trim()
        return name.ifEmpty { "unnamed" }
    }

    private fun String.endsWithAny(vararg ext: String): Boolean =
        ext.any { lowercase(Locale.ROOT).endsWith(".$it") }

    /** 重名时把 (1)、(2) 插在扩展名前面 */
    private fun uniqueFile(dir: File, name: String): File {
        var target = File(dir, name)
        if (!target.exists()) return target
        val dot = name.lastIndexOf('.')
        val base = if (dot > 0) name.substring(0, dot) else name
        val ext = if (dot > 0) name.substring(dot) else ""
        var index = 1
        while (target.exists()) {
            target = File(dir, "$base($index)$ext")
            index++
        }
        return target
    }

    private fun targetDir(): File {
        val hostPath = QQCurrentEnv.getHostPath()   // /storage/emulated/0/Android/data/<包名>/
        val recvName = if (HostInfo.isTIM) "TIMfile_recv" else "QQfile_recv"
        return File(hostPath, "Tencent/$recvName")
    }
}
