package me.lengyu.qedge.hook.item

import android.app.Activity
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.ImageView
import android.widget.TextView
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.qq.FriendTool
import me.lengyu.qedge.utils.qq.QQCurrentEnv

/**
 * @Author 冷雨
 * @Description 访客页「一键赞满」：长按访客列表里的赞图标，自动把这个人今天的赞点满。
 *
 * QQ 的点赞链路（9.3.90）：
 *   VisitorsActivity.onClick → VoteHelper.f(CardProfile, ImageView)
 *   → VoteHelper.a(...) 只在本地记账 + 播动画（bAvailableCnt--、bTodayVotedCnt++）
 *   → 2 秒后 handler 调 VoteHelper.j() 才把累计票数合并成一次网络请求。
 *
 * 也就是说 QQ 本身支持「快速连点先本地累加、最后批量提交」，因此这里不需要自己发请求，
 * 只要按正常点击流程连续触发即可：既不会产生 20 次网络请求，也完全遵守 QQ 自己的次数限制。
 * 次数取该访客的 bAvailableCnt（今日剩余可赞数），并限制在 20 次以内。
 */
@HookItemAnnotation(
    value = "长按点赞图标一键满赞",
    category = "item",
    tag = "长按点赞图标一键满赞",
    desc = "长按访客/资料卡点赞图标，自动点满今日赞；脚本点赞时不会触发",
    process = "Main"
)
object OneKeyVote : BaseSwitchHookItem() {

    private const val TAG = "OneKeyVote"
    private const val KEY_ENABLE = "one_key_vote"

    private const val ACTIVITY_CLASS = "com.tencent.mobileqq.activity.VisitorsActivity"

    /** 资料卡点赞控件 / 点赞图标 id（9.3.90） */
    private const val VOTE_VIEW_CLASS = "com.tencent.mobileqq.widget.VoteViewV2"
    private const val VOTE_ICON_ID = 0x7f0a95f5

    /** 旧版「个性赞」控件 VoteView：长按入口在 c() 里，赞图标 id 为 fxu */
    private const val LEGACY_VOTE_VIEW_CLASS = "com.tencent.mobileqq.widget.VoteView"
    private const val LEGACY_VOTE_ICON_ID = 0x7f0a587b

    /** 9.3.95 起资料卡改用 VoteViewElegant，类名未混淆 */
    private const val ELEGANT_VOTE_VIEW_CLASS = "com.tencent.mobileqq.widget.VoteViewElegant"

    /** 名片赞请求走 CardHandler 的 (long,long,byte[],int,int,int) 方法，用它记录最近的目标 uin */
    private const val CARD_HANDLER_CLASS = "com.tencent.mobileqq.app.CardHandler"

    /** 最近一次点赞的目标 uin：控件被销毁后用它调 FriendTool.sendZan 把剩下的赞补完 */
    @Volatile
    private var lastZanUin: String = ""

    /** 单人每日上限：非 SVIP 10 个，SVIP 20 个（与 VoteHelper 的判断一致） */
    private const val NON_SVIP_MAX_VOTES = 10
    private const val SVIP_MAX_VOTES = 20

    private const val VAS_UTIL_CLASS = "com.tencent.mobileqq.vas.util.VasUtil"

    private const val CARD_DATA_CLASS = "com.tencent.mobileqq.data.Card"

    /** 每次点击间隔：太快会被 QQ 的动画/提示节流，120ms 足够本地累加 */
    private const val CLICK_INTERVAL_MS = 120L

    /** 点击后等待多久再核对计数（QQ 本地记账很快，异步路径稍慢） */
    private const val CHECK_DELAY_MS = 120L

    /** 计数没变化时的重试间隔（可能是异步点赞或已到上限） */
    private const val RETRY_DELAY_MS = 260L

    /** 计数连续多少次没变化就判定到上限 */
    private const val MAX_MISS = 3

    /** 资料卡每次点赞间隔：资料卡的计数/提交比访客列表慢，太快会被吞 */
    private const val PROFILE_INTERVAL_MS = 350L

