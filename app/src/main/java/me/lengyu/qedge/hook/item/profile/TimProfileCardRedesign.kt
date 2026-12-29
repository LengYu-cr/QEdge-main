package me.lengyu.qedge.hook.item.profile

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Color
import android.graphics.Outline
import android.graphics.PorterDuff
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.ViewOutlineProvider
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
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
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * @Author 冷雨
 * @Description TIM 好友资料卡自定义美化（专属 TIM）。
 *
 * TIM 自带的资料卡是组件化框架，页面排版和很多资料字段都缺失。
 * 这里不改它的内部逻辑，而是在页面内容上盖一层自己的滚动布局，
 * 数据仍从 ProfileCardInfo.card 读取，打开/刷新资料卡时同步更新。
 *
 * 展示：头像、昵称、备注、QQ号、性别年龄、签名、获赞/访问/登录、
 *       基础资料、账号与互动、个性内容，以及发消息/点赞/复制QQ号操作。
 */
@HookItemAnnotation(
    value = "TIM资料卡美化",
    category = "item",
    tag = "TIM资料卡美化",
    desc = "把TIM好友资料卡换成自定义简洁卡片页，补齐基础资料、账号互动和操作按钮",
    process = "Main"
)
object TimProfileCardRedesign : BaseSwitchHookItem() {

    private const val TAG = "TimProfileCardRedesign"
    private const val KEY_ENABLE = "tim_profile_redesign"

    private const val ACTIVITY_CLASS =
        "com.tencent.mobileqq.profilecard.activity.TimFriendProfileCardActivity"
    private const val CARD_CLASS = "com.tencent.mobileqq.data.Card"
    private const val CHAT_ACTIVITY = "com.tencent.mobileqq.activity.ChatActivity"

    private const val NON_SVIP_MAX_VOTES = 10
    private const val SVIP_MAX_VOTES = 20

    private val VOTED_BLUE = Color.parseColor("#FF4C9EEA")

    /** 这些值等于没填，直接不显示 */
    private val MEANINGLESS_VALUES = setOf("0", "-", "null", "不限", "未知", "保密")

    /** 星座编码 1..12，和 TIM 内置顺序一致 */
    private val CONSTELLATION_NAMES = arrayOf(
        "", "水瓶座", "双鱼座", "白羊座", "金牛座", "双子座", "巨蟹座",
        "狮子座", "处女座", "天秤座", "天蝎座", "射手座", "摩羯座"
    )

    private val fullVotedUins: MutableSet<String> =
        java.util.Collections.synchronizedSet(HashSet<String>())

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isTIM

    override fun onHook() {
        val clazz = runCatching { ReflectUtils.findClassIfExists(ACTIVITY_CLASS) }.getOrNull()
        if (clazz == null) {
            LogUtils.e(TAG, "未找到 TimFriendProfileCardActivity")
            return
        }

        clazz.declaredMethods.firstOrNull { m ->
            m.name == "doOnCreate" &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == android.os.Bundle::class.java
        }?.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val activity = param.thisObject as? Activity ?: return@hookAfter
            activity.runOnUiThread {
                runCatching { installAndRenderInitial(activity) }
            }
        }

