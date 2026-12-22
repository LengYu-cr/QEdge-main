package me.lengyu.qedge.hook.item

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.widget.ImageView
import android.widget.TextView
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.hook.hookAfter
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * @Author 冷雨
 * @Description 收藏列表 / 收藏详情显示作者 QQ 号和群号。
 *
 * 显示格式：昵称（QQ号），群收藏为：群名（群号） 昵称（QQ号）。
 * 点击号码只复制对应的那个号码（群号/QQ号分开）。
 * 详情页头部只显示昵称（QQ号），群名（群号）按 QQ 原有位置补在「收藏于 xxxx」后面。
 *
 * 收藏相关页面在 QQ 上跑在 :qqfav 独立进程；TIM 4.1.0 的收藏入口和进程未必一致，
 * 所以这里不限定进程，哪个进程真正加载了 com.qqfav 类就在哪个进程挂。
 * 方法名被混淆，全部按签名结构定位。
 */
@HookItemAnnotation(
    value = "收藏显示QQ号",
    category = "item",
    tag = "收藏显示QQ号",
    desc = "QQ收藏列表和详情页在昵称旁显示作者QQ号/群号，点击可复制",
    process = "All"
)
object FavShowQqNumber : BaseSwitchHookItem() {

    private const val TAG = "FavShowQqNumber"
    private const val KEY_ENABLE = "fav_show_qq"

    private const val HOLDER_CLASS = "com.qqfav.activity.BaseItemViewHolder"
    private const val ACTIVITY_BASE = "com.qqfav.activity.QfavBaseActivity"
    private const val DETAIL_CLASS = "com.qqfav.activity.BaseDetailActivity"
    private const val FAVORITE_DATA = "com.qqfav.data.FavoriteData"
    private const val APP_INTERFACE = "com.qqfav.QfavAppInterface"
    private const val UTIL_CLASS = "com.qqfav.util.Util"

    private val activityBaseClassName = ACTIVITY_BASE

    private val dateRegex = "\\d{4}[-/年]\\d{1,2}".toRegex()
    private val timeRegex = "\\d{1,2}:\\d{2}".toRegex()

    /** 已挂过 Hook 的插件 ClassLoader → 类名集合，避免重复 Hook */
    private val installedClasses = java.util.WeakHashMap<ClassLoader, MutableSet<String>>()