    /** 资料卡点完后等一会儿再读总数（服务器回包与刷新有延迟） */
    private const val PROFILE_FINAL_DELAY_MS = 1500L

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    /** 资料卡一键赞满是否正在执行：执行期间拦住“跳访客页”的导航 */
    @Volatile
    private var profileVoteActive = false

    /** 循环期间被拦下了跳转，用来立刻结束循环 */
    @Volatile
    private var profileVoteAborted = false

    /** 本次最多点几个赞：非 SVIP 10 个，SVIP 20 个。判断失败按非 SVIP 处理，避免误点超限 */
    private fun maxVotes(): Int = if (isSvip()) SVIP_MAX_VOTES else NON_SVIP_MAX_VOTES

    private fun isSvip(): Boolean {
        return try {
            val app = QQCurrentEnv.getQQAppInterface() ?: return false
            val vasUtil = Class.forName(VAS_UTIL_CLASS, false, app.javaClass.classLoader)
            val service = vasUtil.methods.firstOrNull {
                it.name == "getSignedService" && it.parameterTypes.size == 1
            }?.invoke(null, app) ?: return false
            val status = service.javaClass.getMethod("getVipStatus").invoke(service) ?: return false
            status.javaClass.getMethod("isSVip").invoke(status) as? Boolean ?: false
        } catch (e: Throwable) {
            LogUtils.w(TAG, "isSvip failed: ${e.message}")
            false
        }
    }

    /**
     * 资料卡上的长按：自己的卡直接屏蔽。
     *
     * 在自己的资料卡点/长按赞图标会跳到访客页，连点就会一直来回跳，
     * 所以这里先判断是不是自己的卡，是的话只提示、不执行点赞循环。
     */
    private val profileCardLongClickListener = View.OnLongClickListener { v ->
        if (!isEnabled()) return@OnLongClickListener false
        if (isSelfProfileCard(v)) {
            Toasts.showCustomToast("不能给自己的资料卡点赞")
            return@OnLongClickListener true
        }
        startProfileCardVote(v)
        true
    }

    /** 从 View 往上找 Activity */
    private fun activityOf(v: View): Activity? {
        var ctx = v.context
        while (ctx is android.content.ContextWrapper) {
            if (ctx is Activity) return ctx
            ctx = ctx.baseContext
        }
        return null
    }

    /**
     * 是否是自己的资料卡：依次用页面 intent 里的目标 uin、页面/ Fragment 持有的 Card 数据判断。
     * 都拿不到时按「不是自己」处理，避免误伤别人的资料卡。
     */
    @Suppress("DEPRECATION")
    private fun isSelfProfileCard(v: View): Boolean {
        val activity = activityOf(v) ?: return false
        val self = selfUin()
        if (self.isEmpty()) return false

        // 1) intent 里带 uin 的 extra（key_uin / uin / target_uin ...，不写死具体 key）
        val extras = activity.intent?.extras
        if (extras != null) {
            for (key in extras.keySet()) {
                if (!key.contains("uin", ignoreCase = true)) continue
                if (runCatching { extras.get(key)?.toString() }.getOrNull() == self) return true
            }
            // 有的入口直接把 Card/ProfileCardInfo 塞进 extra
            for (key in extras.keySet()) {
                val obj = runCatching { extras.get(key) }.getOrNull() ?: continue
                if (cardUinOf(obj) == self) return true
            }
        }
        // 2) 页面或 Fragment 里持有的 Card 数据
        var uin = cardUinIn(activity)
        if (uin == null) {
            val fm = runCatching { ReflectUtils.callMethod(activity, "getSupportFragmentManager") }.getOrNull()
            val fragments = runCatching { ReflectUtils.callMethod(fm, "getFragments") }.getOrNull() as? List<*>
            fragments?.forEach { f ->
                if (uin == null && f != null) uin = cardUinIn(f)
            }
        }
        return uin == self
    }

