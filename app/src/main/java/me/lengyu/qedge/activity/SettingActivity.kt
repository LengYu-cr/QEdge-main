package me.lengyu.qedge.activity

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.animation.ExperimentalAnimationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.toMutableStateList
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import me.lengyu.qedge.hook.HeartbeatManager
import me.lengyu.qedge.ui.pages.PluginData
import me.lengyu.qedge.ui.pages.HomeScreen
import me.lengyu.qedge.ui.pages.FileManagerScreen
import me.lengyu.qedge.ui.pages.buildRestoreZipPickerIntent
import me.lengyu.qedge.ui.pages.friend.FriendManagerScreen
import me.lengyu.qedge.ui.pages.coldrain.ColdRainScreen
import me.lengyu.qedge.ui.pages.coldrain.ColdRainConfig
import me.lengyu.qedge.ui.core.compatibility.QEdgeCenterDialog
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.ui.services.OnlinePluginService
import me.lengyu.qedge.ui.widget.glass.GlassBackdropHost
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.Toasts
import java.io.File
import java.lang.reflect.Method
/**
 * @Author 冷雨
 * @Description 设置活动
 */
class SettingActivity : ComponentActivity() {

    private var isDarkTheme = false
    private var mainHookClass: Class<*>? = null
    private var pluginList: MutableList<PluginData>? = null
    // 进入设置页时固化的插件顺序：本次会话内即使加载次数增加也不重排，
    // 避免列表项在用户眼前跳动；下次进入页面（Activity 重建）才重新按次数排序
    private var frozenPluginOrder: List<String>? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        // 宿主 Resources 里没有模块资源包，Android 11+ 又无法给已加载的 Resources 追加 loader，
        // 直接绘制模块页会在 painterResource(R.drawable.xxx) 处抛 Resources$NotFoundException 闪退。
        // 这里在 super.onCreate 之前把页面 Resources 换成「框架 + 宿主 + 模块」，只影响模块页。
        runCatching { me.lengyu.qedge.lifecycle.Parasitics.installModuleResources(this) }
            .onFailure { me.lengyu.qedge.utils.LogUtils.e("SettingActivity", "installModuleResources failed: ${it.message}") }
        super.onCreate(savedInstanceState)
        HeartbeatManager.restoreBannedState()
        if (HeartbeatManager.isBanned()) {
            Toasts.toast("您的账号已被拉黑，模块功能已禁用")
            finish()
            return
        }
        @Suppress("DEPRECATION")
        window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_TRANSLUCENT_STATUS)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        @Suppress("DEPRECATION")
        window.statusBarColor = android.graphics.Color.TRANSPARENT
        WindowCompat.setDecorFitsSystemWindows(window, false)
        @Suppress("DEPRECATION")
        window.setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        setupTheme()
        // 自定义背景图生效：窗口底色提前切黑，别让主题底色在首帧前闪出来；
        // 同时后台预热解码，尽量赶在第一帧组合前把图备好
        val bgImageUri = ModuleConfig.getString("bg_image_uri", "")
        if (ModuleConfig.getBoolean("bg_image_enabled", false) && bgImageUri.isNotEmpty()) {
            window.setBackgroundDrawable(
                android.graphics.drawable.ColorDrawable(
                    me.lengyu.qedge.ui.core.theme.DarkBackground.toArgb()
                )
            )
            Thread {
                me.lengyu.qedge.ui.pages.BgImageCache.load(applicationContext, bgImageUri)
            }.start()
        }
        try {
            mainHookClass = Class.forName("me.lengyu.qedge.hook.MainHook")
        } catch (e: ClassNotFoundException) {
            LogUtils.e(e)
        }

        // 冷雨配置初始化要读配置文件、恢复提醒、注册功能，全是磁盘 IO；
        // 提前在后台预热，避免第一次切到冷雨Java页面时卡住滑动动画
        Thread {
            try {
                ColdRainConfig.init(applicationContext)
            } catch (_: Throwable) {
            }
        }.start()
        
        // 这里不再启动心跳：心跳由宿主进程固定调度，重复启动会立刻补发一次
        // 同步请求，进入设置页时会卡一下

        setupUI()
        attachGlassNav()
        showPendingUpdateDialog()
    }

    /** 恢复备份流程：拉起小米文件管理器时传入的目录；非空表示正在等它选完 zip 回来 */
    private var restorePickDir: java.io.File? = null
    /** 文件管理器的回调不一定触发，靠窗口焦点回来兜底挑最近修改的 zip */
    private var waitingRestorePick = false
    /** 选完 zip 后置 true，Compose 侧观察到后切到内置文件管理器弹恢复确认 */
    private val restoreRequested = androidx.compose.runtime.mutableStateOf(false)
    private val restoreZipLauncher = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        waitingRestorePick = false
        if (result.resultCode != android.app.Activity.RESULT_OK) return@registerForActivityResult
        val uri = result.data?.data ?: return@registerForActivityResult
        handleRestoreZipUri(uri)
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && waitingRestorePick) {
            waitingRestorePick = false
            // 窗口回来时文件列表可能还没落盘完，稍等片刻再找
            window.decorView.postDelayed({
                val dir = restorePickDir ?: return@postDelayed
                val zip = dir.listFiles()?.filter { it.isFile && it.name.endsWith(".zip", ignoreCase = true) }
                    ?.maxByOrNull { it.lastModified() }
                if (zip != null) deliverRestoreZip(zip)
            }, 400)
        }
    }

    private fun handleRestoreZipUri(uri: Uri) {
        Thread {
            try {
                val zip = java.io.File(cacheDir, "qedge_restore.zip")
                contentResolver.openInputStream(uri)?.use { input ->
                    java.io.FileOutputStream(zip).use { output -> input.copyTo(output) }
                } ?: return@Thread
                runOnUiThread { deliverRestoreZip(zip) }
            } catch (e: Throwable) {
                runOnUiThread { me.lengyu.qedge.utils.Toasts.toast("读取所选文件失败") }
            }
        }.start()
    }

    private fun deliverRestoreZip(zip: java.io.File) {
        waitingRestorePick = false
        me.lengyu.qedge.ui.pages.FileManagerRestoreBridge.pendingRestore = zip
        restoreRequested.value = true
    }

    /**
     * 检查心跳落盘的更新数据，有更新则弹更新日志弹窗。
     * 心跳只写数据不弹窗，只有进入设置页才提示。
     */
    private fun showPendingUpdateDialog() {
        try {
            if (!me.lengyu.qedge.hook.UserData.hasUpdateInfo()) return
            val version = me.lengyu.qedge.hook.UserData.getUpdateVersion()
            // 双保险：心跳落盘的数据可能是更新前写的，装上这个版本后同样不该再弹，顺手清掉
            if (!HeartbeatManager.isNewerVersion(version, HostInfo.moduleVersionName)) {
                me.lengyu.qedge.hook.UserData.clearUpdateInfo()
                return
            }
            me.lengyu.qedge.ui.components.dialogs.UpdateDialog(
                this,
                version,
                me.lengyu.qedge.hook.UserData.getUpdateLog(),
                me.lengyu.qedge.hook.UserData.getUpdateApk(),
                Runnable {
                    ModuleConfig.putString("ignored_version", version)
                    me.lengyu.qedge.hook.UserData.clearUpdateInfo()
                }
            ).show()
        } catch (e: Throwable) {
            LogUtils.e(e)
        }
    }

    /**
     * 把液态玻璃导航条挂到 Activity 的 content 上。
     * 必须在 setContent 之后调用：此时 content 的第一个子 View 才是 Compose 内容。
     */
    private fun attachGlassNav() {
        val contentRoot = findViewById<android.view.ViewGroup>(android.R.id.content)
        GlassBackdropHost.attach(this, contentRoot, isDarkTheme)
    }

    private fun setupTheme() {
        val userTheme = ModuleConfig.getInt("theme", -1)
        if (userTheme == -1) {
            isDarkTheme = (resources.configuration.uiMode and
                    android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
                    android.content.res.Configuration.UI_MODE_NIGHT_YES
        } else {
            isDarkTheme = userTheme == 1
        }
    }

    private fun saveTheme(dark: Boolean) {
        ModuleConfig.putInt("theme", if (dark) 1 else 0)
    }
    
    private fun saveCurrentPage(page: String) {
        ModuleConfig.putString("current_page", page)
    }
    
    private fun getSavedPage(): String {
        return ModuleConfig.getString("current_page", "plugin")
    }

    private fun callMainHookMethod(methodName: String, vararg args: Any?): Any? {
        return try {
            val paramTypes = args.map { arg ->
                when (arg) {
                    is Boolean -> Boolean::class.javaPrimitiveType ?: Boolean::class.java
                    is Int -> Int::class.javaPrimitiveType ?: Int::class.java
                    is Long -> Long::class.javaPrimitiveType ?: Long::class.java
                    is Float -> Float::class.javaPrimitiveType ?: Float::class.java
                    is Double -> Double::class.javaPrimitiveType ?: Double::class.java
                    null -> Void::class.java
                    else -> arg.javaClass
                }
            }.toTypedArray()
            val method = mainHookClass?.getMethod(methodName, *paramTypes)
            val result = method?.invoke(null, *args)
            result
        } catch (e: Exception) {
            LogUtils.e("[DEBUG-PLUGIN]DP-001 ERROR: ${e.message}", e)
            LogUtils.e(e)
            null
        }
    }

    @Suppress("UNCHECKED_CAST")
    private fun getPluginList(): List<PluginData> {
        return try {
            callMainHookMethod("getPluginList") as? List<PluginData> ?: emptyList()
        } catch (e: Exception) {
            LogUtils.e(e)
            emptyList()
        }
    }

    /**
     * 供 UI 使用的插件列表：首次获取时按使用次数排序一次并记住顺序，
     * 之后的刷新沿用该顺序，只有新出现的插件追加到末尾。
     */
    private fun getPluginListForUi(): List<PluginData> {
        val fetched = getPluginList()
        val order = frozenPluginOrder
        if (order == null) {
            frozenPluginOrder = fetched.map { it.id }
            return fetched
        }
        val rank = order.withIndex().associate { it.value to it.index }
        return fetched.sortedBy { rank[it.id] ?: Int.MAX_VALUE }
    }

    private fun setPluginRunning(id: String, running: Boolean) {
        callMainHookMethod("setPluginRunning", id, running)
    }

    private fun setPluginAutoLoad(id: String, autoLoad: Boolean) {
        callMainHookMethod("setPluginAutoLoad", id, autoLoad)
    }

    private fun deletePlugin(id: String) {
        callMainHookMethod("deletePlugin", id)
    }

    private fun reloadPlugin(id: String) {
        callMainHookMethod("reloadPlugin", id)
    }

    private fun createPlugin() {
        callMainHookMethod("createPlugin")
    }

    private fun createPlugin(type: String, name: String, desc: String, author: String, version: String) {
        callMainHookMethod("createPlugin", type, name, desc, author, version)
    }

    private fun downloadPlugin(plugin: me.lengyu.qedge.ui.pages.home.OnlinePluginItem) {
        Thread {
            try {
                OnlinePluginService.downloadPlugin(
                    plugin.id.toString(),
                    plugin.pluginName
                ) { filePath, error, zipPath, targetPath ->
                    runOnUiThread {
                        if (error != null) {
                            if (zipPath != null && targetPath != null) {
                                showExtractErrorDialog(zipPath, targetPath)
                            } else {
                                Toasts.toast("下载失败: $error")
                            }
                            return@runOnUiThread
                        }

                        filePath?.let {
                            Toasts.toast("下载成功")
                            pluginList?.clear()
                            pluginList?.addAll(getPluginListForUi())
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toasts.toast("下载失败: ${e.message}")
                }
            }
        }.start()
    }

    private fun showExtractErrorDialog(zipPath: String, targetPath: String) {
        QEdgeCenterDialog(this) { onDismiss ->
            val colors = QEdgeTheme.colors
            Column(
                modifier = Modifier
                    .fillMaxWidth(0.88f)
                    .clip(RoundedCornerShape(24.dp))
                    .background(colors.cardBackground)
                    .padding(20.dp)
            ) {
                Text(
                    "解压插件失败",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(12.dp))
                Text(
                    "请手动将 ZIP 解压到目标目录（点击路径可复制）：",
                    fontSize = 14.sp,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(16.dp))

                Text("ZIP 文件路径", fontSize = 12.sp, color = colors.textSecondary)
                Text(
                    zipPath,
                    fontSize = 13.sp,
                    color = colors.textPrimary,
                    modifier = Modifier.clickable { copyToClipboard(zipPath) }
                )

                Spacer(modifier = Modifier.height(12.dp))

                Text("目标目录", fontSize = 12.sp, color = colors.textSecondary)
                Text(
                    targetPath,
                    fontSize = 13.sp,
                    color = colors.textPrimary,
                    modifier = Modifier.clickable { copyToClipboard(targetPath) }
                )

                Spacer(modifier = Modifier.height(20.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(onClick = onDismiss) {
                        Text("关闭", color = colors.textPrimary)
                    }
                }
            }
        }.show()
    }

    private fun copyToClipboard(text: String) {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val clip = ClipData.newPlainText("path", text)
        clipboard.setPrimaryClip(clip)
        Toasts.toast("已复制")
    }

    private fun deleteDir(dir: File): Boolean {
        if (dir.isDirectory) {
            val files = dir.listFiles()
            if (files != null) {
                for (file in files) {
                    deleteDir(file)
                }
            }
        }
        return dir.delete()
    }

    private fun uploadPlugin(plugin: me.lengyu.qedge.ui.pages.PluginData) {
        Thread {
            try {
                val pluginDir = File(plugin.dirPath)
                
                if (!pluginDir.exists() || !pluginDir.isDirectory) {
                    runOnUiThread {
                        Toasts.toast("上传的插件目录不存在")
                    }
                    return@Thread
                }

                val propFile = File(pluginDir, "info.prop")
                val props = java.util.Properties()
                if (propFile.exists()) {
                    java.io.InputStreamReader(
                        java.io.FileInputStream(propFile),
                        java.nio.charset.StandardCharsets.UTF_8
                    ).use { reader ->
                        props.load(reader)
                    }
                }

                val pluginName = props.getProperty("pluginName", plugin.name)
                val versionCode = props.getProperty("versionCode", plugin.version)
                val authorName = props.getProperty("author", plugin.author)
                val pluginId = props.getProperty("id", plugin.id)

                OnlinePluginService.uploadPlugin(
                    pluginId = pluginId,
                    pluginName = pluginName,
                    versionCode = versionCode,
                    authorName = authorName,
                    pluginDir = pluginDir
                ) { result, error ->
                    runOnUiThread {
                        if (error != null) {
                            Toasts.toast("上传失败: $error")
                        } else {
                            Toasts.toast("上传成功，等待审核中")
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    Toasts.toast("上传失败: ${e.message}")
                }
            }
        }.start()
    }

    private fun processDataForCurrent(action: String) {
        callMainHookMethod("processDataForCurrent", action)
    }

    @OptIn(ExperimentalAnimationApi::class)
    private fun setupUI() {
        val showDeletedFriendsOnLaunch = intent.getBooleanExtra(
            me.lengyu.qedge.hook.item.friend.DeleteFriendNotify.EXTRA_SHOW_DELETED_FRIENDS,
            false
        )
        if (showDeletedFriendsOnLaunch) {
            intent.removeExtra(me.lengyu.qedge.hook.item.friend.DeleteFriendNotify.EXTRA_SHOW_DELETED_FRIENDS)
        }
        setContent {
            // 只在首次组合时取一次插件列表：写在组合体里会被每次重组重复 addAll，
            // 列表越滚越大，同名 pluginId 重复出现会直接让 LazyColumn 抛
            // "Key ... was already used" 崩溃
            val list = remember { getPluginListForUi().toMutableStateList() }
            this@SettingActivity.pluginList = list

            val initialPage = intent.getStringExtra("page") ?: getSavedPage()
            // 首页当前标签：外部入口（如聊天页长按脚本菜单）可指定，进入文件管理器再返回时也靠它恢复
            var homeTab by remember { mutableStateOf(intent.getIntExtra("home_tab", 0)) }
            var currentPage by remember { mutableStateOf(initialPage) }
            // 好友管理是否从模块首页进入：是则返回首页，否则（QQ 联系人页进入）直接关闭
            var friendManagerFromHome by remember { mutableStateOf(false) }
            // 从首页进入文件管理器时保留首页标签
            var fileManagerFromHome by remember { mutableStateOf(false) }

            // 液态玻璃导航条只属于模块首页，其它页面隐藏
            LaunchedEffect(currentPage) {
                GlassBackdropHost.get()?.setVisible(currentPage == "plugin")
            }

            // 小米文件管理器选完 zip 回调：切到内置文件管理器并弹出恢复确认
            val restoreReq by restoreRequested
            LaunchedEffect(restoreReq) {
                if (restoreReq) {
                    restoreRequested.value = false
                    fileManagerFromHome = true
                    saveCurrentPage("file_manager")
                    currentPage = "file_manager"
                }
            }

            fun refreshPlugins() {
                list.clear()
                list.addAll(getPluginListForUi())
            }

            QEdgeTheme(darkTheme = isDarkTheme) {
                AnimatedContent(
                    targetState = currentPage,
                    transitionSpec = {
                        val forward = targetState != "plugin" && initialState == "plugin"
                        // 只做位移，不做淡入淡出。
                        // 两页滑动时互相覆盖、且始终不透明，中途不会有半透明重叠；
                        // 一旦叠上 fadeIn/fadeOut，切换中段两层都是半透明，会透出窗口底色
                        // （背景图模式下窗口底是纯黑），表现就是"打开页面黑一下"，还多一层合成开销。
                        val easing = androidx.compose.animation.core.Easing { x ->
                            x * x * (3f - 2f * x)
                        }
                        if (forward) {
                            slideInHorizontally(
                                animationSpec = tween(300, easing = easing),
                                initialOffsetX = { it }
                            ) togetherWith
                            slideOutHorizontally(
                                animationSpec = tween(300, easing = easing),
                                targetOffsetX = { -it / 3 }
                            )
                        } else {
                            slideInHorizontally(
                                animationSpec = tween(300, easing = easing),
                                initialOffsetX = { -it }
                            ) togetherWith
                            slideOutHorizontally(
                                animationSpec = tween(300, easing = easing),
                                targetOffsetX = { it / 3 }
                            )
                        }
                    },
                    contentAlignment = androidx.compose.ui.Alignment.Center,
                    modifier = Modifier.fillMaxSize()
                ) { page ->
                    when (page) {
                        "file_manager" -> FileManagerScreen(
                            isDarkTheme = isDarkTheme,
                            onThemeToggle = {
                                isDarkTheme = !isDarkTheme
                                saveTheme(isDarkTheme)
                                saveCurrentPage(currentPage)
                                recreate()
                            },
                            // 从首页进入时回首页，其余保持原有返回首页行为
                            onBackClick = {
                                if (fileManagerFromHome) {
                                    fileManagerFromHome = false
                                    currentPage = "plugin"
                                } else {
                                    saveCurrentPage("plugin")
                                    currentPage = "plugin"
                                }
                            }
                        )
                        "cold_rain" -> ColdRainScreen()
                        "friend_manager" -> FriendManagerScreen(
                            // 从哪里来回哪里：首页点进来的回首页，QQ 联系人页进来的直接关闭
                            onBackClick = {
                                if (friendManagerFromHome) {
                                    currentPage = "plugin"
                                } else {
                                    saveCurrentPage("plugin")
                                    finish()
                                }
                            }
                        )
                        else -> HomeScreen(
                            plugins = list,
                            isDarkTheme = isDarkTheme,
                            onThemeToggle = {
                                isDarkTheme = !isDarkTheme
                                saveTheme(isDarkTheme)
                                saveCurrentPage(currentPage)
                                recreate()
                            },
                            onBackClick = { finish() },
                            onRunToggle = { id: String, running: Boolean ->
                                // 启动要完整求值脚本（解码/编译），放后台执行，避免卡住设置页 UI
                                Thread {
                                    setPluginRunning(id, running)
                                    runOnUiThread { refreshPlugins() }
                                }.start()
                            },
                            onAutoLoadToggle = { id: String, autoLoad: Boolean ->
                                setPluginAutoLoad(id, autoLoad)
                                refreshPlugins()
                            },
                            onDelete = { id: String ->
                                deletePlugin(id)
                                refreshPlugins()
                            },
                            onReload = { id: String ->
                                // 重载 = 停止 + 重新求值脚本，同样放后台
                                Thread {
                                    reloadPlugin(id)
                                    runOnUiThread { refreshPlugins() }
                                }.start()
                            },
                            onCreateClick = {
                                // 打开新建弹窗由 HomeScreen 内部处理，这里无需操作
                            },
                            onCreatePlugin = { type, name, desc, author, version ->
                                createPlugin(type, name, desc, author, version)
                                refreshPlugins()
                            },
                            onUploadClick = { plugin ->
                                uploadPlugin(plugin)
                            },
                            onDownloadClick = { plugin ->
                                downloadPlugin(plugin)
                            },
                            onDocClick = {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://v.yuafeng.cn/QEdge/PluginMethod/"))
                                startActivity(intent)
                            },
                            onFileManagerClick = {
                                fileManagerFromHome = true
                                saveCurrentPage("file_manager")
                                currentPage = "file_manager"
                            },
                            onDataRestoreClick = {
                                // 拉起系统文件选择器选备份 zip（ACTION_OPEN_DOCUMENT 已带初始目录 Documents/QQ）
                                val docs = java.io.File(
                                    android.os.Environment.getExternalStoragePublicDirectory(
                                        android.os.Environment.DIRECTORY_DOCUMENTS
                                    ),
                                    "QQ"
                                )
                                restorePickDir = docs
                                waitingRestorePick = true
                                try {
                                    restoreZipLauncher.launch(buildRestoreZipPickerIntent())
                                } catch (e: Exception) {
                                    waitingRestorePick = false
                                    LogUtils.e("SettingActivity", "open document picker failed: " + e.message)
                                    Toasts.toast("无法打开系统文件选择器")
                                }
                            },
                            onColdRainClick = {
                                // 初始化已在 onCreate 后台预热，这里不再同步初始化（否则会卡住切页动画首帧）
                                saveCurrentPage("cold_rain")
                                currentPage = "cold_rain"
                            },
                            onFriendManagerClick = {
                                // 不把该页写进“上次页面”，避免下次打开模块直接落到好友管理
                                friendManagerFromHome = true
                                currentPage = "friend_manager"
                            },
                            initialTab = homeTab,
                            onTabChange = { homeTab = it },
                            showDeletedFriendsOnLaunch = showDeletedFriendsOnLaunch
                        )
                    }
                }
            }
        }
    }

    

    override fun onResume() {
        super.onResume()
        if (HeartbeatManager.isBanned()) {
            if (!isFinishing) {
                Toasts.toast("您的账号已被拉黑，模块功能已禁用")
                finish()
            }
            return
        }
        // 从「显示在其他应用上层」授权页返回后重新同步，授权一开悬浮球立刻出现
        Thread {
            try {
                me.lengyu.qedge.coldrain.ai.McpServer.getInstance().sync()
            } catch (e: Throwable) {
                LogUtils.e("SettingActivity", "mcp resync: ${e.message}")
            }
        }.start()
    }

    override fun onPause() {
        super.onPause()
        // 配置落盘已改为异步，页面退到后台时补一次同步写，避免进程被杀丢配置
        try {
            me.lengyu.qedge.coldrain.ColdRainCore.getInstance().flushNow()
        } catch (e: Throwable) {
            LogUtils.e("SettingActivity", "config flush: ${e.message}")
        }
    }

    override fun onDestroy() {
        processDataForCurrent("save")
        GlassBackdropHost.detach()
        super.onDestroy()
    }
}