    /** 已经从该 ClassLoader 主动拉起过目标类 */
    private val preparedLoaders: MutableSet<ClassLoader> =
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<ClassLoader, Boolean>())

    fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ || HostInfo.isTIM

    override fun onHook() {
        // QQ：收藏类在基础包里，直接用宿主 ClassLoader 找。
        // TIM：收藏是 feature split / 插件，类可能晚一点才可见，先试宿主，再等 ClassLoader 桥接。
        var installed = 0
        for (name in arrayOf(HOLDER_CLASS, DETAIL_CLASS)) {
            val clazz = ReflectUtils.findClassIfExists(name)
                ?: runCatching {
                    Class.forName(name, false, FavShowQqNumber::class.java.classLoader)
                }.getOrNull()
            if (clazz != null) {
                installFor(clazz)
                installed++
            }
        }
        if (installed == 0 || HostInfo.isTIM) {
            hookPluginClassLoader()
        }
    }

    /** TIM 的收藏插件按需加载，在 ClassLoader.loadClass 命中目标类时补挂 Hook */
    private fun hookPluginClassLoader() {
        runCatching {
            val loadClass = ClassLoader::class.java.getDeclaredMethod(
                "loadClass",
                String::class.java,
                Boolean::class.javaPrimitiveType
            )
            loadClass.hookAfter { param ->
                val name = param.args.getOrNull(0) as? String ?: return@hookAfter
                if (!name.startsWith("com.qqfav.")) return@hookAfter
                val clazz = param.result as? Class<*> ?: return@hookAfter
                if (clazz.name != name) return@hookAfter
                val loader = clazz.classLoader ?: return@hookAfter
                // 命中的可能是子类（如 RichMediaDetailActivity），沿继承链找目标基类
                installFor(clazz)
                // 插件类可能是提前预加载的，这里主动把目标类从同一个 loader 拉起来补挂
                ensurePluginClassesLoaded(loader)
            }
        }.onFailure { LogUtils.e(TAG, "插件类加载桥接失败: $it") }
    }

    private fun installFor(clazz: Class<*>) {
        val loader = clazz.classLoader ?: return
        var current: Class<*>? = clazz
        while (current != null) {
            val name = current.name
            if (name == HOLDER_CLASS || name == DETAIL_CLASS) {
                val installed = installedClasses.getOrPut(loader) { HashSet() }
                if (installed.add(name)) {
                    when (name) {
                        HOLDER_CLASS -> {
                            hookListText(current)
                            hookListBind(current)
                        }
                        DETAIL_CLASS -> hookDetail(current)
                    }
                }
                return
            }
            current = current.superclass
        }
    }

    /** 主动从插件 ClassLoader 加载目标类，触发 loadClass 桥接完成挂载 */
    private fun ensurePluginClassesLoaded(loader: ClassLoader) {
        if (!preparedLoaders.add(loader)) return
        for (name in arrayOf(HOLDER_CLASS, DETAIL_CLASS)) {
            runCatching { Class.forName(name, false, loader) }.getOrNull()?.let(::installFor)
        }
    }

    /** 列表：作者行字符串 = String(FavoriteData, boolean)，直接把返回值换成我们的格式 */
    private fun hookListText(clazz: Class<*>) {
        val method: Method? = clazz.declaredMethods.firstOrNull { m ->
            m.returnType == String::class.java &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0].name == FAVORITE_DATA &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }
        if (method == null) {
            LogUtils.e(TAG, "列表作者方法未找到")
            return
        }
        method.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val data = param.args[0] ?: return@hookAfter
            val app = appOf(param.thisObject) ?: return@hookAfter
            param.result = buildListLine(app, data) ?: return@hookAfter
        }
    }

    /**
     * 列表：条目绑定方法 = View(View, FavoriteData)。
     * QQ 9.3.95 叫 t(...)，TIM 的收藏插件里叫 v(...)，按签名定位，不依赖类名/方法名。
     */
    private fun hookListBind(clazz: Class<*>) {
        val bind: Method? = clazz.declaredMethods.firstOrNull { m ->
            (m.returnType == View::class.java || m.returnType == Void.TYPE) &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == View::class.java &&
                m.parameterTypes[1].name == FAVORITE_DATA
        }
        if (bind == null) {
            LogUtils.e(TAG, "列表绑定方法未找到")
            return
        }
        bind.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val data = param.args[1] ?: return@hookAfter
            val itemView = (param.result as? View) ?: (param.args[0] as? View) ?: return@hookAfter
            val app = appOf(param.thisObject) ?: return@hookAfter
            val display = buildListLine(app, data) ?: return@hookAfter
            val target = findTextView(itemView, display) ?: return@hookAfter
            val segments = ArrayList<Pair<String, String>>(2)
            buildGroup(app, data)?.let { segments.add(it) }
            buildAuthor(app, data)?.let { segments.add(it) }
            applyNumberSpans(target, segments)

            // 点头像打开作者主页
            val uin = authorUin(data)
            if (uin > 0L) {
                avatarNear(target)?.setOnClickListener { openProfile(it.context, uin) }
            }
        }
    }

    /**
     * 详情：头部和底部都由 BaseDetailActivity 渲染。
     * 方法名混淆，给该类所有无参 void 方法挂 after（幂等，重复调用不会重复追加）。
     */
    private fun hookDetail(clazz: Class<*>) {
        clazz.declaredMethods
            .filter {
                it.returnType == Void.TYPE &&
                    !Modifier.isStatic(it.modifiers) &&
                    !Modifier.isAbstract(it.modifiers) &&
                    it.parameterTypes.isEmpty()
            }
            .forEach { method ->
                method.hookAfter { param ->
                    if (!isEnabled()) return@hookAfter
                    val activity = param.thisObject ?: return@hookAfter
                    runCatching { applyDetail(activity) }
                }
            }
    }

    /**
     * 详情页按 QQ 原有布局处理：
     * - 头部昵称：昵称（QQ号）
     * - 底部「收藏于 xxxx」：在 QQ 已显示的群名后补上（群号）
     */
    private fun applyDetail(activity: Any) {
        val data = fieldOfTypeName(activity, FAVORITE_DATA) ?: return
        if (!shouldRender(data)) return
        val app = fieldOfTypeName(activity, APP_INTERFACE) ?: return
        val decorView = (activity as? Activity)?.window?.decorView ?: return
        val textViews = ArrayList<TextView>()
        collectTextViews(decorView, textViews)

        val originalName = memberNameOf(app, data).orEmpty()
        val author = buildAuthor(app, data)
        val uin = authorUin(data)
        if (author != null && originalName.isNotEmpty()) {
            val header = textViews.firstOrNull { it.text?.toString() == originalName }
                ?: textViews.firstOrNull { it.text?.toString()?.contains(originalName) == true }
            if (header != null) {
                if (header.text?.toString() != author.first) {
                    header.text = author.first
                }
                applyNumberSpans(header, listOf(author))
                if (uin > 0L) {
                    avatarNear(header)?.setOnClickListener { openProfile(it.context, uin) }
                }
            }
        }

        buildGroup(app, data)?.let { group -> appendGroupToFooter(textViews, app, data, group) }
    }

    /** 在「收藏于 xxxx 群名」后面补上（群号） */
    private fun appendGroupToFooter(
        textViews: List<TextView>,
        app: Any,
        data: Any,
        group: Pair<String, String>
    ) {
        val groupId = group.second
        val marker = "（$groupId）"
        val groupName = groupNameOf(app, data).orEmpty()
            .ifEmpty { data.javaClass.getField("mAuthorGroupName").get(data) as? String ?: "" }
        val footer = textViews.firstOrNull { tv ->
            val text = tv.text?.toString().orEmpty()
            if (text.isEmpty() || text.contains(marker)) return@firstOrNull false
            val looksFooter = dateRegex.containsMatchIn(text) ||
                timeRegex.containsMatchIn(text) ||
                text.contains("收藏")
            if (groupName.isNotEmpty()) {
                text.contains(groupName) && looksFooter
            } else {
                // 没有群名时，只认带日期/时间的「收藏于」行
                text.length > 16 && looksFooter
            }
        } ?: return

        val current = footer.text?.toString().orEmpty()
        if (current.contains(marker)) return
        val index = if (groupName.isNotEmpty()) current.lastIndexOf(groupName) else -1
        footer.text = if (index >= 0) {
            val end = index + groupName.length
            current.substring(0, end) + marker + current.substring(end)
        } else {
            "$current  ${group.first}"
        }
        applyNumberSpans(footer, listOf(marker to groupId))
    }

    /** 列表一行：群名（群号） | 昵称（QQ号），和 QQ 官方一样用竖线分隔 */
    private fun buildListLine(app: Any, data: Any): String? {
        if (!shouldRender(data)) return null
        val parts = ArrayList<String>(2)
        buildGroup(app, data)?.let { parts.add(it.first) }
        buildAuthor(app, data)?.let { parts.add(it.first) }
        return parts.joinToString(" | ").ifEmpty { null }
    }

    /** 昵称（QQ号） */
    private fun buildAuthor(app: Any, data: Any): Pair<String, String>? {
        return runCatching {
            val uin = data.javaClass.getField("mAuthorNumId").getLong(data)
            if (uin <= 0L) return@runCatching null
            val name = memberNameOf(app, data).orEmpty()
            val text = if (name.isEmpty()) "（$uin）" else "$name（$uin）"
            text to uin.toString()
        }.getOrNull()
    }

    /** 群名（群号） */
    private fun buildGroup(app: Any, data: Any): Pair<String, String>? {
        return runCatching {
            val groupId = data.javaClass.getField("mAuthorGroupId").getLong(data)
            if (groupId <= 0L) return@runCatching null
            val groupName = groupNameOf(app, data).orEmpty()
                .ifEmpty { data.javaClass.getField("mAuthorGroupName").get(data) as? String ?: "" }
                .ifEmpty { "群" }
            "$groupName（$groupId）" to groupId.toString()
        }.getOrNull()
    }

    /** 空间等特殊来源保持 QQ 原文 */
    private fun shouldRender(data: Any): Boolean {
        return runCatching {
            val cls = data.javaClass
            val category = cls.getField("mCategory").getLong(data)
            val fromOtherBiz = runCatching {
                cls.getMethod("isFromOtherBiz").invoke(data) as? Boolean ?: false
            }.getOrDefault(false)
            val type = cls.getField("mAuthorType").getLong(data)
            val groupId = cls.getField("mAuthorGroupId").getLong(data)
            val uin = cls.getField("mAuthorNumId").getLong(data)
            if (category == 2L && !fromOtherBiz) return@runCatching false
            if (type !in 1L..3L && groupId <= 0L) return@runCatching false
            uin > 0L || groupId > 0L
        }.getOrDefault(false)
    }

    /** Util.k：好友/群成员昵称 */
    private fun memberNameOf(app: Any, data: Any): String? {
        return runCatching {
            val util = Class.forName(UTIL_CLASS, false, app.javaClass.classLoader)
            val method = util.declaredMethods.firstOrNull {
                Modifier.isStatic(it.modifiers) &&
                    it.returnType == String::class.java &&
                    it.parameterTypes.size == 6 &&
                    it.parameterTypes[0].isInstance(app) &&
                    it.parameterTypes[1] == Long::class.javaPrimitiveType &&
                    it.parameterTypes[2] == Long::class.javaPrimitiveType &&
                    it.parameterTypes[3] == String::class.java &&
                    it.parameterTypes[4] == Long::class.javaPrimitiveType &&
                    it.parameterTypes[5] == String::class.java
            } ?: return@runCatching null
            method.isAccessible = true
            method.invoke(
                null,
                app,
                data.javaClass.getField("mAuthorType").getLong(data),
                data.javaClass.getField("mAuthorNumId").getLong(data),
                data.javaClass.getField("mAuthorStrId").get(data) ?: "",
                data.javaClass.getField("mAuthorGroupId").getLong(data),
                data.javaClass.getField("mAuthorGroupName").get(data) ?: ""
            ) as? String
        }.getOrNull()
    }

    /** Util.u：群名/讨论组名 */
    private fun groupNameOf(app: Any, data: Any): String? {
        return runCatching {
            val util = Class.forName(UTIL_CLASS, false, app.javaClass.classLoader)
            val method = util.declaredMethods.firstOrNull {
                Modifier.isStatic(it.modifiers) &&
                    it.returnType == String::class.java &&
                    it.parameterTypes.size == 4 &&
                    it.parameterTypes[0].isInstance(app) &&
                    it.parameterTypes[1] == Long::class.javaPrimitiveType &&
                    it.parameterTypes[2] == Long::class.javaPrimitiveType &&
                    it.parameterTypes[3] == String::class.java
            } ?: return@runCatching null
            method.isAccessible = true
            method.invoke(
                null,
                app,
                data.javaClass.getField("mAuthorType").getLong(data),
                data.javaClass.getField("mAuthorGroupId").getLong(data),
                data.javaClass.getField("mAuthorGroupName").get(data) ?: ""
            ) as? String
        }.getOrNull()
    }

    /** 给文本中每个号码片段挂独立的点击复制，点哪个复制哪个 */
    private fun applyNumberSpans(textView: TextView, segments: List<Pair<String, String>>) {
        val full = textView.text?.toString().orEmpty()
        if (full.isEmpty() || segments.isEmpty()) return
        val spannable = SpannableString(full)
        var added = false
        for ((segment, number) in segments) {
            val start = full.indexOf(segment)
            if (start < 0) continue
            val span = CopyNumberSpan(number, textView.currentTextColor)
            spannable.setSpan(
                span,
                start,
                start + segment.length,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            added = true
        }
        if (!added) return
        textView.text = spannable
        textView.movementMethod = LinkMovementMethod.getInstance()
        textView.highlightColor = Color.TRANSPARENT
    }

    private class CopyNumberSpan(
        private val number: String,
        private val color: Int
    ) : ClickableSpan() {
        override fun onClick(widget: View) {
            runCatching {
                val manager = widget.context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                manager?.setPrimaryClip(ClipData.newPlainText("号码", number))
                Toasts.toast("已复制：$number")
            }
        }

        override fun updateDrawState(ds: TextPaint) {
            ds.color = color
            ds.isUnderlineText = false
        }
    }

    /** 作者 QQ（群收藏时是发消息的群成员） */
    private fun authorUin(data: Any): Long = runCatching {
        data.javaClass.getField("mAuthorNumId").getLong(data)
    }.getOrDefault(0L)

    /** 在昵称文字所在的容器里找头像 ImageView（布局上头像总在文字左侧） */
    private fun avatarNear(anchor: View): ImageView? {
        var parent: ViewParent? = anchor.parent
        var depth = 0
        while (parent is ViewGroup && depth < 4) {
            val images = ArrayList<ImageView>()
            collectImageViews(parent, images)
            images.firstOrNull()?.let { return it }
            parent = parent.parent
            depth++
        }
        return null
    }

    /** 交给 QQ 自己的 JumpActivity 解析 mqqapi 跳资料卡，和首页「强制打开主页」同一套路 */
    private fun openProfile(context: Context, uin: Long) {
        if (uin <= 0L) return
        runCatching {
            val url = "mqqapi://card/show_pslcard?src_type=internal&source=sharecard&version=1&uin=$uin"
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(url)).apply {
                setClassName(context.packageName, "com.tencent.mobileqq.activity.JumpActivity")
                if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(intent)
        }.onFailure { Toasts.toast("打开主页失败：" + (it.message ?: "未知错误")) }
    }

    private fun collectImageViews(view: View, out: MutableList<ImageView>) {
        if (view is ImageView) out.add(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) collectImageViews(view.getChildAt(i), out)
        }
    }

    private fun findTextView(root: View, text: String): TextView? {
        val textViews = ArrayList<TextView>()
        collectTextViews(root, textViews)
        return textViews.firstOrNull { it.text?.toString() == text }
            ?: textViews.firstOrNull { it.text?.toString()?.contains(text) == true }
    }

    /** 从 View / af / 持有 Activity 的对象里拿到 QfavAppInterface */
    private fun appOf(source: Any?): Any? {
        if (source == null) return null
        fieldOfTypeName(source, APP_INTERFACE)?.let { return it }
        fieldOfTypeName(source, activityBaseClassName)?.let { activity ->
            fieldOfTypeName(activity, APP_INTERFACE)?.let { return it }
        }
        return null
    }

    /** 按类型名在实例及其父类里找字段，避免依赖混淆后的字段名，也能跨插件 ClassLoader */
    private fun fieldOfTypeName(instance: Any, typeName: String): Any? {
        var clazz: Class<*>? = instance.javaClass
        while (clazz != null) {
            for (field in clazz.declaredFields) {
                if (field.type.name == typeName) {
                    field.isAccessible = true
                    return runCatching { field.get(instance) }.getOrNull()
                }
            }
            clazz = clazz.superclass
        }
        return null
    }

    private fun collectTextViews(view: View, out: MutableList<TextView>) {
        if (view is TextView) out.add(view)
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) collectTextViews(view.getChildAt(i), out)
        }
    }
}