    /** 当前账号 uin：QQCurrentEnv 拿不到时直接从 AppRuntime 取 */
    private fun selfUin(): String {
        val cached = runCatching { QQCurrentEnv.getCurrentUin() }.getOrNull()
        if (!cached.isNullOrEmpty()) return cached
        val app = runCatching { QQCurrentEnv.getAppRuntime() }.getOrNull() ?: return ""
        for (name in arrayOf("getCurrentAccountUin", "getAccount", "getAccountUin")) {
            val value = runCatching { ReflectUtils.callMethod(app, name) }.getOrNull()
            if (value != null && value.toString().isNotEmpty()) return value.toString()
        }
        return ""
    }

    /** 在对象（Activity / Fragment）的字段里找卡片数据并读它的 uin */
    private fun cardUinIn(holder: Any): String? = cardUinRecursive(holder, 0)

    private fun cardUinRecursive(holder: Any, depth: Int): String? {
        if (depth > 1) return null
        var current: Class<*>? = holder.javaClass
        while (current != null) {
            for (field in current.declaredFields) {
                if (java.lang.reflect.Modifier.isStatic(field.modifiers)) continue
                val typeName = field.type.name
                // Card 本体，或 ProfileCardInfo 这类包着 Card 的容器
                if (typeName != CARD_DATA_CLASS && !typeName.endsWith("ProfileCardInfo")) continue
                field.isAccessible = true
                val value = runCatching { field.get(holder) }.getOrNull() ?: continue
                uinOfCardData(value, depth)?.let { return it }
            }
            current = current.superclass
        }
        return null
    }

    /** 读 Card.uin；传入的是 ProfileCardInfo 之类的容器则继续往里找 */
    private fun uinOfCardData(data: Any, depth: Int): String? {
        if (data.javaClass.name == CARD_DATA_CLASS) {
            val value = runCatching { data.javaClass.getField("uin").get(data) }.getOrNull()
                ?: runCatching {
                    data.javaClass.getDeclaredField("lEctID")
                        .apply { isAccessible = true }.get(data)
                }.getOrNull()
            return when (value) {
                is Number -> value.toLong().toString()
                is String -> value
                else -> null
            }
        }
        return cardUinRecursive(data, depth + 1)
    }

    /** 直接传进来一个对象（如 intent extra），尝试当卡片数据读 uin */
    private fun cardUinOf(obj: Any): String? = uinOfCardData(obj, 0)

    /** UI 侧复用：当前宿主是否 QQ */
    fun isSupported(): Boolean = HostInfo.isQQ

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun onHook() {
        hookAdapterGetView()
        hookActivityClick()
        hookProfileCardVote()
        hookLegacyVoteView()
        hookZanRequest()
        hookBlockVisitorJump()
    }

