package me.lengyu.qedge.ui.pages.media

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.media.MediaMetadataRetriever
import android.os.Build
import android.net.Uri
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.util.LruCache
import android.widget.ImageView
import android.widget.VideoView
import java.io.FileInputStream
import java.util.concurrent.ConcurrentHashMap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.tencent.mobileqq.qqaudio.audioplayer.SilkPlayer
import com.tencent.mobileqq.utils.SilkCodecWrapper
import me.lengyu.qedge.plugin.view.MediaPanelLoader
import me.lengyu.qedge.R
import me.lengyu.qedge.ui.components.dialogs.GlassDialog
import me.lengyu.qedge.ui.components.dialogs.glassDialogSurface
import me.lengyu.qedge.ui.core.adaptive.dialogWidth
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.qq.MsgTool
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.utils.qq.SilkPlayerProxy
import java.io.File

/**
 * 平板适配：缩略图每行张数随屏幕宽度增加（手机 5 张，折叠屏 6~8 张，平板 10 张），
 * 否则平板上每张缩略图会被拉得过大、一屏看不到几张。
 */
@Composable
private fun mediaColumnsPerRow(): Int {
    // 面板本身限宽 ContentMaxWidth，所以用「屏幕宽度与上限取小」估算真实可用宽度
    val width = minOf(LocalConfiguration.current.screenWidthDp, 900)
    return when {
        width >= 840 -> 8
        width >= 620 -> 6
        else -> 5
    }
}

