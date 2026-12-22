package me.lengyu.qedge.ui.pages

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.activity.compose.BackHandler
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ripple
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import me.lengyu.qedge.R
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.ui.components.atoms.QEdgeCard
import me.lengyu.qedge.ui.components.dialogs.GlassDialog
import me.lengyu.qedge.ui.components.dialogs.glassDialogSurface
import me.lengyu.qedge.ui.core.theme.Dimens
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.ui.pages.file.AudioPlayerDialog
import me.lengyu.qedge.ui.pages.file.FileListPanel
import me.lengyu.qedge.ui.pages.file.FileManagerUtils
import me.lengyu.qedge.ui.pages.file.FileSortMode
import me.lengyu.qedge.ui.pages.file.ImagePreviewDialog
import me.lengyu.qedge.ui.pages.file.TextEditorScreen
import me.lengyu.qedge.ui.pages.file.formatPath
import java.io.File
import java.util.zip.ZipFile

// 首页「恢复备份」选好 zip 后切到本页，由 FileManagerScreen 认领并弹出恢复确认
object FileManagerRestoreBridge {
    var pendingRestore: File? = null
}

/**
 * 调用系统文件选择器选备份 zip：优先走系统文件管理器（com.android.fileexplorer，
 * ACTION_OPEN_DOCUMENT 带初始目录 Documents/QQ），拿不到结果时由 SettingActivity
 * 的 onActivityResult / 窗口焦点兜底处理。
 */
fun openSystemFileExplorerForRestore(context: android.content.Context, dir: File): Boolean {
    val intent = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
    intent.addCategory(android.content.Intent.CATEGORY_OPENABLE)
    intent.type = "*/*"
    // 直接定位到 Documents/QQ，避免默认停在「最近」
    runCatching {
        val uri = android.provider.DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents",
            "primary:${android.os.Environment.DIRECTORY_DOCUMENTS}/QQ"
        )
        intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, uri)
    }
    if (context !is android.app.Activity) return false
    return try {
        context.startActivityForResult(intent, REQUEST_RESTORE_ZIP)
        true
    } catch (e: Exception) {
        LogUtils.e("FileManagerScreen", "open document picker failed: " + e.message)
        false
    }
}

const val REQUEST_RESTORE_ZIP = 0x5151

// 通用：注册一个系统文件选择器（ACTION_OPEN_DOCUMENT 单选），mime 传 "image/*" 或通配
@Composable
fun rememberSystemFilePicker(mime: String = "*/*", onPicked: (android.net.Uri) -> Unit): () -> Unit {
    val launcher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            result.data?.data?.let(onPicked)
        }
    }
    return remember(launcher, mime, onPicked) {
        {
            val req = android.content.Intent(android.content.Intent.ACTION_OPEN_DOCUMENT)
            req.addCategory(android.content.Intent.CATEGORY_OPENABLE)
            req.type = mime
            try {
                launcher.launch(req)
            } catch (e: Exception) {
                LogUtils.e("FileManagerScreen", "open document picker failed: " + e.message)
            }
        }
    }
}

