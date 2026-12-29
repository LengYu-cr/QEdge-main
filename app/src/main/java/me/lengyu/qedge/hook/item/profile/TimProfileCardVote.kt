package me.lengyu.qedge.hook.item.profile

import android.content.Context
import android.graphics.Color
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import me.lengyu.qedge.R
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.lifecycle.Parasitics
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.hook.hookAfter
import me.lengyu.qedge.utils.qq.FriendTool
import me.lengyu.qedge.utils.qq.QQCurrentEnv

/**
 * @Author 冷雨
 * @Description TIM 资料卡昵称后加点赞图标：短按赞一次，长按赞满。
 *
 * TIM 的头部组件虽然保留了 QQ 的点赞字段，但布局里没有点赞控件，
 * 所以这里在昵称 TextView 后面自己插一个图标，点赞仍然走 [FriendTool.sendZan]。
 * 资料卡横向布局为「头像 + 竖向文字区」，把昵称单独包进一个横排后再放图标，
 * 这样图标才会紧跟在昵称后面，而不是掉到签名那一行。
 */
@HookItemAnnotation(
    value = "TIM资料卡点赞",
    category = "item",
    tag = "TIM资料卡点赞",
    desc = "TIM资料卡昵称后显示点赞图标：点击赞一次，长按赞满",
    process = "Main"
)
object TimProfileCardVote : BaseSwitchHookItem() {

    private const val TAG = "TimProfileCardVote"
    private const val KEY_ENABLE = "tim_profile_vote"

    private const val HEADER_VIEW_CLASS = "com.tencent.mobileqq.profilecard.base.view.TimProfileHeaderView"
    private const val PROFILE_CARD_INFO_CLASS = "com.tencent.mobileqq.profilecard.data.ProfileCardInfo"

    /** 非 SVIP 每日 10 个，SVIP 20 个，与 QQ 自身限制一致 */
    private const val NON_SVIP_MAX_VOTES = 10
    private const val SVIP_MAX_VOTES = 20

    private const val ROW_TAG = "qedge_tim_name_row"

    /** TIM 自带的名片赞图标（QQ 主题自适应），运行时按资源名取，避免写死资源 id */
    private const val VOTE_ICON_NAME = "qui_qq_profilecard_vote_gray_nor"

    /** 赞满后的图标颜色 */
    private val VOTED_BLUE = Color.parseColor("#FF4C9EEA")

    /** 本次进程内已赞满的 QQ 号，重进资料卡仍保持蓝色 */
    private val fullVotedUins: MutableSet<String> =
        java.util.Collections.synchronizedSet(HashSet<String>())

    /** 本次进程内每个 QQ 号已经赞了几个，用于短按累计判断是否赞满 */
    private val votedCounts = java.util.concurrent.ConcurrentHashMap<String, Int>()

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isTIM

