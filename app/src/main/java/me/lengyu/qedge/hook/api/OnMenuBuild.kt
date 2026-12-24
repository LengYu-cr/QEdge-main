package me.lengyu.qedge.hook.api

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Log
import android.view.View
import com.tencent.mobileqq.aio.msg.AIOMsgItem
import com.tencent.qqnt.aio.menu.ui.QQCustomMenuExpandableLayout
import com.tencent.qqnt.kernel.nativeinterface.MsgRecord
import me.lengyu.qedge.R
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseApiHookItem
import me.lengyu.qedge.hook.base.Listener
import me.lengyu.qedge.plugin.bean.MsgData
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.utils.dexkit.DexKitTask
import me.lengyu.qedge.utils.hook.hookBefore
import me.lengyu.qedge.utils.hook.hookReplace
import me.lengyu.qedge.utils.hook.invokeOriginal
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.reflect.findMethod
import me.lengyu.qedge.utils.reflect.findMethodOrNull
import me.lengyu.qedge.utils.reflect.findMethods
import me.lengyu.qedge.utils.reflect.setObjectByType
import me.lengyu.qedge.utils.reflect.newInstanceWithArgs
import me.lengyu.qedge.utils.reflect.getObjectByType
import me.lengyu.qedge.utils.reflect.getObjectByTypeOrNull
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.base.BaseFinder
import java.lang.reflect.Method
/**
 * @Author 冷雨
 * @Description 监听消息菜单
 */
@HookItemAnnotation(value = "监听消息菜单", category = "api")
object OnMenuBuild : BaseApiHookItem<OnMenuBuild.MenuClickListener>(), DexKitTask {

    private const val PREFIX = "[QEdge]"
    private const val MENU_TYPE = "CopyMenuItem"
    private const val FALLBACK_LABEL = "功能"

    /** 自定义菜单图标限制：本地绝对路径、图片格式合法、尺寸/比例适合小图标 */
    private const val MAX_ICON_FILE_BYTES = 10L * 1024 * 1024
    private const val MIN_ICON_PX = 48
    private const val MAX_ICON_PX = 8192
    private const val MAX_ICON_ASPECT_RATIO = 2.0f

    private data class IconCacheEntry(val stamp: Long, val bitmap: Bitmap?)

    private val iconCache = object : android.util.LruCache<String, IconCacheEntry>(16) {}

