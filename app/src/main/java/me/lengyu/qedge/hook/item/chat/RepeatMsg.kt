package me.lengyu.qedge.hook.item.chat

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.ImageDecoder
import android.graphics.PixelFormat
import android.graphics.drawable.AnimatedImageDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.R
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.lifecycle.Parasitics
import me.lengyu.qedge.ui.components.dialogs.RepeatMsgAction
import me.lengyu.qedge.ui.components.dialogs.RepeatMsgActionDialog
import me.lengyu.qedge.ui.components.dialogs.showVideoParseSheet
import me.lengyu.qedge.ui.components.dialogs.RawTextDialog
import me.lengyu.qedge.ui.components.dialogs.TextInputDialog
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.reflect.ClassUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.plugin.bean.MsgData
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.utils.qq.ExtraTool
import me.lengyu.qedge.utils.qq.FriendTool
import me.lengyu.qedge.utils.qq.MsgTool
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.utils.qq.VideoParseTool
import com.tencent.qqnt.kernel.nativeinterface.MsgElement
import com.tencent.qqnt.kernel.nativeinterface.MsgRecord
import com.tencent.qqnt.kernelpublic.nativeinterface.Contact
import java.io.File
import java.lang.reflect.Method
import java.util.ArrayList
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
        /** 复读是否保留原消息的气泡/字体等特效（默认开启，即当前行为） */
        private const val CFG_KEEP_EFFECT = "repeat_msg_keep_effect"
        /** 按钮显示方式：1 = QQ 原生（仅走 P1）；2 = 增强（P1 + handleUIState 兜底，默认） */
        private const val CFG_MODE = "repeat_msg_mode"

        /** 反向复读：短按复读带 @ 的消息时，把原来的 @ 替换成艾特对方 */
        private const val CFG_REVERSE_AT = "repeat_reverse_at"
        /** 触发手势：false = 单击复读（默认），true = 双击复读 */
        private const val CFG_DOUBLE_TAP = "repeat_double_tap"
        private const val MODE_NATIVE = 1
        // setTag(int, Object) 的 key 必须是本应用资源 id，否则会抛
        // "The key must be an application-specific resource id."
        private val ICON_TAG_KEY = R.id.repeat_icon_tag
        /** 模板根布局上挂的覆盖层（右下方按钮） */
        private val OVERLAY_TAG_KEY = R.id.repeat_overlay_tag
        /** 根布局原来的 paddingBottom，撤掉覆盖层时还原 */
        private val PADDING_TAG_KEY = R.id.repeat_padding_tag
        /** 覆盖层挂法：根布局是 FrameLayout */
        private const val MODE_FRAME = 0
        /** 覆盖层挂法：根布局是竖向 LinearLayout，按钮直接作为最后一行 */
        private const val MODE_ROW = 1

        /** 自定义图标路径/修改时间的校验间隔：高频回调里不每次都碰文件系统 */
        private const val ICON_CHECK_INTERVAL_MS = 1000L

        /** 本地替换图片解码时的最长边，防止相册大图直接吃满内存 */
        private const val MAX_LOCAL_IMAGE_SIDE = 1440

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

        /** 挂在气泡本体上的自建按钮（用气泡容器的 tag 找到，避免重复创建） */
        private class OwnIcon(val view: ImageView)

        fun isEnabled(): Boolean {
            return ModuleConfig.getBoolean(SP_KEY, false)
        }

        /** true = QQ 原生（仅走 P1，不挂兜底）；false = 增强（P1 + 兜底），默认 QQ 原生 */
        fun isNativeMode(): Boolean {
            return ModuleConfig.getInt(CFG_MODE, 1) == MODE_NATIVE
        }

        /** VB 字段缓存：当前消息 / 气泡根视图 */
        private val itemFieldCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Any>()
        private val rootViewFieldCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Any>()

        /** 沿继承链按条件查字段（“没找到”也一起缓存） */
        private fun findFieldCached(
            clazz: Class<*>,
            cache: java.util.concurrent.ConcurrentHashMap<Class<*>, Any>,
            predicate: (java.lang.reflect.Field) -> Boolean
        ): java.lang.reflect.Field? {
            val cached = cache[clazz]
            if (cached != null) return if (cached === FIELD_NOT_FOUND) null else cached as java.lang.reflect.Field

            var current: Class<*>? = clazz
            var found: java.lang.reflect.Field? = null
            while (current != null && found == null) {
                found = current.declaredFields.firstOrNull(predicate)?.apply { isAccessible = true }
                current = current.superclass
            }
            cache[clazz] = found ?: FIELD_NOT_FOUND
            return found
        }

        @Volatile
        private var cachedBubbleBindMethod: Method? = null
        @Volatile
        private var bubbleBindSearched = false
        /** onBubbleBound 钩子是否已装上；装上后 P1 的 0×0 槽位交给它处理 */
        private var bubbleFallbackInstalled = false

        /** 气泡 VB 的状态回调（框架方法名，不混淆），P1 不跑的消息用它兜底 */
        @Synchronized
        private fun getBubbleBindMethod(hostCL: ClassLoader): Method? {
            cachedBubbleBindMethod?.let { return it }
            if (bubbleBindSearched) return null
            bubbleBindSearched = true
            return try {
                val vbClass = XposedHelpers.findClass(
                    "com.tencent.mobileqq.aio.msglist.holder.AIOBubbleMsgItemVB",
                    hostCL
                )
                vbClass.declaredMethods.firstOrNull {
                    it.name == "handleUIState" && it.parameterCount == 1
                }?.also { it.isAccessible = true }.also { cachedBubbleBindMethod = it }
            } catch (e: Exception) {
                LogUtils.e(TAG, "getBubbleBindMethod failed: ${e.message}")
                null
            }
        }

        /** 复读是否保留气泡/字体等特效：默认开启 */
        fun keepEffectEnabled(): Boolean {
            return ModuleConfig.getBoolean(CFG_KEEP_EFFECT, true)
        }

        /** 短按复读是否启用反向复读（原消息有 @ 时改为艾特对方）：默认关闭 */
        fun reverseAtEnabled(): Boolean {
            return ModuleConfig.getBoolean(CFG_REVERSE_AT, false)
        }

        /** 是否使用双击触发复读：默认关闭（单击复读） */
        fun doubleTapEnabled(): Boolean {
            return ModuleConfig.getBoolean(CFG_DOUBLE_TAP, false)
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
    private val doubleTapTimes = java.util.WeakHashMap<View, Long>()

    // ==================== 本地修改文本消息显示 ====================

    /** 本地修改后的文本消息：key = peerUid_msgId → 修改后的文本（仅内存，重启恢复） */
    private val editedTexts = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** 当前绑定过的消息条目根视图 → 所属消息 key，用于保存后立刻刷新可见气泡 */
    private val trackedItemRoots = java.util.WeakHashMap<View, String>()

    /** 挂在消息根视图上的本地修改标记：记录原文与目标 TextView，恢复原文时用 */
    private class EditedViewTag(
        val key: String,
        val originalChars: CharSequence,
        val textView: TextView
    )

    private fun editKeyOf(record: MsgRecord): String {
        val seq = if (record.msgId != 0L) record.msgId else record.msgSeq
        return "${record.peerUid}_$seq"
    }

    /**
     * 取出消息里的文字部分：纯文本消息就是全文，图文/图+文混排就是气泡里那段文字。
     * 没有任何文字元素（纯图片、语音、文件等）返回 null。
     */
    private fun plainTextOf(record: MsgRecord): String? {
        val elements = record.elements ?: return null
        val text = elements
            .filter { it.elementType == 1 }
            .mapNotNull { it.textElement?.content }
            .joinToString("")
        return text.ifEmpty { null }
    }

    /** 在消息视图里按内容找到显示原文的那一个 TextView（气泡文本） */
    private fun findTextViewByText(root: View, text: String, depth: Int = 0): TextView? {
        if (depth > 12) return null
        if (root is TextView && root.text?.toString() == text) return root
        if (root !is ViewGroup) return null
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i) ?: continue
            findTextViewByText(child, text, depth + 1)?.let { return it }
        }
        return null
    }

    /** view 是否还在 root 这棵子树里（防止列表复用后旧 TextView 指向别处） */
    private fun isUnder(view: View, root: View): Boolean {
        var current: View? = view
        var depth = 0
        while (current != null && depth < 16) {
            if (current === root) return true
            current = current.parent as? View
            depth++
        }
        return false
    }

    /**
     * 把本地文本修改应用到某条消息视图上：有修改就替换气泡文字，修改被清除时还原原文。
     * 视图被回收给别的消息时只清掉旧标记，绝不回写旧原文（否则会覆盖新消息的文字）。
     */
    private fun applyLocalTextEdit(root: View, record: MsgRecord) {
        val key = editKeyOf(record)
        val applied = root.getTag(R.id.repeat_edit_tag) as? EditedViewTag
        if (applied != null && applied.key != key) {
            root.setTag(R.id.repeat_edit_tag, null)
            return
        }

        val edited = editedTexts[key]
        if (edited == null) {
            if (applied != null) {
                runCatching { applied.textView.text = applied.originalChars }
                root.setTag(R.id.repeat_edit_tag, null)
            }
            return
        }

        val original = plainTextOf(record) ?: return
        var target = applied?.takeIf { it.key == key }?.textView
        if (target == null || !isUnder(target, root)) {
            // 首次修改（或视图被重建）：先按原文定位气泡文本，找不到再按已修改后的文字找
            val byOriginal = findTextViewByText(root, original)
            val found = byOriginal ?: findTextViewByText(root, edited) ?: return
            target = found
            val originalChars: CharSequence = if (byOriginal != null) (found.text ?: original) else original
            root.setTag(R.id.repeat_edit_tag, EditedViewTag(key, originalChars, found))
        }
        if (target.text?.toString() != edited) {
            target.text = edited
        }
    }

    /**
     * 保存/清除本地文本修改，并立刻刷新已绑定过这条消息的可见气泡。
     * 传入空串视为恢复原文。
     */
    private fun setLocalTextEdit(record: MsgRecord, newText: String) {
        val key = editKeyOf(record)
        val original = plainTextOf(record) ?: return
        if (newText.isBlank() || newText == original) {
            editedTexts.remove(key)
            Toasts.showCustomToast("已恢复原文本")
        } else {
            editedTexts[key] = newText
            Toasts.showCustomToast("已修改本机显示")
        }

        val snapshot = trackedRootsSnapshot()
        for ((root, rootKey) in snapshot) {
            if (rootKey != key) continue
            runCatching { applyLocalTextEdit(root, record) }
        }
    }

    /** WeakHashMap 的条目可能被 GC 并发清掉，拷贝时兜一下 */
    private fun trackedRootsSnapshot(): List<Pair<View, String>> =
        runCatching { trackedItemRoots.entries.map { it.key to it.value } }.getOrElse { emptyList() }

    // ==================== 本地替换图片显示 ====================

    /**
     * 本地替换后的图片：key = peerUid_msgId → (图片序号 → 替换图)。
     * 多图/图文混排消息可以同时替换其中任意多张。
     */
    private val replacedImages =
        java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<Int, LocalImage>>()

    /** 等宿主把相册结果送回来的回调（宿主不认识这个请求码，结果由这里吞掉） */
    private val pendingImagePick =
        java.util.concurrent.ConcurrentHashMap<Int, (Int, Intent?) -> Unit>()

    /** 自增请求码，避免和宿主自己的请求码撞车，也避免上一次未消费的回调串味 */
    private val pickRequestSeed = java.util.concurrent.atomic.AtomicInteger(0x5E1100)
    private var resultHookInstalled = false

    /** 解码后的替换图：动图（GIF/WebP）是 AnimatedImageDrawable，会一直播放 */
    private class LocalImage(val drawable: Drawable, val width: Int, val height: Int)

    /** 已经贴到某个条目上的一张替换图：记录目标 ImageView、叠加层与原始尺寸 */
    private class AppliedImage(
        val index: Int,
        val view: View,
        val wrapper: CenterCropDrawable,
        val image: LocalImage,
        /** 原 LayoutParams 的宽高，撤回时写回 */
        val originalLpWidth: Int,
        val originalLpHeight: Int,
        /** 原图显示出来的宽高，作为新图尺寸的计算基准，避免多次修改后越来越小 */
        val boxWidth: Int,
        val boxHeight: Int
    ) {
        /** 跟随目标视图尺寸变化同步叠加层边界（宿主自己调整大小时也不会画歪） */
        var layoutListener: View.OnLayoutChangeListener? = null
    }

    /** 挂在消息根视图上的标记：一条消息可能有多张图片被替换，按序号各自叠加 */
    private class ReplacedImagesTag(val key: String) {
        val applied = HashMap<Int, AppliedImage>()
    }

    /**
     * 叠加在图片上、按视图尺寸居中裁剪绘制的 Drawable。
     * 内层可以是普通图也可以是动图：把回调转到自己身上，动图的重绘请求能顺着 overlay 生效。
     * 放在 ViewOverlay 里不参与布局，也不会拦截触摸，宿主的点击逻辑保持不变。
     */
    private class CenterCropDrawable(private val inner: Drawable) : Drawable(), Drawable.Callback {

        init {
            inner.callback = this
        }

        override fun draw(canvas: Canvas) {
            val b = bounds
            if (b.isEmpty) return
            val iw = inner.intrinsicWidth
            val ih = inner.intrinsicHeight
            if (iw <= 0 || ih <= 0) return
            val scale = maxOf(b.width().toFloat() / iw, b.height().toFloat() / ih)
            val dx = b.left + (b.width() - iw * scale) / 2f
            val dy = b.top + (b.height() - ih * scale) / 2f
            canvas.save()
            canvas.clipRect(b)
            canvas.translate(dx, dy)
            canvas.scale(scale, scale)
            inner.setBounds(0, 0, iw, ih)
            inner.draw(canvas)
            canvas.restore()
        }

        override fun setAlpha(alpha: Int) {
            inner.alpha = alpha
        }

        override fun setColorFilter(colorFilter: ColorFilter?) {
            inner.colorFilter = colorFilter
        }

        @Deprecated("Deprecated in Java")
        override fun getOpacity(): Int = PixelFormat.TRANSLUCENT

        override fun invalidateDrawable(who: Drawable) {
            invalidateSelf()
        }

        override fun scheduleDrawable(who: Drawable, what: Runnable, `when`: Long) {
            scheduleSelf(what, `when`)
        }

        override fun unscheduleDrawable(who: Drawable, what: Runnable) {
            unscheduleSelf(what)
        }
    }

    /** 消息里图片元素的个数（图文混排 / 多图消息会大于 1） */
    private fun picCountOf(record: MsgRecord): Int =
        record.elements?.count { it.elementType == 2 } ?: 0

    private class ImageTargetGroups(val main: List<View>, val quote: List<View>)

    /**
     * 收集消息条目里的图片视图并分成两组：
     * main = 消息自己的图片（按显示顺序），quote = 引用预览里的缩略图（按显示顺序）。
     * 必须从条目根布局扫描：引用消息的内容（AIOReplyLinearLayout）是把引用卡片和
     * 自己内容合在一起的布局，按容器分不出来，只能按“引用卡片在上、自己内容在下”
     * 的顺序 + 自己的图片元素个数来切分。
     */
    private fun collectImageTargets(root: View, record: MsgRecord): ImageTargetGroups {
        val scanRoot: ViewGroup = root as? ViewGroup
            ?: return ImageTargetGroups(emptyList(), emptyList())
        val bubble = findBubbleInTemplate(scanRoot, 0)
        val minSide = (24 * root.resources.displayMetrics.density).toInt()
        val all = ArrayList<View>()
        val location = IntArray(2)

        fun scan(view: View) {
            if (view is ImageView && view.getTag(ICON_TAG_KEY) == null &&
                view.visibility == View.VISIBLE &&
                view.width >= minSide && view.height >= minSide
            ) {
                all.add(view)
            }
            if (view is ViewGroup) {
                for (i in 0 until view.childCount) {
                    view.getChildAt(i)?.let { scan(it) }
                }
            }
        }
        scan(scanRoot)
        if (all.isEmpty()) return ImageTargetGroups(emptyList(), emptyList())

        // 排除消息条目里位于气泡横向范围之外的图（发送者头像在气泡左侧/右侧，不在内容列里）
        if (bubble != null && bubble.width > 0) {
            val bubbleLoc = IntArray(2)
            bubble.getLocationInWindow(bubbleLoc)
            val bubbleLeft = bubbleLoc[0]
            val bubbleRight = bubbleLeft + bubble.width
            all.removeAll { view ->
                val loc = IntArray(2)
                view.getLocationInWindow(loc)
                val left = loc[0]
                val right = left + view.width
                right <= bubbleLeft || left >= bubbleRight
            }
            if (all.isEmpty()) return ImageTargetGroups(emptyList(), emptyList())
        }

        // 极小的角标/表情反应图标不参与排序（保留小尺寸引用缩略图，阈值取最大图的 1/16）
        val maxAllArea = all.maxOf { it.width * it.height }
        all.removeAll { it.width * it.height < maxAllArea / 16 }

        // 用屏幕绝对坐标排序（top/left 是相对各自父容器的，嵌套网格里会排错）
        all.sortWith(compareBy(
            {
                it.getLocationInWindow(location)
                location[1]
            },
            {
                it.getLocationInWindow(location)
                location[0]
            }
        ))

        val main = ArrayList<View>()
        val quote = ArrayList<View>()
        val hasReply = record.elements?.any { it.replyElement != null } == true
        val picCount = picCountOf(record)
        if (hasReply) {
            if (picCount <= 0) {
                // 纯引用别人图片（自己没发图）：所有候选都是引用图
                quote.addAll(all)
            } else if (all.size <= picCount) {
                main.addAll(all)
            } else {
                // 引用卡片在上、自己内容在下：最后 picCount 张是自己的图，前面的都是引用图
                val split = all.size - picCount
                quote.addAll(all.subList(0, split))
                main.addAll(all.subList(split, all.size))
            }
        } else {
            main.addAll(all)
        }

        // 引用预览里的头像/小图标（一般 ≤36dp）不算引用图片，缩略图至少 44dp
        val quoteMinSide = (44 * root.resources.displayMetrics.density).toInt()
        quote.removeAll { it.width < quoteMinSide || it.height < quoteMinSide }

        // 面积明显偏小的（表情、角标、占位小图标）不参与排序
        val maxMainArea = main.maxOfOrNull { it.width * it.height } ?: 0
        if (maxMainArea > 0) main.removeAll { it.width * it.height < maxMainArea / 4 }
        val maxQuoteArea = quote.maxOfOrNull { it.width * it.height } ?: 0
        if (maxQuoteArea > 0) quote.removeAll { it.width * it.height < maxQuoteArea / 4 }
        return ImageTargetGroups(main, quote)
    }

    /**
     * 找第 index 张图片对应的 ImageView：
     * index >= 0 表示主消息自己的第 index 张图；index < 0 表示引用预览里的第 (-index - 1) 张图。
     * 找不到对应序号时返回 null，宁可不贴也不能贴到别的图上。
     */
    private fun findImageTarget(root: View, record: MsgRecord, index: Int): View? {
        val groups = collectImageTargets(root, record)
        return if (index < 0) {
            groups.quote.getOrNull(-index - 1)
        } else {
            groups.main.getOrNull(index)
        }
    }

    /** 引用预览里可替换的图片数量（直接看当前消息视图里的引用预览容器） */
    private fun quoteImageCount(record: MsgRecord, root: View?): Int {
        if (root == null) return 0
        return runCatching { collectImageTargets(root, record).quote.size }.getOrDefault(0)
    }

    /** 摘掉一张已贴上的替换图：移除叠加层、停掉动图、把视图尺寸还原 */
    private fun detachApplied(applied: AppliedImage) {
        applied.layoutListener?.let { runCatching { applied.view.removeOnLayoutChangeListener(it) } }
        applied.layoutListener = null
        runCatching { applied.view.overlay.remove(applied.wrapper) }
        // 动图要停掉并断开回调，否则会一直在后台请求重绘
        runCatching {
            (applied.image.drawable as? AnimatedImageDrawable)?.stop()
            applied.image.drawable.callback = null
        }
        // 把视图尺寸还原成原图时的布局参数，让气泡重新测量
        runCatching {
            val lp = applied.view.layoutParams ?: return@runCatching
            if (lp.width == applied.originalLpWidth && lp.height == applied.originalLpHeight) return@runCatching
            lp.width = applied.originalLpWidth
            lp.height = applied.originalLpHeight
            applied.view.layoutParams = lp
            applied.view.requestLayout()
        }
    }

    private fun detachAll(tag: ReplacedImagesTag) {
        tag.applied.values.forEach { detachApplied(it) }
        tag.applied.clear()
    }

    /** 在原图显示框内按新图宽高比算尺寸（等比缩放，不放大超出原框） */
    private fun fitSizeInBox(image: LocalImage, boxWidth: Int, boxHeight: Int): Pair<Int, Int> {
        if (boxWidth <= 0 || boxHeight <= 0 || image.width <= 0 || image.height <= 0) {
            return boxWidth to boxHeight
        }
        val targetAspect = image.width.toFloat() / image.height
        val boxAspect = boxWidth.toFloat() / boxHeight
        return if (targetAspect >= boxAspect) {
            val width = boxWidth
            width to (width / targetAspect).toInt().coerceAtLeast(1)
        } else {
            val height = boxHeight
            (height * targetAspect).toInt().coerceAtLeast(1) to height
        }
    }

    /** 按新图比例改图片视图的宽高，让气泡跟着变形；叠加层边界随后按实际尺寸刷新 */
    private fun applyImageSize(applied: AppliedImage) {
        runCatching {
            val lp = applied.view.layoutParams ?: return@runCatching
            val (width, height) = fitSizeInBox(applied.image, applied.boxWidth, applied.boxHeight)
            if (lp.width == width && lp.height == height) return@runCatching
            lp.width = width
            lp.height = height
            applied.view.layoutParams = lp
            applied.view.requestLayout()
        }
        applied.view.post {
            runCatching { applied.wrapper.setBounds(0, 0, applied.view.width, applied.view.height) }
        }
    }

    /**
     * 把本地替换的图片逐张叠到消息视图上；替换被清除或视图被回收给别的消息时移除对应叠加层。
     */
    private fun applyLocalImageReplace(root: View, record: MsgRecord) {
        val key = editKeyOf(record)
        var tag = root.getTag(R.id.repeat_image_tag) as? ReplacedImagesTag

        // 视图被回收给别的消息：只摘掉叠加层，绝不把旧图贴到新消息上
        if (tag != null && tag.key != key) {
            detachAll(tag)
            tag = null
            root.setTag(R.id.repeat_image_tag, null)
        }

        val replacements = replacedImages[key]
        if (replacements.isNullOrEmpty()) {
            if (tag != null) {
                detachAll(tag)
                root.setTag(R.id.repeat_image_tag, null)
            }
            return
        }
        if (tag == null) {
            tag = ReplacedImagesTag(key)
            root.setTag(R.id.repeat_image_tag, tag)
        }

        // 先撤掉已经不成立的：替换被删、换了新图、或目标视图被复用走了
        val iterator = tag.applied.entries.iterator()
        while (iterator.hasNext()) {
            val entry = iterator.next()
            val applied = entry.value
            val image = replacements[entry.key]
            if (image == null || image !== applied.image || !isUnder(applied.view, root)) {
                detachApplied(applied)
                iterator.remove()
            }
        }

        // 再给还没贴上的新图叠加
        for ((index, image) in replacements) {
            val existing = tag.applied[index]
            if (existing != null) {
                // 已经贴好，重新套一遍尺寸（宿主可能把布局参数改回去了）
                applyImageSize(existing)
                continue
            }
            val target = findImageTarget(root, record, index) ?: continue
            if (target.width <= 0 || target.height <= 0) continue
            val lp = target.layoutParams
            val wrapper = CenterCropDrawable(image.drawable)
            wrapper.setBounds(0, 0, target.width, target.height)
            target.overlay.add(wrapper)
            // 动图需要在挂上去之后启动；静态图这个分支不会命中
            (image.drawable as? AnimatedImageDrawable)?.start()
            val applied = AppliedImage(
                index = index,
                view = target,
                wrapper = wrapper,
                image = image,
                originalLpWidth = lp?.width ?: target.width,
                originalLpHeight = lp?.height ?: target.height,
                boxWidth = target.width,
                boxHeight = target.height
            )
            // 目标视图自己变尺寸（图片加载完、宿主重排）时同步叠加层边界，避免画错位置
            val listener = View.OnLayoutChangeListener { view, _, _, _, _, _, _, _, _ ->
                runCatching { applied.wrapper.setBounds(0, 0, view.width, view.height) }
            }
            applied.layoutListener = listener
            target.addOnLayoutChangeListener(listener)
            tag.applied[index] = applied
            applyImageSize(applied)
        }
    }

    /** 保存替换图并刷新已绑定过这条消息的可见气泡 */
    private fun setLocalImageReplace(record: MsgRecord, image: LocalImage, index: Int) {
        val key = editKeyOf(record)
        val map = replacedImages.getOrPut(key) { java.util.concurrent.ConcurrentHashMap() }
        map[index] = image
        refreshTrackedImage(record)
        val tip = when {
            index < 0 -> "已替换本机引用图片"
            picCountOf(record) > 1 -> "已替换本机第 ${index + 1} 张"
            else -> "已替换本机显示"
        }
        Toasts.showCustomToast(tip)
    }

    private fun refreshTrackedImage(record: MsgRecord) {
        val key = editKeyOf(record)
        val snapshot = trackedRootsSnapshot()
        for ((root, rootKey) in snapshot) {
            if (rootKey != key) continue
            runCatching { applyLocalImageReplace(root, record) }
        }
    }

    /**
     * 解码相册选中的图片：GIF/动态 WebP 走 ImageDecoder，拿到的 AnimatedImageDrawable 会一直播放；
     * 静态图同样走 ImageDecoder（最长边限制在 1440，避免大图吃满内存）。
     */
    private fun decodePickedImage(context: Context, uri: Uri): LocalImage? {
        val resolver = context.contentResolver ?: return null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            return runCatching {
                var outWidth = 0
                var outHeight = 0
                val drawable = ImageDecoder.decodeDrawable(
                    ImageDecoder.createSource(resolver, uri)
                ) { decoder, info, _ ->
                    val width = info.size.width
                    val height = info.size.height
                    outWidth = width
                    outHeight = height
                    val maxSide = maxOf(width, height)
                    if (maxSide > MAX_LOCAL_IMAGE_SIDE && width > 0 && height > 0) {
                        val scale = MAX_LOCAL_IMAGE_SIDE.toFloat() / maxSide
                        outWidth = (width * scale).toInt().coerceAtLeast(1)
                        outHeight = (height * scale).toInt().coerceAtLeast(1)
                        decoder.setTargetSize(outWidth, outHeight)
                    }
                }
                val width = outWidth.takeIf { it > 0 } ?: drawable.intrinsicWidth
                val height = outHeight.takeIf { it > 0 } ?: drawable.intrinsicHeight
                if (width <= 0 || height <= 0) null else LocalImage(drawable, width, height)
            }.getOrNull()
        }
        // 8.0 以下没有 ImageDecoder：动图会退化成静图
        val bitmap = decodePickedBitmap(context, uri) ?: return null
        return LocalImage(BitmapDrawable(context.resources, bitmap), bitmap.width, bitmap.height)
    }

    /** 老系统兜底：按最长边 1440 采样解码静图 */
    private fun decodePickedBitmap(context: Context, uri: Uri): Bitmap? {
        val resolver = context.contentResolver ?: return null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / sample > MAX_LOCAL_IMAGE_SIDE ||
            bounds.outHeight / sample > MAX_LOCAL_IMAGE_SIDE
        ) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply { inSampleSize = sample }
        return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
    }

    /**
     * 打开系统相册选图。宿主的请求码不认识，结果在 dispatchActivityResult 里被我们截获。
     */
    private fun pickImageForRecord(hostActivity: Activity, record: MsgRecord, index: Int) {
        val requestCode = pickRequestSeed.incrementAndGet()
        pendingImagePick[requestCode] = { resultCode, data ->
            val uri = if (resultCode == Activity.RESULT_OK) data?.data else null
            if (uri != null) {
                val appContext = hostActivity.applicationContext ?: hostActivity
                ModuleScope.launchIOJava(TAG) {
                    val image = runCatching { decodePickedImage(appContext, uri) }.getOrNull()
                    hostActivity.runOnUiThread {
                        if (image == null) {
                            Toasts.showCustomToast("读取图片失败")
                        } else {
                            setLocalImageReplace(record, image, index)
                        }
                    }
                }
            }
        }
        val intent = Intent(Intent.ACTION_GET_CONTENT).apply {
            type = "image/*"
            addCategory(Intent.CATEGORY_OPENABLE)
        }
        try {
            hostActivity.startActivityForResult(intent, requestCode)
        } catch (e: Throwable) {
            pendingImagePick.remove(requestCode)
            Toasts.showCustomToast("无法打开相册: ${e.message}")
        }
    }

    /**
     * 截获宿主 Activity 的结果分发：请求码是我们发出的才处理，并跳过宿主原逻辑，
     * 免得它拿一个不认识的请求码去做事。
     */
    private fun installActivityResultHook() {
        if (resultHookInstalled) return
        try {
            XposedBridge.hookAllMethods(
                Activity::class.java,
                "dispatchActivityResult",
                object : XC_MethodHook() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        try {
                            val args = param.args ?: return
                            var code = -1
                            var resultCode = 0
                            for (i in args.indices) {
                                val value = args[i] as? Int ?: continue
                                if (!pendingImagePick.containsKey(value)) continue
                                code = value
                                resultCode = args.getOrNull(i + 1) as? Int ?: 0
                                break
                            }
                            if (code == -1) return
                            val callback = pendingImagePick.remove(code) ?: return
                            val data = args.firstOrNull { it is Intent } as? Intent
                            param.result = null
                            callback(resultCode, data)
                        } catch (_: Throwable) {
                        }
                    }
                }
            )
            resultHookInstalled = true
        } catch (e: Throwable) {
            LogUtils.e(TAG, "installActivityResultHook failed: ${e.message}")
        }
    }

    override fun onInit(): Boolean {
        return true
    }

    override fun onHook() {
        val hostCL = ReflectUtils.hostClassLoader ?: return
        // 相册选图的结果要从宿主 Activity 里截回来
        installActivityResultHook()
        try {
            val targetMethod = getTargetMethod(hostCL)
            if (targetMethod == null) {
                LogUtils.e(TAG, "repeatMsg method not found")
                return
            }
            targetMethod.hookAfter { param ->
                onHandleIntent(param)
            }

            // 增强模式：特殊消息（P1 不跑 / 槽位 0×0）走气泡状态回调兜底，把按钮放进消息下方。
            // QQ 原生模式只保留 P1，不挂兜底。
            if (!isNativeMode()) {
                val bubbleBind = getBubbleBindMethod(hostCL)
                if (bubbleBind == null) {
                    LogUtils.e(TAG, "bubble handleUIState not found, fallback disabled")
                } else {
                    bubbleFallbackInstalled = true
                    bubbleBind.hookAfter { param ->
                        onBubbleBound(param)
                    }
                }
            }
        } catch (e: Exception) {
            LogUtils.e(TAG, "onHook failed: ${e.message}")
        }
    }

    /**
     * QQ 的 +1 图标自带一个专属槽位（icon 的父 FrameLayout，位于气泡右侧），
     * 但槽位尺寸是按 measure 结果算的：图标 GONE 时会被量成 0×0，只改图标可见性没用。
     * 这里：隐藏 QQ 图标 → 槽位设为 VISIBLE → 槽位里放自己的图标 → requestLayout
     * 让模板重新测量，槽位就会拿到正常尺寸。
     */
    private fun onHandleIntent(param: XC_MethodHook.MethodHookParam) {
        try {
            if (!isEnabled()) return

            val lazyField = getLazyField(param.thisObject.javaClass) ?: return
            val lazy = lazyField.get(param.thisObject) ?: return
            val qqIcon = invokeNoArg(lazy, lazyValueMethodCache, "getValue") as? ImageView ?: return

            val aioMsgItem = param.args.getOrNull(1) ?: return
            val msgRecord = invokeNoArg(aioMsgItem, msgRecordMethodCache, "getMsgRecord") as? MsgRecord ?: return
            // 灰字提示（msgType 5，如"加入了群聊"）不显示复读按钮
            if (msgRecord.msgType == 5) return

            if (qqIcon.visibility != View.GONE) {
                qqIcon.visibility = View.GONE
            }

            val slot = qqIcon.parent as? ViewGroup ?: return
            if (slot.visibility != View.VISIBLE) {
                slot.visibility = View.VISIBLE
            }

            val icon = ensureOwnIcon(slot)
            applyRepeatButton(icon, msgRecord)

            // 原生模式没有 onBubbleBound，这里也记录条目根视图，保证文本/图片修改能落到当前气泡
            if (editedTexts.isNotEmpty() || replacedImages.isNotEmpty()) {
                val editRoot = findItemRoot(slot)
                if (editRoot != null) {
                    val bindKey = editKeyOf(msgRecord)
                    trackedItemRoots[editRoot] = bindKey
                    editRoot.post {
                        // 视图可能已经被回收给别的消息，key 对不上就什么都不做
                        if (trackedItemRoots[editRoot] != bindKey) return@post
                        applyLocalTextEdit(editRoot, msgRecord)
                        applyLocalImageReplace(editRoot, msgRecord)
                    }
                }
            }

            // 让模板重新测量，把 GONE 时量成 0×0 的槽位撑回正常尺寸
            var current: View? = slot
            var depth = 0
            while (current != null && depth < 3) {
                current.requestLayout()
                current = current.parent as? View
                depth++
            }

            // 槽位有尺寸：直接留在 QQ +1 原生位置（气泡右侧），不做平移 —— 以前这样所有消息都能显示。
            // 槽位 0×0（这类消息本身不显示 +1）：交给 onBubbleBound 放到气泡右下方的覆盖层，
            // 它能拿到条目根布局；只有 onBubbleBound 没装上时才在这里按父链猜根布局。
            icon.post {
                if (slot.width > 0 && slot.height > 0) return@post
                if (bubbleFallbackInstalled) return@post
                val bubble = (slot.parent as? ViewGroup)?.let { findBubbleInTemplate(it, 0) } ?: return@post
                val itemRoot = findItemRoot(slot) ?: return@post
                relocateToOverlay(itemRoot, bubble, icon, msgRecord)
            }
        } catch (e: Exception) {
            LogUtils.e(TAG, "onHandleIntent: ${e.message}")
        }
    }

    /** 特殊消息兜底：P1 不跑的消息把按钮塞进气泡本体内，显示在消息下方 */
    private fun onBubbleBound(param: XC_MethodHook.MethodHookParam) {
        try {
            if (!isEnabled()) return
            val vb = param.thisObject ?: return

            val msgItemField = findFieldCached(vb.javaClass, itemFieldCache) {
                it.type.name == "com.tencent.mobileqq.aio.msg.AIOMsgItem"
            } ?: return
            val msgItem = msgItemField.get(vb) ?: return
            val msgRecord = invokeNoArg(msgItem, msgRecordMethodCache, "getMsgRecord") as? MsgRecord ?: return
            if (msgRecord.chatType != 1 && msgRecord.chatType != 2 && msgRecord.chatType != 100) return
            // 灰字提示不显示复读按钮
            if (msgRecord.msgType == 5) return

            val rootField = findFieldCached(vb.javaClass, rootViewFieldCache) {
                it.type == View::class.java
            } ?: return
            val root = rootField.get(vb) as? ViewGroup ?: return

            // 记录条目根视图 → 消息 key，保存本地文本修改时能立刻刷新到可见气泡
            val bindKey = editKeyOf(msgRecord)
            trackedItemRoots[root] = bindKey

            // 延迟到当前帧绑定结束再判断，保证 QQ 自己的状态设置已经完成。
            root.post {
                // post 可能晚于视图被回收复用：根视图已经换成别的消息时不能再拿旧 msgRecord 操作
                if (trackedItemRoots[root] != bindKey) return@post
                // 有本地文本修改（或上一轮留下的标记）时，把气泡文字换成修改后的内容
                if (editedTexts.isNotEmpty() || root.getTag(R.id.repeat_edit_tag) != null) {
                    applyLocalTextEdit(root, msgRecord)
                }
                if (root.width == 0 || root.height == 0) return@post
                // 有本地替换图（或上一轮留下的标记）时把叠加层重新贴上去
                if (replacedImages.isNotEmpty() || root.getTag(R.id.repeat_image_tag) != null) {
                    applyLocalImageReplace(root, msgRecord)
                }
                val bubble = findBubbleInTemplate(root, 0)

                // 模板之前挂过覆盖层（宿主可能是根布局，也可能是气泡容器）：按钮还在里面就按当前气泡
                // 重新定位；被 P1 搬回槽位则撤掉
                val existing = findOwnIconView(root, 0)
                val holder = root.getTag(OVERLAY_TAG_KEY) as? OverlayHolder
                    ?: (existing?.parent as? ViewGroup)?.getTag(OVERLAY_TAG_KEY) as? OverlayHolder
                if (holder != null) {
                    if (holder.icon.parent !== holder.container) {
                        detachOverlay(holder.host)
                        return@post
                    }
                    holder.bubble = bubble
                    positionOverlay(holder)
                    applyRepeatButton(holder.icon, msgRecord)
                    return@post
                }

                // 已经有按钮：在 +1 槽位里（P1 或上一次兜底放的）就留在原生位置，等布局给它尺寸；
                // 模板会被别的消息回收复用，按钮上的消息引用必须每次绑定都刷新，否则会复读成上一条
                if (existing != null) {
                    applyRepeatButton(existing, msgRecord)
                    (existing.parent as? ViewGroup)?.takeIf { it.getTag(ICON_TAG_KEY) is OwnIcon }?.let { slot ->
                        // QQ 刷新状态时会把这条消息的 +1 槽位重新设成 GONE/0×0（例如发完复读后它不再是
                        // 最后一条），按钮在槽位里跟着消失；这里重新撑开槽位
                        if (slot.visibility != View.VISIBLE || slot.width == 0 || slot.height == 0) {
                            slot.visibility = View.VISIBLE
                            slot.layoutParams?.let { lp ->
                                if (lp.width == 0 || lp.height == 0) {
                                    lp.width = ViewGroup.LayoutParams.WRAP_CONTENT
                                    lp.height = ViewGroup.LayoutParams.WRAP_CONTENT
                                    slot.layoutParams = lp
                                }
                            }
                            requestSlotLayout(slot)
                        }
                        return@post
                    }
                    if (existing.width > 0 && existing.height > 0) return@post
                    if (bubble != null) relocateToOverlay(root, bubble, existing, msgRecord)
                    return@post
                }

                // P1 不处理的消息：模板里其实还留着 QQ 的 +1 槽位（FrameLayout，因为图标 GONE 被量成 0×0），
                // 把按钮放进去撑开，就是气泡右侧的原生位置；找不到槽位才退回气泡右下方的覆盖层
                val slot = if (bubble != null) findEmptySlot(root, bubble) else null
                if (slot != null) {
                    val icon = ensureOwnIcon(slot)
                    applyRepeatButton(icon, msgRecord)
                    requestSlotLayout(slot)
                    return@post
                }
                if (bubble == null) return@post
                relocateToOverlay(root, bubble, createOwnIcon(root.context), msgRecord)
            }
        } catch (e: Exception) {
            LogUtils.e(TAG, "onBubbleBound: ${e.message}")
        }
    }

    /**
     * 找模板里空着的 +1 槽位：根布局的直接子 FrameLayout，可见但 0×0（里面的 QQ 图标是 GONE），
     * 左边缘贴着气泡右边缘。这类消息 QQ 不会跑 P1 组件，只能由我们往槽位里放按钮。
     */
    private fun findEmptySlot(root: ViewGroup, bubble: ViewGroup): ViewGroup? {
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i) as? FrameLayout ?: continue
            if (child.visibility != View.VISIBLE || child.width > 0 || child.height > 0) continue
            // 收到的消息槽位在气泡右侧，自己发的在左侧；都贴着气泡下半部分
            val besideBubble = Math.abs(child.left - bubble.right) <= 4 || Math.abs(child.right - bubble.left) <= 4
            if (!besideBubble || child.top < bubble.top + bubble.height / 2) continue
            // 槽位里只应该有 QQ 自己的 +1 图标
            if (child.childCount > 1) continue
            if (child.childCount == 1 && child.getChildAt(0) !is ImageView) continue
            return child
        }
        return null
    }

    /** 让模板重新测量，把 0×0 的槽位撑回正常尺寸 */
    private fun requestSlotLayout(slot: View) {
        var current: View? = slot
        var depth = 0
        while (current != null && depth < 3) {
            current.requestLayout()
            current = current.parent as? View
            depth++
        }
    }

    /**
     * 找到我们已经挂的按钮本体：OwnIcon 标记在按钮自身或它的父容器上；
     * applyRepeatButton 之后按钮自身的标记会变成 RepeatTag，也要认。
     */
    private fun findOwnIconView(parent: ViewGroup, depth: Int): ImageView? {
        if (depth > 10) return null
        (parent.getTag(ICON_TAG_KEY) as? OwnIcon)?.let { return it.view }
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i) ?: continue
            if (child is ImageView) {
                val tag = child.getTag(ICON_TAG_KEY)
                if (tag is RepeatTag) return child
                (tag as? OwnIcon)?.let { return it.view }
            }
            if (child is ViewGroup) findOwnIconView(child, depth + 1)?.let { return it }
        }
        return null
    }

    /** 在 TemplateLayout 里找气泡本体 BubbleLayoutCompatPress */
    private fun findBubbleInTemplate(parent: ViewGroup, depth: Int): ViewGroup? {
        if (depth > 3) return null
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i) ?: continue
            if (child.javaClass.simpleName.contains("BubbleLayoutCompatPress")) {
                return child as? ViewGroup
            }
            if (child is ViewGroup) {
                findBubbleInTemplate(child, depth + 1)?.let { return it }
            }
        }
        return null
    }

    /** 沿父链向上，找到 RecyclerView 直接持有的那一层，即消息条目的根布局；找不到返回 null */
    private fun findItemRoot(start: View): ViewGroup? {
        var current: View = start
        var depth = 0
        while (depth < 12) {
            val lpName = current.layoutParams?.javaClass?.name ?: ""
            if (lpName.contains("RecyclerView")) return current as? ViewGroup
            val parent = current.parent as? View ?: return null
            if (isRecyclerView(parent)) return current as? ViewGroup
            current = parent
            depth++
        }
        return null
    }

    private fun isRecyclerView(view: View): Boolean {
        var c: Class<*>? = view.javaClass
        var depth = 0
        while (c != null && depth < 6) {
            if (c.name.contains("RecyclerView")) return true
            c = c.superclass
            depth++
        }
        return false
    }

    private fun createOwnIcon(context: Context): ImageView = ImageView(context).apply {
        scaleType = ImageView.ScaleType.FIT_CENTER
        isClickable = true
        isLongClickable = true
    }

    /** 在 +1 槽位里放自己的复读按钮（首次创建，后续复用） */
    private fun ensureOwnIcon(slot: ViewGroup): ImageView {
        val density = slot.resources.displayMetrics.density
        val size = (25 * density).toInt()
        val lp: ViewGroup.LayoutParams = when (slot) {
            is FrameLayout -> FrameLayout.LayoutParams(size, size, Gravity.CENTER)
            else -> ViewGroup.LayoutParams(size, size)
        }

        (slot.getTag(ICON_TAG_KEY) as? OwnIcon)?.let { own ->
            val view = own.view
            // 上一条消息没有可用槽位时按钮被搬到了覆盖层；这条消息槽位可用，搬回来
            if (view.parent !== slot) {
                // 覆盖层挂在按钮父容器（或其父容器）上，找到持有者后撤掉
                val parent = view.parent as? ViewGroup
                val host = listOfNotNull(parent, parent?.parent as? ViewGroup)
                    .firstOrNull { it.getTag(OVERLAY_TAG_KEY) is OverlayHolder }
                host?.let { detachOverlay(it) }
                parent?.removeView(view)
                slot.addView(view, lp)
            }
            return view
        }

        val icon = createOwnIcon(slot.context)
        slot.addView(icon, lp)
        slot.setTag(ICON_TAG_KEY, OwnIcon(icon))
        icon.setTag(ICON_TAG_KEY, OwnIcon(icon))
        return icon
    }

    /** 覆盖层：挂在条目根布局上的透明 FrameLayout，按钮放在气泡右下方 */
    /**
     * 覆盖层。两种挂法：
     * - FRAME：根布局是 FrameLayout，底部补 padding 留出一条带子，透明容器铺满根布局，按钮按绝对位置放；
     * - ROW：根布局是竖向 LinearLayout，按钮作为最后一行靠右放，不需要 padding。
     */
    private class OverlayHolder(val host: ViewGroup, val container: ViewGroup, var icon: ImageView, val mode: Int) {
        var bubble: ViewGroup? = null
        var layoutListener: View.OnLayoutChangeListener? = null
    }

    /**
     * 把按钮放到气泡右下方的覆盖层里。透明容器不参与兄弟 View 的测量，卡片内部布局不受影响；
     * 按钮右边缘与气泡右边缘对齐。宿主既不是 FrameLayout 也不是竖向 LinearLayout 时返回 null。
     */
    private fun attachOverlay(host: ViewGroup, bubble: ViewGroup, icon: ImageView): OverlayHolder? {
        val mode = when {
            host is FrameLayout -> MODE_FRAME
            host is LinearLayout && host.orientation == LinearLayout.VERTICAL -> MODE_ROW
            else -> {
                LogUtils.e(TAG, "attachOverlay: host is ${host.javaClass.name} (${chainNames(host)}), fallback to bubble")
                return null
            }
        }
        val density = host.resources.displayMetrics.density
        val size = (25 * density).toInt()
        val gap = (4 * density).toInt()

        if (mode == MODE_FRAME) {
            // 宿主底部留出一条 (size + 2*gap) 高的带子放按钮；记录原 padding 以便撤掉时还原
            if (host.getTag(PADDING_TAG_KEY) == null) {
                host.setTag(PADDING_TAG_KEY, host.paddingBottom)
                host.clipToPadding = false
            }
            val baseBottom = host.getTag(PADDING_TAG_KEY) as Int
            val wantedBottom = baseBottom + size + gap * 2
            if (host.paddingBottom != wantedBottom) {
                host.setPadding(host.paddingLeft, host.paddingTop, host.paddingRight, wantedBottom)
            }
        }

        var holder = host.getTag(OVERLAY_TAG_KEY) as? OverlayHolder
        if (holder == null) {
            val container: ViewGroup = if (mode == MODE_FRAME) {
                FrameLayout(host.context).apply {
                    clipChildren = false
                    clipToPadding = false
                    isClickable = false
                    isFocusable = false
                }.also {
                    host.addView(it, FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
                    ))
                }
            } else host
            val created = OverlayHolder(host, container, icon, mode)
            created.layoutListener = View.OnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                positionOverlay(created)
            }
            host.addOnLayoutChangeListener(created.layoutListener)
            host.setTag(OVERLAY_TAG_KEY, created)
            container.setTag(ICON_TAG_KEY, OwnIcon(icon))
            holder = created
        }
        holder.icon = icon
        holder.bubble = bubble
        if (icon.parent !== holder.container) {
            (icon.parent as? ViewGroup)?.removeView(icon)
            if (mode == MODE_FRAME) {
                holder.container.addView(icon, FrameLayout.LayoutParams(size, size, Gravity.TOP or Gravity.START))
            } else {
                holder.container.addView(icon, LinearLayout.LayoutParams(size, size).apply {
                    gravity = Gravity.END
                    topMargin = (2 * density).toInt()
                })
            }
        }
        positionOverlay(holder)
        return holder
    }

    /** 根布局到 RecyclerView 的父链类名，排查布局结构用 */
    private fun chainNames(root: View): String {
        val names = ArrayList<String>(6)
        var current: View? = root
        var depth = 0
        while (current != null && depth < 8) {
            names += current.javaClass.simpleName
            current = current.parent as? View
            depth++
        }
        return names.joinToString("<")
    }

    /** 按当前气泡位置定位按钮：右边缘对齐气泡右边缘，FRAME 模式纵向放在宿主底部留白带里 */
    private fun positionOverlay(holder: OverlayHolder) {
        val host = holder.host
        val bubble = holder.bubble ?: return
        val density = host.resources.displayMetrics.density
        val size = (25 * density).toInt()
        val gap = (4 * density).toInt()
        val offset = offsetInRoot(host, bubble)
        // 气泡宽度为 0（找到的是空壳容器）时对齐宿主右侧
        val rightInHost = if (offset != null && bubble.width > 0) {
            offset[0] + bubble.width
        } else {
            host.width - host.paddingRight - (16 * density).toInt()
        }
        val minLeft = host.paddingLeft
        val maxLeft = (host.width - host.paddingRight - size).coerceAtLeast(minLeft)
        val left = (rightInHost - size).coerceIn(minLeft, maxLeft)

        when (holder.mode) {
            MODE_FRAME -> {
                val top = host.height - host.paddingBottom + gap
                val lp = holder.icon.layoutParams as? FrameLayout.LayoutParams ?: return
                if (lp.leftMargin != left || lp.topMargin != top) {
                    lp.leftMargin = left
                    lp.topMargin = top
                    holder.icon.layoutParams = lp
                }
            }
            else -> {
                val lp = holder.icon.layoutParams as? LinearLayout.LayoutParams ?: return
                val rightMargin = (host.width - host.paddingRight - rightInHost).coerceAtLeast(0)
                if (lp.rightMargin != rightMargin) {
                    lp.rightMargin = rightMargin
                    holder.icon.layoutParams = lp
                }
            }
        }
    }

    /** view 左上角在 root 坐标系里的位置；view 不在 root 下面返回 null */
    private fun offsetInRoot(root: View, view: View): IntArray? {
        var current: View? = view
        var left = 0
        var top = 0
        var depth = 0
        while (current != null && current !== root && depth < 12) {
            left += current.left
            top += current.top
            current = current.parent as? View
            depth++
        }
        return if (current === root) intArrayOf(left, top) else null
    }

    /** 撤掉覆盖层并还原宿主 padding（按钮被 P1 搬回槽位时调用） */
    private fun detachOverlay(host: ViewGroup) {
        val holder = host.getTag(OVERLAY_TAG_KEY) as? OverlayHolder ?: return
        holder.layoutListener?.let { host.removeOnLayoutChangeListener(it) }
        if (holder.mode == MODE_FRAME) {
            (holder.container.parent as? ViewGroup)?.removeView(holder.container)
            (host.getTag(PADDING_TAG_KEY) as? Int)?.let {
                host.setPadding(host.paddingLeft, host.paddingTop, host.paddingRight, it)
            }
            host.setTag(PADDING_TAG_KEY, null)
            host.clipToPadding = true
        } else {
            holder.container.setTag(ICON_TAG_KEY, null)
        }
        host.setTag(OVERLAY_TAG_KEY, null)
    }

    /** 旧方式：直接塞进气泡本体末尾（显示在消息下方），仅在覆盖层不可用时兜底 */
    private fun insertIntoBubble(bubble: ViewGroup, icon: ImageView) {
        if (icon.parent === bubble) return
        (icon.parent as? ViewGroup)?.removeView(icon)
        val size = (25 * bubble.resources.displayMetrics.density).toInt()
        bubble.addView(icon, ViewGroup.LayoutParams(size, size))
    }

    /**
     * 把按钮放到气泡右下方。优先挂在气泡容器（QQ 的 BubbleLayoutCompatPress，竖向 LinearLayout）末尾
     * 作为靠右的一行：气泡宽度就是容器宽度，按钮自然落在气泡右下方，又不碰气泡内部的测量；
     * 气泡容器不是竖向 LinearLayout 时再试条目根布局，都不支持才退回塞进气泡。
     */
    private fun relocateToOverlay(itemRoot: ViewGroup, bubble: ViewGroup, icon: ImageView, msgRecord: MsgRecord) {
        val parent = bubble.parent as? ViewGroup
        val host = when {
            bubble is LinearLayout && bubble.orientation == LinearLayout.VERTICAL -> bubble
            parent is LinearLayout && parent.orientation == LinearLayout.VERTICAL && parent !== itemRoot -> parent
            else -> itemRoot
        }
        val holder = attachOverlay(host, bubble, icon)
        if (holder == null) insertIntoBubble(bubble, icon)
        applyRepeatButton(icon, msgRecord)
    }

    /** 设置图标可见性、图标资源与点击/长按监听（同一条消息且图标未变时跳过） */
    private fun applyRepeatButton(repeatView: ImageView, msgRecord: MsgRecord) {
        // 会话上下文取一次，避免后面重复走 View.getContext
        val viewContext = repeatView.context
        if (viewContext.javaClass.name.contains("MultiForwardActivity")) return

        if (repeatView.visibility != View.VISIBLE) {
            repeatView.visibility = View.VISIBLE
        }
        // 气泡本体可能有子 View 叠在上面，稍微抬高 Z 保证图标可点可见
        repeatView.translationZ = 1f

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
            if (doubleTapEnabled()) {
                if (isDoubleTap(repeatView)) performRepeat(msgRecord)
            } else {
                if (isDoubleClick()) return@setOnClickListener
                performRepeat(msgRecord)
            }
        }
        repeatView.setOnLongClickListener {
            showActionDialog(msgRecord, viewContext, findItemRoot(repeatView))
            true
        }
        repeatView.setTag(ICON_TAG_KEY, RepeatTag(msgRecord, repeatView.drawable, customIcon))
    }

    /**
     * 长按复读按钮后，弹出 Compose 操作列表弹窗。
     * 操作项按消息内容动态显示：图片→复制链接，视频/语音→复制路径，
     * 始终提供：复制文本、原始消息(MsgRecord)、重构消息(MsgData)。
     */
    private fun showActionDialog(msgRecord: MsgRecord, viewContext: Context, itemRoot: View?) {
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

            if (msgData.atList.size > 0) {
                val selfMsg = isSelfMsg(msgData)
                actions.add(
                    RepeatMsgAction(
                        "反向艾特",
                        if (selfMsg) "自己的消息，将直接复读原消息（艾特自己没意义）"
                        else "将会艾特他，并复读他的消息"
                    ) {
                        if (selfMsg) {
                            performRepeat(msgRecord)
                            Toasts.showCustomToast("已复读原消息")
                        } else {
                            val newElements = buildReverseAtElements(msgData, elements)
                            if (newElements == null) {
                                // 拿不到 uid/昵称时退回文本方式，别让这个操作直接失效
                                val content = elements
                                    .mapNotNull { it.textElement?.takeIf { t -> t.atType == 0 }?.content }
                                    .joinToString("")
                                    .ifEmpty { " " }
                                MsgTool.sendMsg(msgData.contact, "[atUin=${msgData.userUin}]$content")
                                Toasts.showCustomToast("已发送文本消息")
                            } else {
                                MsgTool.sendMsgInternal(msgData.contact, newElements)
                                Toasts.showCustomToast("已真实反向艾特消息")
                            }
                            Toasts.showCustomToast("已反向艾特他")
                        }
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

            // 替换本地显示：图片消息（含多图/图文混排）与引用预览里的图片可分别替换，仅本机生效
            // 引用图用负序号表示（-1 为第 1 张引用图），主消息图片用 0 起始的序号
            // 视频消息是内嵌自动播放的，封面只是占位，叠图无效，所以不提供
            val picCount = picCountOf(msgRecord)
            val quotePicCount = quoteImageCount(msgRecord, itemRoot)
            if (picCount > 0 || quotePicCount > 0) {
                val imageKey = editKeyOf(msgRecord)
                val replacedIndexes = replacedImages[imageKey]?.keys?.sorted() ?: emptyList()

                fun restore(indexes: Collection<Int>?) {
                    val map = replacedImages[imageKey]
                    if (indexes == null) {
                        replacedImages.remove(imageKey)
                    } else if (map != null) {
                        indexes.forEach { map.remove(it) }
                        if (map.isEmpty()) replacedImages.remove(imageKey)
                    }
                    refreshTrackedImage(msgRecord)
                    Toasts.showCustomToast("已恢复原图")
                }

                fun imageName(index: Int): String = if (index < 0) {
                    if (quotePicCount > 1) "引用图片 ${-index}" else "引用图片"
                } else {
                    if (picCount > 1) "图片 ${index + 1}" else "图片"
                }

                if (replacedIndexes.size == 1) {
                    val only = replacedIndexes[0]
                    actions.add(
                        RepeatMsgAction(
                            if (only < 0) "恢复引用原图" else "恢复原图",
                            if (only < 0) "清除本机替换的引用图片"
                            else if (picCount > 1) "清除本机替换的第 ${only + 1} 张图片"
                            else "清除本机替换的图片"
                        ) { restore(replacedIndexes) }
                    )
                } else if (replacedIndexes.size > 1) {
                    for (index in replacedIndexes) {
                        val name = imageName(index)
                        actions.add(
                            RepeatMsgAction("恢复${name}", "清除本机替换的${name}") {
                                restore(listOf(index))
                            }
                        )
                    }
                    actions.add(
                        RepeatMsgAction("恢复全部原图", "清除本机所有图片替换") { restore(null) }
                    )
                }

                // 多图时逐张列出，最多 9 张，避免菜单过长
                val limit = minOf(picCount, 9)
                for (i in 0 until limit) {
                    val label = if (picCount == 1) "替换图片" else "替换图片 ${i + 1}"
                    actions.add(
                        RepeatMsgAction(label, "从相册选一张图，仅本机显示") {
                            pickImageForRecord(hostActivity, msgRecord, i)
                        }
                    )
                }

                val quoteLimit = minOf(quotePicCount, 9)
                for (i in 0 until quoteLimit) {
                    val label = if (quotePicCount == 1) "替换引用图片" else "替换引用图片 ${i + 1}"
                    actions.add(
                        RepeatMsgAction(label, "替换被引用消息里的图片，仅本机显示") {
                            pickImageForRecord(hostActivity, msgRecord, -1 - i)
                        }
                    )
                }
            }

            // 复制链接：视频（在线播放地址，拿不到时退回 file:// 本地路径）
            if (msgData.videoList.size > 0) {
                actions.add(
                    RepeatMsgAction("复制链接", "视频(获取在线播放地址)") {
                        Toasts.showCustomToast("正在获取视频地址...")
                        ModuleScope.launchIOJava(TAG) {
                            val url = msgData.resolveVideoUrl()
                                ?: msgData.videoList.firstOrNull()?.takeIf { it.isNotEmpty() }
                            hostActivity.runOnUiThread {
                                if (!url.isNullOrEmpty()) {
                                    copyToClipboard(hostActivity, url)
                                    Toasts.showCustomToast("已复制视频地址到剪贴板")
                                } else {
                                    Toasts.showCustomToast("获取视频地址失败")
                                }
                            }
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
                        Toasts.showCustomToast("正在获取语音地址...")
                        // fetchPacket 会阻塞等待回包，必须放到 IO 线程执行
                        ModuleScope.launchIOJava(TAG) {
                            val url = msgData.resolvePttUrl()
                                ?: msgData.pttList.firstOrNull { it.startsWith("http") }
                                ?: msgData.pttList.firstOrNull { it.startsWith("file://") }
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

            // 复制链接：文件消息(带 FileElement)
            // 群文件(chatType==2, peerUin 即群号) 走 0x6d6_2；私聊/C2C(chatType==1) 走 0xe37_1200
            val fileElement = msgData.data.elements
                ?.firstOrNull { it.fileElement != null }?.fileElement
            if (fileElement != null) {
                actions.add(
                    RepeatMsgAction("复制链接", "文件(获取下载链接)") {
                        Toasts.showCustomToast("正在获取文件下载链接...")
                        // fetchPacket 会阻塞等待回包，必须放到 IO 线程执行
                        ModuleScope.launchIOJava(TAG) {
                            val url = msgData.resolveFileUrl() ?: msgData.path.takeIf { it.isNotEmpty() }
                            hostActivity.runOnUiThread {
                                if (!url.isNullOrEmpty()) {
                                    copyToClipboard(hostActivity, url)
                                    Toasts.showCustomToast("已复制文件下载链接")
                                } else {
                                    Toasts.showCustomToast("获取文件下载链接失败")
                                }
                            }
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

            // 修改文本：仅纯文本消息，改的是本机显示，不会发给对方
            val plainText = plainTextOf(msgRecord)
            if (plainText != null) {
                val editKey = editKeyOf(msgRecord)
                actions.add(
                    RepeatMsgAction(
                        "修改文本",
                        if (editedTexts.containsKey(editKey)) "仅本机可见，已修改（清空内容保存可恢复原文）"
                        else "仅本机可见，不会影响对方看到的消息"
                    ) {
                        TextInputDialog(
                            hostActivity,
                            "修改文本",
                            "仅修改本机显示，清空内容保存可恢复原文",
                            editedTexts[editKey] ?: plainText
                        ) { newText ->
                            setLocalTextEdit(msgRecord, newText)
                        }.show()
                    }
                )
            }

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

    /** TIM 的 MsgElement 没有 filterMsgElement 字段，这里反射读取，缺失时按 null 处理。 */
    private fun hasFilterMsgElement(element: Any): Boolean =
        runCatching { element.javaClass.getField("filterMsgElement").get(element) != null }
            .getOrDefault(false)

    private fun getFilterMsgElement(element: Any): Any? =
        runCatching { element.javaClass.getField("filterMsgElement").get(element) }.getOrNull()

    private fun getStringField(target: Any?, name: String): String? =
        target?.let {
            runCatching { it.javaClass.getField(name).get(it) as? String }.getOrNull()
        }

    /** 优先拿在线地址并下载；拿不到链接就直接用本地路径。 */
    private fun resolveVideoFile(msgData: MsgData): String? {
        val elements = msgData.data.elements
        val videoMsgElement = elements?.firstOrNull { it.videoElement != null }
        val filterMsgElement = elements?.firstOrNull { hasFilterMsgElement(it) }
        val elementId = videoMsgElement?.elementId ?: filterMsgElement?.elementId
        val contact = msgData.contact

        if (contact != null && elementId != null) {
            val url = msgData.resolveVideoUrl()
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
        val filterElement = elements?.firstOrNull { hasFilterMsgElement(it) }?.let { getFilterMsgElement(it) }
        val candidates = ArrayList<String?>()
        candidates.add(videoElement?.filePath)
        candidates.add(getStringField(filterElement, "filePath"))
        val md5 = videoElement?.originVideoMd5?.takeIf { it.isNotEmpty() }
            ?: videoElement?.videoMd5?.takeIf { it.isNotEmpty() }
            ?: getStringField(filterElement, "videoMd5")?.takeIf { it.isNotEmpty() }
        if (!md5.isNullOrEmpty()) {
            candidates.add(msgData.getVideoPath(md5))
        }
        candidates.addAll(msgData.videoList.map { MsgData.toLocalPath(it) })
        return candidates.firstOrNull { !it.isNullOrEmpty() && File(it).exists() }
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

    /**
     * 反向艾特用的消息元素：原文里 atType != 0 的文本（@全体成员 / @别人）全部清掉，
     * 其余元素（普通文本、图片、表情等）原样保留，再在最前面插入一个艾特对方的元素
     * （真正的 at 元素，不是 [atUin=xxx] 文本）。
     * 拿不到 uid / 昵称时返回 null，由调用方退回文本方式。
     */
    private fun buildReverseAtElements(
        msgData: MsgData,
        elements: List<MsgElement>
    ): ArrayList<MsgElement>? {
        val uin = msgData.userUin ?: return null
        if (uin.isEmpty()) return null
        val uid = runCatching { FriendTool.getUidFromUin(uin) }.getOrNull().orEmpty()
        if (uid.isEmpty()) return null
        val api = runCatching { MsgTool.getMsgUtilApi() }.getOrNull() ?: return null

        val nick = runCatching {
            ExtraTool.getCard(msgData.peerUin, uin)?.strNick ?: ""
        }.getOrDefault("").ifEmpty { uid }

        val out = ArrayList<MsgElement>()
        // 新增的艾特元素放最前面
        out.add(api.createAtTextElement(nick, uid, 2))
        elements.forEach { element ->
            // 只处理文本里的 @：@全体 / @别人整段丢掉；其他元素（文本、图片、表情等）原样保留
            val text = element.textElement
            if (text != null && text.atType != 0) return@forEach
            out.add(element)
        }
        return out
    }

    private fun performRepeat(msgRecord: MsgRecord) {
        val msgType = msgRecord.msgType
        val subMsgType = msgRecord.subMsgType

        val elements = msgRecord.elements
        val refreshedElements = refreshMsgElements(msgType, elements)

        if (refreshedElements != null) {

            // 反向复读：原消息里有 @ 时，去掉原来的 @ 改为艾特对方再复读
            // 自己发的消息不反向艾特（艾特自己没意义），按普通复读处理
            if (reverseAtEnabled()) {
                val msgData = MsgData(msgRecord)
                if (msgData.atList.isNotEmpty() && !isSelfMsg(msgData)) {
                    val reverseElements = buildReverseAtElements(msgData, refreshedElements)
                    if (reverseElements != null) {
                        directSend(msgRecord, reverseElements)
                        return
                    }
                }
            }

            if (isNeedForward(msgType, subMsgType)) {
                // LogUtils.d(TAG, "performRepeat forward: $msgRecord")
                forwardSend(msgRecord)
            } else {
                directSend(msgRecord, refreshedElements)
            }
        }
    }

    /** 是否是自己发送的消息 */
    private fun isSelfMsg(msgData: MsgData): Boolean {
        if (msgData.sendType == 1) return true
        val myUin = runCatching { QQCurrentEnv.getCurrentUin() }.getOrNull().orEmpty()
        return myUin.isNotEmpty() && myUin == msgData.userUin
    }

    private fun isNeedForward(msgType: Int, subMsgType: Int): Boolean {
        return msgType == 3 || msgType == 7 || msgType == 19 || msgType == 10 || msgType == 19 || msgType == 25 || subMsgType == 3 || subMsgType == 4096 || subMsgType == 2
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
        if (keepEffectEnabled()) {
            // 带气泡、字体等特效的复读：沿用原消息的 msgAttrs
            MsgTool.sendMsg(contact, elements, msgRecord.msgAttrs)
        } else {
            // 直接复读：不带原消息的气泡/字体等特效
            MsgTool.sendMsgInternal(contact, elements)
        }
    }

    private fun forwardSend(msgRecord: MsgRecord) {
        val peerUid = msgRecord.peerUid ?: return
        val contact = MsgTool.makeContact(peerUid, msgRecord.chatType)
        if (keepEffectEnabled()) {
            // 带气泡、字体等特效的复读：沿用原消息的 msgAttrs
            MsgTool.forwardMsg(contact, msgRecord.msgId, msgRecord.msgAttrs)
        } else {
            // 直接复读：不带原消息的气泡/字体等特效
            MsgTool.forwardMsg(contact, msgRecord.msgId, null)
        }
    }

    private fun isDoubleClick(): Boolean {
        val now = System.currentTimeMillis()
        val time = now - lastClickTime
        lastClickTime = now
        return time < 500
    }

    /** 双击模式：同一个按钮 500ms 内第二次点击才触发，触发后清空重新计时 */
    private fun isDoubleTap(view: View): Boolean {
        val now = SystemClock.uptimeMillis()
        val last = doubleTapTimes.remove(view)
        if (last != null && now - last in 0..500) {
            return true
        }
        doubleTapTimes[view] = now
        return false
    }
}