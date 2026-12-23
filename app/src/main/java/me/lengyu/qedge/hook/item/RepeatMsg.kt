package me.lengyu.qedge.hook.item

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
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

            // 延迟到当前帧绑定结束再判断，保证 QQ 自己的状态设置已经完成。
            root.post {
                if (root.width == 0 || root.height == 0) return@post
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
            showActionDialog(msgRecord, viewContext)
            true
        }
        repeatView.setTag(ICON_TAG_KEY, RepeatTag(msgRecord, repeatView.drawable, customIcon))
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