    override fun loadHook() {
        val itemClass = requireClass(MENU_TYPE)
        val itemSuperClass = itemClass.superclass!!

        // ========== 公共部分：setMenu 插入菜单项 ==========
        QQCustomMenuExpandableLayout::class.java
            .findMethod {
                name = "setMenu"
            }.hookBefore(this) { param ->
                try {
                    val customMenu = param.args[0]
                    val items = customMenu.getObjectByTypeOrNull<MutableList<Any>>((customMenu as Any).javaClass.superclass)
                    if (items.isNullOrEmpty()) return@hookBefore

                    val aioMsgItem = items[0].getObjectByType<AIOMsgItem>(itemSuperClass)

                    val msgRecord = aioMsgItem.msgRecord
                    val msgType = msgRecord.msgType.toString()
                    forEachChecked { listener ->
                        if (listener.menuKey.isEmpty()) return@forEachChecked
                        if (!listener.isEnabled()) return@forEachChecked
                        if (items.any { isModuleItem(it, listener.menuKey) }) return@forEachChecked

                        // 目标类型集合在注册时已解析好，这里不再每次长按都 split
                        val targetTypes = listener.targetTypes ?: return@forEachChecked
                        if (targetTypes.isNotEmpty() && !targetTypes.contains(msgType)) {
                            return@forEachChecked
                        }

                        addMenuItem(items, itemClass, listener.menuKey, aioMsgItem)
                    }
                } catch (e: Throwable) {
                    LogUtils.e("OnMenuBuild", "setMenu hook error: " + e.message)
                    LogUtils.e(e)
                }
            }

        // ========== TIM 兜底：找 CopyMenuItem 里的显示名 + icon + 点击方法 Hook（不硬编码方法名，按特征找） ==========
        // 即使 hookReplace View 创建方法没生效，这几个也能把 TIM 原生渲染的名字/icon 改对，且点击能执行我们的 listener
        if (HostInfo.isTIM) {
            // 显示名方法：返回 String，零参数（CopyMenuItem 里有两个，都 Hook 兜底）
            itemClass.findMethods {
                returnType = String::class.java
                paramTypes()
            }.forEach { m ->
                try {
                    m.hookReplace(this) { param ->
                        val raw = param.invokeOriginal() as? String
                        // 只有返回值刚好等于我们存的完整 menuKey 时才替换（过滤掉 e() 那种返回常量 "CopyMenuItem" 的）
                        if (raw == null || !raw.startsWith(PREFIX)) return@hookReplace raw
                        return@hookReplace resolveMenuName(raw)
                    }
                    // LogUtils.d("OnMenuBuild", "[TIM] hookDisplay 成功: ${m.name}()String")
                } catch (t: Throwable) {
                    LogUtils.e("OnMenuBuild", "[TIM] hookDisplay 方法失败: ${m.name} → ${t.message}")
                }
            }
            // icon 方法：返回 int，零参数（CopyMenuItem 里就一个）
            itemClass.findMethods {
                returnType = Int::class.javaPrimitiveType
                paramTypes()
            }.forEach { m ->
                try {
                    m.hookReplace(this) { param ->
                        // 判断 this 上存的 String field 是我们的 menuKey 才替换 icon
                        val label = (param.thisObject as Any).getObjectByTypeOrNull<String>()
                            ?: return@hookReplace param.invokeOriginal()
                        if (!label.startsWith(PREFIX)) return@hookReplace param.invokeOriginal()
                        return@hookReplace R.mipmap.ic_launcher
                    }
                    // LogUtils.d("OnMenuBuild", "[TIM] hookIcon 成功: ${m.name}()I")
                } catch (t: Throwable) {
                    LogUtils.e("OnMenuBuild", "[TIM] hookIcon 方法失败: ${m.name} → ${t.message}")
                }
            }
            // 点击事件方法：MCP 反编译确认 CopyMenuItem 没有 implements View.OnClickListener，
            // 执行复制逻辑的是 h()V（零参数 void 方法），里面调 clipboard.setText()
            // 所以按 "零参数 void + 方法体内有 clipboard 调用" 的特征找。
            // 兜底：所有零参数 void 方法都 Hook 一下，判断 label 就拦截
            val allVoidNoArg = itemClass.findMethods { returnType = void; paramTypes() }
            // LogUtils.d("OnMenuBuild", "[TIM] 零参数 void 方法找到 ${allVoidNoArg.size} 个: ${allVoidNoArg.joinToString { it.name + "()" }}")
            allVoidNoArg.forEach { m ->
                try {
                    m.hookReplace(this) { param ->
                        val label = (param.thisObject as Any).getObjectByTypeOrNull<String>()
                            ?: return@hookReplace param.invokeOriginal()
                        if (!label.startsWith(PREFIX)) return@hookReplace param.invokeOriginal()
                        // 是我们的菜单项：不 invokeOriginal（防止走 h()V 的复制逻辑），直接执行我们的 listener
                        val aioMsgItem = runCatching {
                            (param.thisObject as Any).getObjectByType<AIOMsgItem>(itemSuperClass)
                        }.getOrNull() ?: return@hookReplace param.invokeOriginal()
                        val msgRecord = aioMsgItem.msgRecord
                        onMenuClick(label, msgRecord, null)
                        // LogUtils.d("OnMenuBuild", "[TIM] hookClick 触发: ${m.name}() → label=$label")
                    }
                    // LogUtils.d("OnMenuBuild", "[TIM] hookClick 成功: ${m.name}()V")
                } catch (t: Throwable) {
                    LogUtils.e("OnMenuBuild", "[TIM] hookClick 方法失败: ${m.name} → ${t.message}")
                }
            }
        }

        // ========== QQ 原逻辑（精确签名 + hookBefore set param.result）完全不动 ==========
        if (!HostInfo.isTIM) {
            loadHook_QQ(itemClass, itemSuperClass)
        } else {
            loadHook_TIM(itemClass, itemSuperClass)
        }
    }