/**
 * 表情/语音/视频综合面板内容。
 * 表情栏：本地图库 + 服务器热门合集；语音/视频预留。
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MediaPanelContent(contact: MediaPanelLoader.PanelContact, onDismiss: () -> Unit) {
    val colors = QEdgeTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val defaultTabKey = remember { ModuleConfig.getString(MediaPanelLoader.KEY_DEFAULT_TAB, "img") }
    var tab by remember {
        mutableIntStateOf(
            when (defaultTabKey) {
                "voice" -> 1
                "video" -> 2
                else -> 0
            }
        )
    }

    // 表情栏数据
    var collections by remember { mutableStateOf<List<MediaPanelLoader.MediaCollection>>(emptyList()) }
    var collectionsLoaded by remember { mutableStateOf(false) }
    var galleryFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    // 本地图库按文件夹分组：null = 图库根目录，否则是当前进入的子文件夹
    var galleryFolder by remember { mutableStateOf<File?>(null) }
    var galleryFolders by remember { mutableStateOf<List<File>>(emptyList()) }

    // QQ 收藏表情（本地图库里的「合集」入口），预览优先本地路径，文件不存在时用链接
    var favEmos by remember { mutableStateOf<List<MediaPanelLoader.FavEmo>>(emptyList()) }

    // 导航：0=主界面 1=本地图库 2=某合集详情 3=QQ收藏表情
    var nav by remember { mutableIntStateOf(0) }
    var currentCollection by remember { mutableStateOf<MediaPanelLoader.MediaCollection?>(null) }
    var collectionItems by remember { mutableStateOf<List<MediaPanelLoader.MediaItem>>(emptyList()) }

    // 详情弹窗
    var detail by remember { mutableStateOf<DetailTarget?>(null) }

    // 语音/视频详情弹窗
    var audioDetail by remember { mutableStateOf<DetailTarget?>(null) }
    var audioDetailType by remember { mutableStateOf("voice") }

    // 本地语音/视频重命名后触发面板重新加载
    var audioRefreshKey by remember { mutableIntStateOf(0) }

    // 搜索（结果直接展示在面板内，不再弹窗）
    var searchMode by remember { mutableStateOf(false) }
    var searchType by remember { mutableStateOf("img") }

    fun sendImage(target: String) {
        scope.launch(Dispatchers.IO) {
            try {
                MsgTool.sendPic(contact.peerUin, target, contact.chatType)
                Toasts.toast("已发送")
            } catch (e: Throwable) {
                LogUtils.e("MediaPanelContent", "sendImage failed: " + e.message)
                Toasts.toast("发送失败: " + e.message)
            }
        }
    }

    fun sendVoice(target: String) {
        scope.launch(Dispatchers.IO) {
            try {
                MsgTool.sendPtt(contact.peerUin, target, contact.chatType)
                Toasts.toast("已发送")
            } catch (e: Throwable) {
                LogUtils.e("MediaPanelContent", "sendVoice failed: " + e.message)
                Toasts.toast("发送失败: " + e.message)
            }
        }
    }

    fun sendVideo(target: String) {
        scope.launch(Dispatchers.IO) {
            try {
                MsgTool.sendVideo(contact.peerUin, target, contact.chatType)
                Toasts.toast("已发送")
            } catch (e: Throwable) {
                LogUtils.e("MediaPanelContent", "sendVideo failed: " + e.message)
                Toasts.toast("发送失败: " + e.message)
            }
        }
    }

    fun copyText(text: String) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        cm?.setPrimaryClip(ClipData.newPlainText("media", text))
        Toasts.toast("已复制")
    }

    LaunchedEffect(tab) {
        if (tab == 0 && !collectionsLoaded) {
            collectionsLoaded = true
            collections = withContext(Dispatchers.IO) {
                MediaPanelLoader.MediaApi.fetchCollections("img", 200)
            }
        }
    }

    LaunchedEffect(nav, galleryFolder) {
        if (nav == 1) {
            val folder = galleryFolder
            val (folders, files) = withContext(Dispatchers.IO) {
                listDirEntries(folder ?: File(MediaPanelLoader.MediaImageCache.galleryDir()))
            }
            galleryFolders = folders
            galleryFiles = files
            // 根目录顺便预读一次收藏表情数量，供入口行显示
            if (folder == null && favEmos.isEmpty()) {
                favEmos = withContext(Dispatchers.IO) { MediaPanelLoader.FavEmoRepo.list() }
            }
        } else if (nav == 2 && currentCollection != null) {
            val c = currentCollection
            if (c != null) {
                collectionItems = withContext(Dispatchers.IO) {
                    MediaPanelLoader.MediaApi.fetchCollectionItems(c.name, "img")
                }
            }
        } else if (nav == 3) {
            favEmos = withContext(Dispatchers.IO) { MediaPanelLoader.FavEmoRepo.list() }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .fillMaxSize()
            .background(colors.background)
            .padding(top = 12.dp)
    ) {
        // 顶部拖拽条
        Box(
            Modifier
                .align(Alignment.CenterHorizontally)
                .size(width = 40.dp, height = 4.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(colors.textSecondary.copy(0.3f))
        )
        Spacer(Modifier.height(12.dp))

        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                "综合面板",
                Modifier.weight(1f),
                colors.textPrimary,
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold
            )
            SearchIconButton {
                searchType = when (tab) { 0 -> "img"; 1 -> "voice"; else -> "video" }
                searchMode = true
            }
        }
        Spacer(Modifier.height(12.dp))

        if (searchMode) {
            SearchPage(
                type = searchType,
                onOpenDetail = { url -> detail = DetailTarget.Network(url) },
                onOpenAudio = { t -> audioDetail = t; audioDetailType = searchType },
                onSendTarget = { url ->
                    when (searchType) {
                        "voice" -> sendVoice(url)
                        "video" -> sendVideo(url)
                        else -> sendImage(url)
                    }
                },
                onBack = { searchMode = false }
            )
        } else {
            // 三栏切换
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                TabButton("表情", tab == 0) { tab = 0 }
                TabButton("语音", tab == 1) { tab = 1 }
                TabButton("视频", tab == 2) { tab = 2 }
            }
            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = colors.textSecondary.copy(0.08f))

            when (tab) {
                0 -> EmojiPanel(
                    nav = nav,
                    collections = collections,
                    galleryFiles = galleryFiles,
                    galleryFolders = galleryFolders,
                    galleryFolder = galleryFolder,
                    collection = currentCollection,
                    collectionItems = collectionItems,
                    favEmos = favEmos,
                    onOpenLocal = { galleryFolder = null; nav = 1 },
                    onOpenCollection = { c -> currentCollection = c; nav = 2 },
                    onOpenFav = { nav = 3 },
                    onBackFav = { nav = 1 },
                    onEnterFolder = { galleryFolder = it },
                    onLeaveFolder = {
                        galleryFolder = galleryFolder?.parentFile
                            ?.takeIf { it.absolutePath != MediaPanelLoader.MediaImageCache.galleryDir() }
                    },
                    onBack = { nav = 0; currentCollection = null; galleryFolder = null },
                    onTapItem = { detail = DetailTarget.Network(it) },
                    onTapLocal = { detail = DetailTarget.Local(it) },
                    onTapFav = { key ->
                        val emo = favEmos.firstOrNull { it.emoPath == key || it.url == key }
                        if (emo != null) {
                            detail = if (emo.url.isNotEmpty()) {
                                DetailTarget.Network(emo.url)
                            } else {
                                DetailTarget.Local(File(emo.preview))
                            }
                        }
                    },
                    onLongSend = { sendImage(it) },
                    onSearch = { searchType = "img"; searchMode = true }
                )
                1 -> AudioPanel("voice", ::sendVoice, onOpenDetail = { t -> audioDetail = t; audioDetailType = "voice" }, onSearch = { searchType = "voice"; searchMode = true }, refreshTrigger = audioRefreshKey)
                2 -> AudioPanel("video", ::sendVideo, onOpenDetail = { t -> audioDetail = t; audioDetailType = "video" }, onSearch = { searchType = "video"; searchMode = true }, refreshTrigger = audioRefreshKey)
            }
        }
    }

    detail?.let { target ->
        MediaDetailDialog(
            target = target,
            onCopy = { copyText(it) },
            onDownload = { url ->
                scope.launch(Dispatchers.IO) {
                    val saved = MediaPanelLoader.MediaImageCache.saveToGallery(url, context)
                    if (saved != null) Toasts.toast("已保存到本地图库") else Toasts.toast("保存失败")
                }
            },
            onSend = { sendImage(it) },
            onDelete = {
                val f = (target as? DetailTarget.Local)?.file
                if (f != null) {
                    scope.launch(Dispatchers.IO) {
                        val ok = MediaPanelLoader.MediaImageCache.deleteFromGallery(f.absolutePath, context)
                        withContext(Dispatchers.Main) {
                            if (ok) {
                                galleryFiles = galleryFiles.filterNot { it.absolutePath == f.absolutePath }
                                Toasts.toast("已删除")
                            } else {
                                Toasts.toast("删除失败")
                            }
                            detail = null
                        }
                    }
                }
            },
            onRenamed = { newFile ->
                galleryFiles = galleryFiles.map { if (it == (target as? DetailTarget.Local)?.file) newFile else it }
            },
            onDismiss = { detail = null }
        )
    }

    audioDetail?.let { target ->
        AudioDetailDialog(
            type = audioDetailType,
            target = target,
            onCopy = { copyText(it) },
            onSend = {
                when (audioDetailType) {
                    "voice" -> sendVoice(it)
                    "video" -> sendVideo(it)
                    else -> sendImage(it)
                }
            },
            onRenamed = { audioRefreshKey++ },
            onDismiss = { audioDetail = null }
        )
    }
}

@Composable
private fun RowScope.TabButton(label: String, selected: Boolean, onClick: () -> Unit) {
    val colors = QEdgeTheme.colors
    Box(
        Modifier
            .weight(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) colors.accentBlue else colors.cardBackground)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(
            label,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
            color = if (selected) androidx.compose.ui.graphics.Color.White else colors.textPrimary
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmojiPanel(
    nav: Int,
    collections: List<MediaPanelLoader.MediaCollection>,
    galleryFiles: List<File>,
    galleryFolders: List<File>,
    galleryFolder: File?,
    collection: MediaPanelLoader.MediaCollection?,
    collectionItems: List<MediaPanelLoader.MediaItem>,
    favEmos: List<MediaPanelLoader.FavEmo>,
    onOpenLocal: () -> Unit,
    onOpenCollection: (MediaPanelLoader.MediaCollection) -> Unit,
    onOpenFav: () -> Unit,
    onBackFav: () -> Unit,
    onEnterFolder: (File) -> Unit,
    onLeaveFolder: () -> Unit,
    onBack: () -> Unit,
    onTapItem: (String) -> Unit,
    onTapLocal: (File) -> Unit,
    onTapFav: (String) -> Unit,
    onLongSend: (String) -> Unit,
    onSearch: () -> Unit
) {
    val colors = QEdgeTheme.colors
    val scope = rememberCoroutineScope()
    val context = LocalContext.current

    // 本地图库上传相关状态
    var selecting by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var showTagDialog by remember { mutableStateOf(false) }
    // 上传目标：false = 本地图库，true = QQ 收藏表情
    var uploadFav by remember { mutableStateOf(false) }

    // QQ 收藏表情多选上传状态
    var favSelecting by remember { mutableStateOf(false) }
    var favSelected by remember { mutableStateOf(setOf<String>()) }

    // 网络图集多选下载状态
    var netSelecting by remember { mutableStateOf(false) }
    var netSelected by remember { mutableStateOf(setOf<String>()) }
    var netDownloading by remember { mutableStateOf(false) }

    fun toggleSelect(path: String) {
        selected = if (path in selected) selected - path else selected + path
    }

    fun toggleNetSelect(url: String) {
        netSelected = if (url in netSelected) netSelected - url else netSelected + url
    }

    fun doNetDownload(context: Context) {
        if (netSelected.isEmpty() || netDownloading) return
        val urls = netSelected.toList()
        netDownloading = true
        scope.launch(Dispatchers.IO) {
            var count = 0
            for (url in urls) {
                val saved = MediaPanelLoader.MediaImageCache.saveToGallery(url, context)
                if (saved != null) count++
            }
            withContext(Dispatchers.Main) {
                netDownloading = false
                netSelecting = false
                netSelected = emptySet()
                Toasts.toast(if (count > 0) "已保存 $count 张到本地图库" else "保存失败")
            }
        }
    }

    fun doUpload(collection: String, tags: List<String>) {
        if (selected.isEmpty() || collection.isEmpty()) return
        val paths = selected.toList()
        val uin = QQCurrentEnv.getCurrentUin()
        // 先退出选择态（避免重复点击），再交给模块级作用域异步上传：关掉面板也继续，完成时再提示
        selected = emptySet()
        selecting = false
        showTagDialog = false
        Toasts.toast("表情开始上传 ${paths.size} 张，可关闭面板等待完成")
        MediaPanelLoader.MediaUploader.upload(collection, paths, tags, "img", uin)
    }

    fun doFavUpload(collection: String, tags: List<String>) {
        if (favSelected.isEmpty() || collection.isEmpty()) return
        val emos = favEmos.filter { it.emoPath.ifEmpty { it.url } in favSelected }
        if (emos.isEmpty()) return
        val uin = QQCurrentEnv.getCurrentUin()
        favSelected = emptySet()
        favSelecting = false
        showTagDialog = false
        Toasts.toast("收藏表情开始上传 ${emos.size} 张，可关闭面板等待完成")
        MediaPanelLoader.MediaUploader.uploadFavEmos(collection, emos, tags, uin)
    }

    Box(Modifier.fillMaxSize()) {
        when (nav) {
            1 -> {
                // 本地图库
                Column(Modifier.fillMaxSize()) {
                    PanelHeader(
                        galleryFolder?.name ?: "本地图库",
                        {
                            selecting = false
                            selected = emptySet()
                            showTagDialog = false
                            // 在子文件夹里返回上一层，否则退出本地图库
                            if (galleryFolder != null) onLeaveFolder() else onBack()
                        },
                        onSearch
                    )
                    if (!selecting) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, bottom = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // 左侧灰色小字提醒：如何保存/导入图片
                            Text(
                                "保存：长按图片选「保存」/合集详情「下载图片」\n导入：图片放入 " +
                                    QQCurrentEnv.getMediaPath() + "QEdge/Pictures/ 即自动显示",
                                fontSize = 10.sp,
                                lineHeight = 14.sp,
                                color = colors.textSecondary.copy(alpha = 0.8f),
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(10.dp))
                            // 右侧略小的上传按钮
                            Box(
                                Modifier
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(colors.accentBlue)
                                    .combinedClickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { selecting = true; uploadFav = false }
                                    )
                                    .padding(horizontal = 14.dp, vertical = 8.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    "上传图片",
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = androidx.compose.ui.graphics.Color.White
                                )
                            }
                        }
                    }
                    // 根目录下多一个「QQ收藏表情」合集入口
                    if (galleryFolder == null) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp, vertical = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.cardBackground)
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = onOpenFav
                                )
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                "QQ收藏表情",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Spacer(Modifier.weight(1f))
                            if (favEmos.isNotEmpty()) {
                                Text("${favEmos.size}", fontSize = 12.sp, color = colors.textSecondary)
                                Spacer(Modifier.width(6.dp))
                            }
                            Text("›", fontSize = 18.sp, color = colors.textSecondary)
                        }
                    }
                    if (galleryFiles.isEmpty() && galleryFolders.isEmpty()) {
                        EmptyHint(
                            when {
                                galleryFolder != null -> "此文件夹为空"
                                selecting -> "本地图库为空"
                                else -> "本地图库为空，可在网络图库详情中下载保存"
                            }
                        )
                    } else {
                        // chunked 结果缓存，避免每次重组重新分块并生成新列表
                        val perRow = mediaColumnsPerRow()
                        val folderRows = remember(galleryFolders, perRow) { galleryFolders.chunked(perRow) }
                        val galleryRows = remember(galleryFiles, perRow) { galleryFiles.chunked(perRow) }
                        LazyColumn(
                            Modifier.weight(1f).padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(folderRows, key = { row -> "dir:" + row.first().absolutePath }) { row ->
                                FolderTileRow(row, onTap = onEnterFolder)
                            }
                            items(galleryRows, key = { row -> "img:" + row.first().absolutePath }) { row ->
                                MediaThumbRow(
                                    row.map { MediaCell(it.absolutePath, it.absolutePath, null) },
                                    onTap = { cell ->
                                        if (selecting) toggleSelect(cell.key)
                                        else onTapLocal(File(cell.key))
                                    },
                                    onLong = { cell ->
                                        if (!selecting) onLongSend(cell.key)
                                    },
                                    isMarked = { cell -> cell.key in selected }
                                )
                            }
                        }
                    }
                    if (selecting) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DetailButton("取消", colors.textSecondary, Modifier.weight(1f)) {
                                selecting = false
                                selected = emptySet()
                            }
                            DetailButton(
                                "上传 (${selected.size})",
                                colors.accentBlue,
                                Modifier.weight(1f)
                            ) {
                                if (selected.isEmpty()) {
                                    Toasts.toast("请先选择要上传的图片")
                                } else {
                                    showTagDialog = true
                                }
                            }
                        }
                    }
                }
            }
        2 -> {
            // 合集详情
            val name = collection?.name ?: ""
            Column(Modifier.fillMaxSize()) {
                PanelHeader(
                    name,
                    onBack,
                    onSearch
                )
                if (!netSelecting) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.accentGreen)
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { netSelecting = true }
                            )
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "下载图片",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = androidx.compose.ui.graphics.Color.White
                        )
                    }
                }
                if (collectionItems.isEmpty()) {
                    EmptyHint("该合集暂无资源")
                } else {
                    val perRow = mediaColumnsPerRow()
                    val itemRows = remember(collectionItems, perRow) { collectionItems.chunked(perRow) }
                    LazyColumn(
                        Modifier.weight(1f).padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(itemRows) { row ->
                            MediaThumbRow(
                                row.map { MediaCell(it.url, it.url, null) },
                                onTap = { cell ->
                                    if (netSelecting) toggleNetSelect(cell.key)
                                    else onTapItem(cell.key)
                                },
                                onLong = { cell ->
                                    if (!netSelecting) onLongSend(cell.key)
                                },
                                isMarked = { cell -> cell.key in netSelected }
                            )
                        }
                    }
                }
                if (netSelecting) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DetailButton("取消", colors.textSecondary, Modifier.weight(1f)) {
                            netSelecting = false
                            netSelected = emptySet()
                        }
                        DetailButton(
                            if (netDownloading) "下载中…" else "下载 (${netSelected.size})",
                            colors.accentGreen,
                            Modifier.weight(1f)
                        ) {
                            if (!netDownloading) {
                                if (netSelected.isEmpty()) {
                                    Toasts.toast("请先选择要下载的图片")
                                } else {
                                    doNetDownload(context)
                                }
                            }
                        }
                    }
                }
            }
        }
        3 -> {
            // QQ 收藏表情：预览优先本地文件，本地不存在时用链接
            Column(Modifier.fillMaxSize()) {
                PanelHeader(
                    if (favEmos.isEmpty()) "QQ收藏表情" else "QQ收藏表情 (${favEmos.size})",
                    {
                        favSelecting = false
                        favSelected = emptySet()
                        showTagDialog = false
                        onBackFav()
                    }
                )
                if (!favSelecting && favEmos.isNotEmpty()) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 16.dp, end = 16.dp, bottom = 6.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.accentBlue)
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = { favSelecting = true }
                            )
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            "上传表情",
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = androidx.compose.ui.graphics.Color.White
                        )
                    }
                }
                if (favEmos.isEmpty()) {
                    EmptyHint("暂无收藏表情")
                } else {
                    val perRow = mediaColumnsPerRow()
                    val favRows = remember(favEmos, perRow) { favEmos.chunked(perRow) }
                    LazyColumn(
                        Modifier.weight(1f).padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(
                            favRows,
                            key = { row -> "fav:" + row.first().md5 + row.first().emoPath }
                        ) { row ->
                            MediaThumbRow(
                                row.map { MediaCell(it.emoPath.ifEmpty { it.url }, it.preview, null) },
                                onTap = { cell ->
                                    if (favSelecting) {
                                        favSelected = if (cell.key in favSelected) {
                                            favSelected - cell.key
                                        } else {
                                            favSelected + cell.key
                                        }
                                    } else {
                                        onTapFav(cell.key)
                                    }
                                },
                                onLong = { cell ->
                                    if (!favSelecting) onLongSend(cell.key)
                                },
                                isMarked = { cell -> cell.key in favSelected }
                            )
                        }
                    }
                }
                if (favSelecting) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        DetailButton("取消", colors.textSecondary, Modifier.weight(1f)) {
                            favSelecting = false
                            favSelected = emptySet()
                        }
                        DetailButton(
                            "上传 (${favSelected.size})",
                            colors.accentBlue,
                            Modifier.weight(1f)
                        ) {
                            if (favSelected.isEmpty()) {
                                Toasts.toast("请先选择要上传的表情")
                            } else {
                                uploadFav = true
                                showTagDialog = true
                            }
                        }
                    }
                }
            }
        }
        else -> {
            // 主界面：本地图库 + 热门合集
            val perRow = mediaColumnsPerRow()
            val collectionRows = remember(collections, perRow) { collections.chunked(perRow) }
            LazyColumn(
                Modifier.fillMaxSize().padding(horizontal = 16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .background(colors.cardBackground)
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onOpenLocal
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("本地图库", fontSize = 15.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                        Spacer(Modifier.weight(1f))
                        Text("›", fontSize = 18.sp, color = colors.textSecondary)
                    }
                }

                item {
                    Text(
                        "热门合集",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                }

                if (collections.isEmpty()) {
                    item { EmptyHint("暂无服务器合集") }
                } else {
                    items(collectionRows) { row ->
                        MediaThumbRow(
                            row.map {
                                MediaCell(
                                    it.name,
                                    it.cover,
                                    it.name,
                                    it.tags.joinToString(", ").takeIf { s -> s.isNotEmpty() }
                                )
                            },
                            onTap = { c -> collections.firstOrNull { it.name == c.key }?.let(onOpenCollection) },
                            onLong = {}
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            }
        }
        }
        if (showTagDialog) {
            UploadTagDialog(
                count = if (uploadFav) favSelected.size else selected.size,
                onConfirm = { c, t ->
                    if (uploadFav) doFavUpload(c, t) else doUpload(c, t)
                },
                onDismiss = { showTagDialog = false }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaThumbRow(
    cells: List<MediaCell>,
    onTap: (MediaCell) -> Unit,
    onLong: (MediaCell) -> Unit,
    isMarked: (MediaCell) -> Boolean = { false }
) {
    val colors = QEdgeTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        cells.forEach { cell ->
            Column(
                Modifier.weight(1f)
            ) {
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .let {
                            if (isMarked(cell)) {
                                it.border(2.dp, colors.accentBlue, RoundedCornerShape(10.dp))
                            } else {
                                it
                            }
                        }
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.cardBackground)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onTap(cell) },
                            onLongClick = { onLong(cell) }
                        )
                ) {
                    AnimatedImage(cell.image, Modifier.fillMaxSize(), ContentScale.Crop, thumbnail = true)
                    if (isMarked(cell)) {
                        Box(
                            Modifier
                                .align(Alignment.TopEnd)
                                .padding(4.dp)
                                .size(20.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.accentBlue),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "✓",
                                fontSize = 12.sp,
                                fontWeight = FontWeight.Bold,
                                color = androidx.compose.ui.graphics.Color.White
                            )
                        }
                    }
                }
                if (cell.label != null) {
                    Text(
                        cell.label,
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 4.dp),
                        color = colors.textPrimary,
                        fontSize = 11.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (cell.subLabel != null) {
                    Text(
                        cell.subLabel,
                        Modifier
                            .fillMaxWidth()
                            .padding(top = 2.dp),
                        color = colors.textSecondary,
                        fontSize = 10.sp,
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
        repeat(5 - cells.size) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun PanelHeader(title: String, onBack: () -> Unit, onSearch: (() -> Unit)? = null) {
    val colors = QEdgeTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(colors.cardBackground)
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onBack
                )
                .padding(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Text("返回", fontSize = 13.sp, color = colors.accentBlue)
        }
        Spacer(Modifier.padding(start = 12.dp))
        Text(
            title,
            Modifier.weight(1f),
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        if (onSearch != null) {
            SearchIconButton(onClick = onSearch)
        }
    }
}

/** 文件夹行：本地语音/视频列表里的子文件夹 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderRow(name: String, onClick: () -> Unit) {
    val colors = QEdgeTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.cardBackground)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Image(painterResource(R.drawable.folder), contentDescription = null, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(10.dp))
        Text(
            name,
            Modifier.weight(1f),
            fontSize = 14.sp,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text("›", fontSize = 18.sp, color = colors.accentBlue)
    }
}

/** 文件夹格子：本地图库网格里的子文件夹，与图片格子等宽 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FolderTileRow(folders: List<File>, onTap: (File) -> Unit) {
    val colors = QEdgeTheme.colors
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        folders.forEach { dir ->
            Column(Modifier.weight(1f)) {
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(10.dp))
                        .background(colors.cardBackground)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onTap(dir) }
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Image(painterResource(R.drawable.folder), contentDescription = null, modifier = Modifier.size(32.dp))
                }
                Text(
                    dir.name,
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    color = colors.textPrimary,
                    fontSize = 11.sp,
                    textAlign = TextAlign.Center,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        // 补足空位，保持和图片格子一样的列宽
        repeat((5 - folders.size).coerceAtLeast(0)) { Spacer(Modifier.weight(1f)) }
    }
}

@Composable
private fun EmptyHint(text: String) {
    val colors = QEdgeTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .padding(vertical = 40.dp),
        Alignment.Center
    ) {
        Text(text, fontSize = 14.sp, color = colors.textSecondary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchIconButton(onClick: () -> Unit) {
    val colors = QEdgeTheme.colors
    Box(
        Modifier
            .size(36.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.cardBackground)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painterResource(R.drawable.ic_search),
            "搜索",
            Modifier.size(20.dp),
            colors.textPrimary
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun SearchPage(
    type: String,
    onOpenDetail: (String) -> Unit,
    onOpenAudio: (DetailTarget) -> Unit,
    onSendTarget: (String) -> Unit,
    onBack: () -> Unit
) {
    val colors = QEdgeTheme.colors
    val scope = rememberCoroutineScope()
    var query by remember(type) { mutableStateOf("") }
    var results by remember(type) { mutableStateOf<List<MediaPanelLoader.MediaCollection>>(emptyList()) }
    var searched by remember(type) { mutableStateOf(false) }
    var viewCollection by remember(type) { mutableStateOf<MediaPanelLoader.MediaCollection?>(null) }
    var viewItems by remember(type) { mutableStateOf<List<MediaPanelLoader.MediaItem>>(emptyList()) }

    fun doSearch() {
        val kw = query.trim()
        if (kw.isEmpty()) {
            Toasts.toast("请输入搜索关键词")
            return
        }
        scope.launch(Dispatchers.IO) {
            val r = MediaPanelLoader.MediaApi.searchCollections(type, kw)
            withContext(Dispatchers.Main) {
                results = r
                searched = true
            }
        }
    }

    fun openCollection(c: MediaPanelLoader.MediaCollection) {
        viewCollection = c
        viewItems = emptyList()
        scope.launch(Dispatchers.IO) {
            val items = MediaPanelLoader.MediaApi.fetchCollectionItems(c.name, type)
            withContext(Dispatchers.Main) { viewItems = items }
        }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(colors.cardBackground)
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = { if (viewCollection != null) viewCollection = null else onBack() }
                    )
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(if (viewCollection != null) "返回" else "关闭", fontSize = 13.sp, color = colors.accentBlue)
            }
            Spacer(Modifier.padding(start = 12.dp))
            Text(
                viewCollection?.name ?: "搜索合集",
                Modifier.weight(1f),
                fontSize = 16.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }

        if (viewCollection == null) {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.cardBackground)
                        .padding(horizontal = 14.dp, vertical = 10.dp)
                ) {
                    BasicTextField(
                        value = query,
                        onValueChange = { query = it },
                        textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        decorationBox = { inner ->
                            if (query.isEmpty()) {
                                Text("输入关键词", fontSize = 14.sp, color = colors.textSecondary)
                            }
                            inner()
                        }
                    )
                }
                Spacer(Modifier.padding(start = 8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .background(colors.accentBlue)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { doSearch() }
                        )
                        .padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Text("搜索", fontSize = 14.sp, fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color.White)
                }
            }
            Spacer(Modifier.height(12.dp))

            if (!searched) {
                EmptyHint("输入关键词搜索合集")
            } else if (results.isEmpty()) {
                EmptyHint("未找到相关合集")
            } else {
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(results) { c ->
                        CollectionRow(c) { openCollection(c) }
                    }
                }
            }
        } else {
            if (viewItems.isEmpty()) {
                EmptyHint("该合集暂无资源")
            } else if (type == "img") {
                val perRow = mediaColumnsPerRow()
                val viewRows = remember(viewItems, perRow) { viewItems.chunked(perRow) }
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(viewRows) { row ->
                        MediaThumbRow(
                            row.map { MediaCell(it.url, it.url, null) },
                            onTap = { cell -> onOpenDetail(cell.key) },
                            onLong = { cell -> onSendTarget(cell.key) }
                        )
                        Spacer(Modifier.height(4.dp))
                    }
                }
            } else {
                LazyColumn(
                    Modifier
                        .weight(1f)
                        .padding(horizontal = 16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(viewItems) { it ->
                        AudioRow(
                            it.url.substringAfterLast('/'),
                            onClick = { onOpenAudio(DetailTarget.Network(it.url)) },
                            onLongClick = { onSendTarget(it.url) }
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AudioPanel(type: String, onSend: (String) -> Unit, onOpenDetail: (DetailTarget) -> Unit, onSearch: () -> Unit, refreshTrigger: Int = 0) {
    val colors = QEdgeTheme.colors
    val context = LocalContext.current

    var collections by remember(type) { mutableStateOf<List<MediaPanelLoader.MediaCollection>>(emptyList()) }
    var loaded by remember(type) { mutableStateOf(false) }
    var localFiles by remember(type) { mutableStateOf<List<File>>(emptyList()) }
    // 本地资源按文件夹分组：null = 根目录（Ptts / Videos），否则是当前进入的子文件夹
    var currentDir by remember(type) { mutableStateOf<File?>(null) }
    var folders by remember(type) { mutableStateOf<List<File>>(emptyList()) }
    var nav by remember(type) { mutableIntStateOf(0) }
    var current by remember(type) { mutableStateOf<MediaPanelLoader.MediaCollection?>(null) }
    var items by remember(type) { mutableStateOf<List<MediaPanelLoader.MediaItem>>(emptyList()) }

    // 本地文件多选上传状态
    var selecting by remember(type) { mutableStateOf(false) }
    var selected by remember(type) { mutableStateOf(setOf<String>()) }
    var showTagDialog by remember(type) { mutableStateOf(false) }

    fun toggleSelect(path: String) {
        selected = if (path in selected) selected - path else selected + path
    }

    fun doUpload(collection: String, tags: List<String>) {
        if (selected.isEmpty() || collection.isEmpty()) return
        val paths = selected.toList()
        val uin = QQCurrentEnv.getCurrentUin()
        // 先退出选择态（避免重复点击），再交给模块级作用域异步上传：关掉面板也继续，完成时再提示
        selected = emptySet()
        selecting = false
        showTagDialog = false
        Toasts.toast("${if (type == "voice") "语音" else "视频"}开始上传 ${paths.size} 个，可关闭面板等待完成")
        MediaPanelLoader.MediaUploader.upload(collection, paths, tags, type, uin)
    }

    // 本地资源根目录（Ptts / Videos）
    val rootDir = remember(type) { File(MediaPanelLoader.MediaFileCache.dirFor(type)) }

    suspend fun loadLocalEntries() {
        val (dirs, files) = withContext(Dispatchers.IO) { listDirEntries(currentDir ?: rootDir) }
        folders = dirs
        localFiles = files
    }

    LaunchedEffect(type, currentDir) {
        if (!loaded) {
            loaded = true
            // 列本地文件前先要宿主的读取权限
            if (!ensureHostMediaPermission(context, type)) {
                Toasts.toast("未授予存储权限，无法读取本地文件")
            }
            collections = withContext(Dispatchers.IO) { MediaPanelLoader.MediaApi.fetchCollections(type, 200) }
        }
        loadLocalEntries()
    }

    // 本地文件重命名/删除后重新加载当前目录
    LaunchedEffect(refreshTrigger) {
        if (refreshTrigger > 0) loadLocalEntries()
    }

    LaunchedEffect(type, nav, current) {
        if (nav == 1 && current != null) {
            val c = current
            if (c != null) {
                items = withContext(Dispatchers.IO) {
                    MediaPanelLoader.MediaApi.fetchCollectionItems(c.name, type)
                }
            }
        }
    }

    Box(Modifier.fillMaxSize()) {
        when (nav) {
            0 -> {
                Column(Modifier.fillMaxSize()) {
                    if (!selecting) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 4.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.accentBlue)
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { selecting = true }
                                )
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                if (type == "voice") "上传语音" else "上传视频",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = androidx.compose.ui.graphics.Color.White
                            )
                        }
                    }
                    LazyColumn(
                        Modifier
                            .weight(1f)
                            .padding(horizontal = 16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        item {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (currentDir != null) {
                                    Box(
                                        Modifier
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(colors.cardBackground)
                                            .combinedClickable(
                                                interactionSource = remember { MutableInteractionSource() },
                                                indication = null,
                                                onClick = {
                                                    currentDir = currentDir?.parentFile
                                                        ?.takeIf { it.absolutePath != rootDir.absolutePath }
                                                }
                                            )
                                            .padding(horizontal = 10.dp, vertical = 4.dp)
                                    ) {
                                        Text("返回", fontSize = 12.sp, color = colors.accentBlue)
                                    }
                                    Spacer(Modifier.width(10.dp))
                                }
                                SectionTitle(currentDir?.name ?: if (type == "voice") "本地语音" else "本地视频")
                            }
                        }
                        if (folders.isEmpty() && localFiles.isEmpty()) {
                            item { EmptyHint(if (currentDir == null) "暂无本地资源" else "此文件夹为空") }
                        } else {
                            items(folders, key = { "dir:" + it.absolutePath }) { dir ->
                                FolderRow(dir.name) { currentDir = dir }
                            }
                            items(localFiles, key = { "file:" + it.absolutePath }) { f ->
                                AudioRow(
                                    f.name,
                                    onClick = {
                                        if (selecting) toggleSelect(f.absolutePath)
                                        else onOpenDetail(DetailTarget.Local(f))
                                    },
                                    onLongClick = { if (!selecting) onSend(f.absolutePath) },
                                    marked = f.absolutePath in selected,
                                    videoThumb = if (type == "video") f.absolutePath else null
                                )
                            }
                        }

                        item {
                            Spacer(Modifier.height(8.dp))
                            SectionTitle("服务器合集")
                        }
                        if (collections.isEmpty()) {
                            item { EmptyHint("暂无服务器合集") }
                        } else {
                            items(collections) { c ->
                                CollectionRow(c) { current = c; nav = 1 }
                            }
                        }
                    }
                    if (selecting) {
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .padding(16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            DetailButton("取消", colors.textSecondary, Modifier.weight(1f)) {
                                selecting = false
                                selected = emptySet()
                            }
                            DetailButton(
                                "上传 (${selected.size})",
                                colors.accentBlue,
                                Modifier.weight(1f)
                            ) {
                                if (selected.isEmpty()) {
                                    Toasts.toast("请先选择要上传的文件")
                                } else {
                                    showTagDialog = true
                                }
                            }
                        }
                    }
                }
            }
            1 -> {
                val name = current?.name ?: ""
                Column(Modifier.fillMaxSize()) {
                    PanelHeader(name, onBack = { nav = 0; current = null }, onSearch = onSearch)
                    if (items.isEmpty()) {
                        EmptyHint("该合集暂无资源")
                    } else {
                        LazyColumn(
                            Modifier.weight(1f).padding(horizontal = 16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            items(items) { it ->
                                AudioRow(
                                    it.url.substringAfterLast('/'),
                                    onClick = { onOpenDetail(DetailTarget.Network(it.url)) },
                                    onLongClick = { onSend(it.url) }
                                )
                            }
                        }
                    }
                }
            }
        }
        if (showTagDialog) {
            UploadTagDialog(
                count = selected.size,
                onConfirm = { c, t -> doUpload(c, t) },
                onDismiss = { showTagDialog = false }
            )
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    val colors = QEdgeTheme.colors
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AudioRow(
    label: String,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    marked: Boolean = false,
    videoThumb: String? = null
) {
    val colors = QEdgeTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.cardBackground)
            .let { if (marked) it.border(2.dp, colors.accentBlue, RoundedCornerShape(12.dp)) else it }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (videoThumb != null) {
            VideoThumbnail(videoThumb, 44.dp)
            Spacer(Modifier.width(12.dp))
        }
        Text(
            label,
            Modifier.weight(1f),
            fontSize = 14.sp,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            if (marked) "✓" else "›",
            fontSize = if (marked) 16.sp else 18.sp,
            fontWeight = if (marked) FontWeight.Bold else FontWeight.Normal,
            color = colors.accentBlue
        )
    }
}

/** 本地视频首帧封面（网络视频不处理）。解码在 IO 线程，带内存缓存，滚动不重复解码。 */
@Composable
private fun VideoThumbnail(path: String, size: Dp) {
    val colors = QEdgeTheme.colors
    val bmp = remember(path) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(path) {
        bmp.value = withContext(Dispatchers.IO) { extractVideoFrame(path) }
    }
    val current = bmp.value
    if (current != null) {
        Image(
            current.asImageBitmap(),
            contentDescription = null,
            modifier = Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp)),
            contentScale = ContentScale.Crop
        )
    } else {
        // 解码中/失败：纯色块占位
        Box(
            Modifier
                .size(size)
                .clip(RoundedCornerShape(8.dp))
                .background(colors.cardBackground)
        )
    }
}

