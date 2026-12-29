package me.lengyu.qedge.hook.item.purify

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewParent
import android.view.ViewTreeObserver
import android.view.WindowInsets
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import com.liquidglass.java.miba.LiquidBottomTab
import com.liquidglass.java.miba.LiquidBottomTabs
import com.liquidglass.java.miba.LiquidGlassApi
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import java.lang.ref.WeakReference
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.WeakHashMap

/**
 * @Author 冷雨
 * @Description 用液态玻璃底栏替换 QQ 主界面底部导航栏，并修复底部遮罩与截断问题。
 */
@HookItemAnnotation(
    value = "液态玻璃底栏",
    category = "item",
    tag = "液态玻璃底栏",
    desc = "用液态玻璃底栏替换 QQ 原生底部导航栏，图标取自 QQ 原生底栏",
    process = "Main"
)
object GlassBottomTabBar : BaseSwitchHookItem() {

    private const val TAG = "GlassBottomTabBar"
    private const val KEY_ENABLE = "glass_bottom_tab_bar"

    private const val TAB_FRAME_LAYOUT = "com.tencent.mobileqq.tab.TabFrameLayout"
    private const val QQ_TAB_LAYOUT = "com.tencent.mobileqq.widget.QQTabLayout"
    private const val QQ_BLUR_VIEW_WRAPPER = "com.tencent.qui.quiblurview.QQBlurViewWrapper"
    private const val TAB_DRAG_ANIMATION_VIEW = "com.tencent.mobileqq.widget.TabDragAnimationView"
    private const val FRAME_FRAGMENT = "com.tencent.mobileqq.app.FrameFragment"
    private const val BASE_ACTIVITY = "com.tencent.mobileqq.app.BaseActivity"
    private const val DRAWER_FRAME = "com.tencent.mobileqq.activity.recent.DrawerFrame"
    private const val SETTING_ME_PANEL = "QQSettingMe"
    private const val DISCOVERY_FRAGMENT = "com.tencent.mobileqq.guild.discoveryv2.fragment.DiscoveryMultiTabFragment"

    /** 宿主列表控件类名；模块不引 androidx，只能按类名识别 */
    private const val RECYCLER_VIEW = "androidx.recyclerview.widget.RecyclerView"

    private const val VIEW_TAG = "QEdge_GlassBottomTabBar"

    const val KEY_HEIGHT_DP = "glass_bar_height_dp"
    const val KEY_SIDE_MARGIN_DP = "glass_bar_side_margin_dp"
    const val DEFAULT_HEIGHT_DP = 58
    const val DEFAULT_SIDE_MARGIN_DP = 36

    private const val INNER_GAP_DP = 8f
    private const val MIN_HEIGHT_DP = 36
    private const val MAX_HEIGHT_DP = 88
    private const val MAX_SIDE_MARGIN_DP = 120
    private const val BOTTOM_GAP_DP = 8f
    private const val ICON_SIZE_DP = 22f
    private const val TEXT_SIZE_SP = 10f
    private const val CAPTURE_INTERVAL_MS = 32L

    // 修改了容器底色，改用低透明度，让玻璃效果更明显（解决太实心的问题）
    private const val CONTAINER_LIGHT = 0x33FFFFFF.toInt()
    private const val CONTAINER_DARK = 0x33000000.toInt()
    private const val ACCENT_LIGHT = 0xFF007AFF.toInt()
    private const val ACCENT_DARK = 0xFF0091FF.toInt()
    private const val CONTENT_LIGHT = 0xFF1D1D1F.toInt()
    private const val CONTENT_DARK = 0xFFF5F5F7.toInt()

    private var barTabs: LiquidBottomTabs? = null
    private var barHost = WeakReference<ViewGroup>(null)
    private var nativeItems: List<View> = emptyList()
    private val guardedViews = WeakHashMap<View, Boolean>()

    /**
     * 已经装好底栏的 decorView。Activity 每次 resume 都会走 hook，原本都要在整棵视图树里
     * 找 TabFrameLayout 再重装一遍；按 decor 记账后直接跳过（不能用 Activity 类名白名单，会漏页面）。
     * 只在真正装上后记录，页面尚未就绪时留待下次 resume 重试。
     */
    private val installedDecors = WeakHashMap<View, Boolean>()

