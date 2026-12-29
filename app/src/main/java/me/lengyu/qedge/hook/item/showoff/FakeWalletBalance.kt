package me.lengyu.qedge.hook.item.showoff

import android.graphics.Typeface
import android.view.View
import android.widget.TextView
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.ui.components.dialogs.showFakeWalletBalanceDialog
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.hook.hookAfter
import me.lengyu.qedge.utils.hook.hookBefore
import java.lang.reflect.ParameterizedType
import java.util.WeakHashMap

/**
 * @Author 冷雨
 * @Description 自定义钱包余额显示（纯展示，娱乐用）：
 * 钱包首页顶部的余额/Q币由 TopAppView 渲染，长按该区域可设置自定义数字。
 * 只替换渲染方法拿到的展示字符串，不改余额数据、不发请求，点击进入的仍是真实页面。
 */
@HookItemAnnotation(
    value = "自定义钱包余额",
    category = "item",
    tag = "自定义钱包余额",
    desc = "长按钱包首页的余额/Q币区域，把显示数字改成自定义值（仅本机展示）"
)
object FakeWalletBalance : BaseSwitchHookItem() {

    private const val TAG = "FakeWalletBalance"
    private const val KEY_ENABLE = "fake_wallet_balance_enable"
    private const val KEY_BALANCE = "fake_wallet_balance_value"
    private const val KEY_QCOIN = "fake_wallet_qcoin_value"

    // TopAppView.setTypeAndAppInfo 里的资产类型：1=余额，3=Q币
    private const val MODE_BALANCE = 1
    private const val MODE_QCOIN = 3

    // 类名未被混淆
    private const val TOP_APP_VIEW = "com.tencent.mobileqq.qwallet.home.TopAppView"

    /** 记录每个卡片当前展示的资产类型，长按时按类型弹对应输入框 */
    private val modeMap = WeakHashMap<View, Int>()

    /** 记录最近一次真实渲染的金额片段，用于恢复真实显示 */
    private val realPartsMap = WeakHashMap<View, Pair<String, String>>()

    /** 余额卡片是否已实名，恢复时要还原成「待认证」而不是数字 */
    private val verifiedMap = WeakHashMap<View, Boolean>()

    fun isEnabled(): Boolean = ModuleConfig.getBoolean(KEY_ENABLE, false)

    fun fakeValueFor(mode: Int): String =
        ModuleConfig.getString(if (mode == MODE_QCOIN) KEY_QCOIN else KEY_BALANCE, "")

    fun saveFakeValue(mode: Int, value: String) {
        ModuleConfig.putString(if (mode == MODE_QCOIN) KEY_QCOIN else KEY_BALANCE, value)
    }

    /**
     * 保存/恢复后立刻刷新当前页面上的卡片，不用重新进钱包页。
     * 只改 TextView 文本，下一次真实渲染仍会按持久化的值覆盖。
     */
    fun applyNow(mode: Int) {
        val views = modeMap.entries
            .filter { it.value == mode }
            .map { it.key }
            .toList()
        if (views.isEmpty()) return
        val fakeParts = splitFakeValue(fakeValueFor(mode))
        for (view in views) {
            if (fakeParts != null) {
                applyParts(view, fakeParts, guess = true)
            } else if (mode == MODE_BALANCE) {
                restoreRealBalance(view)
            } else {
                realPartsMap[view]?.let { applyParts(view, it, guess = true) }
            }
        }
    }

    /** 恢复余额真实显示；未实名时还原成「待认证」 */
    private fun restoreRealBalance(view: View) {
        if (verifiedMap[view] == false) {
            val textViews = textViewsInDeclarationOrder(view)
            if (textViews.size >= 2) {
                textViews[0].text = "待认证"
                textViews[0].setTextSize(16f)
                textViews[0].typeface = Typeface.DEFAULT_BOLD
                textViews[1].text = ""
            }
            return
        }
        realPartsMap[view]?.let { applyParts(view, it, guess = true) }
    }

    fun labelOf(mode: Int): String = if (mode == MODE_QCOIN) "Q币余额" else "余额"

