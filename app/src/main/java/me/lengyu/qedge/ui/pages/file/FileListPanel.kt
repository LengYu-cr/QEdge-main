package me.lengyu.qedge.ui.pages.file

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import me.lengyu.qedge.R
import me.lengyu.qedge.ui.components.atoms.QEdgeCard
import me.lengyu.qedge.ui.components.molecules.EmptyStateView
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import java.io.File
import java.nio.charset.Charset
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.Executors

private val DATE_FORMAT = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
private val fileLoadExecutor = Executors.newSingleThreadExecutor { r ->
    Thread(r, "FileListLoader").apply { isDaemon = true }
}

/** 缩略图内存缓存，最多 100 张，避免滚动时重复解码。 */
private val thumbnailCache = LruCache<String, ImageBitmap>(100)

/** 异步解码图片缩略图（按目标像素采样，防止 OOM）。 */
private fun decodeThumbnail(path: String, targetPx: Int): ImageBitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        val halfW = bounds.outWidth / 2
        val halfH = bounds.outHeight / 2
        while (halfW / sample >= targetPx && halfH / sample >= targetPx) {
            sample *= 2
        }

        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        val bmp = BitmapFactory.decodeFile(path, opts) ?: return null
        bmp.asImageBitmap()
    } catch (e: Exception) {
        null
    }
}

@Composable
private fun ThumbnailImage(
    path: String,
    modifier: Modifier = Modifier
) {
    var bitmap by remember(path) { mutableStateOf<ImageBitmap?>(thumbnailCache.get(path)) }

    LaunchedEffect(path) {
        if (bitmap != null) return@LaunchedEffect
        val bmp = withContext(Dispatchers.IO) { decodeThumbnail(path, 120) }
        if (bmp != null) {
            thumbnailCache.put(path, bmp)
            bitmap = bmp
        }
    }

    val bmp = bitmap
    if (bmp != null) {
        androidx.compose.foundation.Image(
            bitmap = bmp,
            contentDescription = null,
            modifier = modifier,
            contentScale = ContentScale.Crop
        )
    } else {
        // 加载中或解码失败时，显示图片占位图标
        Icon(
            painter = painterResource(R.drawable.picture),
            contentDescription = null,
            modifier = Modifier.size(22.dp),
            tint = androidx.compose.ui.graphics.Color.White
        )
    }
}