/** 恢复备份：覆盖写回模块数据目录，返回恢复成功的文件数。 */
fun restoreModuleBackup(zipFile: File): Int {
    val dest = File(QQCurrentEnv.getHostPath() + "QEdge/")
    if (!dest.exists() && !dest.mkdirs()) throw IllegalStateException("创建模块数据目录失败")
    val root = "QEdge/"
    val destPath = dest.canonicalPath
    var restored = 0
    try {
        ZipFile(zipFile).use { zf ->
            val entries = zf.entries()
            var rooted = false
            while (entries.hasMoreElements()) {
                val entry = entries.nextElement()
                var name = entry.name.replace('\\', '/')
                if (name.startsWith("./")) name = name.substring(2)
                if (!name.startsWith(root)) continue
                rooted = true
                // 剥离根目录：zip 内 QEdge/xxx -> 数据目录 xxx
                val rel = name.substring(root.length).trimEnd('/')
                if (rel.isEmpty() || entry.isDirectory) continue
                val target = File(dest, rel)
                // 防 Zip Slip：解出的文件必须落在数据目录内
                val targetPath = target.canonicalPath
                if (targetPath != destPath && !targetPath.startsWith(destPath + File.separator)) {
                    throw IllegalArgumentException("备份包含非法路径：$rel")
                }
                val parent = target.parentFile
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw java.io.IOException("创建目录失败：" + parent.absolutePath)
                }
                zf.getInputStream(entry).use { input ->
                    target.outputStream().use { output -> input.copyTo(output) }
                }
                restored++
            }
            if (!rooted) throw IllegalStateException("不是 QEdge 的备份文件")
        }
    } catch (e: java.util.zip.ZipException) {
        throw IllegalStateException("不是有效的 zip 文件", e)
    }
    return restored
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun FileManagerScreen(
    isDarkTheme: Boolean,
    onThemeToggle: () -> Unit,
    onBackClick: () -> Unit,
    resumePath: String? = null,
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors
    val context = androidx.compose.ui.platform.LocalContext.current
    val defaultPath = QQCurrentEnv.getHostPath()

    // 首页「恢复备份」通过小米文件管理器选定 zip 后：弹出恢复确认
    var restoreConfirmFile by remember {
        mutableStateOf(FileManagerRestoreBridge.pendingRestore.also { FileManagerRestoreBridge.pendingRestore = null })
    }
    var restoringBackup by remember { mutableStateOf(false) }

    // 首页路径左右各自独立，互不影响
    var leftPath by remember { mutableStateOf(FileManagerUtils.getHomePath("left", defaultPath)) }
    var rightPath by remember { mutableStateOf(FileManagerUtils.getHomePath("right", defaultPath)) }
    var leftZipFile by remember { mutableStateOf<File?>(null) }
    var leftZipPath by remember { mutableStateOf("") }
    var rightZipFile by remember { mutableStateOf<File?>(null) }
    var rightZipPath by remember { mutableStateOf("") }
    var leftSelectedFiles by remember { mutableStateOf<Set<File>>(emptySet()) }
    var rightSelectedFiles by remember { mutableStateOf<Set<File>>(emptySet()) }
    var activePanel by remember { mutableStateOf(PanelSide.LEFT) }
    var currentPage by remember { mutableStateOf(FileManagerPage.BROWSER) }
    var editorFilePath by remember { mutableStateOf("") }
    var imagePreviewPath by remember { mutableStateOf<String?>(null) }
    var audioPlayerPath by remember { mutableStateOf<String?>(null) }
    var actionMenuFile by remember { mutableStateOf<File?>(null) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var deleteTargetFile by remember { mutableStateOf<File?>(null) }
    var showRenameDialog by remember { mutableStateOf(false) }
    var renameTargetFile by remember { mutableStateOf<File?>(null) }
    var renameInput by remember { mutableStateOf("") }
    var showPropertiesDialog by remember { mutableStateOf(false) }
    var propertiesFile by remember { mutableStateOf<File?>(null) }
    var propertiesText by remember { mutableStateOf("") }
    var showInstallConfirm by remember { mutableStateOf(false) }
    var installTargetFile by remember { mutableStateOf<File?>(null) }
    var showNewDialog by remember { mutableStateOf(false) }
    var newItemName by remember { mutableStateOf("") }
    var newItemType by remember { mutableStateOf("folder") }
    var refreshKey by remember { mutableStateOf(0) }
    // 多选模式：开启后点击文件即切换选中，长按弹出批量操作
    var multiSelectMode by remember { mutableStateOf(false) }
    var showBatchDialog by remember { mutableStateOf(false) }
    var showBatchPropertiesDialog by remember { mutableStateOf(false) }
    var batchPropertiesText by remember { mutableStateOf("") }
    var showBatchDeleteConfirm by remember { mutableStateOf(false) }
    var batchDeleteFiles by remember { mutableStateOf<List<File>>(emptyList()) }
    var showTopMenu by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    var showSearchDialog by remember { mutableStateOf(false) }
    var searchAdvanced by remember { mutableStateOf(false) }
    var searchNameInput by remember { mutableStateOf("") }
    var searchContentInput by remember { mutableStateOf("") }
    var searchRegex by remember { mutableStateOf(false) }
    // 默认遍历子目录搜索；勾选后只搜当前目录
    var searchExcludeSubdirs by remember { mutableStateOf(false) }
    var searchCaseSensitive by remember { mutableStateOf(false) }
    // 已生效的搜索：只作用于执行搜索时所在的那一栏
    var appliedSearch by remember { mutableStateOf<SearchCondition?>(null) }
    var appliedSearchPanel by remember { mutableStateOf(PanelSide.LEFT) }
    var sortMode by remember { mutableStateOf(FileSortMode.NAME) }
    var sortAscending by remember { mutableStateOf(true) }
    // 前进栈：只有从子目录返回上层时才知道“下一层”是哪里，进入其它目录后清空
    val leftForwardStack = remember { mutableStateListOf<String>() }
    val rightForwardStack = remember { mutableStateListOf<String>() }

    // zip 内文件预览是解压到 cacheDir 的临时文件，关闭预览时立即删除
    fun cleanupZipTemp(path: String?) {
        if (path.isNullOrEmpty()) return
        val f = File(path)
        if (f.parentFile?.absolutePath == context.cacheDir.absolutePath && f.name.startsWith("zip_preview_")) {
            f.delete()
        }
    }

    // 系统返回：编辑器先回文件列表，列表页回到进入管理器之前的模块首页
    BackHandler {
        if (currentPage == FileManagerPage.EDITOR) {
            cleanupZipTemp(editorFilePath)
            currentPage = FileManagerPage.BROWSER
        } else {
            onBackClick()
        }
    }

    // 恢复确认弹窗：确认后把 zip 覆盖写回模块数据目录（不删除原有文件）
    restoreConfirmFile?.let { zipFile ->
        GlassDialog(onDismissRequest = { if (!restoringBackup) restoreConfirmFile = null }) {
            Column(
                modifier = Modifier
                    .glassDialogSurface(RoundedCornerShape(16.dp))
                    .padding(24.dp)
            ) {
                Text("恢复备份", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    if (restoringBackup) "正在恢复备份，请稍候…"
                    else "将把「${zipFile.name}」覆盖写回模块数据目录，同名文件会被替换，其他文件保留。恢复后请重启 QQ 生效。",
                    fontSize = 14.sp,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(20.dp))
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    androidx.compose.material3.TextButton(
                        onClick = { if (!restoringBackup) restoreConfirmFile = null },
                        enabled = !restoringBackup
                    ) {
                        Text("取消", color = colors.textSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    androidx.compose.material3.TextButton(
                        enabled = !restoringBackup,
                        onClick = {
                            if (restoringBackup) return@TextButton
                            restoringBackup = true
                            Thread {
                                val result = runCatching {
                                    "恢复成功，共 ${restoreModuleBackup(zipFile)} 个文件，重启QQ生效"
                                }.getOrElse { "恢复失败：" + (it.message ?: "未知错误") }
                                android.os.Handler(android.os.Looper.getMainLooper()).post {
                                    restoringBackup = false
                                    restoreConfirmFile = null
                                    Toasts.toast(result)
                                    // 恢复完成回首页，便于直接重启生效
                                    onBackClick()
                                }
                            }.start()
                        }
                    ) {
                        Text("恢复", color = colors.accentRed)
                    }
                }
            }
        }
    }

    fun triggerRefresh() {
        refreshKey++
    }

    fun exitMultiSelect() {
        multiSelectMode = false
        leftSelectedFiles = emptySet()
        rightSelectedFiles = emptySet()
    }

    fun toggleMultiSelect() {
        if (multiSelectMode) {
            exitMultiSelect()
        } else {
            multiSelectMode = true
        }
    }

    val currentPath by remember {
        derivedStateOf {
            if (activePanel == PanelSide.LEFT) leftPath else rightPath
        }
    }

    val currentZipFile by remember {
        derivedStateOf {
            if (activePanel == PanelSide.LEFT) leftZipFile else rightZipFile
        }
    }

    val currentZipInnerPath by remember {
        derivedStateOf {
            if (activePanel == PanelSide.LEFT) leftZipPath else rightZipPath
        }
    }

    val isZipMode by remember {
        derivedStateOf {
            currentZipFile != null
        }
    }

    /** 搜索只针对某一个目录，切到别的目录后自动取消，否则新目录会被条件过滤成空列表。 */
    fun clearSearchIfMatches(panel: PanelSide) {
        if (appliedSearchPanel == panel) appliedSearch = null
    }

    fun setPanelPath(panel: PanelSide, path: String, clearForward: Boolean = true) {
        clearSearchIfMatches(panel)
        if (panel == PanelSide.LEFT) {
            leftPath = path
            leftZipFile = null
            leftZipPath = ""
            leftSelectedFiles = emptySet()
            if (clearForward) leftForwardStack.clear()
        } else {
            rightPath = path
            rightZipFile = null
            rightZipPath = ""
            rightSelectedFiles = emptySet()
            if (clearForward) rightForwardStack.clear()
        }
    }

    fun navigateUp() {
        if (isZipMode) {
            // 压缩包内部：先回上层目录，到根后再退出压缩包
            if (currentZipInnerPath.isNotEmpty()) {
                val parent = currentZipInnerPath.trimEnd('/').substringBeforeLast('/', "")
                val newPath = if (parent.isEmpty()) "" else "$parent/"
                if (activePanel == PanelSide.LEFT) leftZipPath = newPath else rightZipPath = newPath
            } else {
                if (activePanel == PanelSide.LEFT) {
                    leftZipFile = null
                    leftZipPath = ""
                } else {
                    rightZipFile = null
                    rightZipPath = ""
                }
            }
            return
        }
        val parent = File(currentPath).parent
        if (parent != null && currentPath != "/" && currentPath != android.os.Environment.getExternalStorageDirectory().absolutePath) {
            if (activePanel == PanelSide.LEFT) leftForwardStack.add(currentPath) else rightForwardStack.add(currentPath)
            setPanelPath(activePanel, parent, clearForward = false)
        } else {
            onBackClick()
        }
    }

    fun navigateForward() {
        val stack = if (activePanel == PanelSide.LEFT) leftForwardStack else rightForwardStack
        val target = stack.removeLastOrNull() ?: return
        setPanelPath(activePanel, target, clearForward = false)
    }

    fun swapPanels() {
        // 交换后目录变了，原来那一栏的搜索条件不再适用
        appliedSearch = null
        val path = leftPath
        leftPath = rightPath
        rightPath = path
        val zipFile = leftZipFile
        leftZipFile = rightZipFile
        rightZipFile = zipFile
        val zipPath = leftZipPath
        leftZipPath = rightZipPath
        rightZipPath = zipPath
        val selected = leftSelectedFiles
        leftSelectedFiles = rightSelectedFiles
        rightSelectedFiles = selected
        val forward = leftForwardStack.toList()
        leftForwardStack.clear()
        leftForwardStack.addAll(rightForwardStack)
        rightForwardStack.clear()
        rightForwardStack.addAll(forward)
        triggerRefresh()
    }

    val canGoForward by remember {
        derivedStateOf {
            if (activePanel == PanelSide.LEFT) leftForwardStack.isNotEmpty() else rightForwardStack.isNotEmpty()
        }
    }

    fun handleFileClick(file: File) {
        val extension = FileManagerUtils.getFileExtension(file.name)
        when {
            FileManagerUtils.isArchiveFile(extension) -> {
                clearSearchIfMatches(activePanel)
                if (activePanel == PanelSide.LEFT) {
                    leftZipFile = file
                    leftZipPath = ""
                } else {
                    rightZipFile = file
                    rightZipPath = ""
                }
            }
            FileManagerUtils.isApkFile(extension) -> {
                installTargetFile = file
                showInstallConfirm = true
            }
            FileManagerUtils.isImageFile(extension) -> {
                imagePreviewPath = file.absolutePath
            }
            FileManagerUtils.isAudioFile(extension) -> {
                audioPlayerPath = file.absolutePath
            }
            FileManagerUtils.isTextFile(extension) -> {
                editorFilePath = file.absolutePath
                currentPage = FileManagerPage.EDITOR
            }
        }
    }

    fun handleZipFileClick(zipFile: File, entryPath: String) {
        // 清理上一次预览遗留的临时文件，避免 cacheDir 累积
        context.cacheDir.listFiles()?.forEach {
            if (it.name.startsWith("zip_preview_")) it.delete()
        }
        val extension = FileManagerUtils.getFileExtension(entryPath)
        when {
            FileManagerUtils.isImageFile(extension) -> {
                val tempFile = File(context.cacheDir, "zip_preview_${System.currentTimeMillis()}_${File(entryPath).name}")
                Thread {
                    FileManagerUtils.extractZipEntry(zipFile, entryPath, tempFile)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        imagePreviewPath = tempFile.absolutePath
                    }
                }.start()
            }
            FileManagerUtils.isAudioFile(extension) -> {
                val tempFile = File(context.cacheDir, "zip_preview_${System.currentTimeMillis()}_${File(entryPath).name}")
                Thread {
                    FileManagerUtils.extractZipEntry(zipFile, entryPath, tempFile)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        audioPlayerPath = tempFile.absolutePath
                    }
                }.start()
            }
            FileManagerUtils.isTextFile(extension) -> {
                val tempFile = File(context.cacheDir, "zip_preview_${System.currentTimeMillis()}_${File(entryPath).name}")
                Thread {
                    FileManagerUtils.extractZipEntry(zipFile, entryPath, tempFile)
                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                        editorFilePath = tempFile.absolutePath
                        currentPage = FileManagerPage.EDITOR
                    }
                }.start()
            }
        }
    }

    fun handleRefresh() {
        triggerRefresh()
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
    ) {
        when (currentPage) {
            FileManagerPage.BROWSER -> {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .windowInsetsPadding(WindowInsets.statusBars)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        QEdgeCard(
                            modifier = Modifier.size(40.dp),
                            animateContentSize = false,
                            onClick = onBackClick
                        ) {
                            Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                Text("←", fontSize = 22.sp, color = colors.textPrimary)
                            }
                        }

                        Spacer(modifier = Modifier.width(12.dp))

                        val titleText = if (isZipMode && currentZipFile != null) {
                                if (currentZipInnerPath.isEmpty()) {
                                    currentZipFile!!.name
                                } else {
                                    val displayPath = currentZipInnerPath.removeSuffix("/")
                                    val lastSlash = displayPath.lastIndexOf('/')
                                    if (lastSlash >= 0) displayPath.substring(lastSlash + 1) else displayPath
                                }
                            } else {
                                File(currentPath).name.ifEmpty { currentPath }
                            }
                            Text(
                                text = titleText,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Medium,
                                color = colors.textPrimary,
                                maxLines = 1,
                                modifier = Modifier
                                    .weight(1f)
                                    .combinedClickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = null,
                                        onClick = { },
                                        onLongClick = {
                                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val fullPath = if (isZipMode && currentZipFile != null) {
                                                "${currentZipFile!!.absolutePath}/$currentZipInnerPath"
                                            } else {
                                                currentPath
                                            }
                                            val clip = ClipData.newPlainText("path", fullPath)
                                            clipboard.setPrimaryClip(clip)
                                            Toasts.toast("已复制路径")
                                        }
                                    )
                            )

                        Spacer(modifier = Modifier.width(8.dp))

                        Box {
                            QEdgeCard(
                                modifier = Modifier.size(40.dp),
                                animateContentSize = false,
                                onClick = { showTopMenu = true }
                            ) {
                                Box(modifier = Modifier.size(40.dp), contentAlignment = Alignment.Center) {
                                    Icon(
                                        painterResource(R.drawable.ic_more_horiz),
                                        "更多功能",
                                        Modifier.size(20.dp),
                                        colors.textPrimary
                                    )
                                }
                            }

                            DropdownMenu(
                                expanded = showTopMenu,
                                onDismissRequest = { showTopMenu = false }
                            ) {
                                DropdownMenuItem(
                                    text = { Text("新建文件夹", fontSize = 14.sp, color = colors.textPrimary) },
                                    onClick = {
                                        showTopMenu = false
                                        newItemName = ""
                                        newItemType = "folder"
                                        showNewDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("新建文件", fontSize = 14.sp, color = colors.textPrimary) },
                                    onClick = {
                                        showTopMenu = false
                                        newItemName = ""
                                        newItemType = "file"
                                        showNewDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("搜索", fontSize = 14.sp, color = colors.textPrimary) },
                                    onClick = {
                                        showTopMenu = false
                                        // 已经搜索过就把旧条件带出来，方便改条件
                                        appliedSearch?.let {
                                            searchNameInput = it.name
                                            searchContentInput = it.content
                                            searchRegex = it.regex
                                            searchCaseSensitive = it.caseSensitive
                                            searchExcludeSubdirs = it.excludeSubdirs
                                            searchAdvanced = it.content.isNotBlank()
                                        }
                                        showSearchDialog = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("排序方式", fontSize = 14.sp, color = colors.textPrimary) },
                                    onClick = {
                                        showTopMenu = false
                                        showSortMenu = true
                                    }
                                )
                                DropdownMenuItem(
                                    text = { Text("刷新", fontSize = 14.sp, color = colors.textPrimary) },
                                    onClick = {
                                        showTopMenu = false
                                        handleRefresh()
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            "设为首页（${if (activePanel == PanelSide.LEFT) "左" else "右"}栏）",
                                            fontSize = 14.sp,
                                            color = colors.textPrimary
                                        )
                                    },
                                    onClick = {
                                        showTopMenu = false
                                        if (isZipMode) {
                                            Toasts.toast("压缩包内无法设为首页")
                                        } else {
                                            val panelKey = if (activePanel == PanelSide.LEFT) "left" else "right"
                                            FileManagerUtils.setHomePath(panelKey, currentPath)
                                            Toasts.toast(
                                                "已设为${if (activePanel == PanelSide.LEFT) "左" else "右"}栏首页"
                                            )
                                        }
                                    }
                                )
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (multiSelectMode) "退出多选" else "多选模式",
                                            fontSize = 14.sp,
                                            color = colors.textPrimary
                                        )
                                    },
                                    onClick = {
                                        showTopMenu = false
                                        toggleMultiSelect()
                                    }
                                )
                            }

                            DropdownMenu(
                                expanded = showSortMenu,
                                onDismissRequest = { showSortMenu = false }
                            ) {
                                SortMenuItem(
                                    label = "名称",
                                    mode = FileSortMode.NAME,
                                    currentMode = sortMode,
                                    ascending = sortAscending
                                ) {
                                    if (sortMode == FileSortMode.NAME) {
                                        sortAscending = !sortAscending
                                    } else {
                                        sortMode = FileSortMode.NAME
                                        sortAscending = true
                                    }
                                    showSortMenu = false
                                }
                                SortMenuItem(
                                    label = "大小",
                                    mode = FileSortMode.SIZE,
                                    currentMode = sortMode,
                                    ascending = sortAscending
                                ) {
                                    if (sortMode == FileSortMode.SIZE) {
                                        sortAscending = !sortAscending
                                    } else {
                                        sortMode = FileSortMode.SIZE
                                        sortAscending = true
                                    }
                                    showSortMenu = false
                                }
                                SortMenuItem(
                                    label = "修改时间",
                                    mode = FileSortMode.TIME,
                                    currentMode = sortMode,
                                    ascending = sortAscending
                                ) {
                                    if (sortMode == FileSortMode.TIME) {
                                        sortAscending = !sortAscending
                                    } else {
                                        sortMode = FileSortMode.TIME
                                        sortAscending = true
                                    }
                                    showSortMenu = false
                                }
                            }
                        }
                    }

                    val activeSearch = appliedSearch
                    if (activeSearch != null && activeSearch.isActive) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = buildString {
                                    append(if (appliedSearchPanel == PanelSide.LEFT) "左栏搜索" else "右栏搜索")
                                    if (activeSearch.name.isNotBlank()) append(" · 名称：${activeSearch.name}")
                                    if (activeSearch.content.isNotBlank()) append(" · 内容：${activeSearch.content}")
                                    if (activeSearch.regex) append(" · 正则")
                                    if (activeSearch.caseSensitive) append(" · 区分大小写")
                                    if (activeSearch.excludeSubdirs) append(" · 仅当前目录")
                                    else append(" · 含子目录")
                                },
                                fontSize = 11.sp,
                                color = colors.textSecondary,
                                maxLines = 1,
                                overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            Text(
                                text = "清除",
                                fontSize = 13.sp,
                                color = colors.accentBlue,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable(
                                        interactionSource = remember { MutableInteractionSource() },
                                        indication = ripple(color = colors.ripple)
                                    ) {
                                        appliedSearch = null
                                    }
                                    .padding(horizontal = 8.dp, vertical = 4.dp)
                            )
                        }
                    }

                    // 搜索只在执行搜索的那一栏生效
                    val leftSearch = if (appliedSearchPanel == PanelSide.LEFT) appliedSearch else null
                    val rightSearch = if (appliedSearchPanel == PanelSide.RIGHT) appliedSearch else null

                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f)
                            .padding(horizontal = 6.dp)
                    ) {
                        FileListPanel(
                            path = leftPath,
                            refreshKey = refreshKey,
                            zipFile = leftZipFile,
                            zipInnerPath = leftZipPath,
                            onPathChange = {
                                activePanel = PanelSide.LEFT
                                setPanelPath(PanelSide.LEFT, it)
                            },
                            onZipPathChange = {
                                activePanel = PanelSide.LEFT
                                clearSearchIfMatches(PanelSide.LEFT)
                                leftZipPath = it
                            },
                            onZipFileClick = { zipFile, entryPath ->
                                handleZipFileClick(zipFile, entryPath)
                            },
                            selectedFiles = leftSelectedFiles,
                            onSelectedFilesChange = { leftSelectedFiles = it },
                            isActive = activePanel == PanelSide.LEFT,
                            onActive = { activePanel = PanelSide.LEFT },
                            onFileClick = { handleFileClick(it) },
                            onFileLongClick = { file ->
                                activePanel = PanelSide.LEFT
                                if (multiSelectMode) {
                                    showBatchDialog = true
                                } else {
                                    actionMenuFile = file
                                }
                            },
                            selectionMode = multiSelectMode,
                            onEnterSelectionMode = { multiSelectMode = true },
                            searchName = leftSearch?.name.orEmpty(),
                            searchContent = leftSearch?.content.orEmpty(),
                            searchRegex = leftSearch?.regex ?: false,
                            searchCaseSensitive = leftSearch?.caseSensitive ?: false,
                            searchSubdirs = !(leftSearch?.excludeSubdirs ?: false),
                            sortMode = sortMode,
                            sortAscending = sortAscending,
                            modifier = Modifier.weight(1f)
                        )

                        Spacer(modifier = Modifier.width(2.dp))

                        FileListPanel(
                            path = rightPath,
                            refreshKey = refreshKey,
                            zipFile = rightZipFile,
                            zipInnerPath = rightZipPath,
                            onPathChange = {
                                activePanel = PanelSide.RIGHT
                                setPanelPath(PanelSide.RIGHT, it)
                            },
                            onZipPathChange = {
                                activePanel = PanelSide.RIGHT
                                clearSearchIfMatches(PanelSide.RIGHT)
                                rightZipPath = it
                            },
                            onZipFileClick = { zipFile, entryPath ->
                                handleZipFileClick(zipFile, entryPath)
                            },
                            selectedFiles = rightSelectedFiles,
                            onSelectedFilesChange = { rightSelectedFiles = it },
                            isActive = activePanel == PanelSide.RIGHT,
                            onActive = { activePanel = PanelSide.RIGHT },
                            onFileClick = { handleFileClick(it) },
                            onFileLongClick = { file ->
                                activePanel = PanelSide.RIGHT
                                if (multiSelectMode) {
                                    showBatchDialog = true
                                } else {
                                    actionMenuFile = file
                                }
                            },
                            selectionMode = multiSelectMode,
                            onEnterSelectionMode = { multiSelectMode = true },
                            searchName = rightSearch?.name.orEmpty(),
                            searchContent = rightSearch?.content.orEmpty(),
                            searchRegex = rightSearch?.regex ?: false,
                            searchCaseSensitive = rightSearch?.caseSensitive ?: false,
                            searchSubdirs = !(rightSearch?.excludeSubdirs ?: false),
                            sortMode = sortMode,
                            sortAscending = sortAscending,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // 底部工具条：返回上层 / 前进 / 新建 / 交换双栏 / 返回上层
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .windowInsetsPadding(WindowInsets.navigationBars)
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        BottomBarButton("‹", enabled = true, fontSize = 26.sp) { navigateUp() }
                        BottomBarButton("›", enabled = canGoForward, fontSize = 26.sp) { navigateForward() }
                        BottomBarButton("+", enabled = true, fontSize = 22.sp) {
                            newItemName = ""
                            newItemType = "folder"
                            showNewDialog = true
                        }
                        BottomBarButton("⇄", enabled = true, fontSize = 20.sp) { swapPanels() }
                        BottomBarButton("‹", enabled = true, fontSize = 26.sp) { navigateUp() }
                    }
                }

                if (imagePreviewPath != null) {
                    ImagePreviewDialog(
                        filePath = imagePreviewPath!!,
                        onDismiss = {
                            cleanupZipTemp(imagePreviewPath)
                            imagePreviewPath = null
                        }
                    )
                }

                if (audioPlayerPath != null) {
                    AudioPlayerDialog(
                        filePath = audioPlayerPath!!,
                        onDismiss = {
                            cleanupZipTemp(audioPlayerPath)
                            audioPlayerPath = null
                        }
                    )
                }

                if (actionMenuFile != null) {
                    val file = actionMenuFile!!
                    val extension = FileManagerUtils.getFileExtension(file.name)
                    val isArchive = FileManagerUtils.isArchiveFile(extension)
                    val isApk = FileManagerUtils.isApkFile(extension)
                    val isAudio = FileManagerUtils.isAudioFile(extension)
                    val isImage = FileManagerUtils.isImageFile(extension)
                    val targetPanelPath = if (activePanel == PanelSide.LEFT) rightPath else leftPath
                    val targetPanelName = if (activePanel == PanelSide.LEFT) "右" else "左"
                    val currentDirPath = if (activePanel == PanelSide.LEFT) leftPath else rightPath

                    GlassDialog(onDismissRequest = { actionMenuFile = null }) {
                        val colors = QEdgeTheme.colors
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(vertical = 8.dp)
                        ) {
                            Text(
                                text = file.name,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                                maxLines = 1
                            )

                            MenuItem("📋", "复制到$targetPanelName 侧") {
                                actionMenuFile = null
                                Thread {
                                    FileManagerUtils.copyFile(file, File(targetPanelPath, file.name))
                                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        triggerRefresh()
                                    }
                                }.start()
                            }
                            MenuItem("✂️", "移动到$targetPanelName 侧") {
                                actionMenuFile = null
                                Thread {
                                    FileManagerUtils.moveFile(file, File(targetPanelPath, file.name))
                                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        triggerRefresh()
                                    }
                                }.start()
                            }
                            MenuItem("🗑️", "删除") {
                                actionMenuFile = null
                                deleteTargetFile = file
                                showDeleteConfirm = true
                            }
                            MenuItem("✏️", "重命名") {
                                actionMenuFile = null
                                renameTargetFile = file
                                renameInput = file.name
                                showRenameDialog = true
                            }
                            MenuItem("📦", "压缩为 zip（当前目录）") {
                                actionMenuFile = null
                                Thread {
                                    val parent = File(currentDirPath)
                                    val baseName = if (file.isDirectory) {
                                        file.name
                                    } else {
                                        file.name.substringBeforeLast('.', file.name)
                                    }
                                    val zipFile = FileManagerUtils.uniqueFile(parent, "$baseName.zip")
                                    val ok = FileManagerUtils.zipFiles(setOf(file), zipFile)
                                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        triggerRefresh()
                                        Toasts.toast(if (ok) "已压缩：${zipFile.name}" else "压缩失败")
                                    }
                                }.start()
                            }
                            if (isArchive) {
                                MenuItem("📦", "解压到$targetPanelName 侧") {
                                    actionMenuFile = null
                                    Thread {
                                        FileManagerUtils.unzip(file, File(targetPanelPath, file.nameWithoutExtension))
                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            triggerRefresh()
                                        }
                                    }.start()
                                }
                            }
                            if (isApk) {
                                MenuItem("📱", "安装软件") {
                                    actionMenuFile = null
                                    installTargetFile = file
                                    showInstallConfirm = true
                                }
                            }
                            if (isAudio) {
                                MenuItem("🎵", "播放音频") {
                                    actionMenuFile = null
                                    audioPlayerPath = file.absolutePath
                                }
                            }
                            if (isImage) {
                                MenuItem("🖼️", "查看图片") {
                                    actionMenuFile = null
                                    imagePreviewPath = file.absolutePath
                                }
                            }
                            MenuItem("ℹ️", "属性") {
                                actionMenuFile = null
                                propertiesFile = file
                                Thread {
                                    val size = if (file.isDirectory) {
                                        FileManagerUtils.formatFileSize(FileManagerUtils.getDirectorySize(file))
                                    } else {
                                        FileManagerUtils.formatFileSize(file.length())
                                    }
                                    val type = if (file.isDirectory) "文件夹" else FileManagerUtils.getFileExtension(file.name).ifEmpty { "未知" }
                                    val info = "名称：${file.name}\n路径：${file.absolutePath}\n大小：$size\n类型：$type"
                                    android.os.Handler(android.os.Looper.getMainLooper()).post {
                                        propertiesText = info
                                        showPropertiesDialog = true
                                    }
                                }.start()
                            }
                        }
                    }
                }

                if (showBatchDialog) {
                    val colors = QEdgeTheme.colors
                    val batchFiles = if (activePanel == PanelSide.LEFT) leftSelectedFiles else rightSelectedFiles
                    val currentPanelPath = if (activePanel == PanelSide.LEFT) leftPath else rightPath
                    val targetPanelPath = if (activePanel == PanelSide.LEFT) rightPath else leftPath
                    val targetPanelName = if (activePanel == PanelSide.LEFT) "右" else "左"
                    val targetPanelIsZip = if (activePanel == PanelSide.LEFT) rightZipFile != null else leftZipFile != null
                    val mainHandler = android.os.Handler(android.os.Looper.getMainLooper())

                    GlassDialog(onDismissRequest = {
                        showBatchDialog = false
                        exitMultiSelect()
                    }) {
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(vertical = 8.dp)
                        ) {
                            Text(
                                text = "已选择 ${batchFiles.size} 项",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary,
                                modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp)
                            )

                            MenuItem("✂️", "移动到$targetPanelName 侧") {
                                if (targetPanelIsZip) {
                                    Toasts.toast("另一栏正在浏览压缩包，不能作为移动目标")
                                    return@MenuItem
                                }
                                showBatchDialog = false
                                exitMultiSelect()
                                val files = batchFiles
                                Thread {
                                    val ok = files.count {
                                        FileManagerUtils.moveFile(it, File(targetPanelPath, it.name))
                                    }
                                    mainHandler.post {
                                        triggerRefresh()
                                        Toasts.toast("已移动 $ok/${files.size} 项")
                                    }
                                }.start()
                            }

                            MenuItem("📦", "压缩为 zip（当前目录）") {
                                showBatchDialog = false
                                exitMultiSelect()
                                val files = batchFiles
                                Thread {
                                    val targetDir = File(currentPanelPath)
                                    // 以当前文件夹名命名：QEdge -> QEdge.zip，重名自动追加 (1)
                                    val dirName = targetDir.name.ifEmpty { "archive" }
                                    val zipFile = FileManagerUtils.uniqueFile(targetDir, "$dirName.zip")
                                    val ok = FileManagerUtils.zipFiles(files, zipFile)
                                    mainHandler.post {
                                        triggerRefresh()
                                        Toasts.toast(if (ok) "已压缩：${zipFile.name}" else "压缩失败")
                                    }
                                }.start()
                            }

                            MenuItem("ℹ️", "属性") {
                                showBatchDialog = false
                                val files = batchFiles.toList()
                                Thread {
                                    var fileCount = 0
                                    var dirCount = 0
                                    var totalSize = 0L
                                    files.forEach { item ->
                                        val stats = countTree(item)
                                        fileCount += stats.fileCount
                                        dirCount += stats.dirCount
                                        totalSize += stats.totalSize
                                    }
                                    val info = "选中：${files.size} 项\n" +
                                        "总大小：${FileManagerUtils.formatFileSize(totalSize)}\n" +
                                        "文件夹：$dirCount 个\n" +
                                        "文件：$fileCount 个"
                                    mainHandler.post {
                                        batchPropertiesText = info
                                        showBatchPropertiesDialog = true
                                    }
                                }.start()
                            }

                            MenuItem("🗑️", "删除选中项") {
                                showBatchDialog = false
                                batchDeleteFiles = batchFiles.toList()
                                showBatchDeleteConfirm = true
                            }

                            MenuItem("↩️", "取消") {
                                showBatchDialog = false
                                exitMultiSelect()
                            }
                        }
                    }
                }

                if (showBatchPropertiesDialog) {
                    val colors = QEdgeTheme.colors
                    GlassDialog(onDismissRequest = { showBatchPropertiesDialog = false }) {
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(24.dp)
                        ) {
                            Text("选中项属性", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = batchPropertiesText,
                                fontSize = 14.sp,
                                color = colors.textSecondary,
                                lineHeight = 22.sp
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                androidx.compose.material3.TextButton(onClick = { showBatchPropertiesDialog = false }) {
                                    Text("确定", color = colors.accentBlue)
                                }
                            }
                        }
                    }
                }

                if (showBatchDeleteConfirm) {
                    val colors = QEdgeTheme.colors
                    GlassDialog(onDismissRequest = { showBatchDeleteConfirm = false }) {
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(24.dp)
                        ) {
                            Text("确认删除", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                "将删除选中的 ${batchDeleteFiles.size} 项",
                                fontSize = 14.sp,
                                color = colors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "确认删除吗？将不可恢复。",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = androidx.compose.ui.graphics.Color(0xFFEF4444)
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                androidx.compose.material3.TextButton(onClick = {
                                    showBatchDeleteConfirm = false
                                    exitMultiSelect()
                                }) {
                                    Text("取消", color = colors.textSecondary)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                androidx.compose.material3.TextButton(onClick = {
                                    showBatchDeleteConfirm = false
                                    val files = batchDeleteFiles
                                    batchDeleteFiles = emptyList()
                                    Thread {
                                        val ok = files.count { FileManagerUtils.deleteFile(it) }
                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            exitMultiSelect()
                                            triggerRefresh()
                                            Toasts.toast("已删除 $ok/${files.size} 项")
                                        }
                                    }.start()
                                }) {
                                    Text("删除", color = androidx.compose.ui.graphics.Color(0xFFEF4444))
                                }
                            }
                        }
                    }
                }

                if (showDeleteConfirm && deleteTargetFile != null) {
                    val file = deleteTargetFile!!
                    val colors = QEdgeTheme.colors
                    GlassDialog(onDismissRequest = { showDeleteConfirm = false }) {
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(24.dp)
                        ) {
                            Text("确认删除", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("确定要删除「${file.name}」吗？", fontSize = 14.sp, color = colors.textSecondary)
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                "确认删除吗？将不可恢复。",
                                fontSize = 14.sp,
                                fontWeight = FontWeight.Bold,
                                color = androidx.compose.ui.graphics.Color(0xFFEF4444)
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                androidx.compose.material3.TextButton(onClick = { showDeleteConfirm = false }) {
                                    Text("取消", color = colors.textSecondary)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                androidx.compose.material3.TextButton(onClick = {
                                    showDeleteConfirm = false
                                    val targetFile = deleteTargetFile
                                    deleteTargetFile = null
                                    Thread {
                                        FileManagerUtils.deleteFile(targetFile!!)
                                        android.os.Handler(android.os.Looper.getMainLooper()).post {
                                            triggerRefresh()
                                        }
                                    }.start()
                                }) {
                                    Text("删除", color = androidx.compose.ui.graphics.Color(0xFFEF4444))
                                }
                            }
                        }
                    }
                }

                if (showRenameDialog && renameTargetFile != null) {
                    val file = renameTargetFile!!
                    val colors = QEdgeTheme.colors
                    GlassDialog(onDismissRequest = { showRenameDialog = false }) {
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(24.dp)
                        ) {
                            Text("重命名", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(modifier = Modifier.height(16.dp))
                            OutlinedTextField(
                                value = renameInput,
                                onValueChange = { renameInput = it },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                androidx.compose.material3.TextButton(onClick = { showRenameDialog = false }) {
                                    Text("取消", color = colors.textSecondary)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                androidx.compose.material3.TextButton(onClick = {
                                    if (renameInput.isNotBlank()) {
                                        showRenameDialog = false
                                        val targetFile = renameTargetFile
                                        val newName = renameInput
                                        renameTargetFile = null
                                        Thread {
                                            FileManagerUtils.renameFile(targetFile!!, newName)
                                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                triggerRefresh()
                                            }
                                        }.start()
                                    }
                                }) {
                                    Text("确定", color = colors.accentBlue)
                                }
                            }
                        }
                    }
                }

                if (showPropertiesDialog && propertiesFile != null) {
                    val colors = QEdgeTheme.colors
                    GlassDialog(onDismissRequest = { showPropertiesDialog = false }) {
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(24.dp)
                        ) {
                            Text("文件属性", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(modifier = Modifier.height(16.dp))
                            Text(
                                text = propertiesText,
                                fontSize = 14.sp,
                                color = colors.textSecondary,
                                lineHeight = 22.sp
                            )
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                androidx.compose.material3.TextButton(onClick = { showPropertiesDialog = false }) {
                                    Text("确定", color = colors.accentBlue)
                                }
                            }
                        }
                    }
                }

                if (showInstallConfirm && installTargetFile != null) {
                    val file = installTargetFile!!
                    val colors = QEdgeTheme.colors
                    GlassDialog(onDismissRequest = { showInstallConfirm = false }) {
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(24.dp)
                        ) {
                            Text("安装应用", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(modifier = Modifier.height(12.dp))
                            Text("确定要安装「${file.name}」吗？", fontSize = 14.sp, color = colors.textSecondary)
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                androidx.compose.material3.TextButton(onClick = { showInstallConfirm = false }) {
                                    Text("取消", color = colors.textSecondary)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                androidx.compose.material3.TextButton(onClick = {
                                    showInstallConfirm = false
                                    val targetFile = installTargetFile
                                    installTargetFile = null
                                    val intent = android.content.Intent(android.content.Intent.ACTION_VIEW)
                                    val apkUri = androidx.core.content.FileProvider.getUriForFile(
                                        context,
                                        "${context.packageName}.fileprovider",
                                        targetFile!!
                                    )
                                    intent.setDataAndType(apkUri, "application/vnd.android.package-archive")
                                    intent.flags = android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                                    context.startActivity(intent)
                                }) {
                                    Text("安装", color = colors.accentBlue)
                                }
                            }
                        }
                    }
                }

                if (showSearchDialog) {
                    GlassDialog(onDismissRequest = { showSearchDialog = false }) {
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(24.dp)
                        ) {
                            Text("搜索", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(modifier = Modifier.height(16.dp))
                            OutlinedTextField(
                                value = searchNameInput,
                                onValueChange = { searchNameInput = it },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("文件名（留空则只搜文件内容）") }
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            SearchToggleRow("高级搜索（搜索文件内容）", searchAdvanced) {
                                searchAdvanced = !searchAdvanced
                            }
                            if (searchAdvanced) {
                                Spacer(modifier = Modifier.height(8.dp))
                                OutlinedTextField(
                                    value = searchContentInput,
                                    onValueChange = { searchContentInput = it },
                                    singleLine = true,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                    placeholder = { Text("文件中包含的内容") }
                                )
                            }
                            Spacer(modifier = Modifier.height(4.dp))
                            SearchToggleRow("区分大小写", searchCaseSensitive) {
                                searchCaseSensitive = !searchCaseSensitive
                            }
                            SearchToggleRow("正则匹配", searchRegex) {
                                searchRegex = !searchRegex
                            }
                            SearchToggleRow("不查找子目录", searchExcludeSubdirs) {
                                searchExcludeSubdirs = !searchExcludeSubdirs
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = "搜索仅作用于当前栏；先匹配文件名，再匹配文件内容；默认连同子目录一起查找",
                                fontSize = 11.sp,
                                color = colors.textSecondary
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                androidx.compose.material3.TextButton(onClick = { showSearchDialog = false }) {
                                    Text("取消", color = colors.textSecondary)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                androidx.compose.material3.TextButton(onClick = {
                                    val condition = SearchCondition(
                                        name = searchNameInput.trim(),
                                        content = searchContentInput.trim(),
                                        regex = searchRegex,
                                        caseSensitive = searchCaseSensitive,
                                        excludeSubdirs = searchExcludeSubdirs
                                    )
                                    if (!condition.isActive) {
                                        Toasts.toast("请输入文件名或文件内容")
                                    } else if (searchRegex && listOf(condition.name, condition.content)
                                            .filter { it.isNotBlank() }
                                            .any { runCatching { Regex(it) }.isFailure }
                                    ) {
                                        Toasts.toast("正则表达式无效")
                                    } else {
                                        appliedSearch = condition
                                        appliedSearchPanel = activePanel
                                        showSearchDialog = false
                                    }
                                }) {
                                    Text("搜索", color = colors.accentBlue)
                                }
                            }
                        }
                    }
                }

                if (showNewDialog) {
                    val colors = QEdgeTheme.colors
                    GlassDialog(onDismissRequest = { showNewDialog = false }) {
                        Column(
                            modifier = Modifier
                                .glassDialogSurface(RoundedCornerShape(16.dp))
                                .padding(24.dp)
                        ) {
                            Text("新建", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
                            Spacer(modifier = Modifier.height(16.dp))
                            OutlinedTextField(
                                value = newItemName,
                                onValueChange = { newItemName = it },
                                singleLine = true,
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth(),
                                placeholder = { Text("请输入名称") }
                            )
                            Spacer(modifier = Modifier.height(16.dp))
                            Row(modifier = Modifier.fillMaxWidth()) {
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (newItemType == "folder") colors.accentBlue.copy(alpha = 0.1f)
                                            else colors.cardBackground
                                        )
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = ripple(color = colors.ripple),
                                            onClick = { newItemType = "folder" }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "文件夹",
                                        color = if (newItemType == "folder") colors.accentBlue else colors.textPrimary,
                                        fontWeight = if (newItemType == "folder") FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(48.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .background(
                                            if (newItemType == "file") colors.accentBlue.copy(alpha = 0.1f)
                                            else colors.cardBackground
                                        )
                                        .clickable(
                                            interactionSource = remember { MutableInteractionSource() },
                                            indication = ripple(color = colors.ripple),
                                            onClick = { newItemType = "file" }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = "文件",
                                        color = if (newItemType == "file") colors.accentBlue else colors.textPrimary,
                                        fontWeight = if (newItemType == "file") FontWeight.Bold else FontWeight.Normal
                                    )
                                }
                            }
                            Spacer(modifier = Modifier.height(20.dp))
                            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                androidx.compose.material3.TextButton(onClick = { showNewDialog = false }) {
                                    Text("取消", color = colors.textSecondary)
                                }
                                Spacer(modifier = Modifier.width(8.dp))
                                androidx.compose.material3.TextButton(onClick = {
                                    if (newItemName.isNotBlank()) {
                                        val itemName = newItemName.trim()
                                        // 名称里带路径分隔符会让 File 落到别的目录，甚至创建失败
                                        if (itemName.contains('/') || itemName.contains('\\')) {
                                            Toasts.toast("名称不能包含 / 或 \\")
                                            return@TextButton
                                        }
                                        showNewDialog = false
                                        val targetPath = if (activePanel == PanelSide.LEFT) leftPath else rightPath
                                        val isFolder = newItemType == "folder"
                                        newItemName = ""
                                        Thread {
                                            // 失败（无权限、只读目录等）必须捕获，否则子线程异常直接闪退
                                            var actualName = itemName
                                            val created = runCatching {
                                                // 同名时自动追加 (1)、(2)…
                                                val targetFile = FileManagerUtils.uniqueFile(File(targetPath), itemName)
                                                actualName = targetFile.name
                                                if (isFolder) targetFile.mkdirs() else targetFile.createNewFile()
                                            }.getOrElse {
                                                LogUtils.e(it)
                                                false
                                            }
                                            android.os.Handler(android.os.Looper.getMainLooper()).post {
                                                Toasts.toast(
                                                    if (created) "已创建「$actualName」"
                                                    else "创建失败：没有写入权限"
                                                )
                                                triggerRefresh()
                                            }
                                        }.start()
                                    }
                                }) {
                                    Text("创建", color = colors.accentBlue)
                                }
                            }
                        }
                    }
                }
            }
            FileManagerPage.EDITOR -> {
                TextEditorScreen(
                    filePath = editorFilePath,
                    isDarkTheme = isDarkTheme,
                    onThemeToggle = onThemeToggle,
                    onBackClick = {
                        cleanupZipTemp(editorFilePath)
                        currentPage = FileManagerPage.BROWSER
                    }
                )
            }
        }
    }
}

