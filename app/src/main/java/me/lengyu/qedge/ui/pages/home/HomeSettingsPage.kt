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
import me.lengyu.qedge.hook.item.purify.HideQmateTitleIcon
import me.lengyu.qedge.hook.item.purify.BlockIceBreakWelcome
import me.lengyu.qedge.hook.item.purify.HideAioPet
import me.lengyu.qedge.hook.item.purify.SimplifyDrawer
import me.lengyu.qedge.hook.entry.QQSettingMeEntry
import me.lengyu.qedge.hook.item.purify.HideGroupVipBadge
import me.lengyu.qedge.ui.components.atoms.ActionButton
import me.lengyu.qedge.ui.components.dialogs.ConfirmDialog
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
import me.lengyu.qedge.hook.item.quick.ProtoBufferInterceptor
import me.lengyu.qedge.hook.item.profile.ZplanAvatarUpload
import me.lengyu.qedge.utils.dexkit.DexKitCache
import me.lengyu.qedge.utils.dexkit.DexKitFinder
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.plugin.view.ChatSettingLoader
import me.lengyu.qedge.plugin.view.MediaPanelLoader
import me.lengyu.qedge.hook.item.friend.AutoAgreeFriend
import me.lengyu.qedge.hook.item.level.LevelBoost
import me.lengyu.qedge.hook.item.keepalive.KeepAliveHook
import me.lengyu.qedge.coldrain.ai.McpServer
import me.lengyu.qedge.coldrain.ai.McpWindow
import me.lengyu.qedge.hook.item.quick.QLogRedirect
import me.lengyu.qedge.hook.UserData
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Box as ComposeBox
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.CircularProgressIndicator
import android.content.ActivityNotFoundException
import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipFile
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
    callbacks: HomePageCallbacks,
    initialShowDeletedFriendsDialog: Boolean = false
) {
    val colors = QEdgeTheme.colors
    // 搜索态：非空即按关键词过滤卡片与功能行，卡片强制展开
    val searchQuery = LocalHomeSearchQuery.current
    val searching = searchQuery.isNotBlank()
    // 手风琴：当前展开的卡片 key，null 表示全部收起
    var expandedCard by remember { mutableStateOf<String?>(null) }
    var showDeletedFriendDialog by remember { mutableStateOf(initialShowDeletedFriendsDialog) }
    val toggleCard: (String) -> Unit = { key ->
        expandedCard = if (expandedCard == key) null else key
    }

    // 等级加速任务完成状态：本地执行记录（每 2 秒刷新）+ 服务端任务列表（每 16 秒刷新）
    // 两个来源任一为已完成就显示绿色，本地记录保证「模块跑完立刻显示已完成」
    var levelLocalDone by remember { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }
    var levelRemoteDone by remember { mutableStateOf<Map<Int, Boolean>>(emptyMap()) }
    val levelDone: (Int) -> Boolean = { id ->
        levelLocalDone[id] == true || levelRemoteDone[id] == true
    }
    LaunchedEffect(Unit) {
        var tick = 0
        while (true) {
            levelLocalDone = withContext(Dispatchers.IO) { LevelBoost.localTaskStatus() }
            if (tick % 8 == 0) {
                levelRemoteDone = withContext(Dispatchers.IO) { LevelBoost.queryTaskDone() }
            }
            tick++
            delay(2_000)
        }
    }

    // 用 LazyColumn 替代 Column(verticalScroll)：首帧只组合可见的卡片，
    // 屏幕外的卡片滚动到才构建，避免首次进入时一次性布局全部卡片导致的卡顿。
    Box(modifier = Modifier.fillMaxSize()) {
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
                    title = HomeRowText.CHAT_HISTORY_MEDIA_SAVE,
                    checked = state.chatHistoryMediaSave,
                    onCheckedChange = callbacks.onChatHistoryMediaSaveToggle
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.ANONYMOUS_FILE_RECEIVE,
                    checked = state.anonymousFileReceive,
                    onCheckedChange = callbacks.onAnonymousFileReceiveToggle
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
                    subtitle = "当前文案：${state.copyArkText}，点击设置文案与颜色",
                    checked = state.copyArkMessage,
                    onCheckedChange = callbacks.onCopyArkMessageToggle,
                    onClick = callbacks.onCopyArkConfigClick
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

                SettingClickItem(
                    title = HomeRowText.REPEAT_MODE,
                    subtitle = "当前：" +
                        (if (state.repeatKeepEffect) "带特效复读" else "直接复读") +
                        " · " +
                        (if (state.repeatDoubleTap) "双击复读" else "单击复读") +
                        "，点击切换",
                    onClick = callbacks.onRepeatModeClick
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.EMOTION_AI_TAG,
                    checked = state.emotionAiTag,
                    onCheckedChange = callbacks.onEmotionAiTagToggle
                )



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
                    title = HomeRowText.INPUT_HINT,
                    subtitle = run {
                        val t = state.inputHintText.ifBlank { "Type in words......" }
                        "提示语：$t，点击修改"
                    },
                    checked = state.inputHintEnabled,
                    onCheckedChange = callbacks.onInputHintToggle,
                    onClick = callbacks.onInputHintConfigClick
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
                }
            }
        }
        }
        }

        item(key = "card_friend") {
        if (!isCardVisibleForSearch(searchQuery, "card_friend")) return@item
        val expanded = searching || expandedCard == "card_friend"
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_friend")) {
        HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                CardHeader(
                    title = HomeRowText.CARD_FRIEND,
                    expanded = expanded,
                    onClick = { toggleCard("card_friend") }
                )

                CollapsibleContent(expanded) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                    Spacer(modifier = Modifier.height(16.dp))

                    SettingSwitchItem(
                        title = HomeRowText.FRIEND_MANAGE,
                        checked = state.friendManage,
                        onCheckedChange = callbacks.onFriendManageToggle,
                        onClick = callbacks.onFriendManageClick
                    )

                    SettingGap(12)

                    if (HostInfo.isQQ) {
                        SettingSwitchItem(
                            title = HomeRowText.DELETE_FRIEND_NOTIFY,
                            subtitle = "收到删除好友回调时弹出QQ通知，点击查看所有删除好友列表",
                            checked = state.deleteFriendNotify,
                            onCheckedChange = callbacks.onDeleteFriendNotifyToggle,
                            onClick = { showDeletedFriendDialog = true }
                        )

                        SettingGap(12)
                    }

                    var showFriendAutoAgreeDialog by remember { mutableStateOf(false) }
                    SettingSwitchItem(
                        title = HomeRowText.FRIEND_AUTO_AGREE,
                        subtitle = friendAutoAgreeSummary(),
                        checked = state.friendAutoAgree,
                        onCheckedChange = callbacks.onFriendAutoAgreeToggle,
                        onClick = { showFriendAutoAgreeDialog = true }
                    )
                    HomeFriendAutoAgreeDialog(
                        show = showFriendAutoAgreeDialog,
                        onDismiss = { showFriendAutoAgreeDialog = false },
                        onSaved = { showFriendAutoAgreeDialog = false }
                    )

                    SettingGap(4)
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

                    // 头像上传全部依赖 QQ 自己的 transfile / zplan 服务，非 QQ 宿主（微信等）不显示
                    if (HostInfo.isQQ) {
                        // 动态头像：先弹预览窗，确认后再上传
                        var showDynamicAvatarDialog by remember { mutableStateOf(false) }

                        if (showDynamicAvatarDialog) {
                            me.lengyu.qedge.ui.pages.home.HomeDynamicAvatarDialog(
                                onDismiss = { showDynamicAvatarDialog = false },
                                onConfirm = { uri, fit ->
                                    showDynamicAvatarDialog = false
                                    runCatching { ZplanAvatarUpload.uploadDynamic(uri, fit) }
                                        .onFailure { Toasts.toast("上传失败：" + (it.message ?: "未知错误")) }
                                }
                            )
                        }

                        SettingClickItem(
                            title = HomeRowText.ENABLE_DYNAMIC_AVATAR,
                            subtitle = "选本地 APNG/图片，原样直投 transfile（fileType 22），服务端绑定动态头像",
                            onClick = { showDynamicAvatarDialog = true }
                        )

                        SettingGap(12)

                        // 旧 ZPlan 专用管线（保留备用）：requestUploadAvatar，服务端按账号灰度。先弹预览窗再上传
                        // 普通 / 盾牌 / 圆形 三种形状合并在同一个弹窗里切换
                        var showZplanDialog by remember { mutableStateOf(false) }

                        if (showZplanDialog) {
                            me.lengyu.qedge.ui.pages.home.HomeZplanAvatarDialog(
                                onDismiss = { showZplanDialog = false },
                                onConfirm = { uri, shape ->
                                    showZplanDialog = false
                                    runCatching {
                                        when (shape) {
                                            ZplanAvatarUpload.ZplanAvatarShape.CIRCLE -> ZplanAvatarUpload.uploadCircle(uri)
                                            ZplanAvatarUpload.ZplanAvatarShape.SHIELD -> ZplanAvatarUpload.uploadBigShield(uri)
                                            ZplanAvatarUpload.ZplanAvatarShape.SQUARE -> ZplanAvatarUpload.uploadSquare(uri)
                                            ZplanAvatarUpload.ZplanAvatarShape.NORMAL -> ZplanAvatarUpload.uploadZplan(uri)
                                        }
                                    }.onFailure { Toasts.toast("上传失败：" + (it.message ?: "未知错误")) }
                                }
                            )
                        }

                        SettingClickItem(
                            title = HomeRowText.UPLOAD_ZPLAN_AVATAR,
                            subtitle = "弹窗里切换：普通（原图直传）/ 盾牌（上方形下圆弧）/ 圆形 / 正方形（cp=1 实测），盾牌和圆形比普通头像大（÷0.85）。先预览再上传，开着头像挂件时失效",
                            onClick = { showZplanDialog = true }
                        )

                        SettingGap(12)
                    }

                    SettingSwitchItem(
                        title = HomeRowText.PROFILE_AUTO_LIKE_BACK,
                        checked = state.profileAutoLikeBack,
                        onCheckedChange = callbacks.onProfileAutoLikeBackToggle
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.ONE_KEY_VOTE,
                        subtitle = "长按访客/资料卡点赞图标，自动点满今日赞；脚本点赞时不会触发",
                        checked = state.oneKeyVote,
                        onCheckedChange = callbacks.onOneKeyVoteToggle
                    )

                    if (HostInfo.isTIM) {
                        SettingGap(12)

                        SettingSwitchItem(
                            title = HomeRowText.TIM_PROFILE_VOTE,
                            subtitle = "昵称后显示点赞图标：点击赞一次，长按赞满",
                            checked = state.timProfileVote,
                            onCheckedChange = callbacks.onTimProfileVoteToggle
                        )

                        SettingGap(12)

                        SettingSwitchItem(
                            title = HomeRowText.TIM_PROFILE_REDESIGN,
                            subtitle = "把TIM好友资料卡换成自定义简洁卡片页，补齐基础资料、账号互动和操作按钮",
                            checked = state.timProfileRedesign,
                            onCheckedChange = callbacks.onTimProfileRedesignToggle
                        )
                    }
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
                        onCheckedChange = callbacks.onCheckinToggle,
                        status = levelDone(LevelBoost.TASK_ID_QZONE_CHECKIN)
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
                        onCheckedChange = callbacks.onDailySignToggle,
                        status = levelDone(LevelBoost.TASK_ID_DAILY_SIGN)
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.BIG_VIP_CHECKIN,
                        checked = state.bigVipCheckinEnabled,
                        onCheckedChange = callbacks.onBigVipCheckinToggle,
                        status = levelDone(LevelBoost.TASK_ID_BIG_VIP)
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.WELFARE_CHECKIN,
                        checked = state.welfareCheckinEnabled,
                        onCheckedChange = callbacks.onWelfareCheckinToggle,
                        status = levelDone(LevelBoost.TASK_ID_WELFARE)
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.FARM_LOGIN,
                        checked = state.farmLoginEnabled,
                        onCheckedChange = callbacks.onFarmLoginToggle,
                        status = levelDone(LevelBoost.TASK_ID_FARM_LOGIN)
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.AUTO_ADD_FRIEND,
                        checked = state.levelBoostEnabled,
                        onCheckedChange = callbacks.onLevelBoostToggle,
                        status = levelDone(LevelBoost.TASK_ID_ADD_FRIEND)
                    )

                    SettingGap(12)

                    SettingSwitchItem(
                        title = HomeRowText.SPACE_BROWSE,
                        checked = state.spaceBrowseEnabled,
                        onCheckedChange = callbacks.onSpaceBrowseToggle,
                        status = levelDone(LevelBoost.TASK_ID_SPACE_BROWSE)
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

                    // 与「大肥鱼 MCP → 悬浮窗」是同一个开关：哪边打开另一边都会是打开状态
                    SettingSwitchItem(
                        title = HomeRowText.KEEP_ALIVE_BALL,
                        checked = McpWindow.isWindowEnabled(),
                        onCheckedChange = callbacks.onKeepAliveBallToggle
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

                    // QQ秀/AI头像为 QQ 专属，TIM 没有该功能
                    if (HostInfo.isQQ) {
                        SettingSwitchItem(
                            title = HomeRowText.DISABLE_AI_AVATAR,
                            checked = state.disableAIAvatar,
                            onCheckedChange = callbacks.onDisableAIAvatarToggle
                        )

                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.DISABLE_QBAO,
                            checked = state.disableQbao,
                            onCheckedChange = callbacks.onDisableQbaoToggle
                        )

                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.DISABLE_QMATE,
                            checked = state.disableQmate,
                            onCheckedChange = callbacks.onDisableQmateToggle
                        )
                    }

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

                    // AI/超级表情尾标只在 QQ 上有
                    if (HostInfo.isQQ) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.HIDE_EMOTICON_TAIL,
                            checked = state.hideEmoticonTail,
                            onCheckedChange = callbacks.onHideEmoticonTailToggle
                        )

                        // 群会员铭牌 / 群聊徽章：点击弹窗勾选要屏蔽的项
                        SettingGap(4)
                        var showBadgeDialog by remember { mutableStateOf(false) }
                        var blockNameplate by remember {
                            mutableStateOf(
                                ModuleConfig.getBoolean(HideGroupVipBadge.KEY_NAMEPLATE, false)
                            )
                        }
                        var blockBadge by remember {
                            mutableStateOf(
                                ModuleConfig.getBoolean(HideGroupVipBadge.KEY_BADGE, false)
                            )
                        }
                        var blockGameIcon by remember {
                            mutableStateOf(
                                ModuleConfig.getBoolean(HideGroupVipBadge.KEY_GAME_ICON, false)
                            )
                        }
                        var blockRecentNameplate by remember {
                            mutableStateOf(
                                ModuleConfig.getBoolean(HideGroupVipBadge.KEY_RECENT_NAMEPLATE, false)
                            )
                        }
                        SettingClickItem(
                            title = HomeRowText.HIDE_GROUP_VIP_BADGE,
                            subtitle = badgeBlockSummary(
                                blockNameplate, blockBadge, blockGameIcon, blockRecentNameplate
                            ),
                            onClick = { showBadgeDialog = true }
                        )
                        HomeBadgeBlockDialog(
                            show = showBadgeDialog,
                            onDismiss = { showBadgeDialog = false },
                            onConfirm = { nameplate, badge, gameIcon, recentNameplate ->
                                blockNameplate = nameplate
                                blockBadge = badge
                                blockGameIcon = gameIcon
                                blockRecentNameplate = recentNameplate
                                Thread {
                                    ModuleConfig.putBoolean(HideGroupVipBadge.KEY_NAMEPLATE, nameplate)
                                    ModuleConfig.putBoolean(HideGroupVipBadge.KEY_BADGE, badge)
                                    ModuleConfig.putBoolean(HideGroupVipBadge.KEY_GAME_ICON, gameIcon)
                                    ModuleConfig.putBoolean(
                                        HideGroupVipBadge.KEY_RECENT_NAMEPLATE, recentNameplate
                                    )
                                }.start()
                                showBadgeDialog = false
                            }
                        )
                    }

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

                    // TIM 专属：隐藏「我的」页底部的游戏中心 / 经典农场
                    if (HostInfo.isTIM) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.TIM_MINE_HIDE_GAME_FARM,
                            checked = state.timMineHideGameFarm,
                            onCheckedChange = callbacks.onTimMineHideGameFarmToggle
                        )
                    }

                    // 广告/资料卡挂件为 QQ 专属，TIM 的广告结构不同
                    if (HostInfo.isQQ) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.REMOVE_ADS,
                            checked = state.removeAds,
                            onCheckedChange = callbacks.onRemoveAdsToggle
                        )
                    }

                    if (HostInfo.isQQ) {
                        var showSimplifyDrawerDialog by remember { mutableStateOf(false) }
                        var simplifyIds by remember { mutableStateOf(SimplifyDrawer.getRemoveIds()) }
                        var hideQEdgeEntry by remember {
                            mutableStateOf(ModuleConfig.getBoolean(QQSettingMeEntry.KEY_HIDE_ENTRY, false))
                        }
                        val simplifyCandidates = remember { SimplifyDrawer.candidateItems() }

                        SettingGap(4)
                        SettingSwitchItem(
                            title = HomeRowText.SIMPLIFY_DRAWER,
                            subtitle = simplifySummary(simplifyIds, simplifyCandidates, hideQEdgeEntry),
                            checked = state.simplifyDrawer,
                            onCheckedChange = {
                                callbacks.onSimplifyDrawerToggle(it)
                                Toasts.toast("已保存，重新进入「我的」页生效")
                            },
                            onClick = { showSimplifyDrawerDialog = true }
                        )
                        HomeSimplifyDrawerDialog(
                            show = showSimplifyDrawerDialog,
                            onDismiss = { showSimplifyDrawerDialog = false },
                            onSaved = {
                                simplifyIds = it
                                hideQEdgeEntry = ModuleConfig.getBoolean(QQSettingMeEntry.KEY_HIDE_ENTRY, false)
                            }
                        )
                    }

                    // 空间为 QQ 专属，TIM 没有空间信息流
                    if (HostInfo.isQQ) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.QZONE_FEED_AD_BLOCK,
                            checked = state.qzoneFeedAdBlock,
                            onCheckedChange = callbacks.onQzoneFeedAdBlockToggle
                        )

                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.GUILD_FEED_AD_BLOCK,
                            checked = state.guildFeedAdBlock,
                            onCheckedChange = callbacks.onGuildFeedAdBlockToggle
                        )
                    }

                    // 破冰欢迎为 QQ 专属，TIM 没有入群破冰链路
                    if (HostInfo.isQQ) {
                        SettingGap(4)

                        val iceBreakSupported = HostInfo.versionCode >= 17048L
                        SettingSwitchItem(
                            title = HomeRowText.BLOCK_ICE_BREAK_WELCOME,
                            subtitle = when {
                                !iceBreakSupported -> "需要 QQ 9.3.90 及以上版本"
                                state.iceBreakOthersMode == BlockIceBreakWelcome.MODE_HIDE ->
                                    "他人入群：隐藏欢迎入口"
                                state.iceBreakOthersMode == BlockIceBreakWelcome.MODE_NO_EXPAND ->
                                    "他人入群：保留入口但不自动展开"
                                else -> "他人入群：不处理"
                            } + if (state.iceBreakHideSelfCard) " · 自己入群不弹卡" else "",
                            checked = state.blockIceBreakWelcome,
                            onCheckedChange = callbacks.onBlockIceBreakWelcomeToggle,
                            onClick = callbacks.onIceBreakConfigClick,
                            enabled = iceBreakSupported,
                            unsupportedText = if (iceBreakSupported) null else "不支持"
                        )
                    }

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

        item(key = "card_showoff") {
        // 装逼功能：QQ 和 TIM 的钱包余额都支持
        if (!HostInfo.isQQ && !HostInfo.isTIM) return@item
        if (!isCardVisibleForSearch(searchQuery, "card_showoff")) return@item
        val expanded = searching || expandedCard == "card_showoff"
        CompositionLocalProvider(LocalHomeCardSearchText provides homeCardSearchText("card_showoff")) {
        HomeAccordionCard(expanded = expanded, modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(20.dp)) {
                CardHeader(
                    title = HomeRowText.CARD_SHOWOFF,
                    expanded = expanded,
                    onClick = { toggleCard("card_showoff") }
                )

                CollapsibleContent(expanded) {
                    Spacer(modifier = Modifier.height(16.dp))
                    HorizontalDivider(color = colors.textSecondary.copy(0.08f))
                    Spacer(modifier = Modifier.height(16.dp))

                    if (HostInfo.isQQ || HostInfo.isTIM) {
                        SettingSwitchItem(
                            title = HomeRowText.FAKE_WALLET_BALANCE,
                            subtitle = "开启后长按钱包首页余额 / Q币区域设置显示数字",
                            checked = state.fakeWalletBalance,
                            onCheckedChange = callbacks.onFakeWalletBalanceToggle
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

                    // 超级会员为 QQ 专属，TIM 没有 VIP 体系
                    if (HostInfo.isQQ) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.FORCE_VIP,
                            checked = state.forceVip,
                            onCheckedChange = callbacks.onForceVipToggle
                        )
                    }

                    // 收藏显示QQ号：QQ 和 TIM（收藏插件）都支持
                    if (HostInfo.isQQ || HostInfo.isTIM) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.FAV_SHOW_QQ,
                            checked = state.favShowQq,
                            onCheckedChange = callbacks.onFavShowQqToggle
                        )

                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.FAV_UNLOCK_PREVIEW,
                            checked = state.favUnlockPreview,
                            onCheckedChange = callbacks.onFavUnlockPreviewToggle
                        )

                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.FAV_AUDIO_SEND,
                            checked = state.favAudioSend,
                            onCheckedChange = callbacks.onFavAudioSendToggle
                        )
                    }

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.REMOVE_RISK_WEBPAGE,
                        checked = state.removeRiskWebpage,
                        onCheckedChange = callbacks.onRemoveRiskWebpageToggle
                    )

                    // 网页安全 OCR 检测为 QQ 专属，TIM 没有对应实现
                    if (HostInfo.isQQ) {
                        SettingGap(4)

                        SettingSwitchItem(
                            title = HomeRowText.DISABLE_WEB_SECURITY_CHECK,
                            checked = state.disableWebSecurityCheck,
                            onCheckedChange = callbacks.onDisableWebSecurityCheckToggle
                        )
                    }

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
                        title = HomeRowText.AUTH_SIGN_MAP,
                        subtitle = "修复重签名应用授权QQ登录时提示非官方应用",
                        checked = state.authSignEnabled,
                        onCheckedChange = callbacks.onAuthSignEnabledToggle,
                        onClick = callbacks.onAuthSignPkgMapConfigClick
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
                        title = HomeRowText.ALLOW_VIEW_BLOCKED_TROOP,
                        checked = state.allowViewBlockedTroop,
                        onCheckedChange = callbacks.onAllowViewBlockedTroopToggle
                    )

                    SettingGap(4)

                    SettingSwitchItem(
                        title = HomeRowText.FORCE_MODULE_TOAST,
                        checked = state.forceModuleToast,
                        onCheckedChange = callbacks.onForceModuleToastToggle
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
                    onToggle = { toggleCard("card_quick_actions") },
                    state = state,
                    callbacks = callbacks
                )
            }
        }
    }
    HomeDeletedFriendDialog(
        show = showDeletedFriendDialog,
        onDismiss = { showDeletedFriendDialog = false }
    )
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
private fun QuickActionsCard(
    expanded: Boolean,
    onToggle: () -> Unit,
    state: HomePageState,
    callbacks: HomePageCallbacks
) {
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
                            Toasts.toast("已复制保存路径")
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

                SettingGap(12)
                SettingSwitchItem(
                    title = HomeRowText.GRAY_TIP_DELETE,
                    checked = state.grayTipDelete,
                    onCheckedChange = callbacks.onGrayTipDeleteToggle
                )

                SettingGap(12)
                SettingSwitchItem(
                    title = HomeRowText.GROUP_LOCATION_EDIT,
                    subtitle = "修改群地点页面添加输入框，输入后直接保存",
                    checked = state.groupLocationEdit,
                    onCheckedChange = callbacks.onGroupLocationEditToggle
                )

                SettingGap(12)
                SettingSwitchItem(
                    title = HomeRowText.FORCE_FULLSCREEN_BTN,
                    checked = state.forceFullScreenBtnShow,
                    onCheckedChange = callbacks.onForceFullScreenBtnShowToggle
                )

                SettingGap(12)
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

                SettingGap(12)
                SettingSwitchItem(
                    title = HomeRowText.FAV_AUDIO_EXPORT,
                    checked = state.favAudioExport,
                    onCheckedChange = callbacks.onFavAudioExportToggle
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

/** 备份 zip 的保存目录：Documents/QQ */
private fun backupTargetDir(): File = File(
    Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOCUMENTS),
    "QQ"
)

/**
 * 把模块数据目录（宿主外部数据目录下的 QEdge/）整体压缩为 zip，
 * 存到 Documents/QQ/ 下，返回生成的压缩包绝对路径。
 */
private fun backupModuleData(): String {
    val source = File(QQCurrentEnv.getHostPath() + "QEdge/")
    if (!source.isDirectory) throw IllegalStateException("没有找到模块数据目录")
    val targetDir = backupTargetDir()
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

                SettingGap(12)

                SettingClickItem(
                    title = HomeRowText.DATA_RESTORE,
                    subtitle = "用系统文件管理器选择备份 zip，覆盖写回（不删除原有文件）",
                    enabled = !backingUp,
                    onClick = callbacks.onDataRestoreClick
                )

                SettingGap(12)

                SettingSwitchItem(
                    title = HomeRowText.BG_IMAGE,
                    subtitle = when {
                        state.bgImageEnabled && state.bgImageUri.isNotEmpty() ->
                            "已选图片作为首页背景，点击重新选择"
                        state.bgImageUri.isNotEmpty() ->
                            "未开启，当前使用默认明暗主题，点击选择图片"
                        else ->
                            "开启后用系统文件管理器选图作为背景，未选图时使用默认明暗主题"
                    },
                    checked = state.bgImageEnabled && state.bgImageUri.isNotEmpty(),
                    onCheckedChange = callbacks.onBgImageToggle,
                    onClick = callbacks.onBgImagePickClick
                )

                SettingGap(20)
                SettingGroupDivider()
                SettingGap(16)

                val scriptEntryLabel = ChatSettingLoader.ENTRY_OPTIONS[state.chatSettingEntry] ?: state.chatSettingEntry
                SettingClickItem(
                    title = HomeRowText.CHAT_SCRIPT_ENTRY,
                    subtitle = "当前「$scriptEntryLabel」· 长按聊天页对应按钮打开脚本菜单（重新进入聊天页生效），点击更改",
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

/** 群铭牌/徽章屏蔽项的选择摘要 */
private fun badgeBlockSummary(
    nameplate: Boolean,
    badge: Boolean,
    gameIcon: Boolean,
    recentNameplate: Boolean
): String {
    val items = ArrayList<String>(4)
    if (nameplate) items.add("会员铭牌")
    if (badge) items.add("群聊徽章")
    if (gameIcon) items.add("游戏图标")
    if (recentNameplate) items.add("会话列表铭牌")
    return if (items.isEmpty()) "未屏蔽，点击选择" else "已屏蔽：${items.joinToString("、")}"
}


private fun simplifySummary(
    ids: Set<String>,
    candidates: List<Pair<String, String>>,
    hideEntry: Boolean
): String {
    val names = ids.map { id -> candidates.firstOrNull { it.first == id }?.second ?: id }.toMutableList()
    if (hideEntry) names.add(0, "隐藏QEdge入口")
    if (names.isEmpty()) return "点击选择要移除的入口"
    return "将移除：" + names.joinToString("、")
}

/** 好友自动同意条件的配置摘要（与勾选的多个条件须同时满足） */
internal fun friendAutoAgreeSummary(): String {
    val parts = ArrayList<String>(4)
    if (ModuleConfig.getBoolean(AutoAgreeFriend.KEY_KEYWORD_ENABLE, false)) {
        val kws = splitConfigList(ModuleConfig.getString(AutoAgreeFriend.KEY_KEYWORDS, ""))
        if (kws.isNotEmpty()) parts.add("关键词(${kws.size})")
    }
    if (ModuleConfig.getBoolean(AutoAgreeFriend.KEY_LEVEL_ENABLE, false)) {
        parts.add("等级≥${ModuleConfig.getInt(AutoAgreeFriend.KEY_MIN_LEVEL, 0)}")
    }
    if (ModuleConfig.getBoolean(AutoAgreeFriend.KEY_SUSPICIOUS_ENABLE, false)) {
        parts.add(
            if (ModuleConfig.getBoolean(AutoAgreeFriend.KEY_SUSPICIOUS_NORMAL, true)) "仅正常账号" else "仅异常账号"
        )
    }
    if (ModuleConfig.getBoolean(AutoAgreeFriend.KEY_SOURCE_ENABLE, false)) {
        val sources = splitConfigList(ModuleConfig.getString(AutoAgreeFriend.KEY_SOURCES, ""))
        if (sources.isNotEmpty()) parts.add("来源(${sources.size})")
    }
    if (parts.isEmpty()) return "未配置条件时收到申请即同意，点击配置"
    return "须同时满足：" + parts.joinToString(" + ")
}

/** 逗号（中英文均可）分隔的配置项解析 */
internal fun splitConfigList(raw: String): List<String> =
    raw.split(',', '，').map { it.trim() }.filter { it.isNotEmpty() }