@Composable
fun FileListPanel(
    path: String,
    refreshKey: Int = 0,
    zipFile: File? = null,
    zipInnerPath: String = "",
    onPathChange: (String) -> Unit,
    onZipPathChange: (String) -> Unit = {},
    onZipFileClick: (File, String) -> Unit = { _, _ -> },
    selectedFiles: Set<File>,
    onSelectedFilesChange: (Set<File>) -> Unit,
    isActive: Boolean,
    onActive: () -> Unit,
    onFileClick: (File) -> Unit,
    onFileLongClick: (File) -> Unit,
    selectionMode: Boolean = false,
    onEnterSelectionMode: () -> Unit = {},
    searchName: String = "",
    searchContent: String = "",
    searchRegex: Boolean = false,
    searchCaseSensitive: Boolean = false,
    searchSubdirs: Boolean = true,
    sortMode: FileSortMode = FileSortMode.NAME,
    sortAscending: Boolean = true,
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors
    var fileList by remember { mutableStateOf<List<FileItem>>(emptyList()) }
    var zipItemList by remember { mutableStateOf<List<FileManagerUtils.ZipItem>>(emptyList()) }
    var isLoading by remember { mutableStateOf(true) }
    val listState = rememberLazyListState()
    val isZipMode = zipFile != null

    LaunchedEffect(path, refreshKey) {
        if (!isZipMode) {
            isLoading = true
            loadFiles(path) { files ->
                fileList = files
                isLoading = false
            }
        }
    }

    LaunchedEffect(zipFile, zipInnerPath, refreshKey) {
        if (isZipMode) {
            isLoading = true
            zipItemList = FileManagerUtils.listZipEntries(zipFile, zipInnerPath)
            isLoading = false
        }
    }

    // 搜索：默认连同子目录一起遍历；contentMatches 由后台扫描得出
    var searchResults by remember { mutableStateOf<List<FileItem>?>(null) }
    var isSearching by remember { mutableStateOf(false) }
    var contentScanCount by remember { mutableStateOf(0) }

    LaunchedEffect(
        searchName, searchContent, searchRegex, searchCaseSensitive, searchSubdirs, fileList, path
    ) {
        val nameMatcher = buildSearchMatcher(searchName, searchRegex, searchCaseSensitive)
        val contentMatcher = buildSearchMatcher(searchContent, searchRegex, searchCaseSensitive)
        if (nameMatcher == null && contentMatcher == null) {
            searchResults = null
            contentScanCount = 0
            isSearching = false
            return@LaunchedEffect
        }
        isSearching = true
        val outcome = withContext(Dispatchers.IO) {
            searchInTree(fileList, nameMatcher, contentMatcher, searchSubdirs)
        }
        searchResults = outcome.files
        contentScanCount = outcome.contentScanned
        isSearching = false
    }

    // 先匹配文件名，再匹配文件内容；文件名为空时只搜内容
    val displayFiles = remember(searchResults, fileList, isSearching, sortMode, sortAscending) {
        val base = if (isSearching) emptyList() else (searchResults ?: fileList)
        val nameComparator = compareBy<FileItem> { it.name.lowercase() }
        val valueComparator = when (sortMode) {
            FileSortMode.NAME -> nameComparator
            FileSortMode.SIZE -> compareBy<FileItem> { it.sizeBytes }
            FileSortMode.TIME -> compareBy<FileItem> { it.modifiedTimeMs }
        }
        // 文件夹始终排在文件前面，升降序只作用于同类型内部
        base.sortedWith(
            compareBy<FileItem> { if (it.isDirectory) 0 else 1 }
                .then(if (sortAscending) valueComparator else valueComparator.reversed())
        )
    }

    val displayZipItems = remember(zipItemList, searchName, searchRegex, searchCaseSensitive) {
        val matcher = buildSearchMatcher(searchName, searchRegex, searchCaseSensitive)
        if (matcher == null) zipItemList else zipItemList.filter { matcher(it.name) }
    }

    QEdgeCard(
        modifier = modifier
            .fillMaxSize()
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 6.dp, vertical = 8.dp)
                .background(if (isActive) colors.accentBlue.copy(alpha = 0.05f) else androidx.compose.ui.graphics.Color.Transparent)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onActive
                )
        ) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
            ) {
                if (isLoading) {
                    EmptyStateView(message = "加载中...")
                } else if (isZipMode) {
                    val hasParent = zipInnerPath.isNotEmpty()
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        item("..") {
                            FileListItem(
                                fileItem = FileItem(
                                    name = "..",
                                    path = "",
                                    isDirectory = true,
                                    size = "",
                                    modifiedTime = "",
                                    extension = ""
                                ),
                                isSelected = false,
                                isParent = true,
                                onClick = {
                                    onActive()
                                    if (hasParent) {
                                        val lastSlash = zipInnerPath.dropLast(1).lastIndexOf('/')
                                        val parentPath = if (lastSlash >= 0) {
                                            zipInnerPath.substring(0, lastSlash + 1)
                                        } else {
                                            ""
                                        }
                                        onZipPathChange(parentPath)
                                    } else {
                                        onPathChange(path)
                                    }
                                },
                                onLongClick = { }
                            )
                        }
                        if (displayZipItems.isEmpty()) {
                            item("empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (searchName.isBlank()) "空文件夹" else "没有匹配的文件",
                                        fontSize = 14.sp,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        } else {
                            items(displayZipItems, key = { it.path }) { zipItem ->
                                val item = FileItem(
                                    name = zipItem.name,
                                    path = zipItem.path,
                                    isDirectory = zipItem.isDirectory,
                                    size = FileManagerUtils.formatFileSize(zipItem.size),
                                    modifiedTime = "",
                                    extension = FileManagerUtils.getFileExtension(zipItem.name)
                                )
                                FileListItem(
                                    fileItem = item,
                                    isSelected = false,
                                    isParent = false,
                                    onClick = {
                                        onActive()
                                        if (zipItem.isDirectory) {
                                            onZipPathChange(zipItem.path)
                                        } else {
                                            onZipFileClick(zipFile, zipItem.path)
                                        }
                                    },
                                    onLongClick = { }
                                )
                            }
                        }
                    }
                } else {
                    val parentFile = File(path).parentFile
                    val hasParent = parentFile != null && path != "/" && path != android.os.Environment.getExternalStorageDirectory().absolutePath
                    LazyColumn(
                        state = listState,
                        modifier = Modifier.fillMaxSize(),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        if (hasParent) {
                            item("..") {
                                FileListItem(
                                    fileItem = FileItem(
                                        name = "..",
                                        path = parentFile.absolutePath,
                                        isDirectory = true,
                                        size = "",
                                        modifiedTime = "",
                                        extension = ""
                                    ),
                                    isSelected = false,
                                    isParent = true,
                                    onClick = {
                                        onActive()
                                        onPathChange(parentFile.absolutePath)
                                        onSelectedFilesChange(emptySet())
                                    },
                                    onLongClick = { }
                                )
                            }
                        }
                        if (displayFiles.isEmpty()) {
                            item("empty") {
                                Box(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(vertical = 48.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = when {
                                            isSearching -> "正在搜索…"
                                            searchName.isBlank() && searchContent.isBlank() -> "空文件夹"
                                            searchContent.isNotBlank() && contentScanCount == 0 ->
                                                "没有可搜索的文本文件（跳过二进制/超过 2MB）"
                                            searchContent.isNotBlank() ->
                                                "已扫描 $contentScanCount 个文件，没有匹配"
                                            else -> "没有匹配的文件"
                                        },
                                        fontSize = 14.sp,
                                        color = colors.textSecondary
                                    )
                                }
                            }
                        } else {
                            items(displayFiles, key = { it.path }) { fileItem ->
                                FileListItem(
                                    fileItem = fileItem,
                                    isSelected = selectedFiles.contains(File(fileItem.path)),
                                    isParent = false,
                                    onClick = {
                                        onActive()
                                        if (selectionMode || selectedFiles.isNotEmpty()) {
                                            toggleSelection(fileItem, selectedFiles, onSelectedFilesChange)
                                        } else {
                                            if (fileItem.isDirectory) {
                                                onPathChange(fileItem.path)
                                                onSelectedFilesChange(emptySet())
                                            } else {
                                                onFileClick(File(fileItem.path))
                                            }
                                        }
                                    },
                                    onLongClick = {
                                        onActive()
                                        val file = File(fileItem.path)
                                        // 多选模式下长按：先把该项加入选中，再弹出批量操作
                                        if (selectionMode && !selectedFiles.contains(file)) {
                                            onSelectedFilesChange(selectedFiles + file)
                                        }
                                        onFileLongClick(file)
                                    },
                                    onSwipeRight = {
                                        onActive()
                                        onEnterSelectionMode()
                                        val file = File(fileItem.path)
                                        if (!selectedFiles.contains(file)) {
                                            onSelectedFilesChange(selectedFiles + file)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun FileListItem(
    fileItem: FileItem,
    isSelected: Boolean,
    isParent: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onSwipeRight: (() -> Unit)? = null
) {
    val colors = QEdgeTheme.colors
    val isImageFile = !fileItem.isDirectory && !isParent && FileManagerUtils.isImageFile(fileItem.extension)
    // 右滑进入多选：跟手位移提供反馈，超过阈值松手即触发
    val swipeThreshold = with(LocalDensity.current) { 64.dp.toPx() }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(if (isSelected) colors.accentBlue.copy(alpha = 0.18f) else androidx.compose.ui.graphics.Color.Transparent)
            .graphicsLayer { translationX = dragOffset }
            .pointerInput(isParent, onSwipeRight) {
                val onSwipe = onSwipeRight
                if (isParent || onSwipe == null) return@pointerInput
                detectHorizontalDragGestures(
                    onDragStart = { dragOffset = 0f },
                    onDragEnd = {
                        if (dragOffset >= swipeThreshold) onSwipe()
                        dragOffset = 0f
                    },
                    onDragCancel = { dragOffset = 0f },
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        dragOffset = (dragOffset + dragAmount).coerceIn(0f, swipeThreshold * 1.5f)
                    }
                )
            }
            .combinedClickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = colors.ripple),
                onClick = onClick,
                onLongClick = { if (!isParent) onLongClick() }
            )
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(28.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(
                    if (isParent) colors.accentBlue.copy(alpha = 0.5f)
                    else if (isImageFile) colors.cardBackground
                    else colors.accentBlue
                ),
            contentAlignment = Alignment.Center
        ) {
            if (isImageFile) {
                ThumbnailImage(
                    path = fileItem.path,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Icon(
                    painter = painterResource(getFileIcon(fileItem.isDirectory, fileItem.extension)),
                    contentDescription = fileItem.name,
                    modifier = Modifier.size(16.dp),
                    tint = androidx.compose.ui.graphics.Color.White
                )
            }
        }

        Spacer(modifier = Modifier.width(10.dp))

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = fileItem.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (isParent) colors.textSecondary else colors.textPrimary,
                maxLines = 1
            )
            if (!isParent) {
                Spacer(modifier = Modifier.height(2.dp))
                Text(
                    // 搜索结果来自子目录时显示相对路径，便于区分同名文件
                    text = if (fileItem.relativePath.isNotEmpty()) {
                        "${fileItem.size} • ${fileItem.relativePath}"
                    } else {
                        "${fileItem.size} • ${fileItem.modifiedTime}"
                    },
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                    maxLines = 1
                )
            }
        }
    }
}

/** 文件列表排序方式。 */
enum class FileSortMode { NAME, SIZE, TIME }

/** 内容搜索时单文件读取上限，避免把超大文件整个读进内存。 */
private const val MAX_CONTENT_SEARCH_SIZE = 2L * 1024 * 1024

/** 这些扩展名基本是二进制文件，内容搜索时直接跳过。 */
private val BINARY_EXTENSIONS = setOf(
    "png", "jpg", "jpeg", "gif", "bmp", "webp", "ico",
    "mp3", "wav", "ogg", "m4a", "flac", "aac", "wma", "amr",
    "mp4", "avi", "mkv", "mov", "3gp", "wmv", "flv", "webm",
    "zip", "rar", "7z", "tar", "gz", "bz2", "xz", "jar", "apk", "dex", "so", "class",
    "db", "sqlite", "dat", "bin", "ttf", "otf", "woff", "woff2", "pdf",
    "doc", "docx", "xls", "xlsx", "ppt", "pptx", "exe", "dll"
)

private fun isBinaryExtension(extension: String): Boolean =
    extension.isNotEmpty() && extension in BINARY_EXTENSIONS

/** 读取文件内容做匹配：先按 UTF-8 解码，不匹配再按 GB18030（兼容 GBK 编码的中文文本）。 */
private fun fileContains(file: File, matcher: (String) -> Boolean): Boolean {
    return runCatching {
        val bytes = file.readBytes()
        if (bytes.isEmpty()) {
            false
        } else {
            matcher(String(bytes, Charsets.UTF_8)) ||
                matcher(String(bytes, Charset.forName("GB18030")))
        }
    }.getOrElse {
        LogUtils.e(it)
        false
    }
}

/** 构造搜索匹配器：关键字为空或正则非法时返回 null（视为不搜索）。 */
private fun buildSearchMatcher(
    query: String,
    regex: Boolean,
    caseSensitive: Boolean
): ((String) -> Boolean)? {
    val keyword = query.trim()
    if (keyword.isEmpty()) return null
    if (!regex) {
        return { text -> text.contains(keyword, ignoreCase = !caseSensitive) }
    }
    val pattern = runCatching {
        Regex(keyword, if (caseSensitive) emptySet() else setOf(RegexOption.IGNORE_CASE))
    }.getOrNull() ?: return null
    return { text -> pattern.containsMatchIn(text) }
}

data class FileItem(
    val name: String,
    val path: String,
    val isDirectory: Boolean,
    val size: String,
    val modifiedTime: String,
    val extension: String,
    val sizeBytes: Long = 0L,
    val modifiedTimeMs: Long = 0L,
    /** 递归搜索命中时所在的相对目录（当前目录直接命中为空）。 */
    val relativePath: String = ""
)

/** 搜索进度上限：避免在大目录（如整个 QQ 数据目录）里无限扫描。 */
private const val MAX_SEARCH_DEPTH = 12
private const val MAX_SEARCH_ENTRIES = 20000
private const val MAX_CONTENT_SCAN_FILES = 2000

private data class SearchOutcome(val files: List<FileItem>, val contentScanned: Int)

private fun fileToItem(file: File): FileItem {
    val isDir = file.isDirectory
    return FileItem(
        name = file.name,
        path = file.absolutePath,
        isDirectory = isDir,
        size = if (isDir) "文件夹" else FileManagerUtils.formatFileSize(file.length()),
        modifiedTime = formatDate(file.lastModified()),
        extension = FileManagerUtils.getFileExtension(file.name),
        sizeBytes = if (isDir) 0L else file.length(),
        modifiedTimeMs = file.lastModified()
    )
}

/**
 * 在 [currentItems]（当前目录已加载的列表）中搜索，[includeSubdirs] 为 true 时继续遍历子目录。
 * 文件名命中直接收录；内容命中只检查非二进制且不超过 2MB 的文件。
 */
private fun searchInTree(
    currentItems: List<FileItem>,
    nameMatcher: ((String) -> Boolean)?,
    contentMatcher: ((String) -> Boolean)?,
    includeSubdirs: Boolean
): SearchOutcome {
    val hits = LinkedHashMap<String, FileItem>()
    var visited = 0
    var contentScanned = 0

    fun consider(item: FileItem, relative: String) {
        if (nameMatcher != null && nameMatcher(item.name)) {
            hits[item.path] = item.copy(relativePath = relative)
            return
        }
        if (contentMatcher == null || item.isDirectory) return
        if (item.sizeBytes > MAX_CONTENT_SEARCH_SIZE) return
        if (isBinaryExtension(item.extension)) return
        if (contentScanned >= MAX_CONTENT_SCAN_FILES) return
        contentScanned++
        if (fileContains(File(item.path), contentMatcher)) {
            hits[item.path] = item.copy(relativePath = relative)
        }
    }

    fun scan(items: List<FileItem>, relative: String, depth: Int) {
        for (item in items) {
            if (visited >= MAX_SEARCH_ENTRIES) return
            visited++
            consider(item, relative)
            if (!includeSubdirs || !item.isDirectory || depth >= MAX_SEARCH_DEPTH) continue
            val children = File(item.path).listFiles()?.map { fileToItem(it) } ?: continue
            val childRelative = if (relative.isEmpty()) item.name else "$relative/${item.name}"
            scan(children, childRelative, depth + 1)
        }
    }

    scan(currentItems, "", 0)
    return SearchOutcome(hits.values.toList(), contentScanned)
}

private fun loadFiles(path: String, callback: (List<FileItem>) -> Unit) {
    fileLoadExecutor.execute {
        try {
            val dir = File(path)
            if (!dir.exists() || !dir.isDirectory) {
                android.os.Handler(android.os.Looper.getMainLooper()).post {
                    callback(emptyList())
                }
                return@execute
            }

            var files = dir.listFiles() ?: emptyArray()

            // Android 11+ 限制 /Android/data 目录访问，listFiles 多半返回空。
            // 若当前在 /Android/data 且列表为空，手动注入宿主自身包名目录（QQ/TIM 可访问自己的 data）。
            val isAndroidDataDir = run {
                val canonical = path.trimEnd('/')
                canonical.endsWith("/Android/data")
            }
            if (isAndroidDataDir && files.isEmpty() && HostInfo.isInHostProcess) {
                val hostPkg = HostInfo.packageName
                if (hostPkg.isNotEmpty()) {
                    files = arrayOf(File(dir, hostPkg))
                }
            }

            // 预计算排序键（isDirectory + lowercase name），避免排序时重复计算
            val fileItems = files
                .map { file ->
                    Triple(file, file.isDirectory.not(), file.name.lowercase())
                }
                .sortedWith(compareBy({ it.second }, { it.third }))
                .map { (file, _, _) ->
                    FileItem(
                        name = file.name,
                        path = file.absolutePath,
                        isDirectory = file.isDirectory,
                        size = if (file.isDirectory) {
                            "文件夹"
                        } else {
                            formatFileSize(file.length())
                        },
                        modifiedTime = formatDate(file.lastModified()),
                        extension = getFileExtension(file.name),
                        sizeBytes = if (file.isDirectory) 0L else file.length(),
                        modifiedTimeMs = file.lastModified()
                    )
                }

            android.os.Handler(android.os.Looper.getMainLooper()).post {
                callback(fileItems)
            }
        } catch (e: Exception) {
            LogUtils.e(e)
            android.os.Handler(android.os.Looper.getMainLooper()).post {
                callback(emptyList())
            }
        }
    }
}

private fun toggleSelection(
    fileItem: FileItem,
    selectedFiles: Set<File>,
    onSelectedFilesChange: (Set<File>) -> Unit
) {
    val file = File(fileItem.path)
    val newSelection = selectedFiles.toMutableSet()
    if (newSelection.contains(file)) {
        newSelection.remove(file)
    } else {
        newSelection.add(file)
    }
    onSelectedFilesChange(newSelection)
}

fun formatPath(path: String, maxLength: Int = 50): String {
    val cleanPath = path.trimEnd('/')
    if (cleanPath.length <= maxLength) return cleanPath
    val segments = cleanPath.split("/").filter { it.isNotEmpty() }
    if (segments.size <= 2) return cleanPath
    var result = cleanPath
    for (i in 0 until segments.size - 2) {
        val remaining = segments.subList(i + 1, segments.size).joinToString("/")
        val candidate = ".../$remaining"
        if (candidate.length <= maxLength) {
            result = candidate
            break
        }
    }
    return result
}

private fun formatFileSize(size: Long): String {
    return when {
        size < 1024 -> "$size B"
        size < 1024 * 1024 -> "${size / 1024} KB"
        size < 1024 * 1024 * 1024 -> "${size / (1024 * 1024)} MB"
        else -> "${size / (1024 * 1024 * 1024)} GB"
    }
}

private fun formatDate(timestamp: Long): String {
    // 复用单例 SimpleDateFormat（fileLoadExecutor 为单线程，线程安全）
    return synchronized(DATE_FORMAT) {
        DATE_FORMAT.format(Date(timestamp))
    }
}

private fun getFileExtension(name: String): String {
    val dotIndex = name.lastIndexOf('.')
    return if (dotIndex >= 0 && dotIndex < name.length - 1) {
        name.substring(dotIndex + 1).lowercase()
    } else {
        ""
    }
}

private fun getFileIcon(isDirectory: Boolean, extension: String): Int {
    if (isDirectory) return R.drawable.folder
    return when (extension) {
        "txt", "log", "md", "json", "js", "css", "c", "cpp", "h", "hpp", "sh", "bat", "ini", "conf", "cfg", "yml", "yaml", "toml", "properties" -> R.drawable.txt
        "xml" -> R.drawable.xml
        "html" -> R.drawable.html
        "java" -> R.drawable.java
        "kt", "kts" -> R.drawable.kotlin
        "py" -> R.drawable.python
        "php" -> R.drawable.php
        "lua" -> R.drawable.lua
        "jar" -> R.drawable.jar
        "apk" -> R.drawable.apk
        "zip", "rar", "7z", "tar", "gz" -> R.drawable.zip
        "jpg", "jpeg", "png", "gif", "bmp", "webp" -> R.drawable.picture
        "mp3", "wav", "ogg", "m4a", "flac", "aac", "wma", "amr" -> R.drawable.music
        else -> R.drawable.file_default
    }
}

private fun getFileIconBg(@Suppress("UNUSED_PARAMETER") extension: String): androidx.compose.ui.graphics.Color {
    return androidx.compose.ui.graphics.Color(0xFFF0F0F0).copy(alpha = 0.0f)
}