    // =========================================================
    //                       QQ 版本（原逻辑不动）
    // =========================================================
    private fun loadHook_QQ(itemClass: Class<*>, itemSuperClass: Class<*>) {
        QQCustomMenuExpandableLayout::class.java.findMethod {
            returnType = android.view.View::class.java
            paramTypes(Int::class.java, itemClass, Boolean::class.java, FloatArray::class.java)
        }.hookBefore(this) { param ->
            try {
                val menuItem = param.args[1]
                val label = menuItem.getObjectByTypeOrNull<String>() ?: return@hookBefore

                if (label.startsWith(PREFIX)) {
                    val aioMsgItem = menuItem.getObjectByType<AIOMsgItem>(itemSuperClass)
                    val msgRecord = aioMsgItem.msgRecord

                    param.result = null

                    val view = param.thisObject as QQCustomMenuExpandableLayout
                    val context = QQCurrentEnv.getActivity() ?: QQCurrentEnv.getQQAppInterface().application
                    val labelText = resolveMenuName(label)
                    val (itemSize, iconSize, padding, textMarginTop) = calcViewSizes(context)

                    val layout = buildMenuLayout(context, itemSize, padding)
                    val icon = buildMenuIcon(context, iconSize, label)
                    val text = buildMenuText(context, labelText, textMarginTop)

                    layout.addView(icon)
                    layout.addView(text)
                    layout.setOnClickListener { onMenuClick(label, msgRecord, view) }

                    param.result = layout
                }
            } catch (e: Throwable) {
                LogUtils.e("OnMenuBuild", "View hook error: " + e.message)
                LogUtils.e(e)
            }
        }
    }

    // =========================================================
    //                       TIM 版本适配
    // =========================================================
    private fun loadHook_TIM(itemClass: Class<*>, itemSuperClass: Class<*>) {
        val menuLayoutClass = QQCustomMenuExpandableLayout::class.java
        val hookTargets = linkedSetOf<Method>()
        // 先试 QQ 的那套精确签名
        runCatching {
            menuLayoutClass.findMethodOrNull {
                returnType = android.view.View::class.java
                paramTypes(Int::class.java, itemClass, Boolean::class.java, FloatArray::class.java)
            }
        }.getOrNull()?.let { hookTargets.add(it) }
        // 扫所有返回 View 且参数里含有 ui/f 类型（或其父/子类）的方法
        for (m in menuLayoutClass.findMethods { returnType = android.view.View::class.java }) {
            val pts = m.parameterTypes
            if (pts.size < 3) continue
            val hasItemArg = pts.any {
                it == itemClass || itemClass.isAssignableFrom(it) || it.isAssignableFrom(itemClass) ||
                it == itemSuperClass || itemSuperClass.isAssignableFrom(it) ||
                (it.superclass?.let { sc -> sc == itemSuperClass || itemClass.isAssignableFrom(sc) } == true)
            }
            if (!hasItemArg) continue
            hookTargets.add(m)
        }
        if (hookTargets.isEmpty()) {
            hookTargets.addAll(menuLayoutClass.findMethods { returnType = android.view.View::class.java })
        }
        for (method in hookTargets) {
            try {
                method.hookReplace(this) { param ->
                    val menuItem = param.args.firstOrNull { arg ->
                        arg != null && (
                            itemClass.isInstance(arg) || itemSuperClass.isInstance(arg) ||
                            itemSuperClass.superclass?.let { sc -> sc.isInstance(arg) } == true
                        )
                    } ?: return@hookReplace param.invokeOriginal()
                    val label = menuItem.getObjectByTypeOrNull<String>()
                        ?: return@hookReplace param.invokeOriginal()
                    if (!label.startsWith(PREFIX)) return@hookReplace param.invokeOriginal()

                    val aioMsgItem = menuItem.getObjectByType<AIOMsgItem>(itemSuperClass)
                    val msgRecord = aioMsgItem.msgRecord
                    val context = QQCurrentEnv.getActivity() ?: QQCurrentEnv.getQQAppInterface().application
                    val labelText = resolveMenuName(label)
                    val (itemSize, iconSize, padding, textMarginTop) = calcViewSizes(context)

                    val layout = buildMenuLayout(context, itemSize, padding)
                    val icon = buildMenuIcon(context, iconSize, label)
                    val text = buildMenuText(context, labelText, textMarginTop)

                    layout.addView(icon)
                    layout.addView(text)
                    layout.setOnClickListener { onMenuClick(label, msgRecord, param.thisObject as QQCustomMenuExpandableLayout) }

                    return@hookReplace layout
                }
                // LogUtils.d("OnMenuBuild", "[TIM] hookView 成功: ${method.name}(${method.parameterTypes.joinToString(",") { it.simpleName }})${method.returnType.simpleName}")
            } catch (t: Throwable) {
                LogUtils.e("OnMenuBuild", "[TIM] hookView 方法失败: ${method.name} → ${t.message}")
            }
        }
    }