@Composable
private fun TopBarActionButton(
    iconRes: Int,
    contentDescription: String,
    onClick: () -> Unit
) {
    val colors = QEdgeTheme.colors
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.cardBackground)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = colors.ripple),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            painterResource(iconRes),
            contentDescription,
            Modifier.size(20.dp),
            colors.textPrimary
        )
    }
}

/** 搜索条件：只作用于执行搜索的那一栏。 */
private data class SearchCondition(
    val name: String,
    val content: String,
    val regex: Boolean,
    val caseSensitive: Boolean,
    /** 只搜当前目录，不遍历子目录。 */
    val excludeSubdirs: Boolean = false
) {
    val isActive: Boolean get() = name.isNotBlank() || content.isNotBlank()
}

@Composable
private fun SearchToggleRow(
    label: String,
    checked: Boolean,
    onToggle: () -> Unit
) {
    val colors = QEdgeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = colors.ripple),
                onClick = onToggle
            )
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(18.dp)
                .clip(RoundedCornerShape(4.dp))
                .background(if (checked) colors.accentBlue else Color.Transparent)
                .border(
                    width = 1.dp,
                    color = if (checked) colors.accentBlue else colors.textSecondary.copy(alpha = 0.5f),
                    shape = RoundedCornerShape(4.dp)
                ),
            contentAlignment = Alignment.Center
        ) {
            if (checked) {
                Text("✓", fontSize = 12.sp, color = Color.White)
            }
        }
        Spacer(modifier = Modifier.width(8.dp))
        Text(label, fontSize = 14.sp, color = colors.textPrimary)
    }
}