/** 视频首帧内存缓存（按字节计，上限 8MB） */
private val videoFrameCache = object : LruCache<String, Bitmap>(8 * 1024 * 1024) {
    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
}

/** 提取视频第一帧并缩放，带缓存 */
private fun extractVideoFrame(path: String): Bitmap? {
    videoFrameCache.get(path)?.let { return it }
    return try {
        val mmr = MediaMetadataRetriever()
        mmr.setDataSource(path)
        val frame = mmr.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
        mmr.release()
        if (frame != null) {
            val scaled = scaleDown(frame, 480)
            if (scaled !== frame) frame.recycle()
            videoFrameCache.put(path, scaled)
            scaled
        } else null
    } catch (e: Throwable) {
        null
    }
}

/** 等比缩放到最长边不超过 maxSize */
private fun scaleDown(src: Bitmap, maxSize: Int): Bitmap {
    val scale = minOf(maxSize.toFloat() / src.width, maxSize.toFloat() / src.height, 1f)
    if (scale >= 1f) return src
    val nw = (src.width * scale).toInt().coerceAtLeast(1)
    val nh = (src.height * scale).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(src, nw, nh, true)
}

@Composable
private fun CollectionRow(c: MediaPanelLoader.MediaCollection, onClick: () -> Unit) {
    val colors = QEdgeTheme.colors
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(colors.cardBackground)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            c.name,
            Modifier.weight(1f),
            fontSize = 14.sp,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text("${c.count} 条", fontSize = 12.sp, color = colors.textSecondary)
    }
}

