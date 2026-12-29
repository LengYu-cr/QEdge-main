package me.lengyu.qedge.ui.pages

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.ui.components.atoms.ActionButton
import me.lengyu.qedge.ui.components.atoms.QEdgeCard
import me.lengyu.qedge.ui.components.atoms.QEdgeSwitch
import me.lengyu.qedge.ui.components.molecules.AnimatedListItem
import me.lengyu.qedge.ui.components.molecules.EmptyStateView
import me.lengyu.qedge.ui.components.molecules.QEdgeTopBar
import me.lengyu.qedge.R
import me.lengyu.qedge.ui.pages.coldrain.ColdRainScreen
import me.lengyu.qedge.ui.core.adaptive.ContentMaxWidth
import me.lengyu.qedge.ui.core.theme.AccentBlue
import me.lengyu.qedge.ui.core.theme.AccentGreen
import me.lengyu.qedge.ui.core.theme.Dimens
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.ui.core.theme.ForcedDarkColors
import me.lengyu.qedge.ui.core.theme.LocalQEdgeColors
import androidx.compose.runtime.CompositionLocalProvider
import me.lengyu.qedge.ui.pages.home.HomeCommentInputDialog
import me.lengyu.qedge.ui.pages.home.HomeCopyArkDialog
import me.lengyu.qedge.ui.pages.home.HomeCreatePluginDialog
import me.lengyu.qedge.ui.pages.home.HomeEntrySelectDialog
import me.lengyu.qedge.ui.pages.home.HomeImageSummaryDialog
import me.lengyu.qedge.ui.pages.home.HomeImageRatioDialog
import me.lengyu.qedge.ui.pages.home.HomeGlassBarSizeDialog
import me.lengyu.qedge.ui.pages.home.HomeVoiceSpeedDialog
import me.lengyu.qedge.ui.pages.home.HomeInputHintDialog
import me.lengyu.qedge.ui.pages.home.HomeAiSuggestionDialog
import me.lengyu.qedge.ui.pages.home.HomeRepeatModeDialog
import me.lengyu.qedge.ui.pages.home.HomeWebJsAllowlistDialog
import me.lengyu.qedge.ui.pages.home.HomeAuthSignMapDialog
import me.lengyu.qedge.ui.pages.home.HomeIceBreakDialog
import me.lengyu.qedge.ui.pages.home.HomeQLogRedirectDialog
import me.lengyu.qedge.ui.pages.home.HomeCheckinImageDialog
import me.lengyu.qedge.ui.pages.home.HomeMoodScheduleDialog
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.coldrain.ai.McpWindow
import me.lengyu.qedge.plugin.view.ChatSettingLoader
import me.lengyu.qedge.plugin.view.MediaPanelLoader
import me.lengyu.qedge.hook.item.level.LevelBoost
import me.lengyu.qedge.hook.item.purify.HideQmateTitleIcon
import me.lengyu.qedge.hook.item.purify.HideAioPet
import me.lengyu.qedge.hook.item.purify.GlassBottomTabBar
import me.lengyu.qedge.hook.item.keepalive.KeepAliveHook
import me.lengyu.qedge.hook.item.friend.DeleteFriendNotify
import me.lengyu.qedge.hook.item.quick.QLogRedirect
import me.lengyu.qedge.hook.item.system.SplitScreenScan
import me.lengyu.qedge.hook.item.system.QQAuthSignFix
import me.lengyu.qedge.hook.UserData
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Box as ComposeBox
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.CircularProgressIndicator
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.result.PickVisualMediaRequest
import androidx.compose.ui.layout.ContentScale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.net.URL
import kotlin.math.hypot
import kotlin.math.max

import me.lengyu.qedge.ui.pages.home.CollapsibleContent
import me.lengyu.qedge.ui.pages.home.HomePage
import me.lengyu.qedge.ui.pages.home.HomePageCallbacks
import me.lengyu.qedge.ui.pages.home.HomeSearchBar
import me.lengyu.qedge.ui.pages.home.LocalHomeSearchQuery


import me.lengyu.qedge.ui.pages.home.HomePageState
import me.lengyu.qedge.ui.pages.home.JavaPluginsPage
import me.lengyu.qedge.ui.pages.home.OnlinePluginItem
import me.lengyu.qedge.ui.services.OnlinePluginListHelper
import me.lengyu.qedge.ui.services.OnlinePluginSort
import me.lengyu.qedge.ui.pages.home.HomeAdBanner
import me.lengyu.qedge.ui.pages.home.ProjectsFullScreenPage
import me.lengyu.qedge.ui.pages.home.UpdateLogCard
import me.lengyu.qedge.ui.pages.home.UserInfoCard
import me.lengyu.qedge.ui.widget.glass.GlassBackdropHost

/**
 * 自定义背景图解码缓存。
 * 之前解码放在 LaunchedEffect 里（首帧之后才在 IO 线程跑完），
 * 于是首次进入总是先看到主题底色、解码完才切到背景图。
 * 现在首帧组合时同步 load（命中缓存则零成本），背景图第一帧就在。
 */
internal object BgImageCache {
    @Volatile
    private var cachedUri: String = ""
    @Volatile
    private var cachedBitmap: android.graphics.Bitmap? = null

    /** 背景文件内容被覆盖（换图固定写同一路径）时调用，否则 load 会按路径命中旧图 */
    fun invalidate() {
        cachedUri = ""
        cachedBitmap = null
    }

    fun load(context: android.content.Context, imageUri: String): android.graphics.Bitmap? {
        if (imageUri.isEmpty()) return null
        if (imageUri == cachedUri) return cachedBitmap
        val decoded = try {
            val openStream = {
                if (imageUri.startsWith("content://")) {
                    context.contentResolver.openInputStream(android.net.Uri.parse(imageUri))
                } else {
                    java.io.FileInputStream(java.io.File(imageUri))
                }
            }
            // 两遍解码：先测边界再按需采样，避免大图 OOM
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            openStream()?.use { BitmapFactory.decodeStream(it, null, bounds) }
            var sample = 1
            while (bounds.outWidth / sample > 2048 || bounds.outHeight / sample > 2048) sample *= 2
            openStream()?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            }
        } catch (e: Throwable) {
            // 老机型常见：URI 权限失效 / 大图解码 OOM / 文件被清理。
            // 解码失败后面板会回落到正常主题（不再强制纯黑底），这里留一条线索便于排查。
            LogUtils.w("BgImageCache", "背景图解码失败: $imageUri (${e.message})")
            null
        }
        cachedUri = imageUri
        cachedBitmap = decoded
        return decoded
    }
}

