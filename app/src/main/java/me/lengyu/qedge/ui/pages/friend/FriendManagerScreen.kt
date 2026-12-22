package me.lengyu.qedge.ui.pages.friend

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import me.lengyu.qedge.R
import me.lengyu.qedge.plugin.bean.FriendInfo
import me.lengyu.qedge.ui.components.dialogs.GlassDialog
import me.lengyu.qedge.ui.components.dialogs.glassDialogSurface
import me.lengyu.qedge.ui.components.molecules.QEdgeTopBar
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.qq.ExtraTool
import me.lengyu.qedge.utils.qq.FriendTool
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import java.net.URL
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/** 头像内存缓存：同一好友只下一次，避免列表滚动反复请求 */
private object FriendAvatarCache {
    private val cache = ConcurrentHashMap<String, Bitmap?>()

    fun get(uin: String): Bitmap? = cache[uin]

    fun put(uin: String, bitmap: Bitmap?) {
        cache[uin] = bitmap
    }
}

/**
 * 删除任务管理器：任务创建后在应用级后台协程里顺序执行，页面关闭也会继续跑完。
 * 每条删除后等待 500ms 再校验是否仍为好友，仍为好友则视为可能删除异常。
 */
private object FriendDeleteManager {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    fun delete(
        targets: List<FriendInfo>,
        onFinished: ((deleted: List<FriendInfo>, failed: List<FriendInfo>) -> Unit)? = null
    ) {
        if (targets.isEmpty() || _running.value) return
        _running.value = true
        scope.launch {
            val deleted = ArrayList<FriendInfo>()
            val failed = ArrayList<FriendInfo>()
            try {
                for (friend in targets) {
                    val ok = runCatching { FriendTool.deleteFriend(friend.uin) }.getOrDefault(false)
                    // 给服务端一点时间同步，再校验；仍能查到说明可能没删掉
                    delay(500)
                    val stillFriend = runCatching { FriendTool.isFriend(friend.uin) }.getOrDefault(true)
                    if (ok && !stillFriend) deleted.add(friend) else failed.add(friend)
                }
            } finally {
                _running.value = false
            }
            withContext(Dispatchers.Main) {
                Toasts.showCustomToast(
                    when {
                        failed.isEmpty() -> "已删除 ${deleted.size} 位好友"
                        deleted.isEmpty() -> "刚刚可能删除异常，请稍后重试"
                        else -> "已删除 ${deleted.size} 位，${failed.size} 位刚刚可能删除异常"
                    }
                )
                onFinished?.invoke(deleted, failed)
            }
        }
    }
}

private enum class SortMode(val label: String) {
    AZ("A-Z"),
    ZA("Z-A"),
    OFFICIAL("官方")
}

/** 展示名：备注和昵称同时存在时为「备注（昵称）」 */
private fun FriendInfo.displayName(): String {
    val nick = name.orEmpty()
    val mark = remark.orEmpty()
    return when {
        mark.isNotEmpty() && nick.isNotEmpty() && mark != nick -> "$mark（$nick）"
        mark.isNotEmpty() -> mark
        nick.isNotEmpty() -> nick
        else -> uin
    }
}

/** 排序用的名称：优先备注，其次昵称 */
private fun FriendInfo.sortBase(): String = remark.ifEmpty { name }.ifEmpty { uin }

/**
 * 排序 key：中文转全拼、英文保持原样，统一按字母序比较，
 * 这样中文和英文可以混在一起排，而不是分成两段。
 */
private fun FriendInfo.sortKey(): String {
    val base = sortBase()
    val pinyin = ExtraTool.getPinyin(base, 1)
    return (if (pinyin.isNotEmpty()) pinyin else base).lowercase(Locale.ROOT)
}

/** 名称是否以符号开头（标点、emoji 等）；这类统一排到最后 */
private fun startsWithSymbol(name: String): Boolean {
    val first = name.trim().firstOrNull() ?: return true
    return !first.isLetterOrDigit()
}

/**
 * 好友管理页：搜索、多选删除、排序、点击头像打开资料卡。
 * 从联系人页长按右上角「添加」按钮或模块首页开关进入。
 */