// ---------- 详情弹窗 ----------

sealed class DetailTarget {
    data class Local(val file: File) : DetailTarget()
    data class Network(val url: String) : DetailTarget()
}

data class MediaCell(val key: String, val image: String, val label: String?, val subLabel: String? = null)

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaDetailDialog(
    target: DetailTarget,
    onCopy: (String) -> Unit,
    onDownload: (String) -> Unit,
    onSend: (String) -> Unit,
    onDelete: () -> Unit,
    onRenamed: (File) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = QEdgeTheme.colors
    var showRename by remember { mutableStateOf(false) }

    Box(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.2f))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        // 拦截点击避免冒泡关闭
        Column(
            Modifier
                .dialogWidth(0.85f)
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(20.dp)
        ) {
            val isNetwork = target is DetailTarget.Network
            val source = when (target) {
                is DetailTarget.Local -> target.file.absolutePath
                is DetailTarget.Network -> target.url
            }
            val sizeStr = rememberDetailSize(target)

            // 预览图
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(180.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.cardBackground),
                contentAlignment = Alignment.Center
            ) {
                AnimatedImage(source, Modifier.fillMaxSize(), ContentScale.Fit)
            }

            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("大小", fontSize = 13.sp, color = colors.textSecondary)
                Spacer(Modifier.padding(start = 12.dp))
                Text(sizeStr, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isNetwork) "链接" else "路径", fontSize = 13.sp, color = colors.textSecondary)
                Spacer(Modifier.padding(start = 12.dp))
                Text(
                    source,
                    Modifier
                        .weight(1f)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onCopy(source) }
                        ),
                    fontSize = 12.sp,
                    color = colors.accentBlue,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))
            Text("点击链接可复制", fontSize = 10.sp, color = colors.textSecondary)

            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (isNetwork) {
                    DetailButton("下载", colors.accentGreen, Modifier.weight(1f)) { onDownload(source) }
                } else {
                    DetailButton("重命名", colors.textSecondary, Modifier.weight(1f)) { showRename = true }
                    DetailButton("删除", colors.accentRed, Modifier.weight(1f), onClick = onDelete)
                }
                DetailButton("发送", colors.accentBlue, Modifier.weight(1f)) { onSend(source) }
            }
        }
    }

    // 本地图片重命名
    if (showRename) {
        val f = (target as? DetailTarget.Local)?.file
        if (f != null) {
            RenameDialog(
                oldName = f.name,
                onConfirm = { newName ->
                    showRename = false
                    val parent = f.parentFile
                    val newFile = if (parent != null) File(parent, newName) else File(newName)
                    if (newFile.exists()) {
                        Toasts.toast("文件名已存在")
                    } else if (f.renameTo(newFile)) {
                        Toasts.toast("已重命名")
                        onRenamed(newFile)
                    } else {
                        Toasts.toast("重命名失败")
                    }
                },
                onDismiss = { showRename = false }
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AudioDetailDialog(
    type: String,
    target: DetailTarget,
    onCopy: (String) -> Unit,
    onSend: (String) -> Unit,
    onRenamed: () -> Unit,
    onDismiss: () -> Unit
) {
    val colors = QEdgeTheme.colors
    var showRename by remember { mutableStateOf(false) }

    val isNetwork = target is DetailTarget.Network
    val source = when (target) {
        is DetailTarget.Local -> target.file.absolutePath
        is DetailTarget.Network -> target.url
    }
    val fileName = when (target) {
        is DetailTarget.Local -> target.file.name
        is DetailTarget.Network -> target.url.substringAfterLast('/')
    }
    val sizeStr = when (target) {
        is DetailTarget.Local -> formatSize(target.file.length())
        is DetailTarget.Network -> "在线资源"
    }

    // 语音/视频播放器
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var silkPlayer by remember { mutableStateOf<SilkPlayer?>(null) }
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    var playing by remember { mutableStateOf(false) }
    var prepared by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragProgress by remember { mutableStateOf<Float?>(null) }
    val isSilk = remember(target) { type == "voice" && isSilkAudio(target) }

    // 打开弹窗即读取本地音频时长，无需播放即可显示进度总长
    LaunchedEffect(target) {
        if (type == "voice" && target is DetailTarget.Local && !isSilkAudio(target)) {
            withContext(Dispatchers.IO) {
                try {
                    val mmr = android.media.MediaMetadataRetriever()
                    mmr.setDataSource(target.file.absolutePath)
                    val d = mmr.extractMetadata(
                        android.media.MediaMetadataRetriever.METADATA_KEY_DURATION
                    )?.toLongOrNull() ?: 0L
                    mmr.release()
                    if (d > 0) duration = d
                } catch (e: Throwable) {
                }
            }
        }
    }

    fun releasePlayer() {
        player?.let { p ->
            try { if (p.isPlaying) p.stop() } catch (e: Throwable) {}
            try { p.release() } catch (e: Throwable) {}
        }
        player = null
        silkPlayer?.let { SilkPlayerProxy.stop(it) }
        silkPlayer = null
        videoView?.let { vv ->
            try { vv.stopPlayback() } catch (e: Throwable) {}
        }
        videoView = null
        prepared = false
        playing = false
        position = 0
        duration = 0
    }

    DisposableEffect(Unit) {
        onDispose { releasePlayer() }
    }

    // 播放进度轮询 + silk 播放完成检测（MediaPlayer/VideoView 完成由回调处理）
    LaunchedEffect(playing) {
        while (playing) {
            if (isSilk) {
                val sp = silkPlayer
                if (sp != null) {
                    position = SilkPlayerProxy.currentPosition(sp).toLong()
                    duration = SilkPlayerProxy.duration(sp).toLong()
                    if (!SilkPlayerProxy.isPlaying(sp)) {
                        // 播放结束
                        if (duration > 0) position = duration
                        playing = false
                        break
                    }
                }
            } else if (type == "video") {
                val vv = videoView
                if (vv != null) {
                    position = try { vv.currentPosition.toLong() } catch (e: Throwable) { 0L }
                    duration = try { vv.duration.toLong() } catch (e: Throwable) { 0L }
                }
            } else {
                val p = player
                if (p != null) {
                    position = try { p.currentPosition.toLong() } catch (e: Throwable) { 0L }
                    duration = try { p.duration.toLong() } catch (e: Throwable) { 0L }
                }
            }
            delay(500)
        }
    }

    Box(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.2f))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .dialogWidth(0.85f)
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .verticalScroll(rememberScrollState())
                .padding(20.dp)
        ) {
            Text(
                fileName,
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("大小", fontSize = 13.sp, color = colors.textSecondary)
                Spacer(Modifier.padding(start = 12.dp))
                Text(sizeStr, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
            }
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (isNetwork) "链接" else "路径", fontSize = 13.sp, color = colors.textSecondary)
                Spacer(Modifier.padding(start = 12.dp))
                Text(
                    source,
                    Modifier
                        .weight(1f)
                        .combinedClickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = { onCopy(source) }
                        ),
                    fontSize = 12.sp,
                    color = colors.accentBlue,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(4.dp))
            Text("点击链接可复制", fontSize = 10.sp, color = colors.textSecondary)

            if (type == "video") {
                Spacer(Modifier.height(20.dp))
                // 视频预览区（系统 VideoView，本地/网络流均可播放）
                AndroidView(
                    factory = { ctx ->
                        VideoView(ctx).apply {
                            val uri = when (target) {
                                is DetailTarget.Local -> Uri.fromFile(target.file)
                                is DetailTarget.Network -> Uri.parse(target.url)
                            }
                            setVideoURI(uri)
                            setOnPreparedListener { mp ->
                                mp.isLooping = false
                                duration = mp.duration.toLong()
                                prepared = true
                                mp.start()
                                playing = true
                            }
                            setOnCompletionListener { playing = false }
                            setOnErrorListener { _, _, _ ->
                                playing = false
                                Toasts.toast("视频播放失败")
                                true
                            }
                            videoView = this
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(androidx.compose.ui.graphics.Color.Black)
                )
                Spacer(Modifier.height(14.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // 播放/暂停按钮（居中）
                    Box(
                        Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(colors.accentGreen.copy(alpha = 0.14f))
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    val vv = videoView ?: return@combinedClickable
                                    if (playing) {
                                        vv.pause()
                                        playing = false
                                    } else {
                                        // 播放完成后重播
                                        if (duration > 0 && position >= duration) {
                                            vv.seekTo(0)
                                            position = 0
                                        }
                                        vv.start()
                                        playing = true
                                    }
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painterResource(if (playing) R.drawable.playing else R.drawable.paused),
                            contentDescription = if (playing) "暂停" else "播放",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // 进度条
                    val maxDuration = duration.coerceAtLeast(1L).toFloat()
                    val shownProgress = dragProgress ?: if (maxDuration > 0) {
                        (position.toFloat() / maxDuration).coerceIn(0f, 1f)
                    } else 0f
                    SeekBar(
                        progress = shownProgress,
                        enabled = maxDuration > 0,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        onDrag = { dragProgress = it },
                        onDragEnd = {
                            val p = dragProgress
                            dragProgress = null
                            if (p != null) {
                                val targetMs = (p * maxDuration).toInt()
                                position = targetMs.toLong()
                                videoView?.let { vv ->
                                    try { vv.seekTo(targetMs) } catch (e: Throwable) {}
                                }
                            }
                        }
                    )

                    Spacer(Modifier.height(2.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatAudioTime(position), fontSize = 11.sp, color = colors.textSecondary)
                        Text(formatAudioTime(duration), fontSize = 11.sp, color = colors.textSecondary)
                    }
                }
            }

            if (type == "voice") {
                Spacer(Modifier.height(20.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    // 播放/暂停按钮（居中）
                    Box(
                        Modifier
                            .size(56.dp)
                            .clip(CircleShape)
                            .background(colors.accentGreen.copy(alpha = 0.14f))
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    togglePlay(
                                        playing = playing,
                                        isSilk = isSilk,
                                        source = source,
                                        player = player,
                                        silkPlayer = silkPlayer,
                                        prepared = prepared,
                                        onPlayer = { player = it },
                                        onSilkPlayer = { silkPlayer = it },
                                        onPlaying = { playing = it },
                                        onPrepared = { prepared = it }
                                    )
                                }
                            ),
                        contentAlignment = Alignment.Center
                    ) {
                        Image(
                            painterResource(if (playing) R.drawable.playing else R.drawable.paused),
                            contentDescription = if (playing) "暂停" else "播放",
                            modifier = Modifier.size(28.dp)
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // 自绘进度条：细轨道 + 小灰点 thumb，交互时放大
                    val maxDuration = duration.coerceAtLeast(1L).toFloat()
                    val shownProgress = dragProgress ?: if (maxDuration > 0) {
                        (position.toFloat() / maxDuration).coerceIn(0f, 1f)
                    } else 0f
                    SeekBar(
                        progress = shownProgress,
                        enabled = maxDuration > 0,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp),
                        onDrag = { dragProgress = it },
                        onDragEnd = {
                            val p = dragProgress
                            dragProgress = null
                            if (p != null) {
                                val target = (p * maxDuration).toLong()
                                position = target
                                if (isSilk) {
                                    silkPlayer?.let { SilkPlayerProxy.seekTo(it, target.toInt()) }
                                } else {
                                    try { player?.seekTo(target.toInt()) } catch (e: Throwable) {}
                                }
                            }
                        }
                    )

                    Spacer(Modifier.height(2.dp))

                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Text(formatAudioTime(position), fontSize = 11.sp, color = colors.textSecondary)
                        Text(formatAudioTime(duration), fontSize = 11.sp, color = colors.textSecondary)
                    }
                }
            }

            Spacer(Modifier.height(16.dp))
            if (!isNetwork) {
                DetailButton("重命名", colors.textSecondary, Modifier.fillMaxWidth()) { showRename = true }
                Spacer(Modifier.height(8.dp))
            }
            DetailButton("发送", colors.accentBlue, Modifier.fillMaxWidth()) { onSend(source) }
        }
    }

    // 本地语音/视频重命名
    if (showRename) {
        val f = (target as? DetailTarget.Local)?.file
        if (f != null) {
            RenameDialog(
                oldName = f.name,
                onConfirm = { newName ->
                    showRename = false
                    val parent = f.parentFile
                    val newFile = if (parent != null) File(parent, newName) else File(newName)
                    if (newFile.exists()) {
                        Toasts.toast("文件名已存在")
                    } else if (f.renameTo(newFile)) {
                        Toasts.toast("已重命名")
                        onRenamed()
                    } else {
                        Toasts.toast("重命名失败")
                    }
                },
                onDismiss = { showRename = false }
            )
        }
    }
}

/**
 * 自绘迷你进度条：
 * - 细轨道（灰底 + 主题色进度）
 * - thumb 为小灰点，拖动/点按时放大，松手恢复
 */
@Composable
private fun SeekBar(
    progress: Float,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onDrag: (Float) -> Unit,
    onDragEnd: () -> Unit
) {
    val colors = QEdgeTheme.colors
    var thumbScale by remember { mutableStateOf(1f) }

    Box(
        modifier
            .height(36.dp)
            .pointerInput(enabled) {
                detectTapGestures { offset ->
                    if (enabled) {
                        onDrag((offset.x / size.width).coerceIn(0f, 1f))
                        onDragEnd()
                    }
                }
            }
            .pointerInput(enabled) {
                detectDragGestures(
                    onDragStart = { thumbScale = 1.8f },
                    onDragEnd = {
                        thumbScale = 1f
                        onDragEnd()
                    },
                    onDragCancel = { thumbScale = 1f },
                    onDrag = { change, _ ->
                        change.consume()
                        if (enabled) {
                            onDrag((change.position.x / size.width).coerceIn(0f, 1f))
                        }
                    }
                )
            }
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val trackY = size.height / 2f
            val trackHeight = 3.dp.toPx()
            val thumbRadius = if (thumbScale > 1f) 7.dp.toPx() else 4.dp.toPx()
            val thumbX = (progress * size.width).coerceIn(thumbRadius, size.width - thumbRadius)
            // 背景轨道
            drawLine(
                color = colors.cardBackground,
                start = Offset(0f, trackY),
                end = Offset(size.width, trackY),
                strokeWidth = trackHeight,
                cap = StrokeCap.Round
            )
            // 已播放进度
            if (thumbX > 0f) {
                drawLine(
                    color = colors.accentGreen,
                    start = Offset(0f, trackY),
                    end = Offset(thumbX, trackY),
                    strokeWidth = trackHeight,
                    cap = StrokeCap.Round
                )
            }
            // thumb 小灰点（拖动时放大）
            drawCircle(
                color = colors.textSecondary,
                radius = thumbRadius,
                center = Offset(thumbX, trackY)
            )
        }
    }
}

/** 播放/暂停切换。silk 走 QQ 内置 SilkPlayer，其余走 MediaPlayer。 */
private fun togglePlay(
    playing: Boolean,
    isSilk: Boolean,
    source: String,
    player: MediaPlayer?,
    silkPlayer: SilkPlayer?,
    prepared: Boolean,
    onPlayer: (MediaPlayer?) -> Unit,
    onSilkPlayer: (SilkPlayer?) -> Unit,
    onPlaying: (Boolean) -> Unit,
    onPrepared: (Boolean) -> Unit
) {
    if (playing) {
        // 暂停
        if (isSilk) {
            silkPlayer?.let { SilkPlayerProxy.pause(it) }
        } else {
            try { player?.pause() } catch (e: Throwable) {}
        }
        onPlaying(false)
        return
    }
    // 播放
    if (isSilk) {
        val sp = silkPlayer
        if (sp != null && prepared) {
            // 已加载过，从暂停位置继续
            if (SilkPlayerProxy.start(sp)) onPlaying(true)
        } else {
            val np = SilkPlayerProxy.createPlayer()
            if (np == null) {
                Toasts.toast("无法创建播放器")
                return
            }
            val ok = SilkPlayerProxy.setDataSource(np, source) &&
                SilkPlayerProxy.prepare(np) &&
                SilkPlayerProxy.start(np)
            if (ok) {
                onSilkPlayer(np)
                onPrepared(true)
                onPlaying(true)
            } else {
                SilkPlayerProxy.stop(np)
                Toasts.toast("播放失败")
            }
        }
    } else {
        val p = player
        if (p != null && prepared) {
            // 暂停过且已就绪，恢复播放
            try { p.start() } catch (e: Throwable) { Toasts.toast("播放失败") }
            onPlaying(true)
        } else if (p != null) {
            // 正在 prepareAsync 中，忽略重复点击
        } else {
            val np = MediaPlayer()
            try {
                np.setDataSource(source)
                // 仅在 prepare 完成后真正播放并置 playing=true，避免提前进入播放态导致状态错乱
                np.setOnPreparedListener { mp ->
                    mp.start()
                    onPrepared(true)
                    onPlaying(true)
                }
                np.setOnCompletionListener { mp ->
                    try { mp.release() } catch (e: Throwable) {}
                    onPlayer(null)
                    onPrepared(false)
                    onPlaying(false)
                }
                np.setOnErrorListener { mp, _, _ ->
                    try { mp.release() } catch (e: Throwable) {}
                    onPlayer(null)
                    onPrepared(false)
                    onPlaying(false)
                    Toasts.toast("播放失败")
                    true
                }
                np.prepareAsync()
                onPlayer(np)
            } catch (e: Throwable) {
                try { np.release() } catch (e2: Throwable) {}
                onPlayer(null)
                onPrepared(false)
                Toasts.toast("播放失败")
            }
        }
    }
}

/** 毫秒 → mm:ss */
private fun formatAudioTime(ms: Long): String {
    val totalSec = (if (ms > 0) ms else 0L) / 1000
    return String.format("%02d:%02d", totalSec / 60, totalSec % 60)
}

/**
 * 判断音频是否为 silk 格式（QQ 语音常用格式，Android MediaPlayer 不支持播放）。
 * - 本地文件：读取文件头 magic bytes（#!SILK_V3）判断，更准确
 * - 网络文件：检查 URL 路径是否以 .silk 结尾
 */
private fun isSilkAudio(target: DetailTarget): Boolean {
    return when (target) {
        is DetailTarget.Local -> {
            try {
                FileInputStream(target.file).use { input ->
                    // QQ 语音文件头有两种：
                    // 1. 标准格式：    "#!SILK_V3"          (9 字节)
                    // 2. QQ 实际格式： 0x02 + "#!SILK_V3"   (10 字节, SilkPlayer 内部 skip(10))
                    val header = ByteArray(10)
                    val n = input.read(header)
                    when {
                        n >= 9 && String(header, 0, 9, Charsets.US_ASCII) == "#!SILK_V3" -> true
                        n >= 10 && header[0] == 0x02.toByte() &&
                            String(header, 1, 9, Charsets.US_ASCII) == "#!SILK_V3" -> true
                        else -> false
                    }
                }
            } catch (e: Exception) {
                // 读取失败时降级用扩展名判断
                target.file.extension.equals("silk", ignoreCase = true)
            }
        }
        is DetailTarget.Network -> {
            // 去掉 query 参数后取扩展名
            val path = target.url.substringBefore('?')
            path.substringAfterLast('.', "").equals("silk", ignoreCase = true)
        }
    }
}

@Composable
private fun DetailButton(text: String, color: androidx.compose.ui.graphics.Color, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .background(color)
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onClick
            )
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color.White)
    }
}

