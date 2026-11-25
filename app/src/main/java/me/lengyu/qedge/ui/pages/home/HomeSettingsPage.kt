package me.lengyu.qedge.ui.pages.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.hook.item.HideQmateTitleIcon
import me.lengyu.qedge.hook.item.HideAioPet
import me.lengyu.qedge.ui.components.atoms.ActionButton
import me.lengyu.qedge.ui.components.molecules.AnimatedListItem
import me.lengyu.qedge.ui.components.molecules.EmptyStateView
import me.lengyu.qedge.ui.components.molecules.QEdgeTopBar
import me.lengyu.qedge.R
import me.lengyu.qedge.ui.components.molecules.TabItem
import me.lengyu.qedge.ui.pages.coldrain.ColdRainScreen
import me.lengyu.qedge.ui.core.theme.AccentBlue
import me.lengyu.qedge.ui.core.theme.AccentGreen
import me.lengyu.qedge.ui.core.theme.Dimens
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.ui.widget.glass.GlassBackdropHost
import me.lengyu.qedge.ui.pages.home.HomeCommentInputDialog
import me.lengyu.qedge.ui.pages.home.HomeCreatePluginDialog
import me.lengyu.qedge.ui.pages.home.HomeImageSummaryDialog
import me.lengyu.qedge.ui.pages.home.HomeImageRatioDialog
import me.lengyu.qedge.ui.pages.home.HomeVoiceSpeedDialog
import me.lengyu.qedge.ui.pages.home.HomeQLogRedirectDialog
import me.lengyu.qedge.ui.pages.home.HomeMoodScheduleDialog
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.hook.item.ProtoBufferInterceptor
import me.lengyu.qedge.utils.dexkit.DexKitCache
import me.lengyu.qedge.utils.dexkit.DexKitFinder
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.plugin.view.ChatSettingLoader
import me.lengyu.qedge.plugin.view.MediaPanelLoader
import me.lengyu.qedge.hook.item.LevelBoost
import me.lengyu.qedge.hook.item.KeepAliveHook
import me.lengyu.qedge.hook.item.QLogRedirect
import me.lengyu.qedge.hook.UserData
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Box as ComposeBox
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.CircularProgressIndicator
import android.content.ActivityNotFoundException
import android.content.Intent
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import android.net.Uri
import android.os.Environment
import androidx.compose.runtime.rememberCoroutineScope
import me.lengyu.qedge.utils.ZipUtil