@Composable
private fun SortMenuItem(
    label: String,
    mode: FileSortMode,
    currentMode: FileSortMode,
    ascending: Boolean,
    onClick: () -> Unit
) {
    val colors = QEdgeTheme.colors
    val selected = mode == currentMode
    DropdownMenuItem(
        text = {
            Text(
                text = label + if (selected) (if (ascending) " ↑" else " ↓") else "",
                fontSize = 14.sp,
                color = if (selected) colors.accentBlue else colors.textPrimary
            )
        },
        onClick = onClick
    )
}

@Composable
private fun BottomBarButton(
    label: String,
    enabled: Boolean,
    fontSize: androidx.compose.ui.unit.TextUnit,
    onClick: () -> Unit
) {
    val colors = QEdgeTheme.colors
    Box(
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                enabled = enabled,
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = colors.ripple),
                onClick = onClick
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            text = label,
            fontSize = fontSize,
            fontWeight = FontWeight.Medium,
            color = if (enabled) colors.textPrimary else colors.textSecondary.copy(alpha = 0.35f)
        )
    }
}

@Composable
private fun MenuItem(
    icon: String,
    text: String,
    onClick: () -> Unit
) {
    val colors = QEdgeTheme.colors
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = colors.ripple),
                onClick = onClick
            )
            .padding(horizontal = 20.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(icon, fontSize = 18.sp)
        Spacer(modifier = Modifier.width(14.dp))
        Text(text, fontSize = 15.sp, color = colors.textPrimary)
    }
}