/** 重命名弹窗：预填旧文件名，确认后回调新名字 */
@Composable
private fun RenameDialog(
    oldName: String,
    onConfirm: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = QEdgeTheme.colors
    var text by remember { mutableStateOf(oldName) }
    GlassDialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            dismissOnBackPress = true,
            dismissOnClickOutside = true
        )
    ) {
        Column(
            Modifier
                .dialogWidth(0.85f)
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .padding(20.dp)
        ) {
            Text("重命名", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Spacer(Modifier.height(12.dp))
            BasicTextField(
                value = text,
                onValueChange = { text = it },
                singleLine = true,
                textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                cursorBrush = androidx.compose.ui.graphics.SolidColor(colors.accentBlue),
                modifier = Modifier
                    .fillMaxWidth()
                    .background(colors.cardBackground, RoundedCornerShape(10.dp))
                    .padding(horizontal = 12.dp, vertical = 10.dp)
            )
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DetailButton("取消", colors.textSecondary, Modifier.weight(1f)) { onDismiss() }
                DetailButton("确定", colors.accentBlue, Modifier.weight(1f)) {
                    val name = text.trim()
                    if (name.isNotEmpty() && name != oldName) onConfirm(name)
                }
            }
        }
    }
}

@Composable
private fun rememberDetailSize(target: DetailTarget): String {
    var result by remember(target) { mutableStateOf("计算中…") }
    LaunchedEffect(target) {
        result = withContext(Dispatchers.IO) {
            try {
                val path = when (target) {
                    is DetailTarget.Local -> target.file.absolutePath
                    is DetailTarget.Network -> MediaPanelLoader.MediaImageCache.load(target.url)
                }
                if (path == null || path.isEmpty()) "未知" else formatSize(File(path).length())
            } catch (e: Throwable) {
                "未知"
            }
        }
    }
    return result
}