        // 页面恢复时再确保一次，防止 TIM 自己重新 setContentView 把覆盖层顶掉
        clazz.declaredMethods.firstOrNull { m ->
            m.name == "doOnResume" && m.parameterTypes.isEmpty()
        }?.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val activity = param.thisObject as? Activity ?: return@hookAfter
            activity.runOnUiThread {
                runCatching { installAndRenderInitial(activity) }
            }
        }

        clazz.declaredMethods.firstOrNull { m ->
            m.name == "updateProfileCardInfo" &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0].name == CARD_CLASS &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }?.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val activity = param.thisObject as? Activity ?: return@hookAfter
            val card = param.args.getOrNull(0) ?: return@hookAfter
            activity.runOnUiThread {
                runCatching {
                    val holder = ensureOverlay(activity) ?: return@runCatching
                    render(activity, holder, card)
                }
            }
        }
    }

    private fun installAndRenderInitial(activity: Activity) {
        val holder = ensureOverlay(activity) ?: return
        val info = ReflectUtils.getFieldValue(activity, "mProfileCardInfo")
        val card = info?.let { ReflectUtils.getFieldValue(it, "card") }
        if (card != null) {
            render(activity, holder, card)
            return
        }
        val intent = activity.intent
        val uin = intent?.getStringExtra("uin")?.takeIf { it.isNotEmpty() }
            ?: intent?.getStringExtra("targetUin")
        if (!uin.isNullOrEmpty()) {
            renderPlaceholder(activity, holder, uin)
        }
    }

    // ---------------------------------------------------------------- overlay

    private fun ensureOverlay(activity: Activity): Holder? {
        val content = activity.findViewById<ViewGroup>(android.R.id.content) ?: return null
        for (i in content.childCount - 1 downTo 0) {
            val tag = content.getChildAt(i).tag
            if (tag is Holder) return tag
        }
        val holder = buildOverlay(activity)
        holder.root.tag = holder
        content.addView(
            holder.root,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )
        return holder
    }

    // 状态栏/导航栏颜色与 onBackPressed 均为旧 API，暂无等价替代，这里保持行为不变
    @Suppress("DEPRECATION")
    private fun buildOverlay(activity: Activity): Holder {
        val ctx = activity as Context
        val p = palette(ctx)
        val root = FrameLayout(ctx).apply { setBackgroundColor(p.page) }

        runCatching {
            activity.window.statusBarColor = p.page
            activity.window.navigationBarColor = p.page
            val controller = WindowInsetsControllerCompat(activity.window, root)
            val night = isNightTheme(ctx)
            controller.isAppearanceLightStatusBars = !night
            controller.isAppearanceLightNavigationBars = !night
        }

        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }

        val column = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        root.addView(
            column,
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.MATCH_PARENT
            )
        )

        // 顶栏
        val topBar = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 6), dp(ctx, 4), dp(ctx, 6), dp(ctx, 4))
        }
        val back = TextView(ctx).apply {
            text = "←"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 24f)
            setTextColor(p.primary)
            gravity = Gravity.CENTER
            isClickable = true
            setOnClickListener { activity.onBackPressed() }
        }
        topBar.addView(back, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)))
        val title = TextView(ctx).apply {
            text = "资料卡"
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(p.primary)
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        topBar.addView(
            title,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        )
        topBar.addView(View(ctx), LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)))
        column.addView(
            topBar,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val scroll = ScrollView(ctx).apply {
            isFillViewport = true
            overScrollMode = View.OVER_SCROLL_NEVER
            isVerticalScrollBarEnabled = false
        }
        column.addView(scroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        val list = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(ctx, 16), dp(ctx, 4), dp(ctx, 16), dp(ctx, 32))
        }
        scroll.addView(
            list,
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        // 头部卡片
        val hero = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(ctx, p.card, 20)
            setPadding(dp(ctx, 20), dp(ctx, 20), dp(ctx, 20), dp(ctx, 20))
            elevation = dp(ctx, 1).toFloat()
        }
        list.addView(
            hero,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val heroTop = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        hero.addView(
            heroTop,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val avatar = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(p.accentBg)
            }
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setOval(0, 0, view.width, view.height)
                }
            }
        }
        heroTop.addView(avatar, LinearLayout.LayoutParams(dp(ctx, 84), dp(ctx, 84)))

        val nameColumn = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        heroTop.addView(
            nameColumn,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(ctx, 16)
            }
        )

        val nameView = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 22f)
            setTextColor(p.primary)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        nameColumn.addView(
            nameView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val remarkView = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(p.secondary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        nameColumn.addView(
            remarkView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 2) }
        )

        val qqView = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(p.secondary)
            isClickable = true
        }
        nameColumn.addView(
            qqView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 4) }
        )

        val badgeRow = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            visibility = View.GONE
        }
        nameColumn.addView(
            badgeRow,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 8) }
        )

        // 点赞按钮：固定在头部右侧，和 TIM/QQ 的赞位置对齐；点击赞一次，长按赞满
        val likeControl = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(ctx, 8), dp(ctx, 5), dp(ctx, 8), dp(ctx, 5))
            background = rounded(ctx, p.accentBg, 16)
            isClickable = true
            isFocusable = true
        }
        val likeIcon = ImageView(ctx).apply {
            setImageDrawable(loadLikeDrawable(ctx))
            scaleType = ImageView.ScaleType.FIT_CENTER
        }
        likeControl.addView(likeIcon, LinearLayout.LayoutParams(dp(ctx, 18), dp(ctx, 18)))
        val likeCount = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(p.secondary)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            text = "点赞"
        }
        likeControl.addView(
            likeCount,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(ctx, 4) }
        )
        heroTop.addView(
            likeControl,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(ctx, 8) }
        )

        val signatureView = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(p.secondary)
            maxLines = 3
            ellipsize = TextUtils.TruncateAt.END
            visibility = View.GONE
        }
        hero.addView(
            signatureView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 14) }
        )

        // 互动数据
        val statsWrap = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            background = rounded(ctx, p.page, 14)
            setPadding(dp(ctx, 8), dp(ctx, 12), dp(ctx, 8), dp(ctx, 12))
        }
        hero.addView(
            statsWrap,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 16) }
        )

        val (voteColumn, voteValue) = statColumn(ctx, "获赞", p)
        val (visitColumn, visitValue) = statColumn(ctx, "访问", p)
        val (loginColumn, loginValue) = statColumn(ctx, "登录天数", p)
        statsWrap.addView(voteColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statsWrap.addView(statDivider(ctx, p))
        statsWrap.addView(visitColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        statsWrap.addView(statDivider(ctx, p))
        statsWrap.addView(loginColumn, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        // 操作按钮
        val actions = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        val messageButton = pill(ctx, "发消息", p)
        val copyButton = pill(ctx, "复制QQ号", p)
        actions.addView(messageButton, LinearLayout.LayoutParams(0, dp(ctx, 44), 1f))
        actions.addView(
            copyButton,
            LinearLayout.LayoutParams(0, dp(ctx, 44), 1f).apply { marginStart = dp(ctx, 10) }
        )
        list.addView(
            actions,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 12) }
        )

        // 最近在听（音乐封面 + 歌曲信息）
        val musicSection = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        musicSection.addView(
            TextView(ctx).apply {
                text = "最近在听"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(p.secondary)
                setPadding(dp(ctx, 4), dp(ctx, 18), 0, dp(ctx, 8))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val musicCard = LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(ctx, p.card, 16)
            setPadding(dp(ctx, 12), dp(ctx, 12), dp(ctx, 12), dp(ctx, 12))
            elevation = dp(ctx, 1).toFloat()
        }
        val musicCover = ImageView(ctx).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(ctx, p.accentBg, 10)
            clipToOutline = true
            outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(view: View, outline: Outline) {
                    outline.setRoundRect(
                        0, 0, view.width, view.height, dp(ctx, 10).toFloat()
                    )
                }
            }
        }
        musicCard.addView(musicCover, LinearLayout.LayoutParams(dp(ctx, 48), dp(ctx, 48)))
        val musicText = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        musicCard.addView(
            musicText,
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = dp(ctx, 12)
            }
        )
        val musicName = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(p.primary)
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        val musicSinger = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 12f)
            setTextColor(p.secondary)
            maxLines = 1
            ellipsize = TextUtils.TruncateAt.END
        }
        musicText.addView(musicName)
        musicText.addView(
            musicSinger,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 2) }
        )
        musicCard.addView(
            TextView(ctx).apply {
                text = "QQ音乐"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(p.secondary)
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginStart = dp(ctx, 8) }
        )
        musicSection.addView(
            musicCard,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        list.addView(
            musicSection,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        // 照片墙
        val photoSection = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            visibility = View.GONE
        }
        list.addView(
            photoSection,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val sections = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        list.addView(
            sections,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val holder = Holder(
            root, avatar, nameView, remarkView, qqView, badgeRow, signatureView,
            voteValue, visitValue, loginValue, likeControl, likeIcon, likeCount,
            musicSection, musicCover, musicName, musicSinger, photoSection, sections
        )

        likeControl.setOnClickListener { vote(activity, holder, false) }
        likeControl.setOnLongClickListener {
            vote(activity, holder, true)
            true
        }
        messageButton.setOnClickListener {
            openChat(activity, holder.uin, holder.displayName)
        }
        copyButton.setOnClickListener { copyUin(activity, holder.uin) }
        qqView.setOnClickListener { copyUin(activity, holder.uin) }

        return holder
    }

    // ---------------------------------------------------------------- render

    private fun render(activity: Activity, holder: Holder, card: Any) {
        val ctx = activity as Context
        val p = palette(ctx)
        val uin = str(card, "uin")
        val uinChanged = holder.uin != uin
        holder.uin = uin

        val nick = str(card, "strNick")
        val remark = str(card, "strReMark")
        val displayName = remark.ifEmpty { nick }.ifEmpty { "未设置昵称" }
        holder.displayName = displayName
        holder.name.text = displayName
        if (remark.isNotEmpty() && nick.isNotEmpty() && remark != nick) {
            holder.remark.text = nick
            holder.remark.visibility = View.VISIBLE
        } else {
            holder.remark.visibility = View.GONE
        }
        holder.qq.text = if (uin.isNotEmpty()) "QQ $uin" else ""

        val info = ReflectUtils.getFieldValue(activity, "mProfileCardInfo")

        buildBadges(ctx, holder.badges, card, info, p)

        val sign = signatureOf(card)
        holder.signature.text = sign
        holder.signature.visibility = if (sign.isEmpty()) View.GONE else View.VISIBLE

        val cardVote = longValue(card, "lVoteCount")
        if (uinChanged) {
            holder.baseVote = cardVote
            holder.sessionAdded = 0
        } else if (cardVote > holder.baseVote + holder.sessionAdded) {
            // 服务端数据已刷新，以最新赞数为准，避免本地累计重复
            holder.baseVote = cardVote
            holder.sessionAdded = 0
        }
        holder.statVote.text = (holder.baseVote + holder.sessionAdded).toString()
        // 服务端标记今天还能不能赞，避免重进后状态不对
        if (intValue(card, "bHaveVotedCnt") > 0 && intValue(card, "bAvailVoteCnt") <= 0) {
            fullVotedUins.add(uin)
        }
        holder.statVisit.text = longValue(card, "lVisitCount").toString()
        val loginDays = longValue(card, "lLoginDays")
        holder.statLogin.text = if (loginDays > 0) loginDays.toString() else "-"

        updateLikeState(ctx, holder, uin, p)

        if (holder.avatarUin != uin) {
            holder.avatarUin = uin
            loadAvatar(holder.avatar, uin)
        }

        // 最近在听：音乐封面 + 歌曲/歌手
        val song = str(card, "songName")
        val singer = str(card, "singer")
        if (song.isEmpty() && singer.isEmpty()) {
            holder.musicSection.visibility = View.GONE
        } else {
            holder.musicSection.visibility = View.VISIBLE
            holder.musicName.text = song.ifEmpty { "未知歌曲" }
            val duration = formatDuration(longValue(card, "songDuration"))
            holder.musicSinger.text = listOf(singer, duration)
                .filter { it.isNotEmpty() }
                .joinToString(" · ")
            val musicCoverUrl = coverUrlOf(card)
            if (holder.coverUrl != musicCoverUrl) {
                holder.coverUrl = musicCoverUrl
                loadCover(holder.musicCover, musicCoverUrl)
            }
        }

        renderPhotoWall(activity, holder, card, p)

        holder.card = card
        holder.info = info
        renderSections(activity, holder)
    }

    /** 资料行由 Card/ProfileCardInfo 计算，点赞后需要重算一次 */
    private fun renderSections(activity: Activity, holder: Holder) {
        val card = holder.card ?: return
        val info = holder.info
        val p = palette(activity)
        holder.sections.removeAllViews()
        addSection(activity, holder.sections, "基础资料", basicRows(card, info), p)
        addSection(activity, holder.sections, "账号与互动", accountRows(card, holder, info), p)
        addSection(activity, holder.sections, "群成员信息", troopRows(info), p)
        addSection(activity, holder.sections, "个性内容", personalRows(card, info), p)
        addSpaceEntry(activity, holder.sections, holder.uin, p)
    }

    private fun renderPlaceholder(activity: Activity, holder: Holder, uin: String) {
        val p = palette(activity)
        holder.uin = uin
        holder.displayName = "加载中…"
        holder.name.text = "加载中…"
        holder.remark.visibility = View.GONE
        holder.qq.text = "QQ $uin"
        holder.badges.visibility = View.GONE
        holder.signature.visibility = View.GONE
        holder.statVote.text = "-"
        holder.statVisit.text = "-"
        holder.statLogin.text = "-"
        updateLikeState(activity, holder, uin, p)
        if (holder.avatarUin != uin) {
            holder.avatarUin = uin
            loadAvatar(holder.avatar, uin)
        }
    }

    private fun buildBadges(
        ctx: Context,
        parent: LinearLayout,
        card: Any,
        info: Any?,
        p: Palette
    ) {
        parent.removeAllViews()
        var count = 0
        val gender = privacyInt(info, "getGenderWithPrivacy").let {
            if (it >= 0) it else intValue(card, "shGender")
        }
        when (gender) {
            0 -> {
                addBadge(ctx, parent, "男", p.maleBg, p.maleFg)
                count++
            }
            1 -> {
                addBadge(ctx, parent, "女", p.femaleBg, p.femaleFg)
                count++
            }
        }
        val age = privacyInt(info, "getAgeWithPrivacy").let {
            if (it > 0) it else intValue(card, "age")
        }
        if (age in 1..150) {
            addBadge(ctx, parent, "${age}岁", p.chipBg, p.chipFg)
            count++
        }
        parent.visibility = if (count == 0) View.GONE else View.VISIBLE
    }

    private fun basicRows(card: Any, info: Any?): List<Pair<String, String>> {
        val rows = ArrayList<Pair<String, String>>()
        val allInOne = allInOneOf(info)
        val gender = privacyInt(info, "getGenderWithPrivacy").let {
            if (it >= 0) it else intValue(card, "shGender")
        }
        addRow(
            rows, "性别",
            when (gender) {
                0 -> "男"
                1 -> "女"
                else -> ""
            }
        )
        var age = privacyInt(info, "getAgeWithPrivacy")
        if (age <= 0) age = intValue(card, "age")
        if (age <= 0) age = allInOne?.let { intValue(it, "age") } ?: 0
        addRow(rows, "年龄", if (age in 1..150) "${age}岁" else "")

        val birthday = privacyLong(info, "getBirthdayWithPrivacy").let {
            if (it > 0) it else longValue(card, "lBirthday")
        }
        addRow(rows, "生日", formatBirthday(birthday))
        val constellation = privacyText(info, "getConstellationWithPrivacy")
            .ifEmpty { constellationName(intValue(card, "constellation")) }
            .ifEmpty { allInOne?.let { constellationName(intValue(it, "constellation")) } ?: "" }
        addRow(rows, "星座", constellation)
        addRow(
            rows, "地区",
            privacyText(info, "getLocationWithPrivacy").ifEmpty { locationOf(card) }
        )
        addRow(
            rows, "故乡",
            privacyText(info, "getHometownWithPrivacy").ifEmpty { hometownOf(card) }
        )
        val profession = privacyText(info, "getProfessionWithPrivacy")
            .ifEmpty { privacyText(info, "getProfessionTagWithPrivacy") }
        addRow(rows, "职业", profession)

        val school = privacyText(info, "getSchoolWithPrivacy")
            .ifEmpty { str(card, "strSchool") }
            .ifEmpty { str(card, "schoolName") }
        if (school.isNotEmpty() && boolValue(card, "schoolVerifiedFlag")) {
            addRow(rows, "学校", "$school（已认证）")
        } else {
            addRow(rows, "学校", school)
        }
        addRow(
            rows, "公司",
            privacyText(info, "getCompanyWithPrivacy").ifEmpty { str(card, "strCompany") }
        )
        addRow(
            rows, "邮箱",
            privacyText(info, "getEmailWithPrivacy").ifEmpty { str(card, "strEmail") }
        )
        addRow(rows, "手机号", str(card, "strMobile"))
        addRow(rows, "绑定手机", str(card, "bindPhoneInfo"))
        return rows
    }

    private fun accountRows(card: Any, holder: Holder, info: Any?): List<Pair<String, String>> {
        val rows = ArrayList<Pair<String, String>>()
        val allInOne = allInOneOf(info)
        addRow(rows, "QQ号", holder.uin)
        addRow(rows, "QID", str(card, "qid"))
        addRow(rows, "好友来源", str(card, "addSrcName"))
        addRow(rows, "空间名称", str(card, "strSpaceName"))
        addRow(rows, "获赞", holder.statVote.text.toString())
        val increment = intValue(card, "iVoteIncrement")
        addRow(rows, "今日新增赞", if (increment > 0) "+$increment" else "")
        addRow(rows, "访问", longValue(card, "lVisitCount").toString())
        val loginDays = longValue(card, "lLoginDays")
        addRow(
            rows, "登录天数",
            if (loginDays > 0) loginDays.toString() else str(card, "strLoginDaysDesc")
        )
        val qqLevel = intValue(card, "iQQLevel")
        addRow(rows, "QQ等级", if (qqLevel > 0) "LV $qqLevel" else "")

        addVipRow(rows, "大会员", boolValue(card, "bBigClubVipOpen"), intValue(card, "iBigClubVipLevel"), "")
        addVipRow(rows, "超级会员", boolValue(card, "bSuperVipOpen"), intValue(card, "iSuperVipLevel"), "SVIP")
        addVipRow(rows, "会员", boolValue(card, "bQQVipOpen"), intValue(card, "iQQVipLevel"), "VIP")
        addVipRow(rows, "好莱坞会员", boolValue(card, "bHollywoodVipOpen"), intValue(card, "iHollywoodVipLevel"), "")
        addVipRow(rows, "超级QQ", boolValue(card, "bSuperQQOpen"), intValue(card, "iSuperQQLevel"), "")

        addDiamondRow(rows, "黄钻", card, "isYellowDiamond", "isSuperYellowDiamond", "yellowLevel")
        addDiamondRow(rows, "绿钻", card, "isGreenDiamond", "isSuperGreenDiamond", "greenLevel")
        addDiamondRow(rows, "红钻", card, "isRedDiamond", "isSuperRedDiamond", "redLevel")

        val medal = intValue(card, "iMedalCount")
        addRow(
            rows, "勋章墙",
            when {
                boolValue(card, "medalSwitchDisable") -> "已隐藏"
                medal > 0 -> "$medal 枚"
                else -> ""
            }
        )
        addRow(
            rows, "会员勋章",
            if (intValue(card, "vipMedalId") > 0 || boolMethod(card, "isLuckyVip")) "已获得" else ""
        )
        addRow(rows, "名片铭牌", if (intValue(card, "cardNameplateId") > 0) "已设置" else "")
        addRow(
            rows, "王者铭牌",
            if (longValue(card, "namePlateOfKingGameId") > 0) "已设置" else ""
        )
        val remainVote = intValue(card, "bAvailVoteCnt")
        if (remainVote > 0) {
            // 服务端下发的是本次进入页面时的剩余数，减去本次会话已经赞的数量
            val left = (remainVote - holder.sessionAdded).coerceAtLeast(0)
            rows.add("今日剩余赞" to left.toString())
        }
        val mutual = intValue(card, "mutualCount")
        addRow(rows, "互动标识", if (mutual > 0) "$mutual 个" else "")
        val intimate = listSize(card, "mutualStateList")
        addRow(rows, "亲密关系", if (intimate > 0) "$intimate 项" else "")
        val praise = praiseCount(card)
        addRow(rows, "最近赞过我", if (praise > 0) "$praise 人" else "")
        val photos = runCatching {
            ReflectUtils.getFieldValue(card, "qzonePhotoList") as? List<*>
        }.getOrNull()
        addRow(rows, "空间照片", if (!photos.isNullOrEmpty()) "${photos.size} 张" else "")
        val popularity = intValue(card, "popularity")
        addRow(rows, "人气", if (popularity > 0) popularity.toString() else "")
        val masterDays = longValue(card, "lQQMasterLogindays")
        addRow(rows, "QQ达人", if (masterDays > 0) "连续登录 $masterDays 天" else "")

        val present = intValue(card, "presentNum")
        val presentOpen = boolValue(card, "presentSwitch") || boolValue(card, "showPresent")
        addRow(
            rows, "礼物墙",
            when {
                present > 0 -> "$present 个"
                presentOpen -> "已开启"
                else -> ""
            }
        )
        addRow(rows, "礼物描述", str(card, "presentDesc"))
        addRow(
            rows, "视频号",
            if (str(card, "qcircleFeedId").isNotEmpty()) "有动态" else ""
        )

        addRow(
            rows, "QQ宠物",
            when {
                boolValue(card, "qqCubIsOn") -> "已开通"
                boolValue(card, "qqCubIsBlack") -> "已隐藏"
                else -> ""
            }
        )
        val weishi = intValue(card, "switchWeiShi")
        addRow(rows, "微视", if (weishi > 0) "已开启" else "")
        val dressCount = listSize(card, "dressSuits").takeIf { it > 0 }
            ?: listSize(card, "dressUpList")
        addRow(
            rows, "QQ秀",
            when {
                dressCount > 0 -> "$dressCount 套"
                boolValue(card, "dressUpIsOn") -> "已开通"
                else -> ""
            }
        )
        val qqCards = listSize(card, "qqCardList")
        addRow(
            rows, "QQ卡",
            when {
                qqCards > 0 -> "$qqCards 张"
                boolValue(card, "qqCardIsOn") -> "已开通"
                else -> ""
            }
        )
        val life = intValue(card, "switchLifeAchievement")
        addRow(rows, "人生活成就", if (life > 0) "已开启" else "")

        val colorScreen = allInOne?.let { intValue(it, "colorScreen") } ?: 0
        addRow(rows, "彩屏", if (colorScreen > 0) "已开启" else "")
        addRow(rows, "音乐盒", if (intValue(card, "switchMusicBox") > 0) "已开启" else "")
        addRow(
            rows, "最近在听",
            if (intValue(card, "recentlyListenSwitch") > 0) "已开启" else ""
        )
        addRow(rows, "个性字体", if (intValue(card, "fontId") > 0) "使用中" else "")
        addRow(rows, "游戏名片", if (intValue(card, "gameCardId") > 0) "已设置" else "")
        addRow(rows, "空间头图", if (str(card, "strQzoneHeader").isNotEmpty()) "有" else "")
        val extend = intValue(card, "extendFriendFlag")
        addRow(rows, "扩列", if (extend > 0) "已开启" else "")
        addRow(rows, "扩列问题", str(card, "extendFriendQuestion"))
        addRow(
            rows, "扩列语音",
            if (intValue(card, "extendFriendVoiceDuration") > 0) "有" else ""
        )
        addRow(rows, "圈子", allInOne?.let { str(it, "circleName") } ?: "")
        return rows
    }

    private fun personalRows(card: Any, info: Any?): List<Pair<String, String>> {
        val rows = ArrayList<Pair<String, String>>()
        addRow(rows, "签名", signatureOf(card))
        addRow(rows, "备注", str(card, "strReMark"))
        addRow(rows, "自动备注", str(card, "strAutoRemark"))
        addRow(rows, "个人说明", str(card, "strPersonalNote"))
        addRow(rows, "状态", str(card, "strStatus"))
        addRow(rows, "个性标签", labelsOf(card))
        addRow(rows, "兴趣爱好", hobbiesOf(card))
        addRow(rows, "个性宣言", str(card, "declaration"))
        addRow(rows, "空间动态", str(card, "strQzoneFeedsDesc"))
        addRow(rows, "悄悄话", str(card, "offlineStickyNote"))
        addRow(rows, "语音介绍", if (str(card, "voiceUrl").isNotEmpty()) "有语音" else "")
        return rows
    }

    /** 从群聊打开资料卡时，TIM 自带的群成员信息 */
    private fun troopRows(info: Any?): List<Pair<String, String>> {
        if (info == null) return emptyList()
        val member = runCatching {
            ReflectUtils.getFieldValue(info, "troopMemberCard")
        }.getOrNull() ?: return emptyList()

        val rows = ArrayList<Pair<String, String>>()
        addRow(rows, "群名片", str(member, "card").ifEmpty { str(member, "nick") })
        val level = intValue(member, "realLevel")
        addRow(
            rows, "群等级",
            str(member, "levelName").ifEmpty { if (level > 0) "Lv $level" else "" }
        )
        addRow(rows, "群头衔", str(member, "mUniqueTitle"))
        addRow(rows, "群职务", str(member, "mPosition"))
        addRow(rows, "入群时间", formatTimestamp(longValue(member, "joinTime")))
        addRow(rows, "最后发言", formatTimestamp(longValue(member, "lastSpeak")))
        addRow(rows, "最近发言", str(info, "troopRecentSaid"))
        addRow(rows, "群荣誉", str(member, "honorList"))
        val credit = intValue(member, "credit")
        addRow(rows, "群信用", if (credit > 0) credit.toString() else "")
        addRow(rows, "群内位置", str(member, "location"))
        addRow(rows, "手机号", str(member, "phoneNumber"))
        addRow(rows, "群备注", str(member, "remark"))
        val troopVip = when {
            boolValue(member, "isSuperVip") -> "超级会员"
            boolValue(member, "isVip") -> "会员"
            else -> ""
        }
        addRow(rows, "群会员", troopVip)
        val storyCount = runCatching {
            (ReflectUtils.getFieldValue(member, "mStoryInfoList") as? List<*>)?.size ?: 0
        }.getOrDefault(0)
        addRow(
            rows, "群故事",
            if (boolValue(member, "mHasStory") || storyCount > 0) "有" else ""
        )
        val game = runCatching {
            ReflectUtils.getFieldValue(member, "mMemberGameInfo")
        }.getOrNull()
        if (game != null) {
            addRow(rows, "群游戏", str(game, "gameName"))
        }
        return rows
    }

    private fun formatTimestamp(seconds: Long): String {
        if (seconds <= 0) return ""
        val millis = if (seconds > 100_000_000_000L) seconds else seconds * 1000
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd", Locale.CHINA).format(Date(millis))
        }.getOrDefault("")
    }

    private fun addVipRow(
        rows: MutableList<Pair<String, String>>,
        label: String,
        open: Boolean,
        level: Int,
        prefix: String
    ) {
        if (!open) return
        val value = when {
            level <= 0 -> "已开通"
            prefix.isNotEmpty() -> "$prefix $level"
            else -> "Lv $level"
        }
        rows.add(label to value)
    }

    private fun addDiamondRow(
        rows: MutableList<Pair<String, String>>,
        label: String,
        card: Any,
        openField: String,
        superField: String,
        levelField: String
    ) {
        val open = boolValue(card, openField)
        val superOpen = boolValue(card, superField)
        if (!open && !superOpen) return
        val level = intValue(card, levelField)
        val value = when {
            level <= 0 -> if (superOpen) "豪华版" else "已开通"
            superOpen -> "豪华版 Lv $level"
            else -> "Lv $level"
        }
        rows.add(label to value)
    }

    /** 个性标签：Card.getLabelList() 里的 labelName */
    private fun labelsOf(card: Any): String {
        val list = runCatching {
            ReflectUtils.callMethod(card, "getLabelList") as? List<*>
        }.getOrNull() ?: return ""
        return list.mapNotNull { item ->
            val name = item?.let {
                ReflectUtils.getFieldValue(it, "labelName")?.toString()?.trim()
            }
            name?.takeIf { it.isNotEmpty() }
        }.distinct().take(12).joinToString("、")
    }

    /** 兴趣爱好：summaryEntrys 里每个条目的 labels */
    private fun hobbiesOf(card: Any): String {
        val entries = runCatching {
            ReflectUtils.getFieldValue(card, "summaryEntrys") as? List<*>
        }.getOrNull() ?: return ""
        return entries.flatMap { item ->
            val labels = item?.let { ReflectUtils.getFieldValue(it, "labels") } as? List<*>
            labels?.mapNotNull { label ->
                label?.toString()?.trim()?.takeIf { it.isNotEmpty() }
            } ?: emptyList()
        }.distinct().take(12).joinToString("、")
    }

    private fun privacyValue(info: Any?, method: String): String {
        if (info == null) return ""
        return runCatching {
            val utils = ReflectUtils.findClassIfExists(
                "com.tencent.mobileqq.profilecard.bussiness.accountinfo.utils.ProfileAccountInfoUtils"
            ) ?: return ""
            val infoClass = ReflectUtils.findClassIfExists(
                "com.tencent.mobileqq.profilecard.data.ProfileCardInfo"
            ) ?: return ""
            val m = utils.getMethod(method, infoClass)
            m.invoke(null, info)?.toString()?.trim().orEmpty()
        }.getOrDefault("")
    }

    private fun privacyText(info: Any?, method: String): String = privacyValue(info, method)

    private fun privacyInt(info: Any?, method: String): Int =
        privacyValue(info, method).toIntOrNull() ?: -1

    private fun privacyLong(info: Any?, method: String): Long =
        privacyValue(info, method).toLongOrNull() ?: -1L

    // ---------------------------------------------------------------- voting

    private fun vote(activity: Activity, holder: Holder, full: Boolean) {
        val uin = holder.uin
        if (uin.isEmpty()) return
        if (uin == selfUin()) {
            Toasts.toast("不能给自己点赞")
            return
        }
        val max = maxVotes()
        if (fullVotedUins.contains(uin)) {
            Toasts.toast("今天已经赞满了")
            return
        }
        val remain = (max - holder.sessionAdded).coerceAtLeast(0)
        if (remain == 0) {
            fullVotedUins.add(uin)
            updateLikeState(activity, holder, uin, palette(activity))
            Toasts.toast("今天已经赞满了")
            return
        }
        val num = if (full) remain else 1
        FriendTool.sendZan(uin, num)

        holder.sessionAdded += num
        val reached = full || holder.sessionAdded >= max
        if (reached) {
            fullVotedUins.add(uin)
        }
        holder.statVote.text = (holder.baseVote + holder.sessionAdded).toString()
        updateLikeState(activity, holder, uin, palette(activity))
        renderSections(activity, holder)
        Toasts.toast(if (reached) "已赞满 $max 个" else "点赞 +1")
    }

    /** 赞满后图标和数字变蓝，未赞满保持次要色 */
    private fun updateLikeState(ctx: Context, holder: Holder, uin: String, p: Palette) {
        val full = fullVotedUins.contains(uin)
        val count = holder.baseVote + holder.sessionAdded
        val color = if (full) p.accent else p.secondary
        holder.likeCount.text = if (count > 0) count.toString() else "点赞"
        holder.likeCount.setTextColor(color)
        holder.likeIcon.setColorFilter(color, PorterDuff.Mode.SRC_IN)
        holder.likeControl.contentDescription = if (full) "已赞满" else "点赞，长按赞满"
        holder.likeControl.background = rounded(ctx, p.accentBg, 16)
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

    private fun selfUin(): String =
        runCatching { QQCurrentEnv.getCurrentUin() }.getOrNull().orEmpty()

    // ---------------------------------------------------------------- actions

    private fun openChat(activity: Activity, uin: String, name: String) {
        if (uin.isEmpty()) return
        runCatching {
            val intent = Intent().apply {
                putExtra("uin", uin)
                putExtra("uintype", 0)
                putExtra("uinname", name)
                setClassName(activity.packageName, CHAT_ACTIVITY)
            }
            activity.startActivity(intent)
        }.onFailure {
            Toasts.toast("打开聊天失败")
        }
    }

    private fun copyUin(ctx: Context, uin: String) {
        if (uin.isEmpty()) return
        runCatching {
            val manager = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            manager.setPrimaryClip(ClipData.newPlainText("QQ", uin))
            Toasts.toast("已复制QQ号")
        }.onFailure {
            Toasts.toast("复制失败")
        }
    }

    private fun loadAvatar(imageView: ImageView, uin: String) {
        if (uin.isEmpty()) return
        runCatching {
            val app = QQCurrentEnv.getQQAppInterface() ?: return
            val drawable = ReflectUtils.callMethod(app, "getFaceDrawable", uin) as? Drawable
            if (drawable != null) {
                imageView.setImageDrawable(drawable)
            }
        }
    }

    /** 音乐封面地址，按 TIM 名片里可能出现的字段依次取 */
    private fun coverUrlOf(card: Any): String {
        for (field in arrayOf("strCurrentBgUrl", "backgroundUrl", "coverUrl")) {
            val url = str(card, field)
            if (url.startsWith("http://") || url.startsWith("https://")) return url
        }
        return ""
    }

    private fun loadCover(imageView: ImageView, url: String) {
        if (url.isEmpty()) {
            imageView.visibility = View.GONE
            return
        }
        runCatching {
            val clazz = ReflectUtils.findClassIfExists("com.tencent.image.URLDrawable")
                ?: return
            val drawable = clazz.getMethod("getDrawable", String::class.java)
                .invoke(null, url) as? Drawable
            if (drawable != null) {
                imageView.setImageDrawable(drawable)
                imageView.visibility = View.VISIBLE
            }
        }
    }

    /** 照片墙：直接取 qzonePhotoList 里的图片地址 */
    private fun renderPhotoWall(activity: Activity, holder: Holder, card: Any, p: Palette) {
        val ctx: Context = activity
        holder.photoSection.removeAllViews()
        val urls = photoUrls(card)
        if (urls.isEmpty()) {
            holder.photoSection.visibility = View.GONE
            return
        }
        holder.photoSection.visibility = View.VISIBLE
        holder.photoSection.addView(
            TextView(ctx).apply {
                text = "照片墙"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(p.secondary)
                setPadding(dp(ctx, 4), dp(ctx, 18), 0, dp(ctx, 8))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val row = LinearLayout(ctx).apply { orientation = LinearLayout.HORIZONTAL }
        urls.take(4).forEachIndexed { index, url ->
            val image = ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.CENTER_CROP
                background = rounded(ctx, p.accentBg, 10)
                clipToOutline = true
                outlineProvider = object : ViewOutlineProvider() {
                    override fun getOutline(view: View, outline: Outline) {
                        outline.setRoundRect(
                            0, 0, view.width, view.height, dp(ctx, 10).toFloat()
                        )
                    }
                }
                setOnClickListener { openQzone(activity, holder.uin) }
            }
            row.addView(
                image,
                LinearLayout.LayoutParams(0, dp(ctx, 90), 1f).apply {
                    if (index > 0) marginStart = dp(ctx, 8)
                }
            )
            loadCover(image, url)
        }
        holder.photoSection.addView(
            row,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(ctx, 90))
        )
    }

    private fun photoUrls(card: Any): List<String> {
        val list = runCatching {
            ReflectUtils.getFieldValue(card, "qzonePhotoList") as? List<*>
        }.getOrNull() ?: return emptyList()
        return list.mapNotNull { item ->
            val url = item?.let {
                ReflectUtils.getFieldValue(it, "strPicUrl")
            } as? String
            url?.takeIf { it.startsWith("http") }
        }.distinct().take(4)
    }

    private fun formatDuration(raw: Long): String {
        if (raw <= 0) return ""
        val seconds = if (raw > 10000) raw / 1000 else raw
        val minutes = seconds / 60
        val rest = seconds % 60
        return String.format(Locale.CHINA, "%02d:%02d", minutes, rest)
    }

    private fun listSize(obj: Any, field: String): Int {
        return runCatching {
            (ReflectUtils.getFieldValue(obj, field) as? List<*>)?.size ?: 0
        }.getOrDefault(0)
    }

    // ---------------------------------------------------------------- view helpers

    private fun addSection(
        ctx: Context,
        parent: LinearLayout,
        title: String,
        rows: List<Pair<String, String>>,
        p: Palette
    ) {
        if (rows.isEmpty()) return
        val titleView = TextView(ctx).apply {
            text = title
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
            setTextColor(p.secondary)
            setPadding(dp(ctx, 4), dp(ctx, 18), 0, dp(ctx, 8))
        }
        parent.addView(
            titleView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )

        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(ctx, p.card, 16)
            setPadding(dp(ctx, 16), dp(ctx, 4), dp(ctx, 16), dp(ctx, 4))
            elevation = dp(ctx, 1).toFloat()
        }
        rows.forEachIndexed { index, row ->
            if (index > 0) {
                card.addView(
                    View(ctx).apply { setBackgroundColor(p.divider) },
                    LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 1)
                )
            }
            card.addView(
                buildRow(ctx, row.first, row.second, p),
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
        parent.addView(
            card,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    private fun buildRow(ctx: Context, label: String, value: String, p: Palette): LinearLayout {
        return LinearLayout(ctx).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(ctx, 11), 0, dp(ctx, 11))
            addView(
                TextView(ctx).apply {
                    text = label
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(p.secondary)
                },
                LinearLayout.LayoutParams(dp(ctx, 88), ViewGroup.LayoutParams.WRAP_CONTENT)
            )
            addView(
                TextView(ctx).apply {
                    text = value
                    setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
                    setTextColor(p.primary)
                    gravity = Gravity.END
                    maxLines = 2
                    ellipsize = TextUtils.TruncateAt.END
                },
                LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
            )
        }
    }

    private fun statColumn(ctx: Context, label: String, p: Palette): Pair<LinearLayout, TextView> {
        val value = TextView(ctx).apply {
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 17f)
            setTextColor(p.primary)
            gravity = Gravity.CENTER
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        }
        val column = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
        }
        column.addView(value)
        column.addView(
            TextView(ctx).apply {
                text = label
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
                setTextColor(p.secondary)
                gravity = Gravity.CENTER
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(ctx, 2) }
        )
        return column to value
    }

    private fun statDivider(ctx: Context, p: Palette): View {
        return View(ctx).apply {
            setBackgroundColor(p.divider)
        }.also {
            it.layoutParams = LinearLayout.LayoutParams(1, dp(ctx, 26)).apply {
                gravity = Gravity.CENTER_VERTICAL
            }
        }
    }

    private fun addBadge(ctx: Context, parent: LinearLayout, text: String, bg: Int, fg: Int) {
        val badge = TextView(ctx).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            setTextColor(fg)
            setPadding(dp(ctx, 8), dp(ctx, 3), dp(ctx, 8), dp(ctx, 3))
            background = rounded(ctx, bg, 10)
        }
        parent.addView(
            badge,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(ctx, 6) }
        )
    }

    private fun pill(ctx: Context, text: String, p: Palette): TextView {
        return TextView(ctx).apply {
            this.text = text
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            setTextColor(p.primary)
            gravity = Gravity.CENTER
            background = rounded(ctx, p.card, 22)
            elevation = dp(ctx, 1).toFloat()
            isClickable = true
        }
    }

    private fun rounded(ctx: Context, color: Int, radiusDp: Int): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            setColor(color)
            cornerRadius = dp(ctx, radiusDp).toFloat()
        }
    }

    private fun dp(ctx: Context, value: Int): Int =
        (value * ctx.resources.displayMetrics.density).toInt()

    // ---------------------------------------------------------------- data helpers

    private fun allInOneOf(info: Any?): Any? {
        if (info == null) return null
        return runCatching { ReflectUtils.getFieldValue(info, "allInOne") }.getOrNull()
    }

    private fun constellationName(value: Int): String =
        if (value in 1..12) CONSTELLATION_NAMES[value] else ""

    /** 最近赞过我的人：优先调用 Card.getLastPraiseInfoList() */
    private fun praiseCount(card: Any): Int {
        val fromMethod = runCatching {
            ReflectUtils.callMethod(card, "getLastPraiseInfoList") as? List<*>
        }.getOrNull()
        if (!fromMethod.isNullOrEmpty()) return fromMethod.size
        return listSize(card, "lastPraiseInfos")
    }

    private fun boolMethod(obj: Any, method: String): Boolean = runCatching {
        ReflectUtils.callMethod(obj, method) as? Boolean ?: false
    }.getOrDefault(false)

    private fun str(obj: Any, field: String): String {
        val value = runCatching { ReflectUtils.getFieldValue(obj, field) }.getOrNull() ?: return ""
        return value.toString().trim()
    }

    private fun longValue(obj: Any, field: String): Long {
        return when (val value = runCatching { ReflectUtils.getFieldValue(obj, field) }.getOrNull()) {
            is Number -> value.toLong()
            is String -> value.toLongOrNull() ?: 0L
            else -> 0L
        }
    }

    private fun intValue(obj: Any, field: String): Int {
        return when (val value = runCatching { ReflectUtils.getFieldValue(obj, field) }.getOrNull()) {
            is Number -> value.toInt()
            is String -> value.toIntOrNull() ?: 0
            else -> 0
        }
    }

    private fun boolValue(obj: Any, field: String): Boolean {
        return when (val value = runCatching { ReflectUtils.getFieldValue(obj, field) }.getOrNull()) {
            is Boolean -> value
            is Number -> value.toInt() != 0
            else -> false
        }
    }

    private fun addRow(rows: MutableList<Pair<String, String>>, label: String, value: String) {
        val text = value.trim()
        if (text.isEmpty() || text in MEANINGLESS_VALUES) return
        rows.add(label to text)
    }

    /** 头像旁边的签名：TIM 把签名放在 RichStatus 里，不是 Card.strSign */
    private fun signatureOf(card: Any): String {
        val direct = str(card, "strSign")
        if (direct.isNotEmpty()) return direct
        val rich = runCatching {
            val utils = ReflectUtils.findClassIfExists(
                "com.tencent.mobileqq.profilecard.bussiness.personalitysign.utils.RichStatusUtils"
            ) ?: return@runCatching ""
            val companion = utils.getDeclaredField("Companion").apply { isAccessible = true }.get(null)
            val status = ReflectUtils.callMethod(companion, "getRichStatus", card) ?: return@runCatching ""
            ReflectUtils.callMethod(status, "getPlainText")?.toString()?.trim().orEmpty()
        }.getOrDefault("")
        return rich.ifEmpty { str(card, "strPersonalNote") }
    }

    /** 个性内容下面的 QQ 空间入口 */
    private fun addSpaceEntry(activity: Activity, parent: LinearLayout, uin: String, p: Palette) {
        if (uin.isEmpty()) return
        val ctx: Context = activity
        parent.addView(
            TextView(ctx).apply {
                text = "空间动态"
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f)
                setTextColor(p.secondary)
                setPadding(dp(ctx, 4), dp(ctx, 18), 0, dp(ctx, 8))
            },
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        val card = LinearLayout(ctx).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(ctx, p.card, 16)
            setPadding(dp(ctx, 16), dp(ctx, 4), dp(ctx, 16), dp(ctx, 4))
            elevation = dp(ctx, 1).toFloat()
        }
        val row = buildRow(ctx, "QQ空间", "进入空间 ›", p).apply {
            isClickable = true
            setOnClickListener { openQzone(activity, uin) }
        }
        card.addView(
            row,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
        parent.addView(
            card,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        )
    }

    /** 用 TIM 自带的 QZoneHelper 打开好友空间，不再跳浏览器 */
    private fun openQzone(activity: Activity, uin: String) {
        runCatching {
            val helper = ReflectUtils.findClassIfExists("cooperation.qzone.QZoneHelper")
                ?: throw IllegalStateException("QZoneHelper not found")
            val userInfoClass = ReflectUtils.findClassIfExists("cooperation.qzone.QZoneHelper\$UserInfo")
                ?: throw IllegalStateException("UserInfo not found")
            val userInfo = userInfoClass.getMethod("getInstance").invoke(null)
                ?: throw IllegalStateException("UserInfo null")

            runCatching {
                userInfoClass.getField("qzone_uin").set(userInfo, selfUin())
            }
            runCatching {
                val app = QQCurrentEnv.getQQAppInterface()
                val nick = ReflectUtils.callMethod(app, "getCurrentNickname")?.toString().orEmpty()
                userInfoClass.getField("nickname").set(userInfo, nick)
            }

            val info = ReflectUtils.getFieldValue(activity, "mProfileCardInfo")
            val allInOne = info?.let { ReflectUtils.getFieldValue(it, "allInOne") }
            val lastActivity = allInOne?.let { intValue(it, "lastActivity") } ?: 0

            val method = helper.getMethod(
                "forwardToUserHome",
                Context::class.java,
                userInfoClass,
                String::class.java,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType,
                Int::class.javaPrimitiveType
            )
            method.invoke(null, activity, userInfo, uin, lastActivity, -1, 5)
        }.onFailure {
            Toasts.toast("打开空间失败")
        }
    }

    /** TIM 自带的名片赞图标，取不到用模块矢量图兜底 */
    private fun loadLikeDrawable(ctx: Context): Drawable? {
        val res = ctx.resources
        val id = runCatching {
            res.getIdentifier("qui_qq_profilecard_vote_gray_nor", "drawable", ctx.packageName)
        }.getOrDefault(0)
        if (id != 0) {
            runCatching { res.getDrawable(id, ctx.theme) }.getOrNull()?.let { return it }
        }
        for (fallbackId in intArrayOf(0x7f08245c, 0x7f08245f)) {
            runCatching { res.getDrawable(fallbackId, ctx.theme) }.getOrNull()?.let { return it }
        }
        runCatching { Parasitics.injectModuleResources(res) }
        return runCatching { res.getDrawable(R.drawable.ic_thumb_up, ctx.theme) }.getOrNull()
    }

    private fun locationOf(card: Any): String {
        val desc = str(card, "strLocationDesc")
        if (desc.isNotEmpty()) return desc
        return joinParts(
            str(card, "strCountry"),
            str(card, "strProvince"),
            str(card, "strCity")
        )
    }

    private fun hometownOf(card: Any): String {
        val desc = str(card, "strHometownDesc")
        if (desc.isNotEmpty()) return desc
        return joinParts(
            str(card, "strHometownCountry"),
            str(card, "strHometownProvince"),
            str(card, "strHometownCity")
        )
    }

    private fun joinParts(vararg parts: String): String {
        return parts.filter { it.isNotEmpty() && it != "0" }.distinct().joinToString(" ")
    }

    private fun formatBirthday(raw: Long): String {
        if (raw <= 0) return ""
        // TIM 的生日是 month<<8 | day（没有年份），比如 10 月 4 日 = 2564
        if (raw in 1L..0xFFFFL) {
            val month = ((raw shr 8) and 0xFF).toInt()
            val day = (raw and 0xFF).toInt()
            if (month in 1..12 && day in 1..31) {
                return "${month}月${day}日"
            }
        }
        // 兼容 yyyyMMdd 格式
        if (raw in 10000101L..99991231L) {
            val text = raw.toString()
            return "${text.substring(0, 4)}-${text.substring(4, 6)}-${text.substring(6, 8)}"
        }
        return ""
    }

    // ---------------------------------------------------------------- palette

    private fun palette(ctx: Context): Palette {
        val night = isNightTheme(ctx)
        return if (night) {
            Palette(
                page = Color.parseColor("#0F0F10"),
                card = Color.parseColor("#1C1C1E"),
                primary = Color.parseColor("#F2F3F5"),
                secondary = Color.parseColor("#9AA0A6"),
                divider = Color.parseColor("#1FFFFFFF"),
                accent = VOTED_BLUE,
                accentBg = Color.parseColor("#14283D"),
                maleBg = Color.parseColor("#14283D"),
                maleFg = Color.parseColor("#6FB3F5"),
                femaleBg = Color.parseColor("#3A1B28"),
                femaleFg = Color.parseColor("#FF86AE"),
                chipBg = Color.parseColor("#2A2A2C"),
                chipFg = Color.parseColor("#C7CBD1")
            )
        } else {
            Palette(
                page = Color.parseColor("#F3F4F6"),
                card = Color.WHITE,
                primary = Color.parseColor("#1A1A1A"),
                secondary = Color.parseColor("#8A8F99"),
                divider = Color.parseColor("#0F000000"),
                accent = VOTED_BLUE,
                accentBg = Color.parseColor("#E8F3FF"),
                maleBg = Color.parseColor("#E8F1FF"),
                maleFg = Color.parseColor("#4C9EEA"),
                femaleBg = Color.parseColor("#FFEAF3"),
                femaleFg = Color.parseColor("#FF5C8A"),
                chipBg = Color.parseColor("#F0F1F3"),
                chipFg = Color.parseColor("#6B7078")
            )
        }
    }

    /** 跟随 TIM 自己的主题开关，取不到再按系统深色模式 */
    private fun isNightTheme(ctx: Context): Boolean {
        val fromQQ = runCatching {
            val clazz = ReflectUtils.findClassIfExists("com.tencent.mobileqq.utils.QQTheme")
            clazz?.getMethod("isNowThemeIsNight")?.invoke(null) as? Boolean
        }.getOrNull()
        if (fromQQ != null) return fromQQ
        return (ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES
    }

    private class Palette(
        val page: Int,
        val card: Int,
        val primary: Int,
        val secondary: Int,
        val divider: Int,
        val accent: Int,
        val accentBg: Int,
        val maleBg: Int,
        val maleFg: Int,
        val femaleBg: Int,
        val femaleFg: Int,
        val chipBg: Int,
        val chipFg: Int
    )

    private class Holder(
        val root: FrameLayout,
        val avatar: ImageView,
        val name: TextView,
        val remark: TextView,
        val qq: TextView,
        val badges: LinearLayout,
        val signature: TextView,
        val statVote: TextView,
        val statVisit: TextView,
        val statLogin: TextView,
        val likeControl: LinearLayout,
        val likeIcon: ImageView,
        val likeCount: TextView,
        val musicSection: LinearLayout,
        val musicCover: ImageView,
        val musicName: TextView,
        val musicSinger: TextView,
        val photoSection: LinearLayout,
        val sections: LinearLayout
    ) {
        var uin: String = ""
        var displayName: String = ""
        var baseVote: Long = 0
        var sessionAdded: Int = 0
        var avatarUin: String = ""
        var coverUrl: String = ""
        var card: Any? = null
        var info: Any? = null
    }
}