@Composable
internal fun HomePage(
    state: HomePageState,
    callbacks: HomePageCallbacks
) {
    val colors = QEdgeTheme.colors
    // 搜索态：非空即按关键词过滤卡片与功能行，卡片强制展开
    val searchQuery = LocalHomeSearchQuery.current
    val searching = searchQuery.isNotBlank()
    // 手风琴：当前展开的卡片 key，null 表示全部收起
    var expandedCard by remember { mutableStateOf<String?>(null) }
    val toggleCard: (String) -> Unit = { key ->
        expandedCard = if (expandedCard == key) null else key
    }

    // 用 LazyColumn 替代 Column(verticalScroll)：首帧只组合可见的卡片，
    // 屏幕外的卡片滚动到才构建，避免首次进入时一次性布局全部卡片导致的卡顿。
    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        contentPadding = PaddingValues(bottom = GlassBackdropHost.CONTENT_BOTTOM_DP.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (searching && !anyCardVisibleForSearch(searchQuery)) {
            item(key = "empty_search") {
                Box(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 48.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("没有找到相关功能", fontSize = 15.sp, color = colors.textSecondary)
                }
            }
        }

        item(key = "hangup") {
            if (!isCardVisibleForSearch(searchQuery, "hangup")) return@item
            HangupEntryCard()
        }

        item(key = "card_qzone") {
        if (!isCardVisibleForSearch(searchQuery, "card_qzone")) return@item
        val expanded = searching || expandedCard == "card_qzone"
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_qzone")) {
        HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                CardHeader(
                    title = HomeRowText.CARD_QZONE,
                    expanded = expanded,
                    onClick = { toggleCard("card_qzone") }
                )

                CollapsibleContent(expanded) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                    Spacer(modifier = Modifier.height(16.dp))

                    SettingSwitchItem(
                        title = HomeRowText.QZONE_AUTO_LIKE,
                        checked = state.qzoneAutoLike,
                        onCheckedChange = callbacks.onLikeToggle
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.QZONE_AUTO_COMMENT,
                        subtitle = state.commentText,
                        checked = state.qzoneAutoComment,
                        onCheckedChange = callbacks.onCommentToggle,
                        onClick = callbacks.onCommentTextClick
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.MOOD_SCHEDULE,
                        subtitle = run {
                            val preview = if (state.moodText.length > 18) state.moodText.take(18) + "…" else state.moodText
                            "${state.moodTime} · $preview"
                        },
                        checked = state.moodEnabled,
                        onCheckedChange = callbacks.onMoodToggle,
                        onClick = callbacks.onMoodConfigClick
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.MOOD_DELETE_AFTER,
                        checked = state.moodDeleteAfter,
                        onCheckedChange = callbacks.onMoodDeleteAfterToggle
                    )
                }
            }
        }
        }
        }

        item(key = "card_chat") {
        if (!isCardVisibleForSearch(searchQuery, "card_chat")) return@item
        val expanded = searching || expandedCard == "card_chat"
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_chat")) {
        HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                CardHeader(
                    title = HomeRowText.CARD_CHAT,
                    expanded = expanded,
                    onClick = { toggleCard("card_chat") }
                )

                CollapsibleContent(expanded) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                    Spacer(modifier = Modifier.height(16.dp))

                    SettingSwitchItem(
                        title = HomeRowText.FLASH_PIC_BYPASS,
                        checked = state.flashPicBypass,
                        onCheckedChange = callbacks.onFlashPicToggle
                    )

                SettingGap(12)

                // 与 DownloadEmotion / 媒体面板保持同源，避免硬编码路径漂移
                val emotionSavePath = remember { QQCurrentEnv.getMediaPath() + "QEdge/" }
                val copyCtx = androidx.compose.ui.platform.LocalContext.current

                SettingSwitchItem(
                    title = HomeRowText.EMOTION_DOWNLOAD,
                    subtitle = "保存至 " + emotionSavePath + "，点击复制",
                    checked = state.downloadEmotion,
                    onCheckedChange = callbacks.onDownloadEmotionToggle,
                    onClick = {
                        try {
                            val cm =
                                copyCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("path", emotionSavePath))
                            android.widget.Toast.makeText(copyCtx, "已复制保存路径", android.widget.Toast.LENGTH_SHORT).show()
                        } catch (e: Exception) {
                            LogUtils.e("HomeScreen", "copy save path error: ${e.message}")
                        }
                    }
                )

                if (HostInfo.isQQ) {
                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.NATIVE_EMOTION_DOWNLOAD,
                        checked = state.nativeEmotionDownload,
                        onCheckedChange = callbacks.onNativeEmotionDownloadToggle
                    )
                }

                if (HostInfo.isQQ) {
                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.VIDEO_TO_BUBBLE,
                        checked = state.videoToBubble,
                        onCheckedChange = callbacks.onVideoToBubbleToggle
                    )
                }

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.ANTI_POKE_DELAY,
                    checked = state.antiPokeDelay,
                    onCheckedChange = callbacks.onAntiPokeDelayToggle
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.PREVENT_RECALL,
                    checked = state.preventRecall,
                    onCheckedChange = callbacks.onPreventRecallToggle
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.MULTI_SELECT_RECALL,
                    checked = state.multiSelectRecall,
                    onCheckedChange = callbacks.onMultiSelectRecallToggle
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.COPY_ARK_MESSAGE,
                    checked = state.copyArkMessage,
                    onCheckedChange = callbacks.onCopyArkMessageToggle
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.LONG_CLICK_SEND_CARD,
                    checked = state.longClickSendCard,
                    onCheckedChange = callbacks.onLongClickSendCardToggle
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.REPEAT_MSG,
                    subtitle = if (state.repeatMsgIcon.isNotEmpty())
                        "已自定义按钮图标，点击更换（打开后不选图则恢复默认）"
                    else
                        "点击复读，长按可复制链接、查看原始消息 · 点击此行自定义按钮图标",
                    checked = state.repeatMsg,
                    onCheckedChange = callbacks.onRepeatMsgToggle,
                    onClick = callbacks.onRepeatMsgIconClick
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.EMOTION_AI_TAG,
                    checked = state.emotionAiTag,
                    onCheckedChange = callbacks.onEmotionAiTagToggle
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.IMAGE_RATIO,
                    subtitle = run {
                        val w = state.imageRatioWidth.toIntOrNull() ?: 0
                        val h = state.imageRatioHeight.toIntOrNull() ?: 0
                        if (w > 0 && h > 0) "宽 ${w}px × 高 ${h}px，点击修改" else "未设置宽高，点击配置"
                    },
                    checked = state.imageRatioEnabled,
                    onCheckedChange = callbacks.onImageRatioToggle,
                    onClick = callbacks.onImageRatioConfigClick
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.VOICE_SPEED,
                    subtitle = run {
                        val v = state.voiceSpeedValue.toFloatOrNull() ?: 1.5f
                        "播放倍速 $v x，点击修改"
                    },
                    checked = state.voiceSpeedEnabled,
                    onCheckedChange = callbacks.onVoiceSpeedToggle,
                    onClick = callbacks.onVoiceSpeedConfigClick
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.FORCE_SPEAKER,
                    checked = state.forceSpeakerEnabled,
                    onCheckedChange = callbacks.onForceSpeakerToggle
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.IMAGE_SUMMARY,
                    subtitle = run {
                        val modeDesc = if (state.imageSummaryMode == "http") {
                            if (state.imageSummaryFormat == "json") "接口返回(JSON)" else "接口返回(文本)"
                        } else "随机文案"
                        val preview = if (state.imageSummaryMode == "http") {
                            if (state.imageSummaryUrl.isNotEmpty()) state.imageSummaryUrl else "未设置接口"
                        } else {
                            if (state.imageSummaryTips.isNotEmpty()) state.imageSummaryTips.take(18) + "…" else "未设置文案"
                        }
                        "$modeDesc · $preview"
                    },
                    checked = state.imageSummaryEnabled,
                    onCheckedChange = callbacks.onImageSummaryToggle,
                    onClick = callbacks.onImageSummaryConfigClick
                )

                if (HostInfo.isTIM) {
                    SettingGap(12)
                    SettingSwitchItem(
                        title = HomeRowText.TIM_ARK_CARD_BYPASS,
                        checked = state.timArkCardBypass,
                        onCheckedChange = callbacks.onTimArkCardBypassToggle
                    )
                }

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.FORCE_INPUT_NO_LIMIT,
                    checked = state.forceInputNoLimit,
                    onCheckedChange = callbacks.onForceInputNoLimitToggle
                )

                SettingGap(4)

                SettingSwitchItem(
                    title = HomeRowText.FORCE_FULLSCREEN_BTN,
                    checked = state.forceFullScreenBtnShow,
                    onCheckedChange = callbacks.onForceFullScreenBtnShowToggle
                )
                }
            }
        }
        }
        }

        item(key = "card_profile") {
        if (!isCardVisibleForSearch(searchQuery, "card_profile")) return@item
        val expanded = searching || expandedCard == "card_profile"
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_profile")) {
        HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                CardHeader(
                    title = HomeRowText.CARD_PROFILE,
                    expanded = expanded,
                    onClick = { toggleCard("card_profile") }
                )

                CollapsibleContent(expanded) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                    Spacer(modifier = Modifier.height(16.dp))

                    SettingSwitchItem(
                        title = HomeRowText.TRANSPARENT_AVATAR,
                        checked = state.transparentAvatar,
                        onCheckedChange = callbacks.onTransparentAvatarToggle
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.PROFILE_AUTO_LIKE_BACK,
                        checked = state.profileAutoLikeBack,
                        onCheckedChange = callbacks.onProfileAutoLikeBackToggle
                    )
                }
            }
        }
        }
        }

        item(key = "card_level") {
        if (!isCardVisibleForSearch(searchQuery, "card_level")) return@item
        val expanded = searching || expandedCard == "card_level"
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_level")) {
        HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                CardHeader(
                    title = HomeRowText.CARD_LEVEL,
                    expanded = expanded,
                    onClick = { toggleCard("card_level") }
                )

                CollapsibleContent(expanded) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                    Spacer(modifier = Modifier.height(16.dp))

                    SettingSwitchItem(
                        title = HomeRowText.QZONE_CHECKIN,
                        checked = state.qzoneCheckinEnabled,
                        onCheckedChange = callbacks.onCheckinToggle
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.CHECKIN_DELETE_AFTER,
                        checked = state.qzoneCheckinDeleteAfter,
                        onCheckedChange = callbacks.onCheckinDeleteAfterToggle
                    )

                    SettingGap(12)

                    SettingClickItem(
                        title = HomeRowText.CHECKIN_IMAGE,
                        subtitle = state.qzoneCheckinImage.ifEmpty { "默认图片，点击自定义" },
                        onClick = callbacks.onCheckinImageClick
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.DAILY_SIGN,
                        checked = state.dailySignEnabled,
                        onCheckedChange = callbacks.onDailySignToggle
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.BIG_VIP_CHECKIN,
                        checked = state.bigVipCheckinEnabled,
                        onCheckedChange = callbacks.onBigVipCheckinToggle
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.AUTO_ADD_FRIEND,
                        checked = state.levelBoostEnabled,
                        onCheckedChange = callbacks.onLevelBoostToggle
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.SPACE_BROWSE,
                        checked = state.spaceBrowseEnabled,
                        onCheckedChange = callbacks.onSpaceBrowseToggle
                    )
                }
            }
        }
        }
        }

        item(key = "card_keepalive") {
        if (!isCardVisibleForSearch(searchQuery, "card_keepalive")) return@item
        val expanded = searching || expandedCard == "card_keepalive"
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_keepalive")) {
        HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                CardHeader(
                    title = HomeRowText.CARD_KEEPALIVE,
                    expanded = expanded,
                    onClick = { toggleCard("card_keepalive") }
                )

                CollapsibleContent(expanded) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                    Spacer(modifier = Modifier.height(16.dp))

                    SettingSwitchItem(
                        title = HomeRowText.KEEP_ALIVE_PIXEL,
                        checked = state.keepAlivePixel,
                        onCheckedChange = callbacks.onKeepAlivePixelToggle
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.KEEP_ALIVE_FOREGROUND,
                        checked = state.keepAliveForeground,
                        onCheckedChange = callbacks.onKeepAliveForegroundToggle
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.KEEP_ALIVE_BACKGROUND,
                        checked = state.keepAliveBackground,
                        onCheckedChange = callbacks.onKeepAliveBackgroundToggle
                    )
                }
            }
        }
        }
        }

        item(key = "card_purify") {
        if (!isCardVisibleForSearch(searchQuery, "card_purify")) return@item
        val expanded = searching || expandedCard == "card_purify"
        val qmateTitleIconSupported = remember { HideQmateTitleIcon.isSupported() }
        val aioPetSupported = remember { HideAioPet.isSupported() }
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_purify")) {
        HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                CardHeader(
                    title = HomeRowText.CARD_PURIFY,
                    expanded = expanded,
                    onClick = { toggleCard("card_purify") }
                )

                CollapsibleContent(expanded) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                    Spacer(modifier = Modifier.height(16.dp))

                    SettingSwitchItem(
                        title = HomeRowText.DISABLE_AI_AVATAR,
                        checked = state.disableAIAvatar,
                        onCheckedChange = callbacks.onDisableAIAvatarToggle
                    )

                    // 虚拟形象页签是 QQ 专属，TIM 没有该项
                    if (HostInfo.isQQ) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.HIDE_VIRTUAL_AVATAR,
                            checked = state.hideVirtualAvatar,
                            onCheckedChange = callbacks.onHideVirtualAvatarToggle
                        )
                    }

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.HIDE_SUPER_EMOTION,
                        checked = state.hideSuperEmotion,
                        onCheckedChange = callbacks.onHideSuperEmotionToggle
                    )

                    // 合养秋秋人 / 装扮提示 / Q宠 都是 QQ 专属，TIM 没有这些功能
                    if (HostInfo.isQQ) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.HIDE_QMATE_TITLE_ICON,
                            subtitle = if (qmateTitleIconSupported) null else "仅支持 QQ 9.3.30 及以上",
                            checked = state.hideQmateTitleIcon && qmateTitleIconSupported,
                            onCheckedChange = callbacks.onHideQmateTitleIconToggle,
                            enabled = qmateTitleIconSupported,
                            unsupportedText = if (qmateTitleIconSupported) null else "不支持"
                        )

                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.HIDE_DRESS_BEANCURD,
                            checked = state.hideDressBeancurd,
                            onCheckedChange = callbacks.onHideDressBeancurdToggle
                        )

                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.HIDE_AIO_PET,
                            subtitle = if (aioPetSupported) null else "仅支持 QQ 9.3.30 及以上",
                            checked = state.hideAioPet && aioPetSupported,
                            onCheckedChange = callbacks.onHideAioPetToggle,
                            enabled = aioPetSupported,
                            unsupportedText = if (aioPetSupported) null else "不支持"
                        )
                    }

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.APK1_AS_APK,
                        checked = state.apk1AsApk,
                        onCheckedChange = callbacks.onApk1AsApkToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.REMOVE_ADS,
                        checked = state.removeAds,
                        onCheckedChange = callbacks.onRemoveAdsToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.REMOVE_LINK_INFO,
                        checked = state.removeLinkInfo,
                        onCheckedChange = callbacks.onRemoveLinkInfoToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.DISABLE_AIO_LEFT_SWIPE,
                        checked = state.disableAioLeftSwipe,
                        onCheckedChange = callbacks.onDisableAioLeftSwipeToggle
                    )

                    // 首页下拉小程序是 QQ 专属，TIM 没有小程序面板
                    if (HostInfo.isQQ) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.DISABLE_HOME_PULL_DOWN,
                            checked = state.disableHomePullDown,
                            onCheckedChange = callbacks.onDisableHomePullDownToggle
                        )

                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.GLASS_BOTTOM_TAB_BAR,
                            subtitle = "高 ${state.glassBarHeight}dp · 左右留白 ${state.glassBarSideMargin}dp，点击调节尺寸",
                            checked = state.glassBottomTabBar,
                            onCheckedChange = callbacks.onGlassBottomTabBarToggle,
                            onClick = callbacks.onGlassBottomTabBarConfigClick
                        )
                    }
                }
            }
        }
        }
        }

        item(key = "card_system") {
        if (!isCardVisibleForSearch(searchQuery, "card_system")) return@item
        val expanded = searching || expandedCard == "card_system"
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_system")) {
        HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                CardHeader(
                    title = HomeRowText.CARD_SYSTEM,
                    expanded = expanded,
                    onClick = { toggleCard("card_system") }
                )

                CollapsibleContent(expanded) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                    Spacer(modifier = Modifier.height(16.dp))

                    SettingSwitchItem(
                        title = HomeRowText.ANTI_QFIX_PATCH,
                        checked = state.antiQfixPatch,
                        onCheckedChange = callbacks.onAntiQfixPatchToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.ANTI_REPORT,
                        checked = state.antiReport,
                        onCheckedChange = callbacks.onAntiReportToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.FORCE_VIP,
                        checked = state.forceVip,
                        onCheckedChange = callbacks.onForceVipToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.REMOVE_RISK_WEBPAGE,
                        checked = state.removeRiskWebpage,
                        onCheckedChange = callbacks.onRemoveRiskWebpageToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.DISABLE_WEB_SECURITY_CHECK,
                        checked = state.disableWebSecurityCheck,
                        onCheckedChange = callbacks.onDisableWebSecurityCheckToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.WEB_JS_ALLOWLIST,
                        subtitle = run {
                            val count = state.webJsAllowlistRules.split(',').count { it.isNotBlank() }
                            if (count > 0) "已放行 $count 个域名，点击修改" else "放行后可让该域名获得*.qq.com的JSBridge权限,可以调用QQ内部接口。未配置域名，点击添加"
                        },
                        checked = state.webJsAllowlistEnabled,
                        onCheckedChange = callbacks.onWebJsAllowlistToggle,
                        onClick = callbacks.onWebJsAllowlistConfigClick
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.DISABLE_SEC_CHECK,
                        checked = state.disableSecCheck,
                        onCheckedChange = callbacks.onDisableSecCheckToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.REMOVE_QRCODE_CHECK,
                        checked = state.removeQrCodeCheck,
                        onCheckedChange = callbacks.onRemoveQrCodeCheckToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.SKIP_SCAN_WAIT,
                        checked = state.skipScanWaitTime,
                        onCheckedChange = callbacks.onSkipScanWaitTimeToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.SPLIT_SCREEN_SCAN,
                        checked = state.splitScreenScan,
                        onCheckedChange = callbacks.onSplitScreenScanToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.BYPASS_PROFILE_BAN,
                        checked = state.bypassProfileBan,
                        onCheckedChange = callbacks.onBypassProfileBanToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.QLOG_REDIRECT,
                        subtitle = when (state.qlogRedirectMode) {
                            QLogRedirect.MODE_MUTE -> "纯拦截模式：QQ日志被直接丢弃，不写入本地文件，点击选择模式"
                            QLogRedirect.MODE_REDIRECT -> "重定向模式：QQ日志写入 QEdge/log/QLog/，点击选择模式"
                            else -> "未开启拦截，QQ日志正常输出，点击选择模式"
                        },
                        checked = state.qlogRedirectMode != QLogRedirect.MODE_OFF,
                        onCheckedChange = callbacks.onQLogRedirectToggle,
                        onClick = callbacks.onQLogRedirectModeClick
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.FORCE_MODULE_TOAST,
                        checked = state.forceModuleToast,
                        onCheckedChange = callbacks.onForceModuleToastToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.BG_IMAGE,
                        subtitle = when {
                            state.bgImageEnabled && state.bgImageUri.isNotEmpty() ->
                                "已选图片作为首页背景，点击重新选择"
                            state.bgImageUri.isNotEmpty() ->
                                "未开启，当前使用默认明暗主题，点击选择图片"
                            else ->
                                "开启后跳转相册选图作为背景，未选图时使用默认明暗主题"
                        },
                        checked = state.bgImageEnabled && state.bgImageUri.isNotEmpty(),
                        onCheckedChange = callbacks.onBgImageToggle,
                        onClick = callbacks.onBgImagePickClick
                    )

                    SettingGap(4)
                }
            }
        }
        }
        }

        item(key = "card_module_config") {
        if (!isCardVisibleForSearch(searchQuery, "card_module_config")) return@item
        val expanded = searching || expandedCard == "card_module_config"
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_module_config")) {
            ModuleConfigCard(
                expanded = expanded,
                onToggle = { toggleCard("card_module_config") },
                state = state,
                callbacks = callbacks
            )
        }
        }

        item(key = "card_quick_actions") {
            if (!isCardVisibleForSearch(searchQuery, "card_quick_actions")) return@item
            val expanded = searching || expandedCard == "card_quick_actions"
            CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_quick_actions")) {
                QuickActionsCard(
                    expanded = expanded,
                    onToggle = { toggleCard("card_quick_actions") }
                )
            }
        }
    }
}