@Composable
private fun BottomActionBar(
    activePanel: PanelSide,
    leftSelectedCount: Int,
    rightSelectedCount: Int,
    onCopyToRight: () -> Unit,
    onCopyToLeft: () -> Unit,
    onDelete: () -> Unit,
    onRename: () -> Unit,
    onCreateFolder: () -> Unit,
    onExtractZip: () -> Unit
) {
    val colors = QEdgeTheme.colors
    val sourceCount = if (activePanel == PanelSide.LEFT) leftSelectedCount else rightSelectedCount
    val canTransfer = sourceCount > 0

    QEdgeCard(
        modifier = Modifier
            .fillMaxWidth()
            .padding(12.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            BottomActionItem(
                icon = "📁",
                label = "新建",
                onClick = onCreateFolder
            )

            BottomActionItem(
                icon = "✏️",
                label = "重命名",
                onClick = onRename,
                enabled = sourceCount == 1
            )

            Box(
                modifier = Modifier
                    .size(52.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (canTransfer) colors.accentBlue else colors.textSecondary.copy(alpha = 0.2f))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = if (canTransfer) ripple(color = Color.White.copy(alpha = 0.3f)) else null,
                        onClick = {
                            if (canTransfer) {
                                if (activePanel == PanelSide.LEFT) {
                                    onCopyToRight()
                                } else {
                                    onCopyToLeft()
                                }
                            }
                        },
                        enabled = canTransfer
                    ),
                contentAlignment = Alignment.Center
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    if (activePanel == PanelSide.LEFT) {
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            "复制到右侧",
                            Modifier.size(24.dp),
                            androidx.compose.ui.graphics.Color.White
                        )
                    } else {
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            "复制到左侧",
                            Modifier
                                .size(24.dp)
                                .rotate(180f),
                            androidx.compose.ui.graphics.Color.White
                        )
                    }
                }
            }

            BottomActionItem(
                icon = "🗑️",
                label = "删除",
                onClick = onDelete,
                enabled = sourceCount > 0
            )

            BottomActionItem(
                icon = "📦",
                label = "解压",
                onClick = onExtractZip,
                enabled = sourceCount == 1
            )
        }
    }
}

@Composable
private fun BottomActionItem(
    icon: String,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true
) {
    val colors = QEdgeTheme.colors
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
        modifier = Modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = if (enabled) ripple(color = colors.ripple) else null,
                onClick = { if (enabled) onClick() },
                enabled = enabled
            )
            .padding(horizontal = 8.dp, vertical = 6.dp)
    ) {
        Text(
            text = icon,
            fontSize = 20.sp,
            color = if (enabled) colors.textPrimary else colors.textSecondary.copy(alpha = 0.4f)
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = label,
            fontSize = 11.sp,
            color = if (enabled) colors.textSecondary else colors.textSecondary.copy(alpha = 0.4f)
        )
    }
}

private enum class PanelSide {
    LEFT,
    RIGHT
}

private enum class FileManagerPage {
    BROWSER,
    EDITOR
}

private fun copyFiles(files: Set<File>, targetPath: String) {
    val targetDir = File(targetPath)
    if (!targetDir.exists() || !targetDir.isDirectory) return

    Thread {
        files.forEach { file ->
            try {
                if (file.isDirectory) {
                    copyDirectory(file, File(targetDir, file.name))
                } else {
                    file.copyTo(File(targetDir, file.name), overwrite = true)
                }
            } catch (e: Exception) {
                LogUtils.e(e)
            }
        }
    }.start()
}

private fun copyDirectory(source: File, target: File) {
    if (!target.exists()) {
        target.mkdirs()
    }
    source.listFiles()?.forEach { file ->
        val targetFile = File(target, file.name)
        if (file.isDirectory) {
            copyDirectory(file, targetFile)
        } else {
            file.copyTo(targetFile, overwrite = true)
        }
    }
}

private fun deleteFiles(files: Set<File>) {
    Thread {
        files.forEach { file ->
            try {
                if (file.isDirectory) {
                    deleteDirectory(file)
                } else {
                    file.delete()
                }
            } catch (e: Exception) {
                LogUtils.e(e)
            }
        }
    }.start()
}

private fun deleteDirectory(dir: File) {
    dir.listFiles()?.forEach { file ->
        if (file.isDirectory) {
            deleteDirectory(file)
        } else {
            file.delete()
        }
    }
    dir.delete()
}

private data class TreeStats(val fileCount: Int, val dirCount: Int, val totalSize: Long)

/** 递归统计选中项：文件夹本身计入文件夹数，其内部内容一并累计。 */
private fun countTree(file: File): TreeStats {
    if (!file.isDirectory) return TreeStats(fileCount = 1, dirCount = 0, totalSize = file.length())
    var fileCount = 0
    var dirCount = 1
    var totalSize = 0L
    file.listFiles()?.forEach { child ->
        val stats = countTree(child)
        fileCount += stats.fileCount
        dirCount += stats.dirCount
        totalSize += stats.totalSize
    }
    return TreeStats(fileCount, dirCount, totalSize)
}