    // =========================================================
    //                       公共方法
    // =========================================================
    private fun resolveMenuName(label: String): String {
        val a = label.split(",")
        return a.getOrNull(2)?.takeIf { it.isNotEmpty() }
            ?: a.getOrNull(1)?.takeIf { it.isNotEmpty() }
            ?: FALLBACK_LABEL
    }

    private fun calcViewSizes(context: android.content.Context): Array<Int> {
        val density = context.resources.displayMetrics.density
        return arrayOf(
            (80 * density + 0.5f).toInt(),   // itemSize
            (20 * density + 0.5f).toInt(),   // iconSize
            (8 * density + 0.5f).toInt(),    // padding
            (4 * density + 0.5f).toInt()     // textMarginTop
        )
    }

    private fun buildMenuLayout(
        context: android.content.Context,
        itemSize: Int,
        padding: Int
    ): android.widget.LinearLayout {
        return android.widget.LinearLayout(context).apply {
            orientation = android.widget.LinearLayout.VERTICAL
            gravity = android.view.Gravity.CENTER
            layoutParams = android.view.ViewGroup.LayoutParams(itemSize, itemSize)
            setPadding(padding, padding, padding, padding)
        }
    }

    private fun buildMenuIcon(
        context: android.content.Context,
        iconSize: Int,
        menuKey: String
    ): android.widget.ImageView {
        return android.widget.ImageView(context).apply {
            val custom = loadCustomMenuIcon(resolveMenuIconPath(menuKey), iconSize)
            if (custom != null) {
                setImageBitmap(custom)
            } else {
                setImageResource(R.mipmap.ic_launcher)
            }
            scaleType = android.widget.ImageView.ScaleType.FIT_CENTER
            layoutParams = android.widget.LinearLayout.LayoutParams(iconSize, iconSize)
        }
    }

    private fun resolveMenuIconPath(menuKey: String): String? =
        getListenerSet().filterIsInstance<MenuClickListener>()
            .firstOrNull { it.menuKey == menuKey }?.iconPath

    /**
     * 校验并加载自定义菜单图标。
     * 不符合条件时返回 null（调用方回退默认图标），并记录拒绝原因。
     */
    private fun loadCustomMenuIcon(path: String?, iconSize: Int): Bitmap? {
        if (path.isNullOrBlank()) return null
        val file = java.io.File(path)
        if (!file.isAbsolute) {
            LogUtils.e("OnMenuBuild", "menu icon rejected: $path -> 不是绝对路径")
            return null
        }
        if (!file.isFile || !file.canRead()) {
            LogUtils.e("OnMenuBuild", "menu icon rejected: $path -> 文件不存在或不可读")
            return null
        }
        val stamp = file.lastModified()
        iconCache.get(path)?.let { cached ->
            if (cached.stamp == stamp) return cached.bitmap
        }
        val rejectReason = validateMenuIcon(file)
        if (rejectReason != null) {
            LogUtils.e("OnMenuBuild", "menu icon rejected: $path -> $rejectReason")
            return null
        }
        val bitmap = try {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            var sample = 1
            val targetPx = maxOf(iconSize * 2, 96)
            while (bounds.outWidth / sample > targetPx || bounds.outHeight / sample > targetPx) {
                sample *= 2
            }
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
        } catch (t: Throwable) {
            LogUtils.e("OnMenuBuild", "menu icon decode failed: $path -> ${t.message}")
            null
        }
        iconCache.put(path, IconCacheEntry(stamp, bitmap))
        return bitmap
    }