/**
 * 打开 mqqapi 链接。
 *
 * 不走 QRoute.api(IJumpApi)：部分 QQ 版本 base.apk 里的 QRoute 没有静态 api(Class)，
 * 直接调用会抛 NoSuchMethodError。这里改为交给 QQ 自己的 JumpActivity 解析 mqqapi，
 * 效果与外部应用点 scheme 链接一致。
 */
private fun jumpQQUrl(url: String) {
    val activity = QQCurrentEnv.getActivity() ?: throw IllegalStateException("当前不在 QQ 界面")
    val uri = Uri.parse(url)
    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        setClassName(activity.packageName, "com.tencent.mobileqq.activity.JumpActivity")
    }
    try {
        activity.startActivity(intent)
    } catch (e: ActivityNotFoundException) {
        // 极少数版本没有该 Activity，退化为让系统按 scheme 自行匹配
        LogUtils.e("QuickActions", "JumpActivity not found, fallback to scheme intent")
        activity.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(activity.packageName))
    }
}

/**
 * 快捷功能卡片：常用操作的入口集合（打开群主页、打开用户主页）。
 */
@Composable
private fun QuickActionsCard(expanded: Boolean, onToggle: () -> Unit) {
    val colors = QEdgeTheme.colors
    var showJoinGroup by remember { mutableStateOf(false) }
    var showUserProfile by remember { mutableStateOf(false) }
    var protoCapture by remember {
        mutableStateOf(ModuleConfig.getBoolean(ProtoBufferInterceptor.KEY_ENABLE, false))
    }
    var protoFilter by remember {
        mutableStateOf(
            ModuleConfig.getString(ProtoBufferInterceptor.KEY_FILTER, ProtoBufferInterceptor.DEFAULT_FILTER)
        )
    }
    var showProtoFilter by remember { mutableStateOf(false) }
    val protoFilterCount = remember(protoFilter) {
        protoFilter.split(',', '\n', ';', ' ').count { it.isNotBlank() }
    }

    HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp)) {
            CardHeader(
                title = HomeRowText.CARD_QUICK_ACTIONS,
                expanded = expanded,
                onClick = onToggle
            )
            CollapsibleContent(expanded) {
                Spacer(Modifier.height(16.dp))
                HorizontalDivider(color = colors.textSecondary.copy(alpha = 0.08f))
                Spacer(Modifier.height(16.dp))
                SettingClickItem(
                    title = HomeRowText.FORCE_OPEN_GROUP,
                    subtitle = "输入群号，直接打开该群的主页",
                    onClick = { showJoinGroup = true }
                )
                SettingGap(12)
                SettingClickItem(
                    title = HomeRowText.FORCE_OPEN_PROFILE,
                    subtitle = "输入 QQ 号，直接打开该用户的主页",
                    onClick = { showUserProfile = true }
                )
                SettingGap(12)
                // 日志输出目录：写清楚绝对路径，用户可直接复制后用文件管理器/电脑查找
                val pbLogPath = remember { QQCurrentEnv.getHostPath() + "QEdge/log/ProtoBuffer/" }
                val pbCtx = androidx.compose.ui.platform.LocalContext.current
                SettingSwitchItem(
                    title = HomeRowText.PROTO_BUFFER_CAPTURE,
                    subtitle = "拦截 QQ 收发的 WupBuffer 并解析为 JSON，输出目录 $pbLogPath，点击复制",
                    checked = protoCapture,
                    onCheckedChange = { enabled ->
                        protoCapture = enabled
                        ModuleConfig.putBoolean(ProtoBufferInterceptor.KEY_ENABLE, enabled)
                        Toasts.toast(if (enabled) "包体拦截已开启" else "包体拦截已关闭")
                    },
                    onClick = {
                        try {
                            val cm = pbCtx.getSystemService(android.content.Context.CLIPBOARD_SERVICE)
                                as android.content.ClipboardManager
                            cm.setPrimaryClip(android.content.ClipData.newPlainText("path", pbLogPath))
                            Toasts.toast("已复制日志目录")
                        } catch (e: Exception) {
                            LogUtils.e("QuickActions", "copy proto buffer path error: ${e.message}")
                        }
                    }
                )
                SettingGap(12)
                SettingClickItem(
                    title = HomeRowText.PROTO_BUFFER_FILTER,
                    subtitle = "当前 $protoFilterCount 条，点击编辑不解析的噪音 serviceCmd",
                    onClick = { showProtoFilter = true }
                )
            }
        }
    }

    HomeUinInputDialog(
        show = showJoinGroup,
        title = "强制打开群主页",
        subtitle = "输入群号，确认后直接打开该群的主页",
        label = "群号",
        placeholder = "请输入群号",
        onDismiss = { showJoinGroup = false },
        onConfirm = { groupUin ->
            val url = "mqqapi://card/show_pslcard?src_type=internal&version=1" +
                "&uin=$groupUin&card_type=group"
            runCatching { jumpQQUrl(url) }
                .onFailure { Toasts.toast("打开群主页失败：" + (it.message ?: "未知错误")) }
        }
    )

    HomeUinInputDialog(
        show = showUserProfile,
        title = "强制打开主页",
        subtitle = "输入 QQ 号，确认后直接打开该用户的主页",
        label = "QQ 号",
        placeholder = "请输入 QQ 号",
        onDismiss = { showUserProfile = false },
        onConfirm = { uin ->
            val url = "mqqapi://card/show_pslcard?src_type=internal" +
                "&source=sharecard&version=1&uin=$uin"
            runCatching { jumpQQUrl(url) }
                .onFailure { Toasts.toast("打开主页失败：" + (it.message ?: "未知错误")) }
        }
    )

    HomeWebJsAllowlistDialog(
        show = showProtoFilter,
        current = protoFilter,
        title = "包体拦截过滤列表",
        subtitle = "这些 serviceCmd 的收发包不解析内容，只记长度摘要到 to_filtered.log / from_filtered.log；" +
            "每行一个，也可用英文逗号分隔；留空表示全部解析",
        placeholder = "例如：TianShu.GetAds,CliLogSvc.UploadReq",
        onDismiss = { showProtoFilter = false },
        onConfirm = { value ->
            protoFilter = value
            ModuleConfig.putString(ProtoBufferInterceptor.KEY_FILTER, value)
            showProtoFilter = false
            Toasts.toast("过滤列表已保存")
        }
    )
}