    override fun onHook() {
        val clazz = runCatching { ReflectUtils.findClassIfExists(HEADER_VIEW_CLASS) }.getOrNull()
        if (clazz == null) {
            LogUtils.e(TAG, "未找到 TimProfileHeaderView，跳过")
            return
        }
        val onUpdate = clazz.declaredMethods.firstOrNull { m ->
            m.name == "onUpdate" &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0].name == PROFILE_CARD_INFO_CLASS &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }
        if (onUpdate == null) {
            LogUtils.e(TAG, "未找到 onUpdate，跳过")
            return
        }
        onUpdate.hookAfter { param ->
            // 启用了自定义资料卡时，原生头部被盖住，点赞交给美化页面自己的按钮，避免两套逻辑冲突
            if (!isEnabled() || ModuleConfig.getBoolean("tim_profile_redesign", false)) return@hookAfter
            val header = param.thisObject as? View ?: return@hookAfter
            val info = param.args.getOrNull(0) ?: return@hookAfter
            val uin = cardUin(info)
            if (uin.isEmpty()) return@hookAfter
            runCatching { attachOrUpdate(header, uin) }
        }
    }

    /** ProfileCardInfo.card.uin，字段名在 TIM 上未混淆 */
    private fun cardUin(info: Any): String {
        val card = ReflectUtils.getFieldValue(info, "card") ?: return ""
        return when (val value = ReflectUtils.getFieldValue(card, "uin")) {
            is String -> value
            is Number -> value.toLong().toString()
            else -> ""
        }
    }

    private fun selfUin(): String {
        return runCatching { QQCurrentEnv.getCurrentUin() }.getOrNull().orEmpty()
    }

    private fun attachOrUpdate(header: View, uin: String) {
        val nameView = ReflectUtils.getFieldValue(header, "mNameView") as? TextView ?: return
        val parent = nameView.parent as? ViewGroup ?: return

        val icon: ImageView
        if (parent.tag == ROW_TAG && parent is LinearLayout && parent.childCount >= 2) {
            icon = parent.getChildAt(parent.childCount - 1) as? ImageView ?: return
        } else {
            icon = wrapNameAndAddIcon(parent, nameView) ?: return
        }

        val hidden = uin == selfUin() || nameView.visibility != View.VISIBLE
        icon.visibility = if (hidden) View.GONE else View.VISIBLE
        icon.tag = uin
        icon.setOnClickListener { doVote(uin, false, icon) }
        icon.setOnLongClickListener {
            doVote(uin, true, icon)
            true
        }
        applyVoteState(icon, uin)
    }

    /**
     * 把昵称从竖向父容器里取出来，包进一个横排再加图标：
     * 原布局是「昵称 / 签名」两行，直接加兄弟会把图标放到第二行。
     */
    private fun wrapNameAndAddIcon(parent: ViewGroup, nameView: TextView): ImageView? {
        if (parent !is LinearLayout || parent.orientation != LinearLayout.VERTICAL) return null

        val index = parent.indexOfChild(nameView)
        if (index < 0) return null

        val oldParams = nameView.layoutParams as? LinearLayout.LayoutParams
            ?: LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        val marginBottom = oldParams.bottomMargin
        oldParams.bottomMargin = 0
        oldParams.width = ViewGroup.LayoutParams.WRAP_CONTENT
        oldParams.height = ViewGroup.LayoutParams.WRAP_CONTENT

        val row = LinearLayout(nameView.context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            tag = ROW_TAG
        }

        parent.removeView(nameView)
        row.addView(nameView, oldParams)

        // 昵称和图标之间留可伸缩空白，让图标靠右显示
        row.addView(
            View(nameView.context),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )

        val icon = ImageView(nameView.context).apply {
            setImageDrawable(loadLikeDrawable(nameView.context))
            scaleType = ImageView.ScaleType.FIT_CENTER
            setPadding(dp(5), dp(5), dp(5), dp(5))
            isClickable = true
            isFocusable = true
            contentDescription = "点赞"
        }
        row.addView(icon, LinearLayout.LayoutParams(dp(32), dp(32)))

        // 昵称过长时限制最大宽度，避免把图标挤出屏幕
        nameView.maxWidth = (nameView.resources.displayMetrics.widthPixels - dp(120)).coerceAtLeast(dp(80))

        parent.addView(
            row,
            index,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { this.bottomMargin = marginBottom }
        )
        return icon
    }

    /**
     * 优先用 TIM 自己的名片赞图标（跟随主题）；取不到时注入模块资源，
     * 用模块内置的矢量点赞图标兜底。
     */
    private fun loadLikeDrawable(context: Context): Drawable? {
        val res = context.resources
        val id = runCatching {
            res.getIdentifier(VOTE_ICON_NAME, "drawable", context.packageName)
        }.getOrDefault(0)
        if (id != 0) {
            runCatching { res.getDrawable(id, context.theme) }.getOrNull()?.let { return it }
        }
        // 当前 TIM 版本里灰色赞图标的已知资源 id，取资源名失败时兜底
        for (fallbackId in intArrayOf(0x7f08245c, 0x7f08245f, 0x7f082c3b)) {
            runCatching { res.getDrawable(fallbackId, context.theme) }.getOrNull()?.let { return it }
        }
        runCatching { Parasitics.injectModuleResources(res) }
        runCatching { res.getDrawable(R.drawable.ic_thumb_up, context.theme) }.getOrNull()?.let { return it }
        LogUtils.e(TAG, "加载点赞图标失败")
        return null
    }

    private fun doVote(uin: String, full: Boolean, icon: ImageView) {
        if (!isEnabled() || uin.isEmpty()) return
        if (uin == selfUin()) {
            Toasts.toast("不能给自己点赞")
            return
        }
        val max = maxVotes()
        val num = if (full) max else 1
        FriendTool.sendZan(uin, num)

        val total = (votedCounts[uin] ?: 0) + num
        votedCounts[uin] = total
        val reached = full || total >= max
        if (reached) {
            fullVotedUins.add(uin)
        }
        applyVoteState(icon, uin)
        Toasts.toast(if (reached) "已赞满 $max 个" else "点赞 +1")
    }

    /** 赞满后把图标染成蓝色，未赞满恢复主题色 */
    private fun applyVoteState(icon: ImageView, uin: String) {
        if (fullVotedUins.contains(uin)) {
            icon.setColorFilter(VOTED_BLUE, PorterDuff.Mode.SRC_IN)
        } else {
            icon.clearColorFilter()
        }
    }

    private fun maxVotes(): Int = if (isSvip()) SVIP_MAX_VOTES else NON_SVIP_MAX_VOTES

    private fun isSvip(): Boolean {
        return try {
            val app = QQCurrentEnv.getAppRuntime() ?: return false
            val vasUtil = Class.forName(
                "com.tencent.mobileqq.vas.util.VasUtil",
                false,
                app.javaClass.classLoader
            )
            val getSigned = vasUtil.methods.firstOrNull {
                it.name == "getSignedService" && it.parameterTypes.size == 1
            } ?: return false
            val service = getSigned.invoke(null, app) ?: return false
            val status = service.javaClass.getMethod("getVipStatus").invoke(service) ?: return false
            status.javaClass.getMethod("isSVip").invoke(status) as? Boolean ?: false
        } catch (e: Throwable) {
            false
        }
    }

    private fun dp(value: Int): Int {
        val density = HostInfo.getContext()?.resources?.displayMetrics?.density ?: 1f
        return (value * density).toInt()
    }
}