@OptIn(ExperimentalAnimationApi::class)
@Composable
fun HomeScreen(
    plugins: List<PluginData>,
    isDarkTheme: Boolean,
    onThemeToggle: () -> Unit,
    onBackClick: () -> Unit,
    onRunToggle: (String, Boolean) -> Unit,
    onAutoLoadToggle: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onReload: (String) -> Unit,
    onCreateClick: () -> Unit,
    onCreatePlugin: (type: String, name: String, desc: String, author: String, version: String) -> Unit = { _, _, _, _, _ -> },
    onUploadClick: (PluginData) -> Unit,
    onDownloadClick: (OnlinePluginItem) -> Unit,
    onDocClick: () -> Unit,
    onFileManagerClick: () -> Unit,
    onDataRestoreClick: () -> Unit = onFileManagerClick,
    onColdRainClick: () -> Unit,
    onFriendManagerClick: () -> Unit = {},
    initialTab: Int = 0,
    onTabChange: (Int) -> Unit = {},
    showDeletedFriendsOnLaunch: Boolean = false
) {
    val colors = QEdgeTheme.colors
    var selectedTab by remember { mutableIntStateOf(initialTab) }

    var onlinePlugins by remember { mutableStateOf<List<OnlinePluginItem>>(emptyList()) }
    // 服务端返回的完整列表；搜索（含拼音）与排序都在本地基于它完成
    var allOnlinePlugins by remember { mutableStateOf<List<OnlinePluginItem>>(emptyList()) }
    var onlineSortMode by remember { mutableStateOf(OnlinePluginSort.DEFAULT) }
    var aiSuggestionItem by remember { mutableStateOf<OnlinePluginItem?>(null) }
    var isLoading by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf("") }
    // 模块首页功能搜索：按钮展开搜索框，输入后按行过滤首页功能卡片
    var homeSearchActive by remember { mutableStateOf(false) }
    var homeSearchQuery by remember { mutableStateOf("") }

    var qzoneAutoLike by remember { mutableStateOf(ModuleConfig.getBoolean("qzone_auto_like", false)) }
    var qzoneAutoComment by remember { mutableStateOf(ModuleConfig.getBoolean("qzone_auto_comment", false)) }
    var qzoneCommentText by remember { mutableStateOf(ModuleConfig.getString("qzone_comment_text", "我来暖说说啦！")) }
    var flashPicBypass by remember { mutableStateOf(ModuleConfig.getBoolean("flash_pic_bypass", false)) }
    var removeLinkInfo by remember { mutableStateOf(ModuleConfig.getBoolean("remove_linkinfo", false)) }
    var downloadEmotion by remember { mutableStateOf(ModuleConfig.getBoolean("download_emotion", false)) }
    var transparentAvatar by remember { mutableStateOf(ModuleConfig.getBoolean("transparent_avatar", false)) }
    var videoToBubble by remember { mutableStateOf(ModuleConfig.getBoolean("video_to_bubble", false)) }
    var antiPokeDelay by remember { mutableStateOf(ModuleConfig.getBoolean("anti_poke_delay", false)) }
    var preventRecall by remember { mutableStateOf(ModuleConfig.getBoolean("prevent_recall", false)) }
    var chatHistoryMediaSave by remember { mutableStateOf(ModuleConfig.getBoolean("chat_history_media_save", false)) }
    var anonymousFileReceive by remember { mutableStateOf(ModuleConfig.getBoolean("anonymous_file_receive", false)) }
    var multiSelectRecall by remember { mutableStateOf(ModuleConfig.getBoolean("multi_select_recall", false)) }
    var copyArkMessage by remember { mutableStateOf(ModuleConfig.getBoolean("copy_ark_message", false)) }
    var copyArkText by remember { mutableStateOf(ModuleConfig.getString("copy_ark_message_text", "长按复制卡片")) }
    var copyArkColor by remember { mutableIntStateOf(ModuleConfig.getInt("copy_ark_message_color", 0xFF69F0AE.toInt())) }
    var showCopyArkDialog by remember { mutableStateOf(false) }
    var longClickSendCard by remember { mutableStateOf(ModuleConfig.getBoolean("long_click_send_card", false)) }
    var repeatMsg by remember { mutableStateOf(ModuleConfig.getBoolean("repeat_msg", false)) }
    var repeatMsgIcon by remember { mutableStateOf(ModuleConfig.getString("repeat_msg_icon", "")) }
    var repeatKeepEffect by remember {
        mutableStateOf(ModuleConfig.getBoolean("repeat_msg_keep_effect", true))
    }
    var repeatDoubleTap by remember {
        mutableStateOf(ModuleConfig.getBoolean("repeat_double_tap", false))
    }
    // 1 = QQ 原生（仅走 P1，默认）；2 = 增强（P1 + 兜底，特殊消息也显示）
    var repeatMsgMode by remember { mutableStateOf(ModuleConfig.getInt("repeat_msg_mode", 1)) }
    var showRepeatModeDialog by remember { mutableStateOf(false) }
    var reverseRepeat by remember { mutableStateOf(ModuleConfig.getBoolean("repeat_reverse_at", false)) }
    var grayTipDelete by remember { mutableStateOf(ModuleConfig.getBoolean("gray_tip_delete", false)) }
    var groupLocationEdit by remember { mutableStateOf(ModuleConfig.getBoolean("group_location_edit", false)) }
    var friendManage by remember { mutableStateOf(ModuleConfig.getBoolean("contacts_friend_manage", false)) }
    var friendAutoAgree by remember { mutableStateOf(ModuleConfig.getBoolean("friend_auto_agree", false)) }
    var showFriendAutoAgreeDialog by remember { mutableStateOf(false) }
    var deleteFriendNotify by remember { mutableStateOf(ModuleConfig.getBoolean(DeleteFriendNotify.KEY_ENABLE, false)) }
    var imageSummaryEnabled by remember { mutableStateOf(ModuleConfig.getBoolean("image_summary", false)) }
    var imageSummaryMode by remember { mutableStateOf(ModuleConfig.getString("image_summary_mode", "text")) }
    var imageSummaryTips by remember { mutableStateOf(ModuleConfig.getString("image_summary_tips", "")) }
    var imageSummaryUrl by remember { mutableStateOf(ModuleConfig.getString("image_summary_url", "")) }
    var imageSummaryFormat by remember { mutableStateOf(ModuleConfig.getString("image_summary_format", "text")) }
    var imageSummaryField by remember { mutableStateOf(ModuleConfig.getString("image_summary_field", "")) }
    var emotionAiTag by remember { mutableStateOf(ModuleConfig.getBoolean("ai_emotion_tag", false)) }
    var imageRatioEnabled by remember { mutableStateOf(ModuleConfig.getBoolean("image_ratio", false)) }
    var imageRatioWidth by remember { mutableStateOf(ModuleConfig.getInt("image_ratio_width", 0).toString()) }
    var imageRatioHeight by remember { mutableStateOf(ModuleConfig.getInt("image_ratio_height", 0).toString()) }
    var showImageRatioDialog by remember { mutableStateOf(false) }
    var voiceSpeedEnabled by remember { mutableStateOf(ModuleConfig.getBoolean("voice_speed_enable", false)) }
    var voiceSpeedValue by remember { mutableStateOf(ModuleConfig.getString("voice_speed_value", "1.5")) }
    var showVoiceSpeedDialog by remember { mutableStateOf(false) }
    var inputHintEnabled by remember { mutableStateOf(ModuleConfig.getBoolean("input_hint_enable", false)) }
    var inputHintText by remember { mutableStateOf(ModuleConfig.getString("input_hint_text", "Type in words......")) }
    var showInputHintDialog by remember { mutableStateOf(false) }
    var forceSpeakerEnabled by remember { mutableStateOf(ModuleConfig.getBoolean("force_speaker", false)) }
    var qlogRedirectMode by remember { mutableStateOf(ModuleConfig.getString("qlog_redirect_mode", QLogRedirect.MODE_OFF)) }
    var showQLogRedirectDialog by remember { mutableStateOf(false) }
    var antiQfixPatch by remember { mutableStateOf(ModuleConfig.getBoolean("anti_qfix_patch", false)) }
    var antiReport by remember { mutableStateOf(ModuleConfig.getBoolean("anti_report", false)) }
    var forceVip by remember { mutableStateOf(ModuleConfig.getBoolean("force_vip", false)) }
    var disableAIAvatar by remember { mutableStateOf(ModuleConfig.getBoolean("disable_ai_avatar", false)) }
    var disableQmate by remember { mutableStateOf(ModuleConfig.getBoolean("disable_qmate", false)) }
    var disableQbao by remember { mutableStateOf(ModuleConfig.getBoolean("disable_qbao", false)) }
    var hideVirtualAvatar by remember { mutableStateOf(ModuleConfig.getBoolean("hide_virtual_avatar", false)) }
    var hideSuperEmotion by remember { mutableStateOf(ModuleConfig.getBoolean("hide_super_emotion", false)) }
    var hideEmoticonTail by remember { mutableStateOf(ModuleConfig.getBoolean("hide_emoticon_tail", false)) }
    var hideQmateTitleIcon by remember { mutableStateOf(ModuleConfig.getBoolean("hide_qmate_title_icon", false)) }
    var hideDressBeancurd by remember { mutableStateOf(ModuleConfig.getBoolean("hide_dress_beancurd", false)) }
    var hideAioPet by remember { mutableStateOf(ModuleConfig.getBoolean("hide_aio_pet", false)) }
    var oneKeyVote by remember { mutableStateOf(ModuleConfig.getBoolean("one_key_vote", false)) }
    var timProfileVote by remember { mutableStateOf(ModuleConfig.getBoolean("tim_profile_vote", false)) }
    var timProfileRedesign by remember { mutableStateOf(ModuleConfig.getBoolean("tim_profile_redesign", false)) }
    var apk1AsApk by remember { mutableStateOf(ModuleConfig.getBoolean("apk1_as_apk", false)) }
    var glassBottomTabBar by remember { mutableStateOf(ModuleConfig.getBoolean("glass_bottom_tab_bar", false)) }
    var glassBarHeight by remember {
        mutableStateOf(
            ModuleConfig.getInt(
                GlassBottomTabBar.KEY_HEIGHT_DP,
                GlassBottomTabBar.DEFAULT_HEIGHT_DP
            ).toString()
        )
    }
    var glassBarSideMargin by remember {
        mutableStateOf(
            ModuleConfig.getInt(
                GlassBottomTabBar.KEY_SIDE_MARGIN_DP,
                GlassBottomTabBar.DEFAULT_SIDE_MARGIN_DP
            ).toString()
        )
    }
    var showGlassBarSizeDialog by remember { mutableStateOf(false) }
    var disableAioLeftSwipe by remember { mutableStateOf(ModuleConfig.getBoolean("disable_aio_left_swipe", false)) }
    var disableHomePullDown by remember { mutableStateOf(ModuleConfig.getBoolean("disable_home_pull_down", false)) }
    var removeRiskWebpage by remember { mutableStateOf(ModuleConfig.getBoolean("remove_risk_webpage", false)) }
    var disableWebSecurityCheck by remember { mutableStateOf(ModuleConfig.getBoolean("disable_web_security_check", false)) }
    var webJsAllowlistEnabled by remember { mutableStateOf(ModuleConfig.getBoolean("web_js_allowlist_enable", false)) }
    var webJsAllowlistRules by remember { mutableStateOf(ModuleConfig.getString("web_js_allowlist_rules", "")) }
    var showWebJsAllowlistDialog by remember { mutableStateOf(false) }
    var authSignPkgMap by remember {
        mutableStateOf(ModuleConfig.getString(QQAuthSignFix.CONFIG_KEY, QQAuthSignFix.DEFAULT_MAP))
    }
    var authSignEnabled by remember {
        mutableStateOf(ModuleConfig.getBoolean(QQAuthSignFix.CONFIG_KEY_ENABLED, true))
    }
    var showAuthSignMapDialog by remember { mutableStateOf(false) }
    var disableSecCheck by remember { mutableStateOf(ModuleConfig.getBoolean("disable_sec_check", false)) }
    var removeQrCodeCheck by remember { mutableStateOf(ModuleConfig.getBoolean("remove_qrcode_check", false)) }
    var skipScanWaitTime by remember { mutableStateOf(ModuleConfig.getBoolean("skip_scan_wait_time", false)) }
    var splitScreenScan by remember { mutableStateOf(ModuleConfig.getBoolean("split_screen_scan", false)) }
    var bypassProfileBan by remember { mutableStateOf(ModuleConfig.getBoolean("bypass_profile_ban", false)) }
    var allowViewBlockedTroop by remember { mutableStateOf(ModuleConfig.getBoolean("allow_view_blocked_troop", false)) }
    var removeAds by remember { mutableStateOf(ModuleConfig.getBoolean("remove_ads", false)) }
    var simplifyDrawer by remember { mutableStateOf(ModuleConfig.getBoolean("simplify_drawer", false)) }
    var qzoneFeedAdBlock by remember { mutableStateOf(ModuleConfig.getBoolean("qzone_feed_ad_block", false)) }
    var guildFeedAdBlock by remember { mutableStateOf(ModuleConfig.getBoolean("guild_feed_ad_block", false)) }
    var fakeWalletBalance by remember { mutableStateOf(ModuleConfig.getBoolean("fake_wallet_balance_enable", false)) }
    var favShowQq by remember { mutableStateOf(ModuleConfig.getBoolean("fav_show_qq", false)) }
    var favUnlockPreview by remember { mutableStateOf(ModuleConfig.getBoolean("fav_unlock_preview", false)) }
    var favAudioExport by remember { mutableStateOf(ModuleConfig.getBoolean("fav_audio_export", false)) }
    var favAudioSend by remember { mutableStateOf(ModuleConfig.getBoolean("fav_audio_send", false)) }
    var blockIceBreakWelcome by remember {
        mutableStateOf(ModuleConfig.getBoolean("block_icebreak_welcome", false))
    }
    var iceBreakOthersMode by remember {
        mutableStateOf(ModuleConfig.getString("icebreak_others_mode", "hide"))
    }
    var iceBreakHideSelfCard by remember {
        mutableStateOf(ModuleConfig.getBoolean("icebreak_hide_self_card", true))
    }
    var showIceBreakDialog by remember { mutableStateOf(false) }
    var forceModuleToast by remember { mutableStateOf(ModuleConfig.getBoolean("force_module_toast", false)) }
    var forceInputNoLimit by remember { mutableStateOf(ModuleConfig.getBoolean("force_input_no_limit", false)) }
    var forceFullScreenBtnShow by remember { mutableStateOf(ModuleConfig.getBoolean("force_fullscreen_btn_show", false)) }
    var nativeEmotionDownload by remember { mutableStateOf(ModuleConfig.getBoolean("native_emotion_download", false)) }
    var bgImageEnabled by remember { mutableStateOf(ModuleConfig.getBoolean("bg_image_enabled", false)) }
    var bgImageUri by remember { mutableStateOf(ModuleConfig.getString("bg_image_uri", "")) }
    // 换图固定覆盖同一文件、uri 不变，靠版本号驱动 remember 重算并使缓存失效
    var bgImageVersion by remember { mutableIntStateOf(0) }
    val localContext = androidx.compose.ui.platform.LocalContext.current
    val launchBgImagePick = rememberSystemFilePicker("image/*") { uri ->
        // 授权是临时的，拷贝到模块数据目录后永久保存
        Thread {
            try {
                val file = java.io.File("${HostInfo.getModuleDataPath()}data", "bg_image.jpg")
                file.parentFile?.mkdirs()
                localContext.contentResolver.openInputStream(uri)?.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
                ModuleConfig.putBoolean("bg_image_enabled", true)
                ModuleConfig.putString("bg_image_uri", file.absolutePath)
                Toasts.toast("自定义背景已设置")
                // State 必须在主线程更新，且需使缓存失效 + 版本递增才能刷新显示
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    BgImageCache.invalidate()
                    bgImageEnabled = true
                    bgImageUri = file.absolutePath
                    bgImageVersion++
                }
            } catch (_: Throwable) {
            }
        }.start()
    }
    // 复读按钮自定义图标：拷贝到模块数据目录永久保存；未选择（取消）则清空，恢复默认图标
    val launchRepeatMsgIconPick = rememberSystemFilePicker("image/*") { uri ->
        Thread {
            try {
                val file = java.io.File("${HostInfo.getModuleDataPath()}data", "repeat_icon.img")
                file.parentFile?.mkdirs()
                localContext.contentResolver.openInputStream(uri)?.use { input ->
                    file.outputStream().use { output -> input.copyTo(output) }
                }
                ModuleConfig.putString("repeat_msg_icon", file.absolutePath)
                Toasts.toast("复读图标已设置")
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    repeatMsgIcon = file.absolutePath
                }
            } catch (_: Throwable) {
            }
        }.start()
    }
    var timArkCardBypass by remember { mutableStateOf(ModuleConfig.getBoolean("tim_ark_card_bypass", true)) }
    var timMineHideGameFarm by remember { mutableStateOf(ModuleConfig.getBoolean("tim_mine_hide_game_farm", true)) }
    var profileAutoLikeBack by remember { mutableStateOf(ModuleConfig.getBoolean("profile_auto_like_back", false)) }
    var qzoneCheckinEnabled by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_CHECKIN_ENABLED, false)) }
    var qzoneCheckinDeleteAfter by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_CHECKIN_DELETE_AFTER, false)) }
    var qzoneCheckinImage by remember { mutableStateOf(LevelBoost.getCheckinImage()) }
    var dailySignEnabled by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_DAILY_SIGN_ENABLED, false)) }
    var bigVipCheckinEnabled by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_BIGVIP_CHECKIN_ENABLED, false)) }
    var welfareCheckinEnabled by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_WELFARE_CHECKIN_ENABLED, false)) }
    var farmLoginEnabled by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_FARM_LOGIN_ENABLED, false)) }
    var levelBoostEnabled by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_LEVEL_BOOST_ENABLED, false)) }
    var spaceBrowseEnabled by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_SPACE_BROWSE_ENABLED, false)) }
    var moodEnabled by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_MOOD_ENABLED, false)) }
    var moodDeleteAfter by remember { mutableStateOf(ModuleConfig.getBoolean(LevelBoost.SP_MOOD_DELETE_AFTER, false)) }
    var moodTime by remember { mutableStateOf(LevelBoost.getMoodTime()) }
    var moodText by remember { mutableStateOf(LevelBoost.getMoodText()) }
    var showCommentDialog by remember { mutableStateOf(false) }
    var showMoodConfigDialog by remember { mutableStateOf(false) }
    var showCheckinImageDialog by remember { mutableStateOf(false) }
    var showImageSummaryDialog by remember { mutableStateOf(false) }
    var showCreateDialog by remember { mutableStateOf(false) }
    var showChatEntryDialog by remember { mutableStateOf(false) }
    var showMediaEntryDialog by remember { mutableStateOf(false) }
    var keepAliveBall by remember { mutableStateOf(KeepAliveHook.isBallEnabled()) }
    var keepAliveBackground by remember { mutableStateOf(ModuleConfig.getBoolean(KeepAliveHook.SP_BACKGROUND, false)) }
    var chatSettingEntry by remember { mutableStateOf(ModuleConfig.getString("chat_setting_entry", "more_features")) }
    var mediaPanelEnabled by remember { mutableStateOf(ModuleConfig.getBoolean(MediaPanelLoader.KEY_ENABLED, false)) }
    var mediaPanelEntry by remember { mutableStateOf(ModuleConfig.getString(MediaPanelLoader.KEY_ENTRY, "album")) }

    // 顶栏下推面板：0=无 1=用户信息 2=更新日志（互斥，点同一按钮收起）
    val currentUin = remember { ModuleConfig.getString("heartbeat_current_uin", "") }
    var expandedPanel by remember { mutableIntStateOf(0) }
    // 赞助按钮：打开全屏「开源项目 / 致谢」页
    var showProjectsPage by remember { mutableStateOf(false) }
    // 圆形揭示动画的圆心：赞助按钮中心在根布局中的位置
    var sponsorBounds by remember { mutableStateOf<androidx.compose.ui.geometry.Rect?>(null) }
    var avatarBitmap by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    // 背景图同步解码 + 缓存：首帧直接出图，不再“先主题底色、后背景图”闪一下
    val bgImageBitmap = remember(bgImageEnabled, bgImageUri, bgImageVersion) {
        if (bgImageEnabled && bgImageUri.isNotEmpty()) {
            BgImageCache.load(localContext, bgImageUri)
        } else {
            null
        }
    }
    // 开源项目全屏页会盖住整个首页，展示期间隐藏液态玻璃导航条，返回后恢复
    LaunchedEffect(showProjectsPage) {
        GlassBackdropHost.get()?.setVisible(!showProjectsPage)
    }
    LaunchedEffect(currentUin) {
        if (currentUin.isNotEmpty()) {
            withContext(Dispatchers.IO) {
                try {
                    // 透明头像必须尽量取 PNG：默认端点回的是 JPEG，JPEG 没有 alpha 通道，
                    // 透明区会被服务端压平成黑底，解码后无法恢复
                    val url = URL("https://q.qlogo.cn/headimg_dl?dst_uin=$currentUin&spec=100&img_type=png")
                    val connection = url.openConnection()
                    connection.connectTimeout = 10000
                    connection.readTimeout = 10000
                    val stream = connection.getInputStream()
                    val options = BitmapFactory.Options().apply { inPreferredConfig = android.graphics.Bitmap.Config.ARGB_8888 }
                    avatarBitmap = BitmapFactory.decodeStream(stream, null, options)
                } catch (_: Throwable) {
                }
            }
        }
    }

    fun applyOnlineFilter() {
        val matched = allOnlinePlugins.filter { OnlinePluginListHelper.matches(it, searchQuery) }
        onlinePlugins = OnlinePluginListHelper.sort(matched, onlineSortMode)
    }

    fun loadOnlinePlugins() {
        isLoading = true
        errorMessage = ""
        ModuleScope.launchIOJava("OnlinePlugin") {
            try {
                // 拉取完整列表：拼音搜索依赖宿主 PinyinUtils，服务端无法匹配，统一在本地过滤
                val urlString = "https://v.yuafeng.cn/QEdge/online_plugin/list.php?api=json"

                val url = java.net.URL(urlString)
                val connection = url.openConnection() as java.net.HttpURLConnection
                connection.connectTimeout = 10000
                connection.readTimeout = 10000
                connection.requestMethod = "GET"

                val reader = java.io.BufferedReader(java.io.InputStreamReader(connection.inputStream, "UTF-8"))
                val response = java.lang.StringBuilder()
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    response.append(line)
                }
                reader.close()

                val json = org.json.JSONObject(response.toString())
                if (json.getInt("code") == 200) {
                    val data = json.getJSONArray("data")
                    val plugins = mutableListOf<OnlinePluginItem>()
                    for (i in 0 until data.length()) {
                        val item = data.getJSONObject(i)
                        plugins.add(
                            OnlinePluginItem(
                                pluginId = item.getString("plugin_id"),
                                pluginName = item.getString("plugin_name"),
                                versionCode = item.getString("version_code"),
                                authorName = item.getString("author_name"),
                                uploadQq = item.getString("upload_qq"),
                                downloadCount = item.getInt("download_count"),
                                uploadTime = item.getString("upload_time"),
                                id = item.getInt("could_id"),
                                description = item.optString("description", ""),
                                type = if (item.optString("type", "java") == "js") "js" else "java",
                                aiSuggestion = item.optString("ai_suggestion", "")
                            )
                        )
                    }
                    // 拼音索引在 IO 线程算好，搜索时不再重复调用宿主接口
                    val indexed = plugins.map { p ->
                        val (full, initials) = OnlinePluginListHelper.pinyinIndex(p.pluginName)
                        p.copy(pinyinFull = full, pinyinInitials = initials)
                    }
                    ModuleScope.postToMain {
                        allOnlinePlugins = indexed
                        applyOnlineFilter()
                    }
                } else {
                    ModuleScope.postToMain {
                        errorMessage = json.getString("message")
                    }
                }
            } catch (e: Exception) {
                ModuleScope.postToMain {
                    errorMessage = e.message ?: "获取失败"
                }
            } finally {
                ModuleScope.postToMain {
                    isLoading = false
                }
            }
        }
    }

    // ── 原生液态玻璃导航条的状态桥接 ──
    // 导航条是 Compose 之外的兄弟 View，选中态与点击回调都靠这里同步。
    DisposableEffect(Unit) {
        val host = GlassBackdropHost.get()
        host?.setOnSelect { index ->
            if (index == 3) {
                onFileManagerClick()
            } else {
                selectedTab = index
                onTabChange(index)
                expandedPanel = 0
                if (index == 1 && onlinePlugins.isEmpty()) {
                    loadOnlinePlugins()
                }
            }
        }
        onDispose {
            GlassBackdropHost.get()?.setOnSelect(null)
            GlassBackdropHost.get()?.setVisible(false)
        }
    }

    LaunchedEffect(selectedTab) {
        GlassBackdropHost.get()?.setSelected(selectedTab, true)
        // 切到其它标签页时收起首页搜索，避免回到首页仍是过滤状态
        if (selectedTab != 0) {
            homeSearchActive = false
            homeSearchQuery = ""
        }
    }

    // 切页瞬间让内容整体「抬起」一下：圆角张开 + 轻微缩小，再落回满幅。
    // 与 AnimatedContent 的横向位移叠加，形成有纵深的空间流向。
    var pageLifted by remember { mutableStateOf(false) }
    var lastTab by remember { mutableIntStateOf(selectedTab) }
    LaunchedEffect(selectedTab) {
        if (lastTab != selectedTab) {
            lastTab = selectedTab
            pageLifted = true
            delay(240)
            pageLifted = false
        }
    }
    val pageLift by animateDpAsState(
        targetValue = if (pageLifted) 24.dp else 0.dp,
        // 不能用带回弹的 spring：回落时过冲到负值会让 RoundedCornerShape 抛
        // "Corner size in Px can't be negative"，宿主会直接把进程杀掉
        animationSpec = spring(dampingRatio = 1f, stiffness = 500f),
        label = "pageLift"
    )

    // 有背景图时不分亮暗：整页固定走暗色玻璃风格；无背景图则跟随当前主题。
    // 必须确认图片「真的解码成功」才算生效：否则开关开着但图没读出来时，
    // 只剩 ForcedDarkColors 的 #000000 纯黑底，页面上看起来就是整片全黑、内容几乎不可见。
    val bgImageActive = bgImageEnabled && bgImageUri.isNotEmpty() && bgImageBitmap != null
    val effectiveColors = if (bgImageActive) ForcedDarkColors else colors
    // 弹窗配色：取主题原始亮暗，不套自定义背景的强制暗色（弹窗叠在背景图上不好看）
    val dialogColors = colors

    // 底部导航条是 Compose 外的独立 View，配色跟随页面有效配色：
    // 有背景图固定暗色，否则随明暗主题切换（之前只在 attach 时设置过一次）
    LaunchedEffect(effectiveColors.isDark) {
        GlassBackdropHost.get()?.setDark(effectiveColors.isDark)
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(effectiveColors.background),
        // 平板适配：宽屏时让主内容列（下方 Column）收窄后水平居中，两侧露出背景
        contentAlignment = Alignment.TopCenter
    ) {
        CompositionLocalProvider(LocalQEdgeColors provides effectiveColors) {
        // 作用域内直接捕获 colors 的代码（底部渐隐遮罩等）同步走有效配色
        val colors = effectiveColors
        // 自定义背景图：仅在开关打开且已选图时生效，否则回落默认明暗主题背景
        bgImageBitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        }
        Column(
            modifier = Modifier
                // 平板适配：主内容最宽 ContentMaxWidth 并由外层 Box 居中；
                // 手机上可用宽度不足该值，fillMaxWidth 仍是满宽，布局与原来一致
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth()
                .fillMaxHeight()
                .windowInsetsPadding(WindowInsets.statusBars)
        ) {
            QEdgeTopBar(
                title = when (selectedTab) {
                    0 -> "模块首页"
                    1 -> "拓展脚本"
                    2 -> "冷雨Java"
                    else -> "文件管理"
                },
                showBackButton = true,
                onBackClick = onBackClick,
                isDarkTheme = isDarkTheme,
                onThemeToggle = onThemeToggle,
                showThemeButton = !bgImageActive,
                showCreateButton = selectedTab == 1,
                onCreateClick = { showCreateDialog = true },
                showDocButton = selectedTab == 1,
                onDocClick = onDocClick,
                showUpdateLogButton = true,
                onUpdateLogClick = { expandedPanel = if (expandedPanel == 2) 0 else 2 },
                showAvatarButton = selectedTab == 0,
                avatarBitmap = avatarBitmap,
                onAvatarClick = { expandedPanel = if (expandedPanel == 1) 0 else 1 },
                showSponsorButton = true,
                onSponsorClick = {
                    expandedPanel = 0
                    showProjectsPage = true
                },
                onSponsorBounds = { sponsorBounds = it },
                showSearchButton = selectedTab == 0,
                searchActive = homeSearchActive,
                onSearchClick = {
                    homeSearchActive = !homeSearchActive
                    if (!homeSearchActive) homeSearchQuery = ""
                },
                actions = {}
            )

            // 首页搜索框：点击标题旁搜索按钮后由标题下方推出
            CollapsibleContent(expanded = homeSearchActive && selectedTab == 0) {
                HomeSearchBar(
                    query = homeSearchQuery,
                    onQueryChange = { homeSearchQuery = it }
                )
            }

            TopPanel(visible = expandedPanel == 1 && selectedTab == 0) {
                UserInfoCard(
                    uin = currentUin,
                    avatarBitmap = avatarBitmap
                )
            }

            TopPanel(visible = expandedPanel == 2) {
                Column(modifier = Modifier.fillMaxWidth()) {
                    UpdateLogCard()
                    HomeAdBanner()
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            AnimatedContent(
                targetState = selectedTab,
                transitionSpec = {
                    val forward = targetState > initialState
                    val incomingSlide = spring<IntOffset>(
                        Spring.DampingRatioMediumBouncy,
                        Spring.StiffnessMediumLow
                    )
                    if (forward) {
                        slideInHorizontally(animationSpec = incomingSlide, initialOffsetX = { it }) +
                            fadeIn(animationSpec = tween(150)) +
                            scaleIn(
                                animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
                                initialScale = 0.94f
                            ) togetherWith
                            slideOutHorizontally(
                                animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
                                targetOffsetX = { -it / 3 }
                            ) + fadeOut(animationSpec = tween(120)) +
                            scaleOut(
                                animationSpec = tween(180),
                                targetScale = 0.92f
                            )
                    } else {
                        slideInHorizontally(animationSpec = incomingSlide, initialOffsetX = { -it }) +
                            fadeIn(animationSpec = tween(150)) +
                            scaleIn(
                                animationSpec = spring(Spring.DampingRatioNoBouncy, Spring.StiffnessMediumLow),
                                initialScale = 0.94f
                            ) togetherWith
                            slideOutHorizontally(
                                animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
                                targetOffsetX = { it / 3 }
                            ) + fadeOut(animationSpec = tween(120)) +
                            scaleOut(
                                animationSpec = tween(180),
                                targetScale = 0.92f
                            )
                    }
                },
                // 底部不再整体留白：内容一直排到系统导航栏上沿，
                // 玻璃导航条悬浮在内容之上，内容滚过去时被下面的渐隐层淡出。
                modifier = Modifier
                    .weight(1f)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .graphicsLayer {
                        // 切页瞬间的「整页抬起」：圆角张开 + 轻微缩小，随后落回满幅
                        val lift = pageLift.value.coerceAtLeast(0f)
                        clip = true
                        shape = RoundedCornerShape(lift)
                        val liftRatio = lift / 24f
                        val shrink = 1f - liftRatio * 0.02f
                        scaleX = shrink
                        scaleY = shrink
                    }
            ) { tab ->
                when (tab) {
                    0 -> CompositionLocalProvider(LocalHomeSearchQuery provides homeSearchQuery) {
                    HomePage(
                        initialShowDeletedFriendsDialog = showDeletedFriendsOnLaunch,
                        state = HomePageState(
                            qzoneAutoLike = qzoneAutoLike,
                            qzoneAutoComment = qzoneAutoComment,
                            commentText = qzoneCommentText,
                            flashPicBypass = flashPicBypass,
                            removeLinkInfo = removeLinkInfo,
                            downloadEmotion = downloadEmotion,
                            transparentAvatar = transparentAvatar,
                            videoToBubble = videoToBubble,
                            antiPokeDelay = antiPokeDelay,
                            timArkCardBypass = timArkCardBypass,
                            timMineHideGameFarm = timMineHideGameFarm,
                            profileAutoLikeBack = profileAutoLikeBack,
                            preventRecall = preventRecall,
                            chatHistoryMediaSave = chatHistoryMediaSave,
                            anonymousFileReceive = anonymousFileReceive,
                            multiSelectRecall = multiSelectRecall,
                            copyArkMessage = copyArkMessage,
                            copyArkText = copyArkText,
                            copyArkColor = copyArkColor,
                            longClickSendCard = longClickSendCard,
                            repeatMsg = repeatMsg,
                            repeatMsgIcon = repeatMsgIcon,
                            repeatKeepEffect = repeatKeepEffect,
                            repeatDoubleTap = repeatDoubleTap,
                            grayTipDelete = grayTipDelete,
                            groupLocationEdit = groupLocationEdit,
                            friendManage = friendManage,
                            friendAutoAgree = friendAutoAgree,
                            deleteFriendNotify = deleteFriendNotify,
                            emotionAiTag = emotionAiTag,
                            imageRatioEnabled = imageRatioEnabled,
                            imageRatioWidth = imageRatioWidth,
                            imageRatioHeight = imageRatioHeight,
                            voiceSpeedEnabled = voiceSpeedEnabled,
                            voiceSpeedValue = voiceSpeedValue,
                            inputHintEnabled = inputHintEnabled,
                            inputHintText = inputHintText,
                            forceSpeakerEnabled = forceSpeakerEnabled,
                            qlogRedirectMode = qlogRedirectMode,
                            imageSummaryEnabled = imageSummaryEnabled,
                            imageSummaryMode = imageSummaryMode,
                            imageSummaryTips = imageSummaryTips,
                            imageSummaryUrl = imageSummaryUrl,
                            imageSummaryFormat = imageSummaryFormat,
                            imageSummaryField = imageSummaryField,
                            antiQfixPatch = antiQfixPatch,
                            antiReport = antiReport,
                            forceVip = forceVip,
                            disableAIAvatar = disableAIAvatar,
                            disableQmate = disableQmate,
                            disableQbao = disableQbao,
                            hideVirtualAvatar = hideVirtualAvatar,
                            hideSuperEmotion = hideSuperEmotion,
                            hideEmoticonTail = hideEmoticonTail,
                            hideQmateTitleIcon = hideQmateTitleIcon,
                            hideDressBeancurd = hideDressBeancurd,
                            hideAioPet = hideAioPet,
                            oneKeyVote = oneKeyVote,
                            timProfileVote = timProfileVote,
                            timProfileRedesign = timProfileRedesign,
                            apk1AsApk = apk1AsApk,
                            glassBottomTabBar = glassBottomTabBar,
                            glassBarHeight = glassBarHeight,
                            glassBarSideMargin = glassBarSideMargin,
                            disableAioLeftSwipe = disableAioLeftSwipe,
                            disableHomePullDown = disableHomePullDown,
                            removeRiskWebpage = removeRiskWebpage,
                            disableWebSecurityCheck = disableWebSecurityCheck,
                            webJsAllowlistEnabled = webJsAllowlistEnabled,
                            webJsAllowlistRules = webJsAllowlistRules,
                            authSignPkgMap = authSignPkgMap,
                            authSignEnabled = authSignEnabled,
                            disableSecCheck = disableSecCheck,
                            removeQrCodeCheck = removeQrCodeCheck,
                            skipScanWaitTime = skipScanWaitTime,
                            splitScreenScan = splitScreenScan,
                            bypassProfileBan = bypassProfileBan,
                            allowViewBlockedTroop = allowViewBlockedTroop,
                            removeAds = removeAds,
                            simplifyDrawer = simplifyDrawer,
                            qzoneFeedAdBlock = qzoneFeedAdBlock,
                            guildFeedAdBlock = guildFeedAdBlock,
                            fakeWalletBalance = fakeWalletBalance,
                            favShowQq = favShowQq,
                            favUnlockPreview = favUnlockPreview,
                            favAudioExport = favAudioExport,
                            favAudioSend = favAudioSend,
                            blockIceBreakWelcome = blockIceBreakWelcome,
                            iceBreakOthersMode = iceBreakOthersMode,
                            iceBreakHideSelfCard = iceBreakHideSelfCard,
                            forceModuleToast = forceModuleToast,
                            forceInputNoLimit = forceInputNoLimit,
                            forceFullScreenBtnShow = forceFullScreenBtnShow,
                            nativeEmotionDownload = nativeEmotionDownload,
                            bgImageEnabled = bgImageEnabled,
                            bgImageUri = bgImageUri,
                            qzoneCheckinEnabled = qzoneCheckinEnabled,
                            qzoneCheckinDeleteAfter = qzoneCheckinDeleteAfter,
                            qzoneCheckinImage = qzoneCheckinImage,
                            dailySignEnabled = dailySignEnabled,
                            bigVipCheckinEnabled = bigVipCheckinEnabled,
                            welfareCheckinEnabled = welfareCheckinEnabled,
                            farmLoginEnabled = farmLoginEnabled,
                            levelBoostEnabled = levelBoostEnabled,
                            spaceBrowseEnabled = spaceBrowseEnabled,
                            moodEnabled = moodEnabled,
                            moodDeleteAfter = moodDeleteAfter,
                            moodTime = moodTime,
                            moodText = moodText,
                            keepAliveBall = keepAliveBall,
                            keepAliveBackground = keepAliveBackground,
                            chatSettingEntry = chatSettingEntry,
                            mediaPanelEnabled = mediaPanelEnabled,
                            mediaPanelEntry = mediaPanelEntry
                        ),
                        callbacks = HomePageCallbacks(
                            onLikeToggle = {
                                qzoneAutoLike = it
                                Thread { ModuleConfig.putBoolean("qzone_auto_like", it) }.start()
                            },
                            onCommentToggle = {
                                qzoneAutoComment = it
                                Thread { ModuleConfig.putBoolean("qzone_auto_comment", it) }.start()
                            },
                            onCommentTextClick = { showCommentDialog = true },
                            onFlashPicToggle = {
                                flashPicBypass = it
                                Thread { ModuleConfig.putBoolean("flash_pic_bypass", it) }.start()
                            },
                            onRemoveLinkInfoToggle = {
                                removeLinkInfo = it
                                Thread { ModuleConfig.putBoolean("remove_linkinfo", it) }.start()
                                // 钩子只在启动时按配置安装，开启后需重启才生效
                                if (it) Toasts.toast("已开启，重启QQ后生效")
                            },
                            onDownloadEmotionToggle = {
                                downloadEmotion = it
                                Thread { ModuleConfig.putBoolean("download_emotion", it) }.start()
                            },
                            onTransparentAvatarToggle = {
                                transparentAvatar = it
                                Thread { ModuleConfig.putBoolean("transparent_avatar", it) }.start()
                                // 钩子只在启动时按配置安装，开启后需重启才生效
                                if (it) Toasts.toast("已开启，重启QQ后生效")
                            },
                            onVideoToBubbleToggle = {
                                videoToBubble = it
                                Thread { ModuleConfig.putBoolean("video_to_bubble", it) }.start()
                            },
                            onAntiPokeDelayToggle = {
                                antiPokeDelay = it
                                Thread { ModuleConfig.putBoolean("anti_poke_delay", it) }.start()
                            },
                            onPreventRecallToggle = {
                                preventRecall = it
                                Thread { ModuleConfig.putBoolean("prevent_recall", it) }.start()
                            },
                            onChatHistoryMediaSaveToggle = {
                                chatHistoryMediaSave = it
                                Thread { ModuleConfig.putBoolean("chat_history_media_save", it) }.start()
                            },
                            onAnonymousFileReceiveToggle = {
                                anonymousFileReceive = it
                                Thread { ModuleConfig.putBoolean("anonymous_file_receive", it) }.start()
                            },
                            onMultiSelectRecallToggle = {
                                multiSelectRecall = it
                                Thread { ModuleConfig.putBoolean("multi_select_recall", it) }.start()
                            },
                            onCopyArkMessageToggle = {
                                copyArkMessage = it
                                Thread { ModuleConfig.putBoolean("copy_ark_message", it) }.start()
                            },
                            onCopyArkConfigClick = { showCopyArkDialog = true },
                            onLongClickSendCardToggle = {
                                longClickSendCard = it
                                Thread { ModuleConfig.putBoolean("long_click_send_card", it) }.start()
                            },
                            onRepeatMsgToggle = {
                                repeatMsg = it
                                Thread { ModuleConfig.putBoolean("repeat_msg", it) }.start()
                            },
                            onRepeatMsgIconClick = {
                                launchRepeatMsgIconPick()
                            },
                            onRepeatModeClick = { showRepeatModeDialog = true },
                            onGrayTipDeleteToggle = {
                                grayTipDelete = it
                                Thread { ModuleConfig.putBoolean("gray_tip_delete", it) }.start()
                            },
                            onGroupLocationEditToggle = {
                                groupLocationEdit = it
                                Thread { ModuleConfig.putBoolean("group_location_edit", it) }.start()
                            },
                            onFriendManageToggle = {
                                friendManage = it
                                Thread { ModuleConfig.putBoolean("contacts_friend_manage", it) }.start()
                            },
                            onFriendManageClick = onFriendManagerClick,
                            onFriendAutoAgreeToggle = {
                                friendAutoAgree = it
                                Thread { ModuleConfig.putBoolean("friend_auto_agree", it) }.start()
                            },
                            onFriendAutoAgreeConfigClick = { showFriendAutoAgreeDialog = true },
                            onDeleteFriendNotifyToggle = {
                                deleteFriendNotify = it
                                Thread { ModuleConfig.putBoolean(DeleteFriendNotify.KEY_ENABLE, it) }.start()
                            },
                            onEmotionAiTagToggle = {
                                emotionAiTag = it
                                Thread { ModuleConfig.putBoolean("ai_emotion_tag", it) }.start()
                                // 与图片外显自定义冲突，仅提醒不拦截
                                if (it && imageRatioEnabled) Toasts.toast("与「图片外显自定义」同时开启可能冲突")
                            },
                            onImageRatioToggle = {
                                imageRatioEnabled = it
                                Thread { ModuleConfig.putBoolean("image_ratio", it) }.start()
                                // 与AI表情标签冲突，仅提醒不拦截
                                if (it && emotionAiTag) Toasts.toast("与「AI表情标签」同时开启可能冲突")
                            },
                            onImageRatioConfigClick = { showImageRatioDialog = true },
                            onVoiceSpeedToggle = {
                                voiceSpeedEnabled = it
                                Thread { ModuleConfig.putBoolean("voice_speed_enable", it) }.start()
                            },
                            onVoiceSpeedConfigClick = { showVoiceSpeedDialog = true },
                            onInputHintToggle = {
                                inputHintEnabled = it
                                Thread { ModuleConfig.putBoolean("input_hint_enable", it) }.start()
                            },
                            onInputHintConfigClick = { showInputHintDialog = true },
                            onForceSpeakerToggle = {
                                forceSpeakerEnabled = it
                                Thread { ModuleConfig.putBoolean("force_speaker", it) }.start()
                            },
                            onQLogRedirectToggle = {
                                qlogRedirectMode =
                                    if (it) (if (qlogRedirectMode == QLogRedirect.MODE_OFF) QLogRedirect.MODE_REDIRECT else qlogRedirectMode)
                                    else QLogRedirect.MODE_OFF
                                val finalMode = qlogRedirectMode
                                Thread {
                                    ModuleConfig.putString("qlog_redirect_mode", finalMode)
                                    QLogRedirect.invalidateModeCache()
                                }.start()
                            },
                            onQLogRedirectModeClick = { showQLogRedirectDialog = true },
                            onImageSummaryToggle = {
                                imageSummaryEnabled = it
                                Thread { ModuleConfig.putBoolean("image_summary", it) }.start()
                            },
                            onImageSummaryConfigClick = { showImageSummaryDialog = true },
                            onAntiQfixPatchToggle = {
                                antiQfixPatch = it
                                Thread { ModuleConfig.putBoolean("anti_qfix_patch", it) }.start()
                            },
                            onAntiReportToggle = {
                                antiReport = it
                                Thread { ModuleConfig.putBoolean("anti_report", it) }.start()
                            },
                            onForceVipToggle = {
                                forceVip = it
                                Thread { ModuleConfig.putBoolean("force_vip", it) }.start()
                            },
                            onDisableAIAvatarToggle = {
                                disableAIAvatar = it
                                Thread { ModuleConfig.putBoolean("disable_ai_avatar", it) }.start()
                            },
                            onDisableQmateToggle = {
                                disableQmate = it
                                Thread { ModuleConfig.putBoolean("disable_qmate", it) }.start()
                                // 钩子常驻并按配置实时判断，重新进入相关页面后生效
                                if (it) Toasts.toast("已开启，重新进入相关页面生效")
                            },
                            onDisableQbaoToggle = {
                                disableQbao = it
                                Thread { ModuleConfig.putBoolean("disable_qbao", it) }.start()
                                if (it) Toasts.toast("已开启，重新进入相关页面生效")
                            },
                            onHideVirtualAvatarToggle = {
                                hideVirtualAvatar = it
                                Thread { ModuleConfig.putBoolean("hide_virtual_avatar", it) }.start()
                                // 钩子只在启动时按配置安装
                                if (it) Toasts.toast("已开启，重启QQ后生效")
                            },
                            onHideSuperEmotionToggle = {
                                hideSuperEmotion = it
                                Thread { ModuleConfig.putBoolean("hide_super_emotion", it) }.start()
                                // 钩子常驻并按配置实时过滤，重新打开表情面板后生效
                                if (it) Toasts.toast("已开启，重新打开表情面板生效")
                            },
                            onHideEmoticonTailToggle = {
                                hideEmoticonTail = it
                                // 与「原生表情包下载」互斥：同开时尾标区域会在绑定中反复改可见性，造成消息重叠/卡顿
                                if (it && nativeEmotionDownload) {
                                    nativeEmotionDownload = false
                                    Thread { ModuleConfig.putBoolean("native_emotion_download", false) }.start()
                                    Toasts.toast("与「原生表情包下载」互斥，已关闭「原生表情包下载」")
                                }
                                Thread { ModuleConfig.putBoolean("hide_emoticon_tail", it) }.start()
                            },
                            onHideQmateTitleIconToggle = {
                                if (!HideQmateTitleIcon.isSupported()) {
                                    Toasts.toast("当前QQ版本不支持，需 9.3.30 及以上")
                                } else {
                                    hideQmateTitleIcon = it
                                    Thread { ModuleConfig.putBoolean("hide_qmate_title_icon", it) }.start()
                                    // 钩子只在启动时按配置安装
                                    if (it) Toasts.toast("已开启，重启QQ后生效")
                                }
                            },
                            onHideDressBeancurdToggle = {
                                hideDressBeancurd = it
                                Thread { ModuleConfig.putBoolean("hide_dress_beancurd", it) }.start()
                            },
                            onHideAioPetToggle = {
                                if (!HideAioPet.isSupported()) {
                                    Toasts.toast("当前QQ版本不支持，需 9.3.30 及以上")
                                } else {
                                    hideAioPet = it
                                    Thread { ModuleConfig.putBoolean("hide_aio_pet", it) }.start()
                                }
                            },
                            onOneKeyVoteToggle = {
                                oneKeyVote = it
                                Thread { ModuleConfig.putBoolean("one_key_vote", it) }.start()
                            },
                            onTimProfileVoteToggle = {
                                timProfileVote = it
                                Thread { ModuleConfig.putBoolean("tim_profile_vote", it) }.start()
                            },
                            onTimProfileRedesignToggle = {
                                timProfileRedesign = it
                                Thread { ModuleConfig.putBoolean("tim_profile_redesign", it) }.start()
                            },
                            onApk1AsApkToggle = {
                                apk1AsApk = it
                                Thread { ModuleConfig.putBoolean("apk1_as_apk", it) }.start()
                            },
                            onGlassBottomTabBarToggle = {
                                glassBottomTabBar = it
                                Thread { ModuleConfig.putBoolean("glass_bottom_tab_bar", it) }.start()
                                // 钩子只在启动时按配置安装
                                Toasts.toast("已${if (it) "开启" else "关闭"}，重启QQ后生效")
                            },
                            onGlassBottomTabBarConfigClick = { showGlassBarSizeDialog = true },
                            onDisableAioLeftSwipeToggle = {
                                disableAioLeftSwipe = it
                                Thread { ModuleConfig.putBoolean("disable_aio_left_swipe", it) }.start()
                                // 钩子只在启动时按配置安装
                                if (it) Toasts.toast("已开启，重启QQ后生效")
                            },
                            onDisableHomePullDownToggle = {
                                disableHomePullDown = it
                                Thread { ModuleConfig.putBoolean("disable_home_pull_down", it) }.start()
                                // 钩子只在启动时按配置安装
                                if (it) Toasts.toast("已开启，重启QQ后生效")
                            },
                            onRemoveRiskWebpageToggle = {
                                removeRiskWebpage = it
                                Thread { ModuleConfig.putBoolean("remove_risk_webpage", it) }.start()
                            },
                            onDisableWebSecurityCheckToggle = {
                                disableWebSecurityCheck = it
                                Thread { ModuleConfig.putBoolean("disable_web_security_check", it) }.start()
                            },
                            onWebJsAllowlistToggle = {
                                webJsAllowlistEnabled = it
                                Thread { ModuleConfig.putBoolean("web_js_allowlist_enable", it) }.start()
                                // Hook 只在 QQ 启动时按开关安装，关闭状态不会介入宿主
                                if (it) Toasts.toast("已开启，重启QQ后生效")
                            },
                            onWebJsAllowlistConfigClick = { showWebJsAllowlistDialog = true },
                            onAuthSignPkgMapConfigClick = { showAuthSignMapDialog = true },
                            onAuthSignEnabledToggle = {
                                authSignEnabled = it
                                Thread { ModuleConfig.putBoolean(QQAuthSignFix.CONFIG_KEY_ENABLED, it) }.start()
                            },
                            onDisableSecCheckToggle = {
                                disableSecCheck = it
                                Thread { ModuleConfig.putBoolean("disable_sec_check", it) }.start()
                            },
                            onRemoveQrCodeCheckToggle = {
                                removeQrCodeCheck = it
                                Thread { ModuleConfig.putBoolean("remove_qrcode_check", it) }.start()
                            },
                            onSkipScanWaitTimeToggle = {
                                skipScanWaitTime = it
                                Thread { ModuleConfig.putBoolean("skip_scan_wait_time", it) }.start()
                            },
                            onSplitScreenScanToggle = {
                                splitScreenScan = it
                                Thread {
                                    ModuleConfig.putBoolean("split_screen_scan", it)
                                    // 钩子不再随启动无条件安装，开启后需主动触发安装（等待宿主就绪）
                                    SplitScreenScan.ensureHookInstalled()
                                }.start()
                            },
                            onBypassProfileBanToggle = {
                                bypassProfileBan = it
                                Thread { ModuleConfig.putBoolean("bypass_profile_ban", it) }.start()
                            },
                            onAllowViewBlockedTroopToggle = {
                                allowViewBlockedTroop = it
                                Thread { ModuleConfig.putBoolean("allow_view_blocked_troop", it) }.start()
                            },
                            onRemoveAdsToggle = {
                                removeAds = it
                                Thread { ModuleConfig.putBoolean("remove_ads", it) }.start()
                            },
                            onSimplifyDrawerToggle = {
                                simplifyDrawer = it
                                Thread { ModuleConfig.putBoolean("simplify_drawer", it) }.start()
                            },
                            onQzoneFeedAdBlockToggle = {
                                qzoneFeedAdBlock = it
                                Thread { ModuleConfig.putBoolean("qzone_feed_ad_block", it) }.start()
                            },
                            onGuildFeedAdBlockToggle = {
                                guildFeedAdBlock = it
                                Thread { ModuleConfig.putBoolean("guild_feed_ad_block", it) }.start()
                            },
                            onFakeWalletBalanceToggle = {
                                fakeWalletBalance = it
                                Thread { ModuleConfig.putBoolean("fake_wallet_balance_enable", it) }.start()
                            },
                            onFavShowQqToggle = {
                                favShowQq = it
                                Thread { ModuleConfig.putBoolean("fav_show_qq", it) }.start()
                            },
                            onFavUnlockPreviewToggle = {
                                favUnlockPreview = it
                                Thread { ModuleConfig.putBoolean("fav_unlock_preview", it) }.start()
                            },
                            onFavAudioExportToggle = {
                                favAudioExport = it
                                Thread { ModuleConfig.putBoolean("fav_audio_export", it) }.start()
                            },
                            onFavAudioSendToggle = {
                                favAudioSend = it
                                Thread { ModuleConfig.putBoolean("fav_audio_send", it) }.start()
                            },
                            onBlockIceBreakWelcomeToggle = {
                                blockIceBreakWelcome = it
                                Thread { ModuleConfig.putBoolean("block_icebreak_welcome", it) }.start()
                                // 钩子常驻并按配置实时判断，重新进入聊天页后生效
                                if (it) Toasts.toast("已开启，重新进入聊天页生效")
                            },
                            onIceBreakConfigClick = { showIceBreakDialog = true },
                            onForceModuleToastToggle = {
                                forceModuleToast = it
                                Thread { ModuleConfig.putBoolean("force_module_toast", it) }.start()
                            },
                            onForceInputNoLimitToggle = {
                                forceInputNoLimit = it
                                Thread { ModuleConfig.putBoolean("force_input_no_limit", it) }.start()
                                // 钩子只在启动时按配置安装，开启后需重启才生效
                                if (it) Toasts.toast("已开启，重启QQ后生效")
                            },
                            onForceFullScreenBtnShowToggle = {
                                forceFullScreenBtnShow = it
                                Thread { ModuleConfig.putBoolean("force_fullscreen_btn_show", it) }.start()
                            },
                            onNativeEmotionDownloadToggle = {
                                nativeEmotionDownload = it
                                // 与「屏蔽AI/超级表情尾标」互斥：同开时尾标区域会在绑定中反复改可见性，造成消息重叠/卡顿
                                if (it && hideEmoticonTail) {
                                    hideEmoticonTail = false
                                    Thread { ModuleConfig.putBoolean("hide_emoticon_tail", false) }.start()
                                    Toasts.toast("与「屏蔽AI/超级表情尾标」互斥，已关闭「屏蔽AI/超级表情尾标」")
                                }
                                Thread { ModuleConfig.putBoolean("native_emotion_download", it) }.start()
                            },
                            onBgImageToggle = { enable ->
                                if (enable) {
                                    if (bgImageUri.isNotEmpty()) {
                                        // 已选过图：直接恢复上一次设定的背景，不再拉起相册
                                        bgImageEnabled = true
                                        Thread {
                                            ModuleConfig.putBoolean("bg_image_enabled", true)
                                        }.start()
                                    } else {
                                        launchBgImagePick()
                                    }
                                } else {
                                    bgImageEnabled = false
                                    Thread { ModuleConfig.putBoolean("bg_image_enabled", false) }.start()
                                }
                            },
                            onBgImagePickClick = {
                                launchBgImagePick()
                            },
                            onTimArkCardBypassToggle = {
                                timArkCardBypass = it
                                Thread { ModuleConfig.putBoolean("tim_ark_card_bypass", it) }.start()
                                // 钩子只在启动时按配置安装，开启后需重启才生效
                                if (it) Toasts.toast("已开启，重启QQ后生效")
                            },
                            onTimMineHideGameFarmToggle = {
                                timMineHideGameFarm = it
                                Thread { ModuleConfig.putBoolean("tim_mine_hide_game_farm", it) }.start()
                                Toasts.toast(if (it) "已开启，重新进入「我的」页生效" else "已关闭，重新进入「我的」页生效")
                            },
                            onProfileAutoLikeBackToggle = {
                                profileAutoLikeBack = it
                                Thread { ModuleConfig.putBoolean("profile_auto_like_back", it) }.start()
                            },
                            onCheckinToggle = {
                                qzoneCheckinEnabled = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_CHECKIN_ENABLED, it) }.start()
                            },
                            onCheckinDeleteAfterToggle = {
                                qzoneCheckinDeleteAfter = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_CHECKIN_DELETE_AFTER, it) }.start()
                            },
                            onCheckinImageClick = { showCheckinImageDialog = true },
                            onDailySignToggle = {
                                dailySignEnabled = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_DAILY_SIGN_ENABLED, it) }.start()
                            },
                            onBigVipCheckinToggle = {
                                bigVipCheckinEnabled = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_BIGVIP_CHECKIN_ENABLED, it) }.start()
                            },
                            onWelfareCheckinToggle = {
                                welfareCheckinEnabled = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_WELFARE_CHECKIN_ENABLED, it) }.start()
                            },
                            onFarmLoginToggle = {
                                farmLoginEnabled = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_FARM_LOGIN_ENABLED, it) }.start()
                            },
                            onLevelBoostToggle = {
                                levelBoostEnabled = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_LEVEL_BOOST_ENABLED, it) }.start()
                            },
                            onSpaceBrowseToggle = {
                                spaceBrowseEnabled = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_SPACE_BROWSE_ENABLED, it) }.start()
                            },
                            onMoodToggle = {
                                moodEnabled = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_MOOD_ENABLED, it) }.start()
                            },
                            onMoodDeleteAfterToggle = {
                                moodDeleteAfter = it
                                Thread { ModuleConfig.putBoolean(LevelBoost.SP_MOOD_DELETE_AFTER, it) }.start()
                            },
                            onMoodConfigClick = { showMoodConfigDialog = true },
                            onKeepAliveBallToggle = {
                                keepAliveBall = it
                                Thread {
                                    // 与 MCP 悬浮窗共用同一个开关，两个配置一起写并立即刷新
                                    McpWindow.setWindowEnabled(it)
                                    KeepAliveHook.refresh()
                                }.start()
                            },
                            onKeepAliveBackgroundToggle = {
                                keepAliveBackground = it
                                Thread {
                                    ModuleConfig.putBoolean(KeepAliveHook.SP_BACKGROUND, it)
                                    KeepAliveHook.refresh()
                                }.start()
                            },
                            onChatSettingEntryChange = { newValue ->
                                chatSettingEntry = newValue
                                Thread { ModuleConfig.putString("chat_setting_entry", newValue) }.start()
                            },
                            onChatSettingEntryClick = { showChatEntryDialog = true },
                            onMediaPanelToggle = { enabled ->
                                mediaPanelEnabled = enabled
                                if (enabled) {
                                    // 打开综合面板时联动打开「图片视频语音下载」，方便保存到本地图库
                                    downloadEmotion = true
                                    Thread { ModuleConfig.putBoolean("download_emotion", true) }.start()
                                }
                                Thread { ModuleConfig.putBoolean(MediaPanelLoader.KEY_ENABLED, enabled) }.start()
                            },
                            onMediaPanelEntryChange = { newValue ->
                                mediaPanelEntry = newValue
                                Thread { ModuleConfig.putString("media_panel_entry", newValue) }.start()
                            },
                            onMediaPanelEntryClick = { showMediaEntryDialog = true },
                            onDataRestoreClick = onDataRestoreClick
                        )
                    )
                    }
                    1 -> JavaPluginsPage(
                        plugins = plugins,
                        onlinePlugins = onlinePlugins,
                        isLoading = isLoading,
                        searchQuery = searchQuery,
                        errorMessage = errorMessage,
                        onRunToggle = onRunToggle,
                        onAutoLoadToggle = onAutoLoadToggle,
                        onDelete = onDelete,
                        onReload = onReload,
                        onUploadClick = onUploadClick,
                        onSearchChange = { searchQuery = it; applyOnlineFilter() },
                        onRefresh = { loadOnlinePlugins() },
                        onDownloadClick = onDownloadClick,
                        sortMode = onlineSortMode,
                        onSortChange = { onlineSortMode = it; applyOnlineFilter() },
                        onAiSuggestionClick = { aiSuggestionItem = it }
                    )
                    2 -> ColdRainScreen()
                    else -> EmptyStateView(message = "文件管理")
                }
            }
        }

        // 底部渐隐：盖住内容与玻璃导航条之间那条硬边。
        // 用背景色做三段渐变（透明度 0 → 0.72 → 1），既不会插出灰雾，
        // 又能让滚到下面的卡片自然淡出，玻璃采样到的边缘也就连续了。
        // 背景图模式跳过：此时渐变色是强制暗底色，会在导航条后面压出一条黑带。
        if (!bgImageActive) {
            Box(
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .height(GlassBackdropHost.CONTENT_BOTTOM_DP.dp + 24.dp)
                    .background(
                        Brush.verticalGradient(
                            colors = listOf(
                                colors.background.copy(alpha = 0f),
                                colors.background.copy(alpha = 0.72f),
                                colors.background
                            )
                        )
                    )
            )
        }

        // 赞助页：以顶栏赞助按钮为圆心做圆形揭示，圆形一路推到屏幕边缘；返回时反向收缩回按钮
        CircularReveal(
            visible = showProjectsPage,
            centerProvider = { sponsorBounds?.center },
        ) {
            ProjectsFullScreenPage(
                backgroundBitmap = bgImageBitmap,
                onBackClick = { showProjectsPage = false },
                onOpenUrl = { url ->
                    runCatching {
                        localContext.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse(url))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        )
                    }
                }
            )
        }

        // 弹窗区域单独用主题原始亮暗配色：不跟随自定义背景的强制暗色
        CompositionLocalProvider(LocalQEdgeColors provides dialogColors) {
        HomeCommentInputDialog(
            show = showCommentDialog,
            commentText = qzoneCommentText,
            onDismiss = { showCommentDialog = false },
            onConfirm = { text ->
                qzoneCommentText = text
                showCommentDialog = false
                Thread { ModuleConfig.putString("qzone_comment_text", text) }.start()
            }
        )

        HomeCopyArkDialog(
            show = showCopyArkDialog,
            text = copyArkText,
            color = copyArkColor,
            onDismiss = { showCopyArkDialog = false },
            onConfirm = { text, color ->
                copyArkText = text
                copyArkColor = color
                showCopyArkDialog = false
                Thread {
                    ModuleConfig.putString("copy_ark_message_text", text)
                    ModuleConfig.putInt("copy_ark_message_color", color)
                }.start()
            }
        )

        HomeMoodScheduleDialog(
            show = showMoodConfigDialog,
            initialTime = moodTime,
            initialText = moodText,
            onDismiss = { showMoodConfigDialog = false },
            onConfirm = { t, txt ->
                moodTime = t
                moodText = txt.ifEmpty { LevelBoost.getMoodText() }
                showMoodConfigDialog = false
                Thread {
                    ModuleConfig.putString(LevelBoost.SP_MOOD_TIME, t)
                    ModuleConfig.putString(LevelBoost.SP_MOOD_TEXT, txt)
                }.start()
            }
        )

        HomeCheckinImageDialog(
            show = showCheckinImageDialog,
            currentUrl = qzoneCheckinImage,
            onDismiss = { showCheckinImageDialog = false },
            onConfirm = { url ->
                qzoneCheckinImage = url
                showCheckinImageDialog = false
                Thread { ModuleConfig.putString(LevelBoost.SP_CHECKIN_IMAGE, url) }.start()
            }
        )

        HomeImageRatioDialog(
            show = showImageRatioDialog,
            width = imageRatioWidth,
            height = imageRatioHeight,
            onDismiss = { showImageRatioDialog = false },
            onConfirm = { w, h ->
                imageRatioWidth = w.toString()
                imageRatioHeight = h.toString()
                showImageRatioDialog = false
                Thread {
                    ModuleConfig.putInt("image_ratio_width", w)
                    ModuleConfig.putInt("image_ratio_height", h)
                }.start()
            }
        )

        HomeGlassBarSizeDialog(
            show = showGlassBarSizeDialog,
            height = glassBarHeight,
            sideMargin = glassBarSideMargin,
            onDismiss = { showGlassBarSizeDialog = false },
            onConfirm = { h, m ->
                glassBarHeight = h.toString()
                glassBarSideMargin = m.toString()
                showGlassBarSizeDialog = false
                Thread {
                    ModuleConfig.putInt(GlassBottomTabBar.KEY_HEIGHT_DP, h)
                    ModuleConfig.putInt(GlassBottomTabBar.KEY_SIDE_MARGIN_DP, m)
                }.start()
                Toasts.toast("已保存，重启QQ后生效")
            }
        )

        HomeAiSuggestionDialog(
            show = aiSuggestionItem != null,
            pluginName = aiSuggestionItem?.pluginName ?: "",
            suggestion = aiSuggestionItem?.aiSuggestion ?: "",
            onDismiss = { aiSuggestionItem = null }
        )
        HomeVoiceSpeedDialog(
            show = showVoiceSpeedDialog,
            current = voiceSpeedValue,
            onDismiss = { showVoiceSpeedDialog = false },
            onConfirm = { v ->
                voiceSpeedValue = v
                showVoiceSpeedDialog = false
                Thread { ModuleConfig.putString("voice_speed_value", v) }.start()
            }
        )
        HomeInputHintDialog(
            show = showInputHintDialog,
            current = inputHintText,
            onDismiss = { showInputHintDialog = false },
            onConfirm = { v ->
                inputHintText = v
                showInputHintDialog = false
                Thread { ModuleConfig.putString("input_hint_text", v) }.start()
            }
        )

        HomeRepeatModeDialog(
            show = showRepeatModeDialog,
            keepEffect = repeatKeepEffect,
            mode = repeatMsgMode,
            reverseAt = reverseRepeat,
            doubleTap = repeatDoubleTap,
            onDismiss = { showRepeatModeDialog = false },
            onConfirm = { keep, mode, reverse, doubleTap ->
                repeatKeepEffect = keep
                repeatMsgMode = mode
                reverseRepeat = reverse
                repeatDoubleTap = doubleTap
                showRepeatModeDialog = false
                Thread {
                    ModuleConfig.putBoolean("repeat_msg_keep_effect", keep)
                    ModuleConfig.putInt("repeat_msg_mode", mode)
                    ModuleConfig.putBoolean("repeat_reverse_at", reverse)
                    ModuleConfig.putBoolean("repeat_double_tap", doubleTap)
                }.start()
                Toasts.toast("已保存并生效")
            }
        )

        HomeWebJsAllowlistDialog(
            show = showWebJsAllowlistDialog,
            current = webJsAllowlistRules,
            onDismiss = { showWebJsAllowlistDialog = false },
            onConfirm = { rules ->
                webJsAllowlistRules = rules
                showWebJsAllowlistDialog = false
                Thread { ModuleConfig.putString("web_js_allowlist_rules", rules) }.start()
            }
        )

        HomeAuthSignMapDialog(
            show = showAuthSignMapDialog,
            current = authSignPkgMap,
            onDismiss = { showAuthSignMapDialog = false },
            onConfirm = { map ->
                authSignPkgMap = map
                showAuthSignMapDialog = false
                Thread { ModuleConfig.putString(QQAuthSignFix.CONFIG_KEY, map) }.start()
                Toasts.toast("已保存并生效")
            }
        )

        HomeIceBreakDialog(
            show = showIceBreakDialog,
            othersMode = iceBreakOthersMode,
            hideSelfCard = iceBreakHideSelfCard,
            onDismiss = { showIceBreakDialog = false },
            onConfirm = { mode, hideSelf ->
                iceBreakOthersMode = mode
                iceBreakHideSelfCard = hideSelf
                showIceBreakDialog = false
                Thread {
                    ModuleConfig.putString("icebreak_others_mode", mode)
                    ModuleConfig.putBoolean("icebreak_hide_self_card", hideSelf)
                }.start()
            }
        )

        HomeQLogRedirectDialog(
            show = showQLogRedirectDialog,
            current = qlogRedirectMode,
            onDismiss = { showQLogRedirectDialog = false },
            onConfirm = { m ->
                qlogRedirectMode = m
                val finalMode = m
                Thread {
                    ModuleConfig.putString("qlog_redirect_mode", finalMode)
                    QLogRedirect.invalidateModeCache()
                }.start()
            }
        )

        HomeEntrySelectDialog(
            show = showChatEntryDialog,
            title = "聊天页脚本菜单入口",
            subtitle = "选择长按聊天页哪个按钮打开脚本菜单，重新进入聊天页生效",
            options = ChatSettingLoader.ENTRY_OPTIONS,
            current = chatSettingEntry,
            onDismiss = { showChatEntryDialog = false },
            onConfirm = { v ->
                chatSettingEntry = v
                Thread { ModuleConfig.putString("chat_setting_entry", v) }.start()
            }
        )

        HomeEntrySelectDialog(
            show = showMediaEntryDialog,
            title = "综合面板入口",
            subtitle = "选择长按聊天页哪个按钮打开综合面板，需与脚本菜单入口错开，重新进入聊天页生效",
            options = MediaPanelLoader.ENTRY_OPTIONS,
            current = mediaPanelEntry,
            onDismiss = { showMediaEntryDialog = false },
            onConfirm = { v ->
                mediaPanelEntry = v
                Thread { ModuleConfig.putString("media_panel_entry", v) }.start()
            }
        )

        HomeImageSummaryDialog(
            show = showImageSummaryDialog,
            mode = imageSummaryMode,
            tips = imageSummaryTips,
            url = imageSummaryUrl,
            format = imageSummaryFormat,
            field = imageSummaryField,
            onDismiss = { showImageSummaryDialog = false },
            onConfirm = { m, tips, url, format, field ->
                imageSummaryMode = m
                imageSummaryTips = tips
                imageSummaryUrl = url
                imageSummaryFormat = format
                imageSummaryField = field
                showImageSummaryDialog = false
                Thread {
                    ModuleConfig.putString("image_summary_mode", m)
                    ModuleConfig.putString("image_summary_tips", tips)
                    ModuleConfig.putString("image_summary_url", url)
                    ModuleConfig.putString("image_summary_format", format)
                    ModuleConfig.putString("image_summary_field", field)
                }.start()
            }
        )

        HomeCreatePluginDialog(
            show = showCreateDialog,
            onDismiss = { showCreateDialog = false },
            onConfirm = { type, name, desc, author, version ->
                    onCreatePlugin(type, name, desc, author, version)
                    showCreateDialog = false
                }
        )
        }
        }
    }
}