@Composable
fun FriendManagerScreen(onBackClick: () -> Unit) {
    val colors = QEdgeTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var friends by remember { mutableStateOf<List<FriendInfo>>(emptyList()) }
    var loading by remember { mutableStateOf(true) }
    var selected by remember { mutableStateOf<Set<String>>(emptySet()) }
    var query by remember { mutableStateOf("") }
    var sortMode by remember { mutableStateOf(SortMode.AZ) }
    var confirmTargets by remember { mutableStateOf<List<FriendInfo>?>(null) }
    var showHelp by remember { mutableStateOf(false) }

    val deleting by FriendDeleteManager.running.collectAsState()

    // 拼音转换要走反射，量不小；按好友列表缓存一次，排序比较时只查表
    val sortKeys = remember(friends) {
        friends.associate { it.uin to it.sortKey() }
    }
    // 以符号开头的统一排最后，不随 A-Z / Z-A 反转
    val symbolUins = remember(friends) {
        friends.filter { startsWithSymbol(it.sortBase()) }.map { it.uin }.toSet()
    }
    val visibleFriends = remember(friends, query, sortMode, sortKeys, symbolUins) {
        val q = query.trim()
        val filtered = if (q.isEmpty()) friends else friends.filter {
            it.uin.contains(q, ignoreCase = true) ||
                it.name.orEmpty().contains(q, ignoreCase = true) ||
                it.remark.orEmpty().contains(q, ignoreCase = true)
        }
        when (sortMode) {
            SortMode.AZ -> filtered.sortedWith { a, b ->
                val group = if (a.uin in symbolUins) 1 else 0
                val groupB = if (b.uin in symbolUins) 1 else 0
                if (group != groupB) group - groupB
                else {
                    val c = sortKeys[a.uin].orEmpty().compareTo(sortKeys[b.uin].orEmpty())
                    if (c != 0) c else a.uin.compareTo(b.uin)
                }
            }
            SortMode.ZA -> filtered.sortedWith { a, b ->
                val group = if (a.uin in symbolUins) 1 else 0
                val groupB = if (b.uin in symbolUins) 1 else 0
                if (group != groupB) group - groupB
                else {
                    val c = sortKeys[b.uin].orEmpty().compareTo(sortKeys[a.uin].orEmpty())
                    if (c != 0) c else b.uin.compareTo(a.uin)
                }
            }
            SortMode.OFFICIAL -> filtered
        }
    }

    fun loadFriends() {
        loading = true
        scope.launch {
            val list = withContext(Dispatchers.IO) {
                runCatching { FriendTool.getAllFriend() }.getOrElse {
                    LogUtils.e("FriendManager", "getAllFriend failed: ${it.message}")
                    emptyList()
                }
            }
            friends = list
            loading = false
        }
    }

    fun requestDelete(targets: List<FriendInfo>) {
        confirmTargets = null
        FriendDeleteManager.delete(targets) { deleted, _ ->
            val deletedUins = deleted.map { it.uin }.toSet()
            friends = friends.filter { it.uin !in deletedUins }
            selected = selected - deletedUins
        }
    }

    LaunchedEffect(Unit) { loadFriends() }

    BackHandler { onBackClick() }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.background)
            .windowInsetsPadding(WindowInsets.statusBars)
    ) {
        QEdgeTopBar(
            title = "好友管理",
            showBackButton = true,
            onBackClick = onBackClick,
            showThemeButton = false
        )

        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            // 搜索框
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 4.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.cardBackground)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SearchIcon(color = colors.textSecondary)
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.weight(1f)) {
                    if (query.isEmpty()) {
                        Text(
                            "搜索 QQ号 / 昵称 / 备注",
                            fontSize = 14.sp,
                            color = colors.textSecondary.copy(alpha = 0.7f)
                        )
                    }
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        singleLine = true,
                        textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                        cursorBrush = SolidColor(colors.accentBlue),
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                if (query.isNotEmpty()) {
                    Text(
                        "清除",
                        fontSize = 12.sp,
                        color = colors.accentBlue,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { query = "" }
                            .padding(horizontal = 6.dp, vertical = 4.dp)
                    )
                }
            }

            // 工具栏：全选 + 说明 + 排序
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(colors.cardBackground)
                    .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val allSelected = visibleFriends.isNotEmpty() && visibleFriends.all { it.uin in selected }
                SelectionMark(
                    selected = allSelected,
                    onClick = {
                        selected = if (allSelected) {
                            selected - visibleFriends.map { it.uin }.toSet()
                        } else {
                            selected + visibleFriends.map { it.uin }
                        }
                    }
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text(
                    "全选",
                    fontSize = 13.sp,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            selected = if (allSelected) {
                                selected - visibleFriends.map { it.uin }.toSet()
                            } else {
                                selected + visibleFriends.map { it.uin }
                            }
                        }
                        .padding(vertical = 2.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Image(
                    painter = painterResource(R.drawable.ic_friend_help),
                    contentDescription = "使用说明",
                    modifier = Modifier
                        .size(26.dp)
                        .clickable { showHelp = true }
                )
                Spacer(modifier = Modifier.weight(1f))
                val modes = SortMode.values()
                modes.forEachIndexed { index, mode ->
                    SortChip(
                        label = mode.label,
                        selected = sortMode == mode,
                        onClick = { sortMode = mode }
                    )
                    if (index != modes.lastIndex) Spacer(modifier = Modifier.width(6.dp))
                }
            }

            Text(
                text = when {
                    loading -> "正在加载好友列表…"
                    friends.isEmpty() -> "暂无好友"
                    query.isNotEmpty() -> "筛选出 ${visibleFriends.size} 位 · 已选 ${selected.size} 位"
                    else -> "共 ${friends.size} 位好友 · 已选 ${selected.size} 位"
                },
                fontSize = 12.sp,
                color = colors.textSecondary,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
            )

            when {
                loading -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = colors.accentBlue, strokeWidth = 2.dp)
                }

                friends.isEmpty() -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("暂无好友", fontSize = 14.sp, color = colors.textSecondary)
                }

                visibleFriends.isEmpty() -> Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text("没有匹配的好友", fontSize = 14.sp, color = colors.textSecondary)
                }

                else -> LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp)
                ) {
                    items(visibleFriends, key = { it.uin }) { friend ->
                        FriendRow(
                            friend = friend,
                            selected = friend.uin in selected,
                            onToggleSelect = {
                                selected = if (friend.uin in selected) selected - friend.uin
                                else selected + friend.uin
                            },
                            onOpenProfile = { openFriendProfile(context, friend.uin) },
                            onDelete = { confirmTargets = listOf(friend) }
                        )
                        Spacer(modifier = Modifier.height(6.dp))
                    }
                }
            }
        }

        // 底部批量操作条
        if (selected.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(colors.cardBackground)
                    .border(1.dp, colors.accentBlue.copy(alpha = 0.35f), RoundedCornerShape(18.dp))
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "已选 ${selected.size} 位好友",
                    fontSize = 14.sp,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.weight(1f))
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (deleting) colors.textSecondary.copy(alpha = 0.3f) else colors.accentRed)
                        .clickable(enabled = !deleting) {
                            confirmTargets = friends.filter { it.uin in selected }
                        }
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        if (deleting) "删除中…" else "删除",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = Color.White
                    )
                }
            }
        }
    }

    if (showHelp) {
        HelpDialog(onDismiss = { showHelp = false })
    }

    confirmTargets?.let { targets ->
        GlassDialog(onDismissRequest = { confirmTargets = null }) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .glassDialogSurface(RoundedCornerShape(20.dp))
                    .padding(20.dp)
            ) {
                Text("删除好友", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    text = if (targets.size == 1) {
                        "确定删除好友「${targets[0].displayName()}」吗？删除后不可恢复。"
                    } else {
                        val names = targets.take(3).joinToString("、") { it.displayName() }
                        val suffix = if (targets.size > 3) " 等 ${targets.size} 位" else ""
                        "确定删除「$names」$suffix 好友吗？删除后不可恢复。"
                    },
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    Text(
                        "取消",
                        fontSize = 14.sp,
                        color = colors.textSecondary,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { confirmTargets = null }
                            .padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.accentRed)
                            .clickable { requestDelete(targets) }
                            .padding(horizontal = 20.dp, vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text("删除", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun FriendRow(
    friend: FriendInfo,
    selected: Boolean,
    onToggleSelect: () -> Unit,
    onOpenProfile: () -> Unit,
    onDelete: () -> Unit
) {
    val colors = QEdgeTheme.colors
    val shape = RoundedCornerShape(14.dp)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(
                if (selected) colors.accentBlue.copy(alpha = 0.10f) else colors.cardBackground
            )
            .then(
                if (selected) Modifier.border(1.dp, colors.accentBlue.copy(alpha = 0.45f), shape)
                else Modifier
            )
            // 点击头像外、删除外的区域 = 勾选/取消
            .clickable(onClick = onToggleSelect)
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        SelectionMark(selected = selected, onClick = onToggleSelect)

        Spacer(modifier = Modifier.width(10.dp))

        // 只有头像打开资料卡
        Box(
            modifier = Modifier
                .clip(CircleShape)
                .clickable(onClick = onOpenProfile)
        ) {
            FriendAvatar(uin = friend.uin, fallback = friend.displayName(), size = 44.dp)
        }

        Spacer(modifier = Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = friend.displayName(),
                fontSize = 15.sp,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Text(
                text = friend.uin,
                fontSize = 12.sp,
                color = colors.textSecondary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.width(8.dp))

        Text(
            text = "删除",
            fontSize = 13.sp,
            color = colors.accentRed,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(onClick = onDelete)
                .padding(horizontal = 10.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun SelectionMark(selected: Boolean, onClick: () -> Unit) {
    val colors = QEdgeTheme.colors
    Box(
        modifier = Modifier
            .size(22.dp)
            .clip(CircleShape)
            .background(if (selected) colors.accentBlue else Color.Transparent)
            .border(
                width = 1.dp,
                color = if (selected) colors.accentBlue else colors.textSecondary.copy(alpha = 0.5f),
                shape = CircleShape
            )
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (selected) {
            Canvas(modifier = Modifier.size(11.dp)) {
                val stroke = 2.dp.toPx()
                drawLine(
                    Color.White,
                    start = Offset(size.width * 0.12f, size.height * 0.54f),
                    end = Offset(size.width * 0.42f, size.height * 0.84f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
                drawLine(
                    Color.White,
                    start = Offset(size.width * 0.42f, size.height * 0.84f),
                    end = Offset(size.width * 0.9f, size.height * 0.2f),
                    strokeWidth = stroke,
                    cap = StrokeCap.Round
                )
            }
        }
    }
}

@Composable
private fun SortChip(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = QEdgeTheme.colors
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(10.dp))
            .background(
                if (selected) colors.accentBlue.copy(alpha = 0.16f)
                else colors.textSecondary.copy(alpha = 0.08f)
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
            color = if (selected) colors.accentBlue else colors.textSecondary
        )
    }
}

/** 手绘放大镜图标：不依赖图标库 */
@Composable
private fun SearchIcon(color: Color) {
    Canvas(modifier = Modifier.size(18.dp)) {
        val stroke = 1.7.dp.toPx()
        drawCircle(
            color = color,
            radius = size.minDimension * 0.32f,
            center = Offset(size.width * 0.42f, size.height * 0.42f),
            style = Stroke(stroke)
        )
        drawLine(
            color = color,
            start = Offset(size.width * 0.64f, size.height * 0.64f),
            end = Offset(size.width * 0.86f, size.height * 0.86f),
            strokeWidth = stroke,
            cap = StrokeCap.Round
        )
    }
}

@Composable
private fun HelpDialog(onDismiss: () -> Unit) {
    val colors = QEdgeTheme.colors
    GlassDialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text("好友管理说明", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(12.dp))
            val tips = listOf(
                "点击好友行（头像、删除按钮以外的区域）：勾选 / 取消勾选",
                "点击头像：打开该好友的资料卡",
                "点击「删除」：删除该好友；勾选多人后可用底部「删除」批量删除",
                "右上角「全选」：勾选当前列表中的全部好友",
                "搜索框：支持按 QQ号、昵称、备注搜索",
                "排序：A-Z、Z-A（按备注/昵称），或官方返回顺序",
                "删除在后台排队执行，退出本页也会继续直到全部完成",
                "每条删除后会等 500ms 再校验，若仍是好友会提示「刚刚可能删除异常」"
            )
            tips.forEach { tip ->
                Row(modifier = Modifier.padding(vertical = 3.dp)) {
                    Text("•", fontSize = 13.sp, color = colors.accentBlue)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(tip, fontSize = 13.sp, color = colors.textSecondary)
                }
            }
            Spacer(modifier = Modifier.height(16.dp))
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.accentBlue)
                    .clickable(onClick = onDismiss)
                    .padding(vertical = 10.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("知道了", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Color.White)
            }
        }
    }
}

@Composable
private fun FriendAvatar(uin: String, fallback: String, size: Dp) {
    val colors = QEdgeTheme.colors
    var bitmap by remember(uin) { mutableStateOf(FriendAvatarCache.get(uin)) }

    LaunchedEffect(uin) {
        if (bitmap != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val url = URL("https://q1.qlogo.cn/g?b=qq&nk=$uin&s=100")
                url.openStream().use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
        if (loaded != null) {
            FriendAvatarCache.put(uin, loaded)
            bitmap = loaded
        }
    }

    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(CircleShape),
            contentScale = ContentScale.Crop
        )
    } else {
        Box(
            modifier = Modifier
                .size(size)
                .clip(CircleShape)
                .background(colors.textSecondary.copy(alpha = 0.18f)),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = fallback.firstOrNull()?.toString() ?: "?",
                fontSize = 16.sp,
                color = colors.textSecondary
            )
        }
    }
}

/** 打开好友资料卡：与首页「强制打开主页」一致，交给 QQ JumpActivity 解析 */
private fun openFriendProfile(context: Context, uin: String) {
    val activity = context as? Activity ?: QQCurrentEnv.getActivity() ?: return
    val uri = Uri.parse(
        "mqqapi://card/show_pslcard?src_type=internal&source=sharecard&version=1&uin=$uin"
    )
    val intent = Intent(Intent.ACTION_VIEW, uri).apply {
        setClassName(activity.packageName, "com.tencent.mobileqq.activity.JumpActivity")
    }
    runCatching { activity.startActivity(intent) }
        .onFailure {
            runCatching {
                activity.startActivity(Intent(Intent.ACTION_VIEW, uri).setPackage(activity.packageName))
            }.onFailure { e -> LogUtils.e("FriendManager", "open profile failed: ${e.message}") }
        }
}
