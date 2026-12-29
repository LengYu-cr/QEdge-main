package me.lengyu.qedge.ui.pages.home

import me.lengyu.qedge.ui.pages.PluginData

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
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.ui.components.atoms.ActionButton
import me.lengyu.qedge.ui.components.atoms.LocalCardPressSource
import me.lengyu.qedge.ui.components.atoms.QEdgeCard
import me.lengyu.qedge.ui.core.theme.AccentGreen
import me.lengyu.qedge.ui.services.OnlinePluginSort
import me.lengyu.qedge.ui.components.atoms.QEdgeSwitch
import me.lengyu.qedge.ui.components.dialogs.ConfirmDialog
import me.lengyu.qedge.ui.components.molecules.AnimatedListItem
import me.lengyu.qedge.ui.components.molecules.rememberListEntryAnimation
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
import me.lengyu.qedge.plugin.view.ChatSettingLoader
import me.lengyu.qedge.plugin.view.MediaPanelLoader
import me.lengyu.qedge.hook.item.level.LevelBoost
import me.lengyu.qedge.hook.item.keepalive.KeepAliveHook
import me.lengyu.qedge.hook.item.quick.QLogRedirect
import me.lengyu.qedge.hook.UserData
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.layout.Box as ComposeBox
import androidx.compose.foundation.Image
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.material3.CircularProgressIndicator
import android.graphics.BitmapFactory
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.URL

@OptIn(ExperimentalAnimationApi::class)
@Composable
internal fun JavaPluginsPage(
    plugins: List<PluginData>,
    onlinePlugins: List<OnlinePluginItem>,
    isLoading: Boolean,
    searchQuery: String,
    errorMessage: String,
    onRunToggle: (String, Boolean) -> Unit,
    onAutoLoadToggle: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onReload: (String) -> Unit,
    onUploadClick: (PluginData) -> Unit,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onDownloadClick: (OnlinePluginItem) -> Unit,
    sortMode: OnlinePluginSort,
    onSortChange: (OnlinePluginSort) -> Unit,
    onAiSuggestionClick: (OnlinePluginItem) -> Unit
) {
    val colors = QEdgeTheme.colors
    var subTab by remember { mutableIntStateOf(0) }

    Column(modifier = Modifier.fillMaxSize()) {
        // 切换条放在顶部（标题下方）：底部被玻璃导航条占着，放底部会被挡住点不到
        SubTabBar(
            selectedTab = subTab,
            onTabSelected = { subTab = it },
            localCount = plugins.size,
            onlineCount = onlinePlugins.size
        )

        Spacer(modifier = Modifier.height(12.dp))

        AnimatedContent(
            targetState = subTab,
            modifier = Modifier.weight(1f),
            transitionSpec = {
                val forward = targetState > initialState
                if (forward) {
                    slideInHorizontally(
                        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
                        initialOffsetX = { it / 2 }
                    ) + fadeIn(animationSpec = tween(150)) togetherWith
                    slideOutHorizontally(
                        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
                        targetOffsetX = { -it / 2 }
                    ) + fadeOut(animationSpec = tween(120))
                } else {
                    slideInHorizontally(
                        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
                        initialOffsetX = { -it / 2 }
                    ) + fadeIn(animationSpec = tween(150)) togetherWith
                    slideOutHorizontally(
                        animationSpec = spring(Spring.DampingRatioMediumBouncy, Spring.StiffnessMediumLow),
                        targetOffsetX = { it / 2 }
                    ) + fadeOut(animationSpec = tween(120))
                }
            }
        ) { tab ->
            when (tab) {
                0 -> LocalPluginPage(
                    plugins,
                    onRunToggle,
                    onAutoLoadToggle,
                    onDelete,
                    onReload,
                    onUploadClick
                )
                1 -> OnlinePluginPage(
                    onlinePlugins,
                    isLoading,
                    searchQuery,
                    errorMessage,
                    onSearchChange,
                    onRefresh,
                    onDownloadClick,
                    sortMode,
                    onSortChange,
                    onAiSuggestionClick,
                )
                else -> EmptyStateView(message = "")
            }
        }
    }
}

@Composable
internal fun SubTabBar(
    selectedTab: Int,
    onTabSelected: (Int) -> Unit,
    localCount: Int,
    onlineCount: Int
) {
    val colors = QEdgeTheme.colors

    ComposeBox(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(
                if (colors.isDark) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.05f)
                else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.6f)
            )
            .padding(4.dp)
    ) {
        Row(modifier = Modifier.fillMaxWidth()) {
            SubTabItem(
                text = "本地脚本",
                count = localCount,
                isSelected = selectedTab == 0,
                onClick = { onTabSelected(0) },
                modifier = Modifier.weight(1f)
            )
            SubTabItem(
                text = "在线脚本",
                count = onlineCount,
                isSelected = selectedTab == 1,
                onClick = { onTabSelected(1) },
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
internal fun SubTabItem(
    text: String,
    count: Int,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors

    ComposeBox(
        modifier = modifier
            .height(48.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(
                if (isSelected) {
                    if (colors.isDark) androidx.compose.ui.graphics.Color.White.copy(alpha = 0.12f)
                    else androidx.compose.ui.graphics.Color.White.copy(alpha = 0.9f)
                } else {
                    androidx.compose.ui.graphics.Color.Transparent
                }
            )
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = text,
                fontSize = 14.sp,
                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                color = if (isSelected) colors.textPrimary else colors.textSecondary
            )
            Spacer(modifier = Modifier.width(6.dp))
            ComposeBox(
                modifier = Modifier
                    .size(20.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        // 未选中用页面底色做底：用 textSecondary 的浅色半透明当底，
                        // 遇到亮背景图会变成"浅字压浅底"，数字直接看不见
                        if (isSelected) AccentGreen
                        else colors.background.copy(alpha = 0.55f)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = count.toString(),
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (isSelected) androidx.compose.ui.graphics.Color.White else colors.textSecondary
                )
            }
        }
    }
}

/**
 * 脚本标签（Java / JS / 重复 …）。
 *
 * 暗色下不能直接拿纯 hue 当文字色：卡片是半透明玻璃、底下透出背景图/内容，
 * #007AFF 这类深色相在小字号下会糊成一团，所以暗色时把文字朝白色提亮、底色调厚。
 */
@Composable
internal fun PluginTagBadge(text: String, base: Color) {
    val colors = QEdgeTheme.colors
    val textColor = if (colors.isDark) lerp(base, Color.White, 0.5f) else base

    Box(
        modifier = Modifier
            .background(
                base.copy(alpha = if (colors.isDark) 0.22f else 0.12f),
                RoundedCornerShape(4.dp)
            )
            .padding(horizontal = 6.dp, vertical = 1.dp)
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = textColor
        )
    }
}

@Composable
private fun PluginTypeBadge(type: String) {
    val colors = QEdgeTheme.colors
    PluginTagBadge(
        text = if (type == "js") "JS" else "Java",
        base = if (type == "js") Color(0xFFB8860B) else colors.accentBlue
    )
}

@Composable
internal fun LocalPluginPage(
    plugins: List<PluginData>,
    onRunToggle: (String, Boolean) -> Unit,
    onAutoLoadToggle: (String, Boolean) -> Unit,
    onDelete: (String) -> Unit,
    onReload: (String) -> Unit,
    onUpload: (PluginData) -> Unit
) {
    if (plugins.isEmpty()) {
        EmptyStateView(message = "暂无本地脚本")
    } else {
        // 两个目录声明同一个 id：启停状态、自动加载、删除都按 id 查找会互相串台，卡片上标出来提醒清理
        val duplicateIds = remember(plugins) {
            plugins.groupBy { it.id }.filterValues { it.size > 1 }.keys
        }

        val listState = rememberLazyListState()
        // 只给首屏那批卡片播入场动画；用户一开始滑动就关掉，
        // 否则滑出回收的项重新入屏时会先在 alpha=0 状态下空白一下再淡入
        val animateEntry = rememberListEntryAnimation(listState)
        // 待删除的脚本，null 表示没有确认弹窗
        var deleteTarget by remember { mutableStateOf<PluginData?>(null) }

        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxHeight(),
            contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, GlassBackdropHost.CONTENT_BOTTOM_DP.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // key 用目录路径而不是 plugin.id：id 取自 info.prop，重复解压/复制会出现两个目录
            // 声明同一个 id，那样 LazyColumn 会直接抛 "Key ... was already used"；
            // 目录名在同一父目录下天然唯一，路径也就唯一
            itemsIndexed(plugins, key = { _, plugin -> plugin.dirPath }) { index, plugin ->
                AnimatedListItem(index, animate = animateEntry) {
                    LocalPluginCard(
                        plugin = plugin,
                        isDuplicate = plugin.id in duplicateIds,
                        onRunToggle = { onRunToggle(plugin.id, it) },
                        onAutoLoadToggle = { onAutoLoadToggle(plugin.id, it) },
                        onDelete = { deleteTarget = plugin },
                        onReload = { onReload(plugin.id) },
                        onUpload = { onUpload(plugin) }
                    )
                }
            }
        }

        ConfirmDialog(
            show = deleteTarget != null,
            title = "确认删除",
            message = "确定要删除脚本「${deleteTarget?.name.orEmpty()}」吗？\n删除后不可恢复。",
            confirmText = "删除",
            cancelText = "取消",
            onDismiss = { deleteTarget = null },
            onConfirm = {
                deleteTarget?.let { onDelete(it.id) }
                deleteTarget = null
            },
            destructive = true
        )
    }
}