/** 列目录内容：子文件夹（按名升序）+ 文件（按修改时间倒序），用于本地资源按文件夹分组显示 */
private fun listDirEntries(dir: File): Pair<List<File>, List<File>> {
    val children = try {
        dir.listFiles() ?: emptyArray()
    } catch (e: Throwable) {
        emptyArray()
    }
    val folders = children.filter { it.isDirectory }.sortedBy { it.name.lowercase() }
    val files = children.filter { it.isFile }.sortedByDescending { it.lastModified() }
    return folders to files
}

private const val HOST_PERMISSION_REQUEST_CODE = 0x5E01

/** 本地文件按类型要哪个权限：Android 13 起媒体权限细分，之前统一是存储权限 */
private fun hostMediaPermission(type: String): String =
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
        when (type) {
            "video" -> Manifest.permission.READ_MEDIA_VIDEO
            "img" -> Manifest.permission.READ_MEDIA_IMAGES
            else -> Manifest.permission.READ_MEDIA_AUDIO
        }
    } else {
        Manifest.permission.READ_EXTERNAL_STORAGE
    }

/**
 * 读本地语音/视频/音频前先申请权限。
 * 文件是宿主进程在读，必须用宿主的 Activity 申请（模块自己的权限申请没用）；
 * 宿主 Activity 拿不到 onRequestPermissionsResult 回调，所以这里轮询等用户操作结果。
 */