    @Volatile
    private var tabBarHide = false

    private var visibilityWatcherHost = WeakReference<ViewGroup>(null)
    private var watchedObserver = WeakReference<ViewTreeObserver>(null)

    private val attachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            LiquidGlassApi.setAutoBackdropCaptureInterval(v, CAPTURE_INTERVAL_MS)
            (v as? LiquidBottomTabs)?.let { applyTabColors(it) }
        }
        override fun onViewDetachedFromWindow(v: View) = Unit
    }

    override fun onInit(): Boolean = HostInfo.isQQ

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onHook() {
        if (!isEnabled()) return
        try {
            hookTabRebuild()
            hookTabChanged()
            hookTabBarVisibility()
            hookDiscoveryTabStrip()
            hookActivityResume()
            scheduleScan()
        } catch (e: Throwable) {
            LogUtils.e(TAG, "onHook: ${e.message}")
        }
    }

    private fun hookTabRebuild() {
        val clazz = findHostClass(TAB_FRAME_LAYOUT) ?: return
        val inflateMethod = clazz.declaredMethods.firstOrNull {
            it.name == "onFinishInflate" && it.parameterTypes.isEmpty()
        }
        if (inflateMethod != null) {
            inflateMethod.hookAfter { param ->
                val root = param.thisObject as? ViewGroup ?: return@hookAfter
                root.post { root.post { safeInstall(root) } }
            }
        }

        val intType = Int::class.javaPrimitiveType ?: return
        val candidates = clazz.declaredMethods.filter { method ->
            method.returnType == Void.TYPE && method.parameterTypes.size == 1 && method.parameterTypes[0] == intType
        }
        val method = candidates.singleOrNull()
            ?: candidates.firstOrNull { it.name.contains("tab", ignoreCase = true) }
            ?: candidates.firstOrNull()
        if (method != null) {
            method.hookAfter { param ->
                val root = param.thisObject as? ViewGroup ?: return@hookAfter
                safeInstall(root)
            }
        }
    }

    private fun safeInstall(root: ViewGroup) {
        try {
            install(root)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "rebuild: ${e.message}")
        }
    }

    private fun hookTabChanged() {
        val clazz = findHostClass(FRAME_FRAGMENT) ?: return
        val stringType = String::class.java
        val method: Method? = clazz.declaredMethods.firstOrNull { candidate ->
            candidate.name == "onTabChanged" && candidate.returnType == Void.TYPE && candidate.parameterTypes.size == 1 && candidate.parameterTypes[0] == stringType
        } ?: clazz.declaredMethods.firstOrNull { candidate ->
            candidate.returnType == Void.TYPE && candidate.parameterTypes.size == 1 && candidate.parameterTypes[0] == stringType && candidate.name.contains("Tab", ignoreCase = true)
        }
        if (method != null) {
            method.hookAfter { param ->
                val tabs = barTabs ?: return@hookAfter
                val tag = param.args?.getOrNull(0) as? String
                val indexByTag = indexByTag(tag)
                tabs.post {
                    try {
                        val target = if (indexByTag >= 0) indexByTag else selectedIndexIn(nativeItems) ?: return@post
                        if (target != tabs.selectedIndex) {
                            tabs.setSelectedIndex(target, true)
                            applyTabColors(tabs)
                        }
                    } catch (e: Throwable) {
                        LogUtils.e(TAG, "sync: ${e.message}")
                    }
                }
            }
        }
    }

    private fun hookTabBarVisibility() {
        val clazz = findHostClass(FRAME_FRAGMENT) ?: return
        val boolType = Boolean::class.javaPrimitiveType ?: return
        val method = clazz.declaredMethods.firstOrNull { candidate ->
            candidate.name == "setTabBarHide" && candidate.returnType == Void.TYPE && candidate.parameterTypes.size == 1 && candidate.parameterTypes[0] == boolType
        }
        if (method != null) {
            method.hookAfter { param ->
                val hide = param.args?.getOrNull(0) as? Boolean ?: return@hookAfter
                tabBarHide = hide
                applyBarVisibility()
            }
        }
    }

    /** 
     * 关键修改1：拦截 QQ 频道的衬底高度设置。
     * 日志显示 setTabHeight 每次都会把高度设置为 146 等，导致列表被截断。
     * 这里直接拦截它，强制高度为 0，彻底解决截断问题。
     */
    private fun hookDiscoveryTabStrip() {
        val clazz = findHostClass(DISCOVERY_FRAGMENT) ?: return
        
        // 拦截 setTabHeight(int) 并强制传 0
        val setTabHeightMethod = clazz.declaredMethods.firstOrNull {
            it.name == "setTabHeight" && it.parameterTypes.size == 1 && it.parameterTypes[0] == Int::class.javaPrimitiveType
        }
        if (setTabHeightMethod != null) {
            setTabHeightMethod.hookBefore { param ->
                val args = param.args
                if (args != null && args.isNotEmpty()) {
                    args[0] = 0
                }
            }
        }

        // 原有的衬底方法拦截
        val candidates = clazz.declaredMethods.filter { candidate ->
            candidate.returnType == Void.TYPE && candidate.parameterTypes.isEmpty() &&
            (candidate.modifiers and Modifier.PRIVATE) != 0 && (candidate.modifiers and Modifier.STATIC) == 0 && !candidate.isSynthetic
        }
        if (candidates.size == 1) {
            (candidates[0]).hookBefore { param -> param.result = null }
        }
    }

    private val hostAttachListener = object : View.OnAttachStateChangeListener {
        override fun onViewAttachedToWindow(v: View) {
            watchTree(v as ViewGroup)
            applyBarVisibility()
        }
        override fun onViewDetachedFromWindow(v: View) = applyBarVisibility()
    }

    private fun attachVisibilityWatcher(parent: ViewGroup) {
        val previous = visibilityWatcherHost.get()
        if (previous !== parent) {
            previous?.removeOnAttachStateChangeListener(hostAttachListener)
            visibilityWatcherHost = WeakReference(parent)
            parent.addOnAttachStateChangeListener(hostAttachListener)
        }
        watchTree(parent)
        applyBarVisibility()
    }

    private fun watchTree(parent: ViewGroup) {
        val observer = parent.viewTreeObserver
        val previous = watchedObserver.get()
        if (previous === observer) return
        if (previous != null && previous.isAlive) {
            previous.removeOnGlobalLayoutListener(layoutListener)
        }
        if (!observer.isAlive) return
        observer.addOnGlobalLayoutListener(layoutListener)
        watchedObserver = WeakReference(observer)
    }

    private val layoutListener = ViewTreeObserver.OnGlobalLayoutListener {
        applyBarVisibility()
        // 关键修改2：每次布局更新时，强制清空列表底部 Padding，并打穿障碍
        fixRecyclerViewPadding()
    }

    private fun applyBarVisibility() {
        val tabs = barTabs ?: return
        val host = barHost.get()
        val shown = host != null && host.isShown && host.windowVisibility == View.VISIBLE && !tabBarHide && !isDrawerOpen(host)
        val target = if (shown) View.VISIBLE else View.INVISIBLE
        if (tabs.visibility != target) tabs.visibility = target
    }

    /**
     * 遍历当前 Activity 的所有 RecyclerView，打穿底部。
     * 让内容直接滑动到底栏下方，解决列表被截断/留白问题。
     */
    private fun fixRecyclerViewPadding() {
        try {
            val activity = barHost.get()?.context?.let { findActivity(it) } ?: return
            val decor = activity.window?.decorView as? ViewGroup ?: return
            clearRecyclerViewPadding(decor)
        } catch (_: Throwable) {}
    }

    private fun clearRecyclerViewPadding(view: View) {
        // 模块不依赖 androidx，这里按类名判断；RecyclerView 的匿名子类也以它开头
        if (view is ViewGroup && view.javaClass.name.startsWith(RECYCLER_VIEW)) {
            // 强制清空底部 Padding，并允许内容滑动到 Padding 区域
            if (view.paddingBottom != 0 || view.clipToPadding) {
                view.setPadding(view.paddingLeft, view.paddingTop, view.paddingRight, 0)
                view.clipToPadding = false
            }
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                clearRecyclerViewPadding(view.getChildAt(i))
            }
        }
    }

    private fun isDrawerOpen(host: ViewGroup?): Boolean {
        val drawer = findAncestorByTypeName(host ?: return false, DRAWER_FRAME) as? ViewGroup ?: return false
        for (i in 0 until drawer.childCount) {
            val child = drawer.getChildAt(i)
            if (!child.javaClass.name.contains(SETTING_ME_PANEL)) continue
            return child.visibility == View.VISIBLE
        }
        return false
    }

    private fun hookActivityResume() {
        val clazz = findHostClass(BASE_ACTIVITY) ?: return
        val method = clazz.declaredMethods.firstOrNull { it.name == "doOnResume" && it.parameterTypes.isEmpty() }
            ?: clazz.declaredMethods.firstOrNull { it.name == "onResume" && it.parameterTypes.isEmpty() } ?: return
        method.hookAfter { param ->
            val activity = param.thisObject as? Activity ?: return@hookAfter
            val decor = activity.window?.decorView as? ViewGroup ?: return@hookAfter
            if (installedDecors.containsKey(decor)) return@hookAfter
            val root = findViewByTypeName(decor, TAB_FRAME_LAYOUT) as? ViewGroup ?: return@hookAfter
            safeInstall(root)
            if (barTabs != null) installedDecors[decor] = true
        }
    }

    private fun scheduleScan() {
        val handler = Handler(Looper.getMainLooper())
        for (delay in longArrayOf(800L, 2000L, 4000L, 8000L)) {
            handler.postDelayed({ scanCurrentActivities() }, delay)
        }
    }

    private fun scanCurrentActivities() {
        try {
            val threadClass = Class.forName("android.app.ActivityThread")
            val current = threadClass.getMethod("currentActivityThread").invoke(null) ?: return
            val field = threadClass.getDeclaredField("mActivities").apply { isAccessible = true }
            val records = field.get(current) as? Map<*, *> ?: return
            for (record in records.values) {
                if (record == null) continue
                val activityField = record.javaClass.getDeclaredField("activity").apply { isAccessible = true }
                val activity = activityField.get(record) as? Activity ?: continue
                if (activity.isFinishing) continue
                val decor = activity.window?.decorView as? ViewGroup ?: continue
                val root = findViewByTypeName(decor, TAB_FRAME_LAYOUT) as? ViewGroup ?: continue
                safeInstall(root)
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "scan: ${e.message}")
        }
    }

    private fun install(root: ViewGroup) {
        val tabLayout = findViewByTypeName(root, QQ_TAB_LAYOUT) as? ViewGroup ?: return
        val parent = tabLayout.parent as? ViewGroup ?: return
        
        // 关键修改3：清理父容器和兄弟节点的背景，防止两侧出现白块/黑块
        parent.setBackground(null)
        parent.setBackgroundColor(Color.TRANSPARENT)
        for (i in 0 until parent.childCount) {
            val sibling = parent.getChildAt(i)
            if (sibling !== tabLayout) {
                sibling.setBackground(null)
                sibling.setBackgroundColor(Color.TRANSPARENT)
            }
        }

        val items = collectTabItems(tabLayout)
        if (items.isEmpty()) return

        hideNative(tabLayout)
        hideBlurSiblings(parent, tabLayout)
        nativeItems = items

        val existing = barTabs
        if (existing != null && barHost.get() === parent) {
            refreshTabs(existing, items)
            return
        }

        existing?.let { old ->
            old.removeOnAttachStateChangeListener(attachListener)
            (old.parent as? ViewGroup)?.removeView(old)
            old.visibility = View.GONE
        }
        barTabs = null

        val context = root.context
        val heightDp = barHeightDp()
        val sideMarginDp = barSideMarginDp()
        val innerDp = (heightDp - INNER_GAP_DP).coerceAtLeast(30f)
        val tabs = LiquidBottomTabs(context)
        tabs.tag = VIEW_TAG
        tabs.setAdaptiveContentColorEnabled(false)
        tabs.setBarHeightDp(heightDp, innerDp)
        tabs.addOnAttachStateChangeListener(attachListener)
        tabs.setOnTabSelectedListener(object : LiquidBottomTabs.OnTabSelectedListener {
            override fun onTabSelected(tabs: LiquidBottomTabs, index: Int) {
                applyTabColors(tabs)
                val item = nativeItems.getOrNull(index) ?: return
                if (!item.performClick()) {
                    invokeSetCurrentTab(tabLayout, index)
                }
            }
        })

        buildTabs(tabs, items)
        applyTabColors(tabs)

        val lp = FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(context, heightDp)
        )
        lp.gravity = Gravity.BOTTOM
        lp.leftMargin = dp(context, sideMarginDp)
        lp.rightMargin = dp(context, sideMarginDp)
        lp.bottomMargin = dp(context, BOTTOM_GAP_DP) + navigationBarHeight(context)
        try {
            parent.addView(tabs, lp)
        } catch (e: Throwable) {
            parent.addView(tabs, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(context, heightDp)))
        }

        barTabs = tabs
        barHost = WeakReference(parent)
        attachVisibilityWatcher(parent)
    }

    private fun refreshTabs(tabs: LiquidBottomTabs, items: List<View>) {
        val sameCount = tabs.tabCount == items.size
        val sameLabels = sameCount && items.indices.all { i ->
            tabs.getTabAt(i)?.text?.toString() == labelOf(items[i])
        }
        if (!sameCount || !sameLabels) {
            buildTabs(tabs, items)
            applyTabColors(tabs)
        }
        applyBarVisibility()
    }

    private fun buildTabs(tabs: LiquidBottomTabs, items: List<View>) {
        val fallback = tabs.selectedIndex
        tabs.clearTabs()
        items.forEach { item ->
            val tab = LiquidBottomTab(tabs.context)
            tab.textSizeSp = TEXT_SIZE_SP
            tab.iconSizeDp = ICON_SIZE_DP
            tab.setText(labelOf(item))
            iconOf(item)?.let { tab.setIconDrawable(it) }
            tabs.addTab(tab)
        }
        val initial = selectedIndexIn(items) ?: fallback
        tabs.setSelectedIndex(initial.coerceIn(0, (items.size - 1).coerceAtLeast(0)), false)
        applyBarTheme(tabs)
    }

    private fun applyBarTheme(tabs: LiquidBottomTabs) {
        val dark = isDarkTheme(tabs.context)
        tabs.setContainerColor(if (dark) CONTAINER_DARK else CONTAINER_LIGHT)
        tabs.panelView.clearShadow()
        tabs.setAccentColor(if (dark) ACCENT_DARK else ACCENT_LIGHT)
        tabs.setContentColor(if (dark) CONTENT_DARK else CONTENT_LIGHT)
    }

    private fun applyTabColors(tabs: LiquidBottomTabs) {
        val dark = isDarkTheme(tabs.context)
        val accent = if (dark) ACCENT_DARK else ACCENT_LIGHT
        val content = if (dark) CONTENT_DARK else CONTENT_LIGHT
        val selected = tabs.selectedIndex
        for (i in 0 until tabs.tabCount) {
            val tab = tabs.getTabAt(i) ?: continue
            tab.textSizeSp = TEXT_SIZE_SP
            tab.iconSizeDp = ICON_SIZE_DP
            tab.setGeneratedContentColor(if (i == selected) accent else content)
        }
        tabs.refreshCaptureTabs()
    }

    private fun hideNative(view: View) {
        view.visibility = View.GONE
        if (guardedViews.containsKey(view)) return
        guardedViews[view] = true
        view.viewTreeObserver.addOnGlobalLayoutListener {
            if (view.visibility != View.GONE) view.visibility = View.GONE
        }
    }

    private fun hideBlurSiblings(parent: ViewGroup, tabLayout: View) {
        for (i in 0 until parent.childCount) {
            val child = parent.getChildAt(i)
            if (child === tabLayout) continue
            val className = child.javaClass.name
            if (className.endsWith(QQ_BLUR_VIEW_WRAPPER) || className.contains("Divider")) {
                hideNative(child)
                continue
            }
            if (child.javaClass == View::class.java && isThinDivider(child)) {
                hideNative(child)
            }
        }
    }

    private fun isThinDivider(view: View): Boolean {
        val lp = view.layoutParams ?: return false
        val height = lp.height
        if (height <= 0 || height > dp(view.context, 2f)) return false
        return view.background != null
    }

    private fun collectTabItems(tabLayout: ViewGroup): List<View> {
        val strip = findTabStrip(tabLayout)
        if (strip != null) {
            val direct = ArrayList<View>()
            for (i in 0 until strip.childCount) {
                val child = strip.getChildAt(i)
                if (child === tabLayout) continue
                if (findTabDragView(child) != null || findTextView(child) != null) {
                    direct.add(child)
                }
            }
            if (direct.size >= 2) return direct
        }
        val drags = ArrayList<View>()
        collectDragViews(tabLayout, drags)
        val boundary = strip ?: tabLayout
        return drags.mapNotNull { tabItemOf(it, boundary) }.distinct()
    }

    private fun findTabStrip(tabLayout: ViewGroup): ViewGroup? {
        var best: ViewGroup? = null
        var bestCount = 0
        for (i in 0 until tabLayout.childCount) {
            val child = tabLayout.getChildAt(i) as? ViewGroup ?: continue
            val count = countDragViews(child)
            if (count > bestCount) {
                bestCount = count
                best = child
            }
        }
        return best
    }

    private fun countDragViews(view: View): Int {
        var count = if (view.javaClass.name.endsWith(TAB_DRAG_ANIMATION_VIEW)) 1 else 0
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                count += countDragViews(view.getChildAt(i))
            }
        }
        return count
    }

    private fun collectDragViews(view: View, out: MutableList<View>) {
        if (view.javaClass.name.endsWith(TAB_DRAG_ANIMATION_VIEW)) {
            out.add(view)
            return
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                collectDragViews(view.getChildAt(i), out)
            }
        }
    }

    private fun tabItemOf(view: View, boundary: ViewGroup): View? {
        var current: View = view
        while (true) {
            val parent = current.parent as? ViewGroup ?: return null
            if (parent === boundary) return current
            current = parent
        }
    }

    private fun selectedIndexIn(items: List<View>): Int? {
        val index = items.indexOfFirst { isTabSelected(it) }
        return if (index >= 0) index else null
    }

    private fun isTabSelected(item: View): Boolean {
        if (item.isSelected) return true
        return findTabDragView(item)?.isSelected == true
    }

    private fun indexByTag(tag: String?): Int {
        if (tag.isNullOrEmpty()) return -1
        return nativeItems.indexOfFirst { item ->
            (item.tag as? String) == tag || (findTabDragView(item)?.tag as? String) == tag
        }
    }

    private fun invokeSetCurrentTab(tabLayout: ViewGroup, index: Int) {
        try {
            val method = tabLayout.javaClass.methods.firstOrNull { candidate ->
                candidate.name == "setCurrentTab" && candidate.parameterTypes.size == 1 && candidate.parameterTypes[0] == Int::class.javaPrimitiveType
            } ?: return
            method.invoke(tabLayout, index)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "setCurrentTab: ${e.message}")
        }
    }

    private fun labelOf(item: View): String {
        val text = findTextView(item)?.text?.toString()?.trim().orEmpty()
        if (text.isNotEmpty()) return text
        return item.contentDescription?.toString()?.trim().orEmpty()
    }

    private fun iconOf(item: View): Drawable? {
        val dragView = findTabDragView(item)
        if (dragView != null) {
            readDrawableField(dragView)?.let { return cloneDrawable(it) }
        }
        val imageView = findImageView(item)
        return imageView?.drawable?.let { cloneDrawable(it) }
    }

    private fun readDrawableField(view: View): Drawable? {
        for (name in arrayOf("f", "h", "i", "q", "r")) {
            try {
                val field = view.javaClass.getDeclaredField(name)
                field.isAccessible = true
                when (val value = field.get(view)) {
                    is Drawable -> if (isUsableIcon(value)) return value
                    is Int -> if (value != 0) {
                        runCatching { view.context.getDrawable(value) }.getOrNull()?.let { if (isUsableIcon(it)) return it }
                    }
                }
            } catch (_: Throwable) {}
        }
        for (field in view.javaClass.declaredFields) {
            if (field.isSynthetic) continue
            if (!Drawable::class.java.isAssignableFrom(field.type)) continue
            try {
                field.isAccessible = true
                val value = field.get(view) as? Drawable ?: continue
                if (isUsableIcon(value)) return value
            } catch (_: Throwable) {}
        }
        return null
    }

    private fun isUsableIcon(drawable: Drawable): Boolean = drawable !is ColorDrawable

    private fun cloneDrawable(drawable: Drawable): Drawable? {
        return try {
            (drawable.constantState?.newDrawable() ?: drawable).mutate()
        } catch (_: Throwable) {
            drawable
        }
    }

    private fun findTabDragView(view: View): View? {
        if (view.javaClass.name.endsWith(TAB_DRAG_ANIMATION_VIEW)) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findTabDragView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun findTextView(view: View): TextView? {
        if (view is TextView) {
            if (!view.text.isNullOrBlank()) return view
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findTextView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun findImageView(view: View): ImageView? {
        if (view is ImageView) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findImageView(view.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun findViewByTypeName(view: View, className: String): View? {
        if (view.javaClass.name == className) return view
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                findViewByTypeName(view.getChildAt(i), className)?.let { return it }
            }
        }
        return null
    }

    private fun findAncestorByTypeName(view: View, className: String): View? {
        var parent: ViewParent? = view.parent
        while (parent is View) {
            if (parent.javaClass.name == className) return parent
            parent = parent.parent
        }
        return null
    }

    private fun findHostClass(name: String): Class<*>? =
        XposedHelpers.findClassIfExists(name, ReflectUtils.hostClassLoader)

    private fun dp(context: Context, value: Float): Int =
        Math.round(value * context.resources.displayMetrics.density)

    private fun barHeightDp(): Float =
        ModuleConfig.getInt(KEY_HEIGHT_DP, DEFAULT_HEIGHT_DP).coerceIn(MIN_HEIGHT_DP, MAX_HEIGHT_DP).toFloat()

    private fun barSideMarginDp(): Float =
        ModuleConfig.getInt(KEY_SIDE_MARGIN_DP, DEFAULT_SIDE_MARGIN_DP).coerceIn(0, MAX_SIDE_MARGIN_DP).toFloat()

    private fun isDarkTheme(context: Context): Boolean {
        return try {
            val attrs = context.obtainStyledAttributes(intArrayOf(android.R.attr.colorBackground))
            val color = attrs.getColor(0, Color.WHITE)
            attrs.recycle()
            luminance(color) < 0.5f
        } catch (_: Throwable) {
            val mode = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            mode == Configuration.UI_MODE_NIGHT_YES
        }
    }

    private fun luminance(color: Int): Float =
        (0.299f * Color.red(color) + 0.587f * Color.green(color) + 0.114f * Color.blue(color)) / 255f

    @Suppress("DEPRECATION")
    private fun navigationBarHeight(context: Context): Int {
        val activity = findActivity(context)
        if (activity != null && Build.VERSION.SDK_INT >= 23) {
            val insets = activity.window?.decorView?.rootWindowInsets
            if (insets != null) {
                return if (Build.VERSION.SDK_INT >= 30) {
                    insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                } else {
                    insets.systemWindowInsetBottom
                }
            }
        }
        val resources = context.resources
        val id = resources.getIdentifier("navigation_bar_height", "dimen", "android")
        return if (id > 0) resources.getDimensionPixelSize(id) else 0
    }

    private fun findActivity(context: Context): Activity? {
        var current: Context? = context
        while (current is ContextWrapper) {
            if (current is Activity) return current
            current = current.baseContext
        }
        return current as? Activity
    }
}