    /**
     * 校验菜单图标路径与图片是否符合条件。
     * 不合法时直接抛出 IllegalArgumentException，不再静默回退默认图标。
     */
    @JvmStatic
    fun validateMenuIconPath(path: String?) {
        val normalized = path?.trim().orEmpty()
        if (normalized.isEmpty()) {
            throw IllegalArgumentException("菜单图标路径不能为空")
        }
        val file = java.io.File(normalized)
        if (!file.isAbsolute) {
            throw IllegalArgumentException("菜单图标必须是本地绝对路径: $normalized")
        }
        if (!file.isFile || !file.canRead()) {
            throw IllegalArgumentException("菜单图标路径不存在或不可读: $normalized")
        }
        val reason = validateMenuIcon(file)
        if (reason != null) {
            throw IllegalArgumentException("菜单图标不符合要求（$reason）: $normalized")
        }
    }

    /** 返回 null 表示符合条件，否则返回不符合的原因 */
    private fun validateMenuIcon(file: java.io.File): String? {
        val length = file.length()
        if (length <= 0L) return "文件为空"
        if (length > MAX_ICON_FILE_BYTES) return "文件过大（超过10MB）"
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        try {
            BitmapFactory.decodeFile(file.absolutePath, bounds)
        } catch (_: Throwable) {
            return "图片解码失败"
        }
        val width = bounds.outWidth
        val height = bounds.outHeight
        if (width <= 0 || height <= 0) return "不是有效图片"
        val minSide = minOf(width, height)
        val maxSide = maxOf(width, height)
        if (minSide < MIN_ICON_PX) return "尺寸过小（短边小于 ${MIN_ICON_PX}px）"
        if (maxSide > MAX_ICON_PX) return "尺寸过大（超过 ${MAX_ICON_PX}px）"
        if (maxSide.toFloat() / minSide > MAX_ICON_ASPECT_RATIO) return "宽高比过于狭长"
        return null
    }

    private fun buildMenuText(
        context: android.content.Context,
        labelText: String,
        textMarginTop: Int
    ): android.widget.TextView {
        return android.widget.TextView(context).apply {
            text = labelText
            textSize = 12f
            setTextColor(android.graphics.Color.WHITE)
            gravity = android.view.Gravity.CENTER
            maxLines = 1
            ellipsize = android.text.TextUtils.TruncateAt.END
            layoutParams = android.widget.LinearLayout.LayoutParams(
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                android.view.ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = textMarginTop
            }
        }
    }

    private fun onMenuClick(
        label: String,
        msgRecord: MsgRecord,
        expandable: QQCustomMenuExpandableLayout?
    ) {
        try {
            val matches = getListenerSet().filterIsInstance<MenuClickListener>()
                .filter { it.menuKey == label }
            if (matches.isNotEmpty()) matches[0].onClick(MsgData(msgRecord))
        } catch (t: Throwable) {
            LogUtils.e("OnMenuBuild", "onClick error: " + t.message)
        } finally {
            runCatching { expandable?.let { dismissNative(it) } }
        }
    }

    /**
     * 复刻原生收起链路：QQCustomMenuExpandableLayout$c.onClick → e.l() → f.onClick(view) → BubblePopupWindow.q()
     * f 是 setMenuIconClickListener 设置的回调（menu/strategy/b），内部会调 af.a(false)
     * → SelectableMenuHelper.m(false) 清除气泡文字选中态。我们替换了 OnClickListener，
     * 必须手动补调，否则菜单收起了但选中态不会清除。
     */
    private fun dismissNative(layout: QQCustomMenuExpandableLayout) {
        // 字段声明类型必须精确是 OnClickListener，避免误取 BubblePopupWindow 等也实现了该接口的字段
        val nativeClickListener = layout.javaClass.declaredFields
            .firstOrNull { it.type == View.OnClickListener::class.java }
            ?.also { it.isAccessible = true }
            ?.get(layout) as? View.OnClickListener
        if (nativeClickListener == null) {
            LogUtils.e("OnMenuBuild", "menu icon click listener not found, selection may remain")
        } else {
            runCatching { nativeClickListener.onClick((layout as Any) as View) }
                .onFailure { LogUtils.e("OnMenuBuild", "native icon click listener failed: " + Log.getStackTraceString(it)) }
        }
        runCatching { layout.dismiss() }
            .onFailure { LogUtils.e("OnMenuBuild", "dismiss failed: " + Log.getStackTraceString(it)) }
    }

    private fun addMenuItem(
        items: MutableList<Any>,
        itemClass: Class<*>,
        key: String,
        aioMsgItem: AIOMsgItem
    ) {
        try {
            val context = QQCurrentEnv.getActivity() ?: QQCurrentEnv.getQQAppInterface().application
            val newItem = itemClass.newInstanceWithArgs(context, aioMsgItem)
            newItem.setObjectByType(key)
            items.add(0, newItem)
        } catch (e: Throwable) {
            LogUtils.e("OnMenuBuild", "addMenuItem error: " + e.message)
            LogUtils.e(e)
        }
    }

    private fun isModuleItem(item: Any, key: String): Boolean {
        return runCatching { item.getObjectByTypeOrNull<String>() == key }.getOrDefault(false)
    }

    @JvmStatic
    fun addMenuListener(
        menuKey: String,
        callback: (MsgData, String) -> Unit
    ) = addMenuListenerInternal(menuKey, null, { true }, callback)

    @JvmStatic
    fun addMenuListener(
        menuKey: String,
        enabled: () -> Boolean,
        callback: (MsgData, String) -> Unit
    ) = addMenuListenerInternal(menuKey, null, enabled, callback)

    /** 带自定义图标的菜单项：iconPath 为本地图片绝对路径，不合法时自动回退默认图标 */
    @JvmStatic
    fun addMenuListener(
        menuKey: String,
        iconPath: String?,
        enabled: () -> Boolean,
        callback: (MsgData, String) -> Unit
    ) = addMenuListenerInternal(menuKey, iconPath, enabled, callback)

    private fun addMenuListenerInternal(
        menuKey: String,
        iconPath: String?,
        enabled: () -> Boolean,
        callback: (MsgData, String) -> Unit
    ) {
        // 先移除同 menuKey 的老 listener，保证幂等
        getListenerSet().removeIf { l -> l.menuKey == menuKey }
        val normalizedIconPath = iconPath?.trim()
        if (!normalizedIconPath.isNullOrEmpty()) {
            validateMenuIconPath(normalizedIconPath)
        }
        addListener(object : MenuClickListener {
            override val menuKey = menuKey
            override val iconPath: String? = normalizedIconPath?.takeIf { it.isNotEmpty() }
            // 注册时解析一次，长按菜单时直接复用
            override val targetTypes: Set<String>? = parseMenuTargetTypes(this.menuKey)
            override fun isEnabled(): Boolean = runCatching { enabled() }.getOrDefault(false)
            override fun onClick(msgData: MsgData) {
                callback(msgData, menuKey)
            }
        })
    }

    @JvmStatic
    fun removeMenuListenersForItem(predicate: (String) -> Boolean) {
        getListenerSet().removeIf { l -> predicate(l.menuKey) }
    }

    override fun getQueryMap(): Map<String, BaseFinder> = mapOf(
        MENU_TYPE to FindClass().apply {
            searchPackages("com.tencent.qqnt.aio.menu")
            matcher {
                usingStrings(MENU_TYPE)
            }
        }
    )

    interface MenuClickListener : Listener {
        val menuKey: String
        /** 自定义图标本地绝对路径；null 使用默认图标 */
        val iconPath: String? get() = null
        /** menuKey 解析出的目标消息类型集合：null 表示段数不足（无效 key），空集合表示不限类型 */
        val targetTypes: Set<String>? get() = parseMenuTargetTypes(menuKey)
        fun isEnabled(): Boolean = true
        fun onClick(msgData: MsgData)
    }
}

/**
 * 把 "前缀,标签,显示名,?,类型1,类型2…" 形式的 menuKey 解析成目标消息类型集合。
 * 段数不足 5 视为无效 key（返回 null），与原先在长按回调里当场 split 的判定一致。
 */
private fun parseMenuTargetTypes(key: String): Set<String>? {
    val args = key.split(",")
    if (args.size < 5) return null
    return args.subList(4, args.size).filter { it.isNotEmpty() }.toSet()
}