@Composable
internal fun OnlinePluginPage(
    plugins: List<OnlinePluginItem>,
    isLoading: Boolean,
    searchQuery: String,
    errorMessage: String,
    onSearchChange: (String) -> Unit,
    onRefresh: () -> Unit,
    onDownloadClick: (OnlinePluginItem) -> Unit,
    sortMode: OnlinePluginSort,
    onSortChange: (OnlinePluginSort) -> Unit,
    onAiSuggestionClick: (OnlinePluginItem) -> Unit,
) {
    val colors = QEdgeTheme.colors
    val listState = rememberLazyListState()
    // 同本地列表：只有首屏项播入场动画，滚动后新入屏的项直接显示
    val animateEntry = rememberListEntryAnimation(listState)
    // 列表按 key 记忆滚动位置，重排后原位置上的卡片已换人；切换排序或搜索词时回到顶部
    LaunchedEffect(sortMode, searchQuery) {
        listState.scrollToItem(0)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        Row(modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp)) {
            // 搜索框走与卡片一致的玻璃质感：直接用实心 cardBackground 在暗色/背景图下是一块黑块
            QEdgeCard(modifier = Modifier.weight(1f).height(44.dp)) {
                Row(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        androidx.compose.ui.res.painterResource(R.drawable.ic_search),
                        null,
                        Modifier.size(20.dp),
                        colors.textSecondary
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    BasicTextField(
                        value = searchQuery,
                        onValueChange = onSearchChange,
                        textStyle = androidx.compose.ui.text.TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                        modifier = Modifier.weight(1f),
                        decorationBox = { innerTextField ->
                            if (searchQuery.isEmpty()) {
                                Text("搜索脚本...", fontSize = 14.sp, color = colors.textSecondary)
                            }
                            innerTextField()
                        }
                    )
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            // 排序：小按钮，点击后在按钮下方展开选项
            var sortMenuExpanded by remember { mutableStateOf(false) }
            androidx.compose.foundation.layout.Box {
                QEdgeCard(
                    modifier = Modifier.size(44.dp),
                    animateContentSize = false,
                    onClick = { sortMenuExpanded = true }
                ) {
                    androidx.compose.foundation.layout.Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            sortMode.label,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Medium,
                            color = colors.textPrimary
                        )
                    }
                }
                DropdownMenu(
                    expanded = sortMenuExpanded,
                    onDismissRequest = { sortMenuExpanded = false },
                    containerColor = colors.cardBackground
                ) {
                    OnlinePluginSort.values().forEach { mode ->
                        DropdownMenuItem(
                            text = {
                                Text(
                                    mode.label,
                                    fontSize = 14.sp,
                                    fontWeight = if (mode == sortMode) FontWeight.Medium else FontWeight.Normal,
                                    color = if (mode == sortMode) AccentGreen else colors.textPrimary
                                )
                            },
                            onClick = {
                                sortMenuExpanded = false
                                onSortChange(mode)
                            }
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(12.dp))
            QEdgeCard(modifier = Modifier.size(44.dp), animateContentSize = false, onClick = onRefresh) {
                androidx.compose.foundation.layout.Box(
                    modifier = Modifier.fillMaxSize(),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        androidx.compose.ui.res.painterResource(R.drawable.ic_refresh),
                        null,
                        Modifier.size(20.dp),
                        colors.textPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        if (isLoading) {
            EmptyStateView(message = "加载中...")
        } else if (errorMessage.isNotEmpty()) {
            EmptyStateView(message = errorMessage)
        } else if (plugins.isEmpty()) {
            EmptyStateView(message = "暂无在线脚本")
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxHeight(),
                contentPadding = PaddingValues(16.dp, 8.dp, 16.dp, GlassBackdropHost.CONTENT_BOTTOM_DP.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                itemsIndexed(plugins, key = { _, plugin -> plugin.id }) { index, plugin ->
                    AnimatedListItem(index, animate = animateEntry) {
                        OnlinePluginCard(
                            plugin = plugin,
                            onDownload = { onDownloadClick(plugin) },
                            onAiSuggestionClick = { onAiSuggestionClick(plugin) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun OnlinePluginCard(
    plugin: OnlinePluginItem,
    onDownload: () -> Unit,
    onAiSuggestionClick: () -> Unit
) {
    val colors = QEdgeTheme.colors
    var isExpanded by remember { mutableStateOf(false) }
    // 绿色 = AI 审核通过；红色 = AI 审核不通过但审核员宽容放行；无建议则不显示
    val aiVerdict = remember(plugin.aiSuggestion) { parseAiVerdict(plugin.aiSuggestion) }

    QEdgeCard(modifier = Modifier.fillMaxWidth(), glass = true) {
        Column(modifier = Modifier.padding(Dimens.PaddingMedium)) {
            OnlinePluginCardHeader(
                plugin.pluginName,
                plugin.versionCode,
                plugin.authorName,
                plugin.type
            ) { isExpanded = !isExpanded }

            CollapsibleContent(isExpanded) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = colors.textSecondary.copy(0.1f))
                Spacer(modifier = Modifier.height(12.dp))
                OnlinePluginCardDetails(
                    plugin.description,
                    plugin.uploadQq,
                    plugin.downloadCount,
                    plugin.uploadTime
                )
                if (aiVerdict.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(Dimens.PaddingSmall))
                    val (label, style) = when (aiVerdict) {
                        "pass" -> "AI 审核通过" to me.lengyu.qedge.ui.components.atoms.ActionButtonStyle.Success
                        "reject" -> "AI 审核未通过（审核员已放行）" to me.lengyu.qedge.ui.components.atoms.ActionButtonStyle.Danger
                        else -> "AI 建议转人工" to me.lengyu.qedge.ui.components.atoms.ActionButtonStyle.Primary
                    }
                    ActionButton(label, onAiSuggestionClick, style = style)
                }
                Spacer(modifier = Modifier.height(Dimens.PaddingMedium))
                OnlinePluginCardActions(onDownload)
            }
        }
    }
}

@Composable
internal fun OnlinePluginCardHeader(
    name: String,
    version: String,
    author: String,
    type: String,
    onExpandToggle: () -> Unit
) {
    val colors = QEdgeTheme.colors

    // 复用所在卡片的按压源：按下标题行时整张卡片一起做按压回弹
    val fallbackSource = remember { MutableInteractionSource() }
    val pressSource = LocalCardPressSource.current ?: fallbackSource

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = pressSource,
                indication = null,
                onClick = onExpandToggle
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Spacer(modifier = Modifier.width(8.dp))
                PluginTypeBadge(type)
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "V$version • $author",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
        Icon(
            androidx.compose.ui.res.painterResource(R.drawable.ic_more_horiz),
            null,
            Modifier.size(20.dp),
            colors.textSecondary.copy(alpha = 0.4f)
        )
    }
}

@Composable
internal fun OnlinePluginCardDetails(
    description: String,
    uploadQq: String,
    downloadCount: Int,
    uploadTime: String
) {
    val colors = QEdgeTheme.colors

    Text(
        description.ifEmpty { "该作者很懒，什么也没留下" },
        fontSize = 13.sp,
        color = colors.textSecondary,
        lineHeight = 18.sp
    )
    Spacer(modifier = Modifier.height(Dimens.PaddingSmall))
    Text("上传者QQ: $uploadQq", fontSize = 13.sp, color = colors.textSecondary)
    Spacer(modifier = Modifier.height(Dimens.PaddingSmall))
    Text("下载量: $downloadCount", fontSize = 13.sp, color = colors.textSecondary)
    Spacer(modifier = Modifier.height(Dimens.PaddingSmall))
    Text(
        "上传时间: $uploadTime",
        fontSize = 13.sp,
        color = colors.textSecondary,
        lineHeight = 18.sp
    )
}

@Composable
internal fun OnlinePluginCardActions(onDownload: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        ActionButton("下载", onDownload, style = me.lengyu.qedge.ui.components.atoms.ActionButtonStyle.Success)
    }
}

data class OnlinePluginItem(
    val pluginId: String,
    val pluginName: String,
    val versionCode: String,
    val authorName: String,
    val uploadQq: String,
    val downloadCount: Int,
    val uploadTime: String,
    val id: Int,
    val description: String = "",
    val type: String = "java",
    val aiSuggestion: String = "",
    val pinyinFull: String = "",
    val pinyinInitials: String = ""
)

/** 解析后台 ai_suggestion 的「【审核结论】X」，返回 pass / reject / manual，无建议返回空串 */
internal fun parseAiVerdict(suggestion: String): String {
    val verdict = Regex("【审核结论】\\s*(.+)").find(suggestion)?.groupValues?.get(1) ?: return ""
    return when {
        verdict.contains("通过") -> "pass"
        verdict.contains("拒绝") -> "reject"
        else -> "manual"
    }
}

/** 解析「【审核理由】」后的文本；没有该标记时整段原样返回 */
internal fun parseAiReason(suggestion: String): String {
    return Regex("【审核理由】\\s*([\\s\\S]*)").find(suggestion)?.groupValues?.get(1)?.trim()
        ?: suggestion.trim()
}

@Composable
internal fun LocalPluginCard(
    plugin: PluginData,
    isDuplicate: Boolean,
    onRunToggle: (Boolean) -> Unit,
    onAutoLoadToggle: (Boolean) -> Unit,
    onDelete: () -> Unit,
    onReload: () -> Unit,
    onUpload: () -> Unit
) {
    val colors = QEdgeTheme.colors
    var isExpanded by remember { mutableStateOf(false) }

    QEdgeCard(modifier = Modifier.fillMaxWidth(), glass = true) {
        Column(modifier = Modifier.padding(Dimens.PaddingMedium)) {
            PluginCardHeader(
                plugin.name,
                plugin.version,
                plugin.type,
                isDuplicate,
                plugin.isRunning,
                plugin.usageCount,
                onRunToggle
            ) { isExpanded = !isExpanded }

            CollapsibleContent(isExpanded) {
                Spacer(modifier = Modifier.height(12.dp))
                HorizontalDivider(color = colors.textSecondary.copy(0.1f))
                Spacer(modifier = Modifier.height(12.dp))
                PluginCardDetails(
                    plugin.author,
                    plugin.description,
                    plugin.isAutoLoad,
                    plugin.usageCount,
                    onAutoLoadToggle
                )
                Spacer(modifier = Modifier.height(Dimens.PaddingMedium))
                PluginCardActions(onDelete, onReload, onUpload)
            }
        }
    }
}

@Composable
internal fun PluginCardHeader(
    name: String,
    version: String,
    type: String,
    isDuplicate: Boolean,
    isRunning: Boolean,
    usageCount: Int,
    onRunToggle: (Boolean) -> Unit,
    onExpandToggle: () -> Unit
) {
    val colors = QEdgeTheme.colors

    // 复用所在卡片的按压源：按下标题行时整张卡片一起做按压回弹
    val fallbackSource = remember { MutableInteractionSource() }
    val pressSource = LocalCardPressSource.current ?: fallbackSource

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = pressSource,
                indication = null,
                onClick = onExpandToggle
            ),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(name, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Spacer(modifier = Modifier.width(8.dp))
                PluginTypeBadge(type)
                if (isDuplicate) {
                    Spacer(modifier = Modifier.width(6.dp))
                    PluginTagBadge("重复", colors.accentRed)
                }
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "V$version • ${if (isRunning) "运行中" else "未运行"} • 已加载${usageCount}次",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
        QEdgeSwitch(isRunning, onRunToggle)
    }
}

@Composable
internal fun PluginCardDetails(
    author: String,
    description: String,
    isAutoLoad: Boolean,
    usageCount: Int,
    onAutoLoadToggle: (Boolean) -> Unit
) {
    val colors = QEdgeTheme.colors

    Text("作者: $author", fontSize = 13.sp, color = colors.textSecondary)
    Spacer(modifier = Modifier.height(Dimens.PaddingSmall))
    Text(
        description.ifEmpty { "暂无描述" },
        fontSize = 13.sp,
        color = colors.textSecondary,
        lineHeight = 18.sp
    )
    Spacer(modifier = Modifier.height(12.dp))

    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            "QQ启动时自动加载",
            fontSize = 14.sp,
            color = colors.textPrimary,
            modifier = Modifier.weight(1f)
        )
        QEdgeSwitch(isAutoLoad, onAutoLoadToggle)
    }
    Spacer(modifier = Modifier.height(Dimens.PaddingSmall))
    Text(
        "已加载${usageCount}次",
        fontSize = 13.sp,
        color = colors.accentGreen
    )
}

@Composable
internal fun PluginCardActions(onDelete: () -> Unit, onReload: () -> Unit, onUpload: () -> Unit) {
    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        ActionButton("删除", onDelete, style = me.lengyu.qedge.ui.components.atoms.ActionButtonStyle.Danger)
        Spacer(modifier = Modifier.width(Dimens.PaddingSmall))
        ActionButton("重载", onReload, style = me.lengyu.qedge.ui.components.atoms.ActionButtonStyle.Primary)
        Spacer(modifier = Modifier.width(Dimens.PaddingSmall))
        ActionButton("上传", onUpload, style = me.lengyu.qedge.ui.components.atoms.ActionButtonStyle.Success)
    }
}