    /** 记录每次点赞请求的目标 uin，供控件销毁后的兜底补赞使用 */
    private fun hookZanRequest() {
        val cl = ReflectUtils.hostClassLoader ?: return
        val cls = try {
            Class.forName(CARD_HANDLER_CLASS, false, cl)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "CardHandler not found: ${e.message}")
            return
        }
        cls.declaredMethods.filter { m ->
            val p = m.parameterTypes
            p.size == 6 &&
                p[0] == Long::class.javaPrimitiveType &&
                p[1] == Long::class.javaPrimitiveType &&
                p[2] == ByteArray::class.java &&
                p[3] == Int::class.javaPrimitiveType &&
                p[4] == Int::class.javaPrimitiveType &&
                p[5] == Int::class.javaPrimitiveType
        }.forEach { m ->
            m.hookBefore { param ->
                (param.args.getOrNull(1) as? Number)?.let { lastZanUin = it.toLong().toString() }
            }
        }
    }

    /**
     * 安全网：资料卡一键赞满执行期间，如果点击把页面导航到访客页（自己的卡会这样），
     * 直接拦下这次跳转并结束循环。只在循环运行时生效，平时不影响正常导航。
     */
    private fun hookBlockVisitorJump() {
        Activity::class.java.declaredMethods
            .filter {
                it.name.startsWith("startActivity") &&
                    it.parameterTypes.firstOrNull() == android.content.Intent::class.java
            }
            .forEach { method ->
                method.hookBefore { param ->
                    if (!profileVoteActive) return@hookBefore
                    val intent = param.args.getOrNull(0) as? android.content.Intent
                        ?: return@hookBefore
                    if (intent.component?.className == ACTIVITY_CLASS) {
                        param.result = null
                        profileVoteAborted = true
                    }
                }
            }
    }

    /**
     * 主路径：访客列表的 Adapter.getView 里拿到每一行，挂长按监听。
     * adapter 类名可能变化，按「VisitorsActivity 的内部类中继承 BaseAdapter 且声明了 getView」动态查找。
     */
    private fun hookAdapterGetView() {
        val activityClass = try {
            val cl = ReflectUtils.hostClassLoader ?: return
            Class.forName(ACTIVITY_CLASS, false, cl)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "VisitorsActivity not found: ${e.message}")
            return
        }
        val adapterClass = activityClass.declaredClasses.firstOrNull { c ->
            BaseAdapter::class.java.isAssignableFrom(c) &&
                c.declaredMethods.any { it.name == "getView" && it.parameterTypes.size == 3 }
        } ?: run {
            LogUtils.e(TAG, "adapter class not found")
            return
        }
        val getView = adapterClass.declaredMethods.firstOrNull {
            it.name == "getView" &&
                it.parameterTypes.size == 3 &&
                it.parameterTypes[0] == Int::class.javaPrimitiveType &&
                it.parameterTypes[1] == View::class.java &&
                it.parameterTypes[2] == ViewGroup::class.java
        } ?: run {
            LogUtils.e(TAG, "getView not found")
            return
        }
        getView.hookAfter { param ->
            val row = param.result as? View ?: return@hookAfter
            bindRow(row)
        }
    }

    /** 兜底：部分版本 adapter 结构不同，用户点过一次赞后也能在点击时补挂长按 */
    private fun hookActivityClick() {
        val activityClass = try {
            val cl = ReflectUtils.hostClassLoader ?: return
            Class.forName(ACTIVITY_CLASS, false, cl)
        } catch (e: Throwable) {
            return
        }
        val onClick = activityClass.declaredMethods.firstOrNull {
            it.name == "onClick" &&
                it.parameterTypes.size == 1 &&
                it.parameterTypes[0] == View::class.java
        } ?: return
        onClick.hookBefore { param ->
            val v = param.args.getOrNull(0) as? View ?: return@hookBefore
            if (v is ImageView && v.tag != null && isCardProfile(v.tag)) {
                bindLongClick(v)
            }
        }
    }

    /**
     * 资料卡页面：VoteViewV2 在 h() 里给自己挂了默认长按（`new dt(this)`，个性赞区入口）。
     * 这里在 h() 之后覆盖成长按一键赞满，原本的长按功能就被拦截掉了。
     *
     * 点赞图标是 VoteViewV2 内的 ImageView（id 0x7f0a95f5），真正的点击监听由资料卡外层设置，
     * 通常挂在 VoteViewV2 自身上，所以优先对控件本身 performClick，取不到再退回图标。
     */
    private fun hookProfileCardVote() {
        val cl = ReflectUtils.hostClassLoader ?: return
        val cls = try {
            Class.forName(VOTE_VIEW_CLASS, false, cl)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "VoteViewV2 not found: ${e.message}")
            return
        }
        // h() 是 VoteViewV2 里唯一的无参 void 初始化方法（挂默认长按的地方）
        cls.declaredMethods.filter {
            it.name == "h" && it.parameterTypes.isEmpty() && it.returnType == Void.TYPE
        }.forEach { m ->
            m.hookAfter { param ->
                val view = param.thisObject as? View ?: return@hookAfter
                view.setOnLongClickListener(profileCardLongClickListener)
            }
        }
    }

    /**
     * 旧版「个性赞」控件 VoteView：它在 c() 里给自己挂默认长按（`new ds(this)`），
     * 同样在 c() 之后覆盖成一键赞满。
     */
    private fun hookLegacyVoteView() {
        val cl = ReflectUtils.hostClassLoader ?: return
        val cls = try {
            Class.forName(LEGACY_VOTE_VIEW_CLASS, false, cl)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "VoteView not found: ${e.message}")
            return
        }
        cls.declaredMethods.filter {
            it.name == "c" && it.parameterTypes.isEmpty() && it.returnType == Void.TYPE
        }.forEach { m ->
            m.hookAfter { param ->
                val view = param.thisObject as? View ?: return@hookAfter
                view.setOnLongClickListener(profileCardLongClickListener)
            }
        }
    }

    /**
     * 资料卡长按：一口气点满（最多 20 次），不在中途因为计数没刷新就提前停。
     *
     * 资料卡每次点赞都要走服务器回包才刷新 VoteViewV2 的票数，用「点一次核对一次」会误判
     * 成已到上限而只点 3、6 个。这里改成按固定节奏点完，最后再统一读总数给出真实结果。
     */
    private fun startProfileCardVote(v: View) {
        val handler = Handler(Looper.getMainLooper())
        profileVoteActive = true
        profileVoteAborted = false
        // 点赞时资料卡可能重建 VoteView（原实例被回收）——之前因此点了几个就停。
        // 记住整棵树根，每一步重新定位当前可见的赞控件，不能只认最初那个实例。
        val root = v.rootView
        val pageActivity = activityOf(v)
        val preferClass = v.javaClass.name
        var lastTarget: View? = v
        val beforeTotal = countOf(lastTarget)
        val cap = maxVotes()
        var attempts = 0
        var miss = 0
        var step: Runnable? = null

        fun finish(reason: String) {
            profileVoteActive = false
            LogUtils.w(TAG, "profile vote stopped: attempts=$attempts reason=$reason")
            handler.postDelayed({
                val afterTotal = countOf(lastTarget)
                when {
                    beforeTotal == Long.MIN_VALUE || afterTotal == Long.MIN_VALUE ->
                        Toasts.toast("已点赞 $attempts 次")
                    afterTotal > beforeTotal -> Toasts.toast("已点赞 ${(afterTotal - beforeTotal)} 个")
                    else -> Toasts.toast("未点赞成功，可能已达上限")
                }
            }, PROFILE_FINAL_DELAY_MS)
        }

        /** 控件点不到（页面退出/实例被销毁）时，用 FriendTool.sendZan 把剩下的赞补完 */
        fun fallback(reason: String) {
            val uin = lastZanUin
            val remaining = (cap - attempts).coerceAtLeast(0)
            if (uin.isNotEmpty() && remaining > 0 && isEnabled()) {
                FriendTool.sendZan(uin, remaining)
                LogUtils.i(TAG, "profile vote fallback sendZan uin=$uin num=$remaining reason=$reason")
                attempts = cap
                finish("sendZan fallback: $reason")
            } else {
                finish(reason)
            }
        }

        step = Runnable {
            if (profileVoteAborted) {
                profileVoteAborted = false
                finish("visitor jump blocked")
                return@Runnable
            }
            if (!isEnabled() || attempts >= cap) {
                finish(if (!isEnabled()) "disabled" else "max")
                return@Runnable
            }
            // 先找同类控件，再找任意赞控件；短暂重建时给几次重试机会
            val target = findVoteView(root, preferClass)
                ?: findVoteView(root, null)
                ?: v.takeIf { it.isAttachedToWindow }
            if (target == null) {
                miss++
                if (miss >= 3) fallback("target gone")
                else step?.let { handler.postDelayed(it, RETRY_DELAY_MS) }
                return@Runnable
            }
            miss = 0
            lastTarget = target
            // 页面被点走（例如自己的卡点赞会跳访客页）就立刻停止，避免连续跳转
            val top = runCatching { QQCurrentEnv.getActivity() }.getOrNull()
            if (top != null && pageActivity != null && top !== pageActivity) {
                finish("page changed")
                return@Runnable
            }
            if (!clickVote(target)) {
                fallback("not clickable")
                return@Runnable
            }
            attempts++
            if (profileVoteAborted) {
                profileVoteAborted = false
                finish("visitor jump blocked")
                return@Runnable
            }
            step?.let { handler.postDelayed(it, PROFILE_INTERVAL_MS) }
        }
        handler.postDelayed(step, PROFILE_INTERVAL_MS)
    }

    /**
     * 读取赞控件上显示的总赞数。
     * 票数字段名会随版本混淆变化（9.3.95 的 VoteViewElegant 已不是 e/r），
     * 这里直接解析控件内 TextView 显示的数字，不依赖任何混淆字段名。
     */
    private fun countOf(target: View?): Long {
        val view = target ?: return Long.MIN_VALUE
        var best = Long.MIN_VALUE
        fun scan(v: View) {
            if (v is TextView) {
                val n = parseCountText(v.text?.toString())
                if (n != Long.MIN_VALUE && n > best) best = n
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) scan(v.getChildAt(i))
            }
        }
        scan(view)
        return best
    }

    /** 解析 "123" / "1,234" / "1.2万" 形式的赞数；解析不了返回 Long.MIN_VALUE */
    private fun parseCountText(text: String?): Long {
        val raw = text?.trim() ?: return Long.MIN_VALUE
        if (raw.isEmpty()) return Long.MIN_VALUE
        val t = raw.replace(",", "")
        t.toLongOrNull()?.let { return it }
        if (t.endsWith("万")) {
            t.dropLast(1).toDoubleOrNull()?.let { return (it * 10000).toLong() }
        }
        // 兜底：从 "赞 123" 之类文本里取最长数字串
        val digits = Regex("\\d+").findAll(t).maxByOrNull { it.value.length }?.value
        return digits?.toLongOrNull() ?: Long.MIN_VALUE
    }

    /** 在视图树里找当前可见的赞控件；className 为空表示任意版本 */
    private fun findVoteView(root: View, className: String?): View? {
        val name = root.javaClass.name
        val isVoteView = name == VOTE_VIEW_CLASS || name == LEGACY_VOTE_VIEW_CLASS ||
            name == ELEGANT_VOTE_VIEW_CLASS
        // 用 isAttachedToWindow 而不是 isShown：被弹层遮挡/短暂不可见时也要能继续点
        if (isVoteView && (className == null || name == className) && root.isAttachedToWindow) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findVoteView(root.getChildAt(i), className)?.let { return it }
            }
        }
        return null
    }

    /** 触发一次正常点赞：控件自身优先，其次两个版本的点赞图标 */
    private fun clickVote(v: View): Boolean {
        if (v.performClick()) return true
        for (id in intArrayOf(VOTE_ICON_ID, LEGACY_VOTE_ICON_ID)) {
            val icon = v.findViewById<View>(id)
            if (icon != null && icon.performClick()) return true
        }
        return false
    }

    /**
     * 通用点击循环：每次点击后用 [count] 的增量判断是否真的成功，
     * 连续 MAX_MISS 次不增长就认为到了上限，按「实际成功数」提示。
     */
    private fun pendingLoop(
        view: View,
        canContinue: (View) -> Boolean,
        click: () -> Boolean,
        count: () -> Long,
        checkDelay: Long
    ) {
        val handler = Handler(Looper.getMainLooper())
        val readable = count() != Long.MIN_VALUE
        val cap = maxVotes()
        var attempts = 0
        var success = 0
        var miss = 0
        var step: Runnable? = null
        step = Runnable {
            if (!canContinue(view) || attempts >= cap) {
                toastResult(success, attempts, readable, cap)
                return@Runnable
            }
            val before = count()
            if (!click()) {
                LogUtils.w(TAG, "vote entry not clickable")
                toastResult(success, attempts, readable, cap)
                return@Runnable
            }
            attempts++
            handler.postDelayed({
                if (!readable) {
                    // 读不到计数就按「每次点击算一次」推进，只提示次数、不谎称赞满
                    success = attempts
                    miss = 0
                } else {
                    val after = count()
                    if (after != Long.MIN_VALUE && after > before) {
                        success += (after - before).toInt()
                        miss = 0
                    } else {
                        miss++
                    }
                }
                if (miss < MAX_MISS && attempts < cap) {
                    step?.let { handler.postDelayed(it, if (miss == 0) CLICK_INTERVAL_MS else RETRY_DELAY_MS) }
                } else {
                    toastResult(success, attempts, readable, cap)
                }
            }, checkDelay)
        }
        handler.postDelayed(step, CLICK_INTERVAL_MS)
    }

    /**
     * 统一结果提示：
     * - 真正成功 20 个才说「赞满」；
     * - 其余按实际成功数提示；
     * - 一个都没成功 → 提示可能已到上限（QQ 自己也会弹次数限制的提示）。
     */
    private fun toastResult(
        success: Int,
        attempts: Int,
        readable: Boolean = true,
        target: Int = NON_SVIP_MAX_VOTES
    ) {
        when {
            success <= 0 -> Toasts.toast("未点赞成功，可能已达上限")
            !readable -> Toasts.toast("已点赞 $attempts 次")
            success >= target -> Toasts.toast("已一键赞满 $success 个")
            else -> Toasts.toast("已点赞 $success 个")
        }
    }

    /** 在一行里找到「tag 是 CardProfile 的 ImageView」，也就是赞图标，挂长按 */
    private fun bindRow(view: View) {
        if (view is ImageView && view.tag != null && isCardProfile(view.tag)) {
            bindLongClick(view)
            return
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) {
                bindRow(view.getChildAt(i))
            }
        }
    }

    private val longClickListener = View.OnLongClickListener { v ->
        if (!isEnabled()) return@OnLongClickListener false
        val iv = v as? ImageView ?: return@OnLongClickListener false
        val profile = iv.tag ?: return@OnLongClickListener false
        if (!isCardProfile(profile)) return@OnLongClickListener false
        startVote(iv, profile)
        true
    }

    private fun bindLongClick(iv: ImageView) {
        // 列表行会复用，直接覆盖同一个监听即可（幂等且开销可忽略）
        iv.setOnLongClickListener(longClickListener)
    }

    /**
     * 连续触发正常点击，直到该访客今日剩余次数用完（最多 20 次）。
     * 每次点击前校验 tag 没变，避免列表复用后点到别人。
     */
    /**
     * 访客列表长按：连续点赞到 QQ 自己的上限为止。
     *
     * 不再用 CardProfile.bAvailableCnt 当「剩余可赞数」——那个字段是服务器下发的目标侧额度，
     * 直接拿来算次数会在非会员时也显示 20。这里改为每次点击后核对 bTodayVotedCnt 的增量，
     * 只有真的涨了才计数，涨不动就停下，提示的是「实际成功数」。
     */
    private fun startVote(iv: ImageView, profile: Any) {
        // 用 uin 而不是对象身份判断同一行：QQ 每点一次会刷新列表，
        // 行被重新绑定后 tag 往往换成新的 CardProfile 实例，身份比较会导致循环提前停止（只赞了 3、6 个就停）。
        val targetUin = readLongField(profile, "lEctID")
        pendingLoop(
            view = iv,
            canContinue = { v ->
                val current = (v as? ImageView)?.tag
                v.isAttachedToWindow && isEnabled() && current != null && isCardProfile(current) &&
                    (if (targetUin == Long.MIN_VALUE) current === profile
                    else readLongField(current, "lEctID") == targetUin)
            },
            click = { iv.performClick(); true },
            count = {
                // 每次都读当前行最新的 CardProfile，避免旧实例计数不更新导致误判到上限
                val current = iv.tag
                if (current != null && isCardProfile(current)) {
                    readLongField(current, "bTodayVotedCnt")
                } else {
                    Long.MIN_VALUE
                }
            },
            checkDelay = CHECK_DELAY_MS
        )
    }

    /** 反射读取一个数值字段；读不到返回 Long.MIN_VALUE */
    private fun readLongField(obj: Any, name: String): Long {
        return try {
            val f = runCatching { obj.javaClass.getField(name) }
                .getOrElse { obj.javaClass.getDeclaredField(name).apply { isAccessible = true } }
            (f.get(obj) as? Number)?.toLong() ?: Long.MIN_VALUE
        } catch (e: Throwable) {
            LogUtils.w(TAG, "read $name failed: ${e.message}")
            Long.MIN_VALUE
        }
    }

    private fun isCardProfile(obj: Any): Boolean =
        obj.javaClass.name == "com.tencent.mobileqq.data.CardProfile"
}