/**
 * 圆形揭示过渡：以 [centerProvider] 返回的点为圆心，半径从 0 扩散到刚好覆盖全屏；
 * 收起时半径反向收缩回 0。用于新页面从顶栏按钮处「画圆」推出的进/出场。
 */
@Composable
private fun CircularReveal(
    visible: Boolean,
    centerProvider: () -> Offset?,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    // 收起动画必须走完才能从组合里移除，否则圆形还没收缩回去页面就整块消失了
    var present by remember { mutableStateOf(false) }
    val progress = remember { Animatable(0f) }
    LaunchedEffect(visible) {
        if (visible) {
            present = true
            progress.animateTo(1f, tween(durationMillis = 360))
        } else {
            progress.animateTo(0f, tween(durationMillis = 300))
            present = false
        }
    }
    if (!present) return

    Box(
        modifier = modifier
            .fillMaxSize()
            .drawWithContent {
                val center = centerProvider() ?: Offset(size.width, 0f)
                // 半径取圆心到最远角的距离，进度到 1 时四个角都被盖住
                val maxRadius = hypot(
                    max(center.x, size.width - center.x),
                    max(center.y, size.height - center.y)
                )
                val radius = maxRadius * progress.value
                if (radius > 0f) {
                    clipPath(Path().apply { addOval(Rect(center, radius)) }) {
                        this@drawWithContent.drawContent()
                    }
                }
            }
    ) {
        content()
    }
}

/**
 * 顶栏下推面板的统一进出场：从标题栏下方滑出并向下展开，
 * 收起时反向回收，避免默认 AnimatedVisibility 的生硬淡入淡出。
 */
@Composable
private fun TopPanel(
    visible: Boolean,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(animationSpec = tween(180)) +
            expandVertically(
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 900f),
                expandFrom = Alignment.Top
            ) +
            slideInVertically(
                animationSpec = spring(dampingRatio = 0.72f, stiffness = 900f),
                initialOffsetY = { -it / 6 }
            ),
        exit = fadeOut(animationSpec = tween(120)) +
            shrinkVertically(
                animationSpec = spring(dampingRatio = 0.9f, stiffness = 1000f),
                shrinkTowards = Alignment.Top
            )
    ) {
        Box(modifier = Modifier.fillMaxWidth()) { content() }
    }
}