/** 备份时跳过的 QEdge 根目录子文件夹：缓存、日志、临时文件、媒体文件 */
private val BACKUP_EXCLUDED_DIRS = setOf("cache", "log", "temp", "media")

/**
 * 把模块数据目录（宿主外部数据目录下的 QEdge/）整体压缩为 zip，
 * 存到 Documents/QQ/ 下，返回生成的压缩包绝对路径。
 */
private fun backupModuleData(): String {
    val source = File(QQCurrentEnv.getHostPath() + "QEdge/")
    if (!source.isDirectory) throw IllegalStateException("没有找到模块数据目录")
    val targetDir = File(
        Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
        "QQ"
    )
    if (!targetDir.exists() && !targetDir.mkdirs()) {
        throw IllegalStateException("创建备份目录失败")
    }
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val target = File(targetDir, "QEdge_backup_$stamp.zip")
    ZipUtil.fileToZip(source.absolutePath, target.absolutePath, BACKUP_EXCLUDED_DIRS)
    return target.absolutePath
}

/**
 * 模块配置卡片：展示 DexKit 缓存缺失情况（缺的标红），并提供「重建缓存」「数据备份」按钮。
 * 样式全部走 QEdgeTheme.colors，自动适配明暗主题与自定义背景图模式。
 */
@Composable
private fun ModuleConfigCard(
    expanded: Boolean,
    onToggle: () -> Unit,
    state: HomePageState,
    callbacks: HomePageCallbacks
) {
    val colors = QEdgeTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current

    var expectedCount by remember { mutableIntStateOf(-1) }
    var missingKeys by remember { mutableStateOf<List<String>>(emptyList()) }
    var rebuilding by remember { mutableStateOf(false) }
    var refreshTick by remember { mutableIntStateOf(0) }
    var backingUp by remember { mutableStateOf(false) }
    val backupScope = rememberCoroutineScope()

    // 仅在展开时扫描缓存状态：expectedKeys 要读 HookRegistry 并构建查询，放 IO 线程
    LaunchedEffect(expanded, refreshTick) {
        if (!expanded) return@LaunchedEffect
        val status = withContext(Dispatchers.IO) {
            val keys = DexKitCache.expectedKeys()
            keys.size to keys.filter { DexKitCache.getDescriptor(it) == null }
        }
        expectedCount = status.first
        missingKeys = status.second
    }

    val summary = if (expectedCount < 0) "读取中…" else "${expectedCount - missingKeys.size} / $expectedCount 已就绪"
    val summaryColor = when {
        expectedCount < 0 -> colors.textSecondary
        missingKeys.isEmpty() -> colors.accentGreen
        else -> colors.accentRed
    }

    HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(20.dp)) {
            CardHeader(
                title = HomeRowText.CARD_MODULE_CONFIG,
                expanded = expanded,
                onClick = onToggle
            )

            CollapsibleContent(expanded) {
                Spacer(modifier = Modifier.height(16.dp))
                HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                Spacer(modifier = Modifier.height(16.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("DexKit 缓存", fontSize = 16.sp, color = colors.textPrimary)
                    Spacer(modifier = Modifier.width(8.dp))
                    Text(
                        summary,
                        fontSize = 12.sp,
                        color = summaryColor,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1f)
                    )
                }

                SettingGap(6)

                if (expectedCount < 0) {
                    // 状态读取中，标题右侧已提示，这里不再重复
                } else if (missingKeys.isEmpty()) {
                    Text(
                        "缓存完整，未发现缺失方法",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                } else {
                    // 缺失项逐条列出并标红，key 形如「任务名->查询名」
                    missingKeys.forEach { key ->
                        Text(
                            "缺失 · $key",
                            fontSize = 12.sp,
                            color = colors.accentRed,
                            modifier = Modifier.padding(vertical = 2.dp)
                        )
                    }
                }

                SettingGap(12)

                SettingClickItem(
                    title = HomeRowText.REBUILD_DEXKIT_CACHE,
                    subtitle = if (rebuilding) "正在重新查找，请稍候…"
                    else "清除缓存并重新扫描，完成后重启 QQ 生效",
                    enabled = !rebuilding,
                    onClick = {
                        val started = DexKitFinder.refind(context) {
                            rebuilding = false
                            refreshTick++
                            Toasts.toast("DexKit 缓存已重建，重启QQ后生效")
                        }
                        if (started) rebuilding = true
                    }
                )

                SettingGap(12)

                SettingClickItem(
                    title = HomeRowText.DATA_BACKUP,
                    subtitle = if (backingUp) "正在打包数据，请稍候…"
                    else "把模块数据目录打包成 zip 保存到 Documents/QQ/",
                    enabled = !backingUp,
                    onClick = {
                        if (backingUp) return@SettingClickItem
                        backingUp = true
                        backupScope.launch(Dispatchers.IO) {
                            try {
                                val zip = backupModuleData()
                                Toasts.toast("备份成功：$zip")
                            } catch (e: Throwable) {
                                LogUtils.e("ModuleConfigCard", "backup failed: " + e.message)
                                Toasts.toast("备份失败：" + (e.message ?: "未知错误"))
                            } finally {
                                withContext(Dispatchers.Main) { backingUp = false }
                            }
                        }
                    }
                )

                SettingGap(20)
                SettingGroupDivider()
                SettingGap(16)

                val scriptEntryLabel = ChatSettingLoader.ENTRY_OPTIONS[state.chatSettingEntry] ?: state.chatSettingEntry
                SettingClickItem(
                    title = HomeRowText.CHAT_SCRIPT_ENTRY,
                    subtitle = "当前「$scriptEntryLabel」· 长按聊天页对应按钮打开脚本菜单（重启QQ生效），点击更改",
                    onClick = callbacks.onChatSettingEntryClick
                )

                SettingGap(20)
                SettingGroupDivider()
                SettingGap(16)

                SettingSwitchItem(
                    title = HomeRowText.MEDIA_PANEL,
                    checked = state.mediaPanelEnabled,
                    onCheckedChange = callbacks.onMediaPanelToggle
                )
                SettingGap(12)
                // 入口选择行：开关关闭时禁用（点击弹纵向单选弹窗，两入口重合时红字警告）
                val mediaEnabled = state.mediaPanelEnabled
                val mediaEntryLabel = MediaPanelLoader.ENTRY_OPTIONS[state.mediaPanelEntry] ?: state.mediaPanelEntry
                val entryConflict = state.chatSettingEntry == state.mediaPanelEntry
                SettingClickItem(
                    title = HomeRowText.MEDIA_PANEL_ENTRY,
                    subtitle = if (entryConflict)
                        "脚本菜单与综合面板入口均为「$mediaEntryLabel」，长按会冲突，请错开 · 点击更改"
                    else
                        "当前「$mediaEntryLabel」· 点击更改",
                    enabled = mediaEnabled,
                    subtitleColor = if (entryConflict)
                        colors.accentRed.copy(alpha = if (mediaEnabled) 1f else 0.5f)
                    else null,
                    onClick = callbacks.onMediaPanelEntryClick
                )
            }
        }
    }
}