private suspend fun ensureHostMediaPermission(context: Context, type: String): Boolean {
    val permission = hostMediaPermission(type)
    if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
        return true
    }
    val activity = QQCurrentEnv.getActivity() ?: (context as? Activity)
    if (activity == null) {
        LogUtils.e("MediaPanelContent", "申请宿主权限失败：拿不到宿主 Activity")
        return false
    }
    withContext(Dispatchers.Main) {
        ActivityCompat.requestPermissions(activity, arrayOf(permission), HOST_PERMISSION_REQUEST_CODE)
    }
    // 系统弹窗是异步的，最多等 10 秒
    repeat(100) {
        delay(100)
        if (ContextCompat.checkSelfPermission(context, permission) == PackageManager.PERMISSION_GRANTED) {
            return true
        }
    }
    return false
}

private fun formatSize(bytes: Long): String {
    if (bytes <= 0) return "未知"
    return when {
        bytes >= 1024 * 1024 -> String.format("%.2f MB", bytes / 1024.0 / 1024.0)
        bytes >= 1024 -> String.format("%.2f KB", bytes / 1024.0)
        else -> "$bytes B"
    }
}

@Composable
private fun AnimatedImage(
    target: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    thumbnail: Boolean = false
) {
    if (target.isNullOrEmpty()) return
    // 本地路径（网络图先走缓存下载）
    var localPath by remember(target) { mutableStateOf<String?>(null) }
    var isGifFlag by remember { mutableStateOf(false) }
    var bmp by remember { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(target) {
        val path = withContext(Dispatchers.IO) {
            try {
                if (target.startsWith("http")) MediaPanelLoader.MediaImageCache.load(target) else target
            } catch (e: Throwable) {
                LogUtils.e("MediaPanelContent", "load failed: " + e.message)
                null
            }
        }
        if (path.isNullOrEmpty()) return@LaunchedEffect
        localPath = path
        // isGif 带缓存：避免滚动时反复在主线程同步读文件头
        isGifFlag = isGifCached(path)
        if (!isGifFlag) {
            bmp = withContext(Dispatchers.IO) {
                if (thumbnail) {
                    // 网格缩略图：小尺寸解码 + 内存缓存，滚动回来直接命中不重复解码
                    thumbCache.get(path)
                        ?: decodeSampledBitmap(path, 200, 200)?.asImageBitmap()
                            ?.also { thumbCache.put(path, it) }
                } else {
                    decodeSampledBitmap(path, 400, 400)?.asImageBitmap()
                }
            }
        }
    }
    val path = localPath ?: return
    if (isGifFlag) {
        // 动图无法跨 ImageView 复用，按需解码（数量少，可接受）
        val drawable = remember(path) { decodeAnimated(path) }
        if (drawable != null) {
            AndroidView(
                modifier = modifier,
                factory = { context ->
                    ImageView(context).apply {
                        scaleType = when (contentScale) {
                            ContentScale.FillBounds -> ImageView.ScaleType.FIT_XY
                            ContentScale.Fit -> ImageView.ScaleType.FIT_CENTER
                            else -> ImageView.ScaleType.CENTER_CROP
                        }
                        setImageDrawable(drawable)
                    }
                }
            )
        }
    } else {
        val cur = bmp
        if (cur != null) {
            Image(cur, null, modifier, contentScale = contentScale)
        }
    }
}

/** 静态图缩略图内存缓存（网格滚动复用，避免重复解码与 GC 卡顿） */
private val thumbCache = object : LruCache<String, ImageBitmap>(32 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
}

/** GIF 判断结果缓存：避免滚动重组时反复同步读文件头 */
private val gifCache = ConcurrentHashMap<String, Boolean>()

private fun isGifCached(path: String): Boolean {
    gifCache[path]?.let { return it }
    val r = isGif(path)
    gifCache[path] = r
    return r
}

private fun decodeAnimated(path: String): android.graphics.drawable.Drawable? {
    return try {
        val source = ImageDecoder.createSource(File(path))
        val drawable = ImageDecoder.decodeDrawable(source)
        if (drawable is AnimatedImageDrawable) {
            drawable.start()
        }
        drawable
    } catch (e: Throwable) {
        LogUtils.e("MediaPanelContent", "gif decode failed: " + e.message)
        null
    }
}

/** 按文件头魔数判断是否 GIF（缓存文件统一 .img 后缀，不能靠扩展名判断） */
private fun isGif(path: String): Boolean {
    return try {
        File(path).inputStream().use { input ->
            val head = ByteArray(3)
            val n = input.read(head)
            n == 3 && head[0] == 'G'.code.toByte() && head[1] == 'I'.code.toByte() && head[2] == 'F'.code.toByte()
        }
    } catch (e: Throwable) {
        false
    }
}

private fun decodeSampledBitmap(path: String, reqW: Int, reqH: Int): android.graphics.Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / sample > reqW * 2 || bounds.outHeight / sample > reqH * 2) {
            sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(path, opts)
    } catch (e: Throwable) {
        null
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun UploadTagDialog(
    count: Int,
    onConfirm: (String, List<String>) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = QEdgeTheme.colors
    var collectionText by remember { mutableStateOf("") }
    var tagText by remember { mutableStateOf("") }

    Box(
        Modifier
            .fillMaxSize()
            .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.2f))
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = onDismiss
            ),
        contentAlignment = Alignment.Center
    ) {
        Column(
            Modifier
                .dialogWidth(0.85f)
                .glassDialogSurface(RoundedCornerShape(20.dp))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = {}
                )
                .padding(20.dp)
        ) {
            Text("填写合集与标签", fontSize = 16.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Spacer(Modifier.height(6.dp))
            Text(
                "合集名必填（如：月薪喵）；标签可选，逗号分隔，用于搜索",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
            Spacer(Modifier.height(14.dp))

            Text("合集名称", fontSize = 13.sp, color = colors.textSecondary)
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.cardBackground)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                BasicTextField(
                    value = collectionText,
                    onValueChange = { collectionText = it },
                    textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    decorationBox = { inner ->
                        if (collectionText.isEmpty()) {
                            Text("合集名称", fontSize = 14.sp, color = colors.textSecondary)
                        }
                        inner()
                    }
                )
            }

            Spacer(Modifier.height(12.dp))
            Text("标签（可选）", fontSize = 13.sp, color = colors.textSecondary)
            Spacer(Modifier.height(6.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.cardBackground)
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
                BasicTextField(
                    value = tagText,
                    onValueChange = { tagText = it },
                    textStyle = TextStyle(fontSize = 14.sp, color = colors.textPrimary),
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    decorationBox = { inner ->
                        if (tagText.isEmpty()) {
                            Text("标签，英文逗号分隔", fontSize = 14.sp, color = colors.textSecondary)
                        }
                        inner()
                    }
                )
            }

            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                DetailButton("取消", colors.textSecondary, Modifier.weight(1f)) { onDismiss() }
                DetailButton("确定上传 ($count)", colors.accentBlue, Modifier.weight(1f)) {
                    val name = collectionText.trim()
                    if (name.isEmpty()) {
                        Toasts.toast("请填写合集名称")
                    } else {
                        val tags = tagText
                            .split(',', '，', '、', ';', '；', ' ')
                            .map { it.trim() }
                            .filter { it.isNotEmpty() }
                        onConfirm(name, tags)
                    }
                }
            }
        }
    }
}