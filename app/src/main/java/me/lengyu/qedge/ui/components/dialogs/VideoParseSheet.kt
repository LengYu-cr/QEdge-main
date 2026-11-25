package me.lengyu.qedge.ui.components.dialogs

import android.content.Context
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.media.MediaPlayer
import android.net.Uri
import android.util.LruCache
import android.widget.VideoView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.material3.ripple
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import me.lengyu.qedge.plugin.view.MediaPanelLoader
import me.lengyu.qedge.ui.core.compatibility.QEdgeBottomDialog
import me.lengyu.qedge.ui.core.compatibility.QEdgeCenterDialog
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.qq.VideoParseTool
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

/**
 * 视频解析结果面板：从屏幕下方滑出，图片/视频点击发送、长按预览，
 * 音频点击播放（带进度条），旁边单独一个发送按钮。
 */
fun showVideoParseSheet(
    context: Context,
    result: VideoParseTool.Result,
    onSendImage: (String) -> Unit,
    onSendVideo: (String) -> Unit,
    onSendAudio: (String) -> Unit
) {
    QEdgeBottomDialog(context, wrapContent = true) { onDismiss ->
        VideoParseSheetContent(result, onSendImage, onSendVideo, onSendAudio, onDismiss)
    }.show()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoParseSheetContent(
    result: VideoParseTool.Result,
    onSendImage: (String) -> Unit,
    onSendVideo: (String) -> Unit,
    onSendAudio: (String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = QEdgeTheme.colors
    val context = LocalContext.current

    var imagePreviewSeq by remember { mutableLongStateOf(0L) }
    var imagePreviewUrl by remember { mutableStateOf<String?>(null) }
    var videoPreviewSeq by remember { mutableLongStateOf(0L) }
    var videoPreviewUrl by remember { mutableStateOf<String?>(null) }

    LaunchedEffect(imagePreviewSeq) {
        val url = imagePreviewUrl ?: return@LaunchedEffect
        showImagePreview(context, url)
    }
    LaunchedEffect(videoPreviewSeq) {
        val url = videoPreviewUrl ?: return@LaunchedEffect
        showVideoPreview(context, url)
    }

    Column(modifier = Modifier.fillMaxWidth()) {
        // 顶部拖拽条
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .width(36.dp)
                    .height(4.dp)
                    .clip(RoundedCornerShape(2.dp))
                    .background(colors.textSecondary.copy(alpha = 0.3f))
            )
        }

        // 头部只保留标题和关闭，封面/作者/简介全部放到正文
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "解析结果",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textPrimary,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "关闭",
                fontSize = 13.sp,
                color = colors.accentBlue,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = colors.ripple),
                        onClick = onDismiss
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = colors.textSecondary.copy(alpha = 0.12f)
        )

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp, vertical = 14.dp)
        ) {
            // 作品信息：封面同样可点击发送、长按预览
            if (result.cover.isNotEmpty() || result.author.isNotEmpty() || result.stats.isNotEmpty()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (result.cover.isNotEmpty()) {
                        Box(
                            modifier = Modifier
                                .size(72.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.cardBackground)
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(color = colors.ripple),
                                    onClick = { onSendImage(result.cover) },
                                    onLongClick = {
                                        imagePreviewUrl = result.cover
                                        imagePreviewSeq++
                                    }
                                )
                        ) {
                            RemoteImage(
                                url = result.cover,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                targetSize = 240
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        if (result.author.isNotEmpty()) {
                            Text(
                                text = "作者: ${result.author}",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (result.stats.isNotEmpty()) {
                            Text(
                                text = result.stats,
                                fontSize = 11.sp,
                                color = colors.textSecondary
                            )
                        }
                        if (result.cover.isNotEmpty()) {
                            Text(
                                text = "点击封面发送 · 长按预览",
                                fontSize = 10.sp,
                                color = colors.textSecondary.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(12.dp))
            }

            if (result.title.isNotEmpty()) {
                Text(
                    text = result.title,
                    fontSize = 14.sp,
                    fontWeight = FontWeight.Medium,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (result.stats.isNotEmpty()) {
                Text(
                    text = result.stats,
                    fontSize = 11.sp,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(8.dp))
            }

            if (result.desc.isNotEmpty() && result.desc != result.title) {
                Text(
                    text = result.desc,
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(14.dp))
            }

            if (result.images.isNotEmpty()) {
                SectionTitle("图片", result.images.size)
                LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(result.images.size) { index ->
                        val url = result.images[index]
                        Box(
                            modifier = Modifier
                                .size(104.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(colors.cardBackground)
                                .combinedClickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = ripple(color = colors.ripple),
                                    onClick = { onSendImage(url) },
                                    onLongClick = {
                                        imagePreviewUrl = url
                                        imagePreviewSeq++
                                    }
                                )
                        ) {
                            RemoteImage(
                                url = url,
                                modifier = Modifier.fillMaxSize(),
                                contentScale = ContentScale.Crop,
                                targetSize = 200
                            )
                        }
                    }
                }
                Spacer(modifier = Modifier.height(14.dp))
            }

            if (result.videos.isNotEmpty()) {
                SectionTitle("视频", result.videos.size)
                result.videos.forEachIndexed { index, url ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(colors.cardBackground)
                            .combinedClickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(color = colors.ripple),
                                onClick = { onSendVideo(url) },
                                onLongClick = {
                                    videoPreviewUrl = url
                                    videoPreviewSeq++
                                }
                            )
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(44.dp)
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color.Black.copy(alpha = 0.75f))
                        ) {
                            VideoThumb(
                                url = url,
                                fallback = result.cover,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                        Spacer(modifier = Modifier.width(12.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "视频 ${index + 1}",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary
                            )
                            Text(
                                text = "点击发送 · 长按预览",
                                fontSize = 11.sp,
                                color = colors.textSecondary
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
                Spacer(modifier = Modifier.height(6.dp))
            }

            if (result.audios.isNotEmpty()) {
                SectionTitle("音频", result.audios.size)
                result.audios.forEachIndexed { index, url ->
                    AudioRow(
                        url = url,
                        index = index,
                        onSend = { onSendAudio(url) }
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }
    }
}

@Composable
private fun SectionTitle(text: String, count: Int) {
    val colors = QEdgeTheme.colors
    Text(
        text = "$text ($count)",
        fontSize = 13.sp,
        fontWeight = FontWeight.Medium,
        color = colors.textSecondary,
        modifier = Modifier.padding(bottom = 8.dp)
    )
}

/** 音频行：播放/暂停 + 进度条 + 发送按钮 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun AudioRow(url: String, index: Int, onSend: () -> Unit) {
    val colors = QEdgeTheme.colors
    var player by remember { mutableStateOf<MediaPlayer?>(null) }
    var playing by remember { mutableStateOf(false) }
    var prepared by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    fun release() {
        try {
            player?.let {
                if (it.isPlaying) it.stop()
                it.release()
            }
        } catch (e: Throwable) {
            LogUtils.e("VideoParseSheet", "audio release: ${e.message}")
        }
        player = null
        playing = false
        prepared = false
    }

    DisposableEffect(Unit) {
        onDispose { release() }
    }

    LaunchedEffect(playing) {
        while (playing) {
            player?.let { p ->
                position = runCatching { p.currentPosition.toLong() }.getOrDefault(0L)
                val d = runCatching { p.duration.toLong() }.getOrDefault(0L)
                if (d > 0) duration = d
                if (!dragging && duration > 0) progress = position.toFloat() / duration
                val stillPlaying = runCatching { p.isPlaying }.getOrDefault(false)
                if (!stillPlaying) {
                    playing = false
                    if (duration > 0 && position >= duration - 500) progress = 1f
                }
            }
            delay(400)
        }
    }

    fun toggle() {
        val p = player
        if (p != null && prepared) {
            if (runCatching { p.isPlaying }.getOrDefault(false)) {
                p.pause()
                playing = false
            } else {
                if (progress >= 1f) {
                    p.seekTo(0)
                    position = 0
                    progress = 0f
                }
                p.start()
                playing = true
            }
            return
        }
        // 首次点击：创建播放器并异步准备
        try {
            val np = MediaPlayer()
            np.setDataSource(url)
            np.setOnPreparedListener {
                prepared = true
                duration = it.duration.toLong()
                it.start()
                playing = true
            }
            np.setOnCompletionListener {
                playing = false
                progress = 1f
                position = duration
            }
            np.setOnErrorListener { _, _, _ ->
                playing = false
                release()
                true
            }
            np.prepareAsync()
            player = np
        } catch (e: Throwable) {
            LogUtils.e("VideoParseSheet", "audio prepare: ${e.message}")
            release()
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(colors.cardBackground)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.accentBlue.copy(alpha = 0.12f))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = colors.ripple),
                    onClick = { toggle() }
                ),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = if (playing) "❚❚" else "▶",
                fontSize = 13.sp,
                color = colors.accentBlue
            )
        }
        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "音频 ${index + 1}",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            DotProgressBar(
                progress = progress,
                onSeekStart = { dragging = true },
                onSeek = { progress = it },
                onSeekEnd = {
                    if (duration > 0) {
                        val target = (progress * duration).toLong()
                        player?.seekTo(target.toInt())
                        position = target
                    }
                    dragging = false
                },
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = "${formatTime(position)} / ${formatTime(duration)}",
                fontSize = 10.sp,
                color = colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.width(10.dp))

        Text(
            text = "发送",
            fontSize = 12.sp,
            color = colors.accentBlue,
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .background(colors.accentBlue.copy(alpha = 0.12f))
                .combinedClickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = ripple(color = colors.ripple),
                    onClick = onSend
                )
                .padding(horizontal = 12.dp, vertical = 6.dp)
        )
    }
}

/** 图片预览：全屏居中显示，点击空白关闭 */
private fun showImagePreview(context: Context, url: String) {
    QEdgeCenterDialog(context) {
        val colors = QEdgeTheme.colors
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            contentAlignment = Alignment.Center
        ) {
            RemoteImage(
                url = url,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 560.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(colors.cardBackground),
                contentScale = ContentScale.Fit,
                targetSize = 1280
            )
        }
    }.show()
}

/** 视频预览：VideoView + 进度条，点击可暂停/继续 */
private fun showVideoPreview(context: Context, url: String) {
    QEdgeCenterDialog(context) { onDismiss ->
        VideoPreviewContent(url = url, onClose = onDismiss)
    }.show()
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun VideoPreviewContent(url: String, onClose: () -> Unit) {
    val colors = QEdgeTheme.colors
    var videoView by remember { mutableStateOf<VideoView?>(null) }
    var prepared by remember { mutableStateOf(false) }
    var playing by remember { mutableStateOf(false) }
    var position by remember { mutableLongStateOf(0L) }
    var duration by remember { mutableLongStateOf(0L) }
    var dragging by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }

    DisposableEffect(Unit) {
        onDispose {
            try {
                videoView?.stopPlayback()
            } catch (e: Throwable) {
                LogUtils.e("VideoParseSheet", "video stop: ${e.message}")
            }
        }
    }

    LaunchedEffect(playing) {
        while (playing) {
            videoView?.let { vv ->
                position = runCatching { vv.currentPosition.toLong() }.getOrDefault(0L)
                val d = runCatching { vv.duration.toLong() }.getOrDefault(0L)
                if (d > 0) duration = d
                if (!dragging && duration > 0) progress = position.toFloat() / duration
                if (!runCatching { vv.isPlaying }.getOrDefault(false)) playing = false
            }
            delay(400)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .glassDialogSurface(RoundedCornerShape(18.dp))
            .padding(12.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(230.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color.Black),
            contentAlignment = Alignment.Center
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { ctx ->
                    VideoView(ctx).apply {
                        setVideoURI(Uri.parse(url))
                        setOnPreparedListener {
                            prepared = true
                            duration = it.duration.toLong()
                            it.start()
                            playing = true
                        }
                        setOnCompletionListener {
                            playing = false
                            progress = 1f
                            position = duration
                        }
                        videoView = this
                    }
                }
            )
            if (!prepared) {
                Text(text = "加载中...", fontSize = 13.sp, color = Color.White)
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = if (playing) "❚❚" else "▶",
                fontSize = 16.sp,
                color = colors.accentBlue,
                modifier = Modifier
                    .clip(RoundedCornerShape(16.dp))
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = colors.ripple),
                        onClick = {
                            videoView?.let { vv ->
                                if (runCatching { vv.isPlaying }.getOrDefault(false)) {
                                    vv.pause()
                                    playing = false
                                } else {
                                    if (progress >= 1f) {
                                        vv.seekTo(0)
                                        progress = 0f
                                    }
                                    vv.start()
                                    playing = true
                                }
                            }
                        }
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp)
            )
            DotProgressBar(
                progress = progress,
                onSeekStart = { dragging = true },
                onSeek = { progress = it },
                onSeekEnd = {
                    if (duration > 0) {
                        val target = (progress * duration).toLong()
                        videoView?.seekTo(target.toInt())
                        position = target
                    }
                    dragging = false
                },
                modifier = Modifier.weight(1f).padding(horizontal = 8.dp)
            )
            Text(
                text = "${formatTime(position)} / ${formatTime(duration)}",
                fontSize = 11.sp,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "关闭",
                fontSize = 12.sp,
                color = colors.accentBlue,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .combinedClickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = colors.ripple),
                        onClick = onClose
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }
    }
}

/** 网络图片：下载到模块缓存后解码显示 */
@Composable
private fun RemoteImage(
    url: String,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop,
    targetSize: Int = 480
) {
    var bitmap by remember(url) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = withContext(Dispatchers.IO) {
            try {
                val path = if (url.startsWith("http")) {
                    MediaPanelLoader.MediaImageCache.load(url)
                } else {
                    url
                } ?: return@withContext null
                decodeSampled(path, targetSize)
            } catch (e: Throwable) {
                LogUtils.e("VideoParseSheet", "image load: ${e.message}")
                null
            }
        }
    }
    val bmp = bitmap
    if (bmp != null) {
        Image(
            bitmap = bmp,
            contentDescription = null,
            modifier = modifier,
            contentScale = contentScale
        )
    } else {
        Box(modifier = modifier.background(Color.Black.copy(alpha = 0.15f)))
    }
}

private fun decodeSampled(path: String, target: Int): ImageBitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(path, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > target * 2 && bounds.outHeight / sample > target * 2) {
        sample *= 2
    }
    val options = BitmapFactory.Options().apply { inSampleSize = sample }
    return BitmapFactory.decodeFile(path, options)?.asImageBitmap()
}

/** 视频首帧缓存，按像素占用计大小，避免图集里多个视频把内存吃光 */
private val videoFrameCache = object : LruCache<String, ImageBitmap>(4 * 1024 * 1024) {
    override fun sizeOf(key: String, value: ImageBitmap): Int = value.width * value.height * 4
}

/** 视频缩略图：取视频第一帧作为封面，失败时退回作品封面，再失败保留黑底 */
@Composable
private fun VideoThumb(url: String, fallback: String, modifier: Modifier = Modifier) {
    var frame by remember(url) { mutableStateOf(videoFrameCache.get(url)) }
    LaunchedEffect(url) {
        if (frame != null) return@LaunchedEffect
        val loaded = withContext(Dispatchers.IO) { loadVideoFrame(url, 180) }
        if (loaded != null) {
            videoFrameCache.put(url, loaded)
            frame = loaded
        }
    }
    Box(modifier = modifier) {
        val bmp = frame
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else if (fallback.isNotEmpty()) {
            RemoteImage(
                url = fallback,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
                targetSize = 160
            )
        }
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .size(18.dp)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.45f)),
            contentAlignment = Alignment.Center
        ) {
            Text(text = "▶", fontSize = 8.sp, color = Color.White)
        }
    }
}

/** 用 MediaMetadataRetriever 取首帧；网络地址直接带请求头读取，不落盘 */
private fun loadVideoFrame(url: String, target: Int): ImageBitmap? {
    val retriever = MediaMetadataRetriever()
    return try {
        if (url.startsWith("http")) {
            retriever.setDataSource(url, emptyMap<String, String>())
        } else {
            retriever.setDataSource(url)
        }
        val width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)
            ?.toIntOrNull() ?: 0
        val height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)
            ?.toIntOrNull() ?: 0
        var dstWidth = target
        var dstHeight = target
        if (width > 0 && height > 0) {
            val scale = target.toFloat() / maxOf(width, height)
            dstWidth = (width * scale).toInt().coerceAtLeast(1)
            dstHeight = (height * scale).toInt().coerceAtLeast(1)
        }
        retriever.getScaledFrameAtTime(
            0L,
            MediaMetadataRetriever.OPTION_CLOSEST_SYNC,
            dstWidth,
            dstHeight
        )?.asImageBitmap()
    } catch (e: Throwable) {
        LogUtils.e("VideoParseSheet", "video frame: ${e.message}")
        null
    } finally {
        runCatching { retriever.release() }
    }
}

/**
 * 圆点进度条：细轨道 + 小圆点，按下/拖动任意位置都能 seek。
 * 比 material3 的 Slider 更轻，不会把行高撑起来。
 */
@Composable
private fun DotProgressBar(
    progress: Float,
    onSeekStart: () -> Unit,
    onSeek: (Float) -> Unit,
    onSeekEnd: () -> Unit,
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors
    Canvas(
        modifier = modifier
            .height(22.dp)
            .pointerInput(Unit) {
                val dotRadius = 5.dp.toPx()
                awaitEachGesture {
                    val down = awaitFirstDown()
                    val usable = (size.width - dotRadius * 2).coerceAtLeast(1f)
                    fun pct(x: Float) = ((x - dotRadius) / usable).coerceIn(0f, 1f)

                    onSeekStart()
                    onSeek(pct(down.position.x))
                    down.consume()
                    while (true) {
                        val event = awaitPointerEvent()
                        val change = event.changes.firstOrNull { it.id == down.id } ?: break
                        if (!change.pressed) break
                        onSeek(pct(change.position.x))
                        change.consume()
                    }
                    onSeekEnd()
                }
            }
    ) {
        val dotRadius = 5.dp.toPx()
        val trackHeight = 3.dp.toPx()
        val centerY = size.height / 2f
        val left = dotRadius
        val right = size.width - dotRadius
        val usable = (right - left).coerceAtLeast(1f)
        val value = progress.coerceIn(0f, 1f)
        val dotX = left + usable * value

        drawLine(
            color = colors.textSecondary.copy(alpha = 0.18f),
            start = Offset(left, centerY),
            end = Offset(right, centerY),
            strokeWidth = trackHeight,
            cap = StrokeCap.Round
        )
        if (value > 0f) {
            drawLine(
                color = colors.accentBlue,
                start = Offset(left, centerY),
                end = Offset(dotX, centerY),
                strokeWidth = trackHeight,
                cap = StrokeCap.Round
            )
        }
        drawCircle(
            color = colors.accentBlue,
            radius = dotRadius,
            center = Offset(dotX, centerY)
        )
    }
}

private fun formatTime(ms: Long): String {
    if (ms <= 0) return "00:00"
    val total = ms / 1000
    return String.format("%02d:%02d", total / 60, total % 60)
}