    override fun onInit(): Boolean = HostInfo.isQQ || HostInfo.isTIM

    override fun onHook() {
        val clazz = runCatching { ReflectUtils.findClassIfExists(TOP_APP_VIEW) }.getOrNull()
        if (clazz == null) {
            LogUtils.e(TAG, "未找到 TopAppView，跳过")
            return
        }
        // 结构定位渲染方法：
        // void(boolean, String, String) = 余额；void(String, String) = Q币。
        // 方法名被混淆，不硬编码，按签名匹配。
        val methods = clazz.declaredMethods
        val balanceMethod = methods.firstOrNull { m ->
            m.returnType == Void.TYPE && m.parameterTypes.size == 3 &&
                m.parameterTypes[0] == Boolean::class.javaPrimitiveType &&
                m.parameterTypes[1] == String::class.java &&
                m.parameterTypes[2] == String::class.java
        }
        val qcoinMethod = methods.firstOrNull { m ->
            m.returnType == Void.TYPE && m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == String::class.java &&
                m.parameterTypes[1] == String::class.java
        }
        if (balanceMethod == null) LogUtils.e(TAG, "未找到余额渲染方法")
        if (qcoinMethod == null) LogUtils.e(TAG, "未找到Q币渲染方法")

        balanceMethod?.hookBefore { param ->
            val view = param.thisObject as? View
            if (view != null) {
                realPartsMap[view] = (param.args[1] as? String ?: "") to
                    (param.args[2] as? String ?: "")
                verifiedMap[view] = param.args[0] as? Boolean ?: true
            }
            if (!isEnabled()) return@hookBefore
            val parts = splitFakeValue(ModuleConfig.getString(KEY_BALANCE, "")) ?: return@hookBefore
            param.args[1] = parts.first
            param.args[2] = parts.second
        }
        qcoinMethod?.hookBefore { param ->
            val view = param.thisObject as? View
            if (view != null) {
                realPartsMap[view] = (param.args[0] as? String ?: "") to
                    (param.args[1] as? String ?: "")
            }
            if (!isEnabled()) return@hookBefore
            val parts = splitFakeValue(ModuleConfig.getString(KEY_QCOIN, "")) ?: return@hookBefore
            param.args[0] = parts.first
            param.args[1] = parts.second
        }

        // 渲染后再兜底覆盖一次：
        // 1. 未实名时 QQ 走「待认证」分支，会忽略上面的金额参数；
        // 2. 开启金额保护时 QQ 会把金额盖成 *****。
        // 这里只改 TextView 文本，不动实名状态，也不影响点击跳转。
        balanceMethod?.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val parts = splitFakeValue(ModuleConfig.getString(KEY_BALANCE, "")) ?: return@hookAfter
            applyFakeText(param.thisObject as? View ?: return@hookAfter, parts)
        }
        qcoinMethod?.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val parts = splitFakeValue(ModuleConfig.getString(KEY_QCOIN, "")) ?: return@hookAfter
            applyFakeText(param.thisObject as? View ?: return@hookAfter, parts)
        }

        // setTypeAndAppInfo 是未混淆方法名，用它拿当前卡片展示的是余额还是 Q币
        methods.firstOrNull { it.name == "setTypeAndAppInfo" }?.hookAfter { param ->
            val view = param.thisObject as? View ?: return@hookAfter
            val type = param.args.getOrNull(0) as? Int ?: return@hookAfter
            if (type == MODE_BALANCE || type == MODE_QCOIN) {
                modeMap[view] = type
                attachLongPress(view)
            } else {
                modeMap.remove(view)
                clearLongPress(view)
            }
        }
    }

    /**
     * 只挂在卡片根容器上。
     * QQ 的点击跳转（k.c）就注册在这个根容器上，子 TextView 不能变成 longClickable，
     * 否则会消费触摸事件导致点击失效。
     */
    private fun attachLongPress(view: View) {
        view.setOnLongClickListener { v -> handleLongPress(v) }
    }

    private fun clearLongPress(view: View) {
        view.setOnLongClickListener(null)
    }

    private fun handleLongPress(v: View): Boolean {
        val root = rootCardOf(v) ?: return false
        // 开关关闭时吞掉长按，避免回落成点击直接跳真实钱包页
        if (!isEnabled()) return true
        val mode = modeMap[root] ?: return false
        showFakeWalletBalanceDialog(root.context, mode)
        return true
    }

    /** 长按可能落在子 View 上，向上找到记录过类型的卡片根 View */
    private fun rootCardOf(v: View): View? {
        var cur: View? = v
        while (cur != null) {
            if (modeMap.containsKey(cur)) return cur
            cur = cur.parent as? View
        }
        return v
    }

    /**
     * 把用户输入拆成 QQ 的两个展示片段：大号数字 + 小号小数位。
     * 输入为空或非法时返回 null，表示按真实余额渲染。
     */
    private fun splitFakeValue(raw: String): Pair<String, String>? {
        val filtered = raw.trim().replace(",", "")
            .filter { it.isDigit() || it == '.' }
        if (filtered.isEmpty() || filtered == "." || filtered.length > 20) return null
        val dot = filtered.lastIndexOf('.')
        return if (dot >= 0) {
            val major = filtered.substring(0, dot).ifEmpty { "0" }
            val minor = filtered.substring(dot + 1).filter { it.isDigit() }.take(2)
            if (minor.isEmpty()) major to "" else major to ".$minor"
        } else {
            filtered to ""
        }
    }

    /**
     * 渲染完成后直接覆盖金额 TextView：
     * 兼容未实名的「待认证」分支和金额保护掩码，不改变控件以外的任何状态。
     */
    private fun applyFakeText(view: View, parts: Pair<String, String>) {
        applyParts(view, parts, guess = false)
    }

    /**
     * 把金额片段写到 TextView 上。
     * guess=true 时按字段声明顺序直接取（保存后实时刷新用）；
     * guess=false 时先按当前文本校验，避免写错控件。
     */
    private fun applyParts(view: View, parts: Pair<String, String>, guess: Boolean) {
        val candidates = textViewsInDeclarationOrder(view)
        if (candidates.size < 2) return

        val major: TextView
        val minor: TextView
        if (guess) {
            major = candidates[0]
            minor = candidates[1]
        } else {
            major = candidates.firstOrNull { it.text?.toString() == parts.first }
                ?: candidates.firstOrNull {
                    val t = it.text?.toString()
                    t == "待认证" || t == "*****"
                }
                ?: return
            minor = candidates.firstOrNull { it !== major && it.text?.toString() == parts.second }
                ?: candidates.firstOrNull { it !== major && it.text.isNullOrEmpty() }
                ?: candidates.firstOrNull { it !== major }
                ?: return
        }

        major.text = parts.first
        major.setTextSize(31f)
        minor.text = parts.second
        minor.setTextSize(14f)
        amountTypefaceOf(view)?.let { typeface ->
            major.typeface = typeface
            minor.typeface = typeface
        }
    }

    /** 按字段声明顺序取 TextView（余额控件里依次是金额、小数位、标签） */
    private fun textViewsInDeclarationOrder(view: View): List<TextView> =
        view.javaClass.declaredFields
            .filter { TextView::class.java.isAssignableFrom(it.type) }
            .mapNotNull { field ->
                runCatching {
                    field.isAccessible = true
                    field.get(view) as? TextView
                }.getOrNull()
            }

    /** 取 TopAppView 里缓存的金额字体（Lazy<Typeface>），取不到就算了 */
    private fun amountTypefaceOf(view: View): Typeface? {
        val field = view.javaClass.declaredFields.firstOrNull { f ->
            val generic = f.genericType
            generic is ParameterizedType &&
                generic.rawType == Lazy::class.java &&
                generic.actualTypeArguments.getOrNull(0) == Typeface::class.java
        } ?: return null
        return runCatching {
            field.isAccessible = true
            (field.get(view) as? Lazy<*>)?.value as? Typeface
        }.getOrNull()
    }
}
