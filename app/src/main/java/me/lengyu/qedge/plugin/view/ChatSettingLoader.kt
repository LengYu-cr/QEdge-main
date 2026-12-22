package me.lengyu.qedge.plugin.view

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.View
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.Switch
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.tencent.qqnt.aio.activity.AIODelegate
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedBridge
import me.lengyu.qedge.activity.SettingActivity
import me.lengyu.qedge.coldrain.ColdRainCore
import me.lengyu.qedge.coldrain.features.MusicMenuFeature
import me.lengyu.qedge.common.ModuleScope
import me.lengyu.qedge.lifecycle.Parasitics
import me.lengyu.qedge.plugin.PluginManager
import me.lengyu.qedge.plugin.bean.PluginInfo
import me.lengyu.qedge.ui.pages.coldrain.ColdRainConfig
import me.lengyu.qedge.ui.core.compatibility.QEdgeBottomDialog
import me.lengyu.qedge.ui.core.theme.AccentGreen
import me.lengyu.qedge.ui.core.theme.Dimens
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.qq.FriendTool
import java.util.regex.Pattern

object ChatSettingLoader {

    private var hooked = false
    private var aioDelegate: AIODelegate? = null

    // 所有可选的聊天页入口匹配点
    val ENTRY_OPTIONS = mapOf(
        "more_features" to "更多功能",
        "chat_settings" to "聊天设置",
        "bubble" to "泡泡",
        "emoji" to "表情",
        "camera" to "拍照",
        "album" to "相册",
        "voice" to "语音"
    )

    data class PluginContact(
        val chatType: Int = 0,
        val peerUid: String = "",
        val peerUin: String = "",
        val guild: String = "",
        val peerName: String = ""
    )

    val currentContact: PluginContact
        get() = aioDelegate?.let {
            parseToPluginContact(it.aioContact.toString())
        } ?: PluginContact()

    @JvmStatic
    fun loadHook() {
        if (hooked) return
        hooked = true

        try {
            XposedBridge.hookAllMethods(
                android.widget.ImageView::class.java,
                "onAttachedToWindow",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            // 根据配置选择入口匹配点，避免与其他模块冲突
                            val entryMode = ModuleConfig.getString("chat_setting_entry", "more_features")
                            val targetText = ENTRY_OPTIONS[entryMode] ?: "更多功能"

                            val view = param.thisObject as android.widget.ImageView
                            val desc = view.contentDescription
                            if (desc != null && desc.toString().contains(targetText)) {
                                view.post {
                                    try {
                                        view.setOnLongClickListener {
                                            showMenuDialog(view)
                                            true
                                        }
                                            } catch (e: Throwable) {
                                        LogUtils.e("ChatSettingLoader", "setOnLongClickListener failed: " + e.message)
                                    }
                                }
                            }
                                } catch (e: Throwable) {
                            LogUtils.e("ChatSettingLoader", "afterHookedMethod failed: " + e.message)
                        }
                    }
                }
            )

            XposedBridge.hookAllMethods(
                AIODelegate::class.java,
                "show",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        try {
                            aioDelegate = param.thisObject as AIODelegate
                            notifyChatInterface()
                        } catch (e: Throwable) {
                            LogUtils.e("ChatSettingLoader", "hook AIODelegate.show failed: " + e.message)
                        }
                    }
                }
            )

            XposedBridge.hookAllMethods(
                AIODelegate::class.java,
                "hide",
                object : XC_MethodHook() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        aioDelegate = null
                    }
                }
            )

        } catch (e: Throwable) {
            LogUtils.e("ChatSettingLoader", "loadHook failed: " + e.message)
        }
    }

    private fun notifyChatInterface() {
        try {
            val contact = currentContact
            if (contact.peerUin.isEmpty()) return
            PluginManager.plugins.filter { it.isRunning() }.forEach { plugin ->
                try {
                    plugin.getCompiler().getCallback().chatInterface(
                        contact.chatType,
                        contact.peerUin,
                        contact.peerName
                    )
                } catch (e: Throwable) {
                    LogUtils.e("ChatSettingLoader", "chatInterface callback failed: " + e.message)
                }
            }
        } catch (e: Throwable) {
            LogUtils.e("ChatSettingLoader", "notifyChatInterface failed: " + e.message)
        }
    }

    private fun parseToPluginContact(input: String): PluginContact {
        val regex = Pattern.compile("(\\w+)=([^,)]*)")
        val matcher = regex.matcher(input)
        val map = mutableMapOf<String, String>()
        while (matcher.find()) {
            val key = matcher.group(1) ?: continue
            val value = matcher.group(2)?.trim('\'') ?: ""
            map[key] = value
        }

        val chatType = try {
            map["chatType"]?.toInt() ?: 0
        } catch (e: NumberFormatException) {
            0
        }
        val peerUid = map["peerUid"] ?: ""
        val guild = map["guildId"] ?: ""
        val peerName = map["nick"] ?: ""

        val peerUin = if (chatType == 2) {
            peerUid
        } else {
            try {
                FriendTool.getUinFromUid(peerUid).ifEmpty {
                    ""
                }
            } catch (e: Throwable) {
                ""
            }
        }

        return PluginContact(
            chatType,
            peerUid,
            peerUin,
            guild,
            peerName
        )
    }

    private fun showMenuDialog(view: View) {
        // 优先使用真实 Activity Context，避免 view.context 是 ContextThemeWrapper 或已销毁的 Activity
        // （"显示完闪退"最常见根因：BadTokenException 在动画结束后 relayout 时被 WindowManager 抛出）
        val hostActivity = QQCurrentEnv.getActivity()
            ?: (view.context as? Activity)
        if (hostActivity == null || hostActivity.isFinishing || hostActivity.isDestroyed) {
            LogUtils.e("ChatSettingLoader", "skip showMenuDialog: host activity invalid")
            Toasts.toast("当前页面状态异常，无法打开菜单")
            return
        }
        Parasitics.ensureInitialized(hostActivity)
        runCatching { Parasitics.injectModuleResources(hostActivity.resources) }

        // 冷雨Java 项只读内存配置，很快，可以同步算好
        val baseItems = buildColdRainMenuItems(hostActivity)

        if (baseItems.isNotEmpty()) {
            // 有基础项：弹窗立刻出来，脚本项后台算完插到最前面
            val menuItems = mutableStateListOf<PluginMenuItem>()
            menuItems.addAll(baseItems)
            val loading = mutableStateOf(true)
            val dialog = createMenuDialog(hostActivity, menuItems, loading)
            try {
                dialog.show()
            } catch (e: Throwable) {
                LogUtils.e("ChatSettingLoader", "showMenuDialog failed: ${e.message}")
                Toasts.toast("打开菜单失败: ${e.message}")
                return
            }
            Thread {
                val pluginItems = buildPluginMenuItems()
                Handler(Looper.getMainLooper()).post {
                    // 追加到末尾：已显示的冷雨Java项保持不动，避免后台结果插到顶部把内容顶上去
                    if (pluginItems.isNotEmpty()) {
                        menuItems.addAll(pluginItems)
                    }
                    loading.value = false
                }
            }.apply { isDaemon = true }.start()
            return
        }

        // 基础项为空：不弹空窗，等后台脚本菜单算完再决定
        Thread {
            val pluginItems = buildPluginMenuItems()
            Handler(Looper.getMainLooper()).post {
                if (pluginItems.isEmpty()) {
                    // 确实没有可用菜单，直接进插件页
                    startPluginActivity(hostActivity)
                    return@post
                }
                if (hostActivity.isFinishing || hostActivity.isDestroyed) return@post
                val menuItems = mutableStateListOf<PluginMenuItem>()
                menuItems.addAll(pluginItems)
                // 已经有结果，不需要加载中占位
                val loading = mutableStateOf(false)
                try {
                    createMenuDialog(hostActivity, menuItems, loading).show()
                } catch (e: Throwable) {
                    LogUtils.e("ChatSettingLoader", "showMenuDialog failed: ${e.message}")
                    Toasts.toast("打开菜单失败: ${e.message}")
                }
            }
        }.apply { isDaemon = true }.start()
    }

    /** 统一的菜单弹窗构造：列表是快照态，后台补进来的项会触发重组 */
    private fun createMenuDialog(
        hostActivity: Activity,
        menuItems: List<PluginMenuItem>,
        loading: androidx.compose.runtime.State<Boolean>
    ): QEdgeBottomDialog {
        return QEdgeBottomDialog(hostActivity) { dismiss ->
            PluginMenuContent(menuItems, loading.value, dismiss, {
                openPluginPage(hostActivity, dismiss)
            }) { pluginId ->
                reloadPlugin(pluginId, dismiss)
            }
        }
    }

    /**
     * 长按标题打开插件页：先关弹窗，等退出动画（200ms）跑完再启动模块页。
     * 直接在弹窗还挂着的时候 startActivity，宿主会立刻 onPause，
     * 弹窗窗口和模块页的启动叠在一起容易出问题。
     */
    private fun openPluginPage(hostActivity: Activity, dismiss: () -> Unit) {
        dismiss()
        Handler(Looper.getMainLooper()).postDelayed({
            runCatching { startPluginActivity(hostActivity) }
                .onFailure { e ->
                    LogUtils.e("ChatSettingLoader", "open plugin page failed: ${e.message}")
                }
        }, 260L)
    }

    /** 冷雨Java 菜单项：只读内存配置，开销很小，可以同步构建 */
    private fun buildColdRainMenuItems(hostActivity: Activity): List<PluginMenuItem> {
        val items = mutableListOf<PluginMenuItem>()
        runCatching {
            val coldRain = ColdRainCore.getInstance()
            // 快捷点歌是弹窗功能，只受自己的开关控制，不受冷雨Java总开关影响
            ColdRainConfig.init(hostActivity)
            val quickMusicEnabled = ColdRainConfig.getBoolean("quick_music_enabled", false)
            val coldRainReady = coldRain.isInitialized() && coldRain.isMasterEnabled()
            val contact = currentContact
            val isGroup = contact.chatType == 2
            val effectiveKey = if (isGroup) contact.peerUin else "friend_global"
            if (coldRainReady || quickMusicEnabled) {
                items.add(PluginMenuItem.Header("冷雨Java", "cold_rain"))
            }
            if (coldRainReady) {
                items.add(
                    PluginMenuItem.Action(
                        if (coldRain.isGroupMasterEnabled(effectiveKey)) "关机" else "开机",
                        "cold_rain"
                    ) {
                        if (contact.peerUin.isEmpty()) {
                            Toasts.toast("获取聊天信息失败")
                            return@Action
                        }
                        val enabled = coldRain.isGroupMasterEnabled(effectiveKey)
                        coldRain.setGroupMasterEnabled(effectiveKey, !enabled)
                        Toasts.toast(if (enabled) (if (isGroup) "本群已关机" else "好友聊天已关机") else (if (isGroup) "本群已开机" else "好友聊天已开机"))
                    }
                )
                items.add(
                    PluginMenuItem.Action(
                        "开关设置",
                        "cold_rain"
                    ) {
                        if (contact.peerUin.isEmpty()) {
                            Toasts.toast("获取聊天信息失败")
                            return@Action
                        }
                        showGroupSwitchDialog(hostActivity, effectiveKey, isGroup)
                    }
                )
            }
            if (quickMusicEnabled) {
                items.add(
                    PluginMenuItem.Action(
                        "快捷QQ点歌",
                        "cold_rain"
                    ) {
                        if (contact.peerUin.isEmpty()) {
                            Toasts.toast("获取聊天信息失败")
                            return@Action
                        }
                        showQuickMusicDialog(hostActivity, contact.peerUin, contact.chatType)
                    }
                )
            }
        }.onFailure { e ->
            LogUtils.e("ChatSettingLoader", "build coldrain menu failed: ${e.message}")
        }
        return items
    }

    /** 脚本菜单项：遍历插件取菜单，可能有脚本求值开销，必须在后台线程调用 */
    private fun buildPluginMenuItems(): List<PluginMenuItem> {
        val items = mutableListOf<PluginMenuItem>()
        // plugins 是 CopyOnWriteArrayList，后台遍历安全；单个插件的菜单是普通 Map，读取失败就跳过它
        for (plugin in PluginManager.plugins) {
            runCatching {
                if (plugin.isRunning()) {
                    val menuItems = plugin.getCompiler().getMenuItems()
                    if (menuItems.isNotEmpty()) {
                        items.add(PluginMenuItem.Header(plugin.name, plugin.id))
                        for ((name, method) in menuItems) {
                            items.add(
                                PluginMenuItem.Action(
                                    name,
                                    plugin.id
                                ) {
                                    invokeMenuItem(plugin, method)
                                }
                            )
                        }
                    }
                }
            }.onFailure { e ->
                LogUtils.e("ChatSettingLoader", "build plugin menu failed for ${plugin.name}: ${e.message}")
            }
        }
        return items
    }

    /** 重载脚本：解码/编译较慢，放后台，避免卡住聊天页 */
    private fun reloadPlugin(pluginId: String, dismiss: () -> Unit) {
        val plugin = PluginManager.plugins.find { it.id == pluginId } ?: return
        Toasts.toast("正在重载: ${plugin.name}...")
        dismiss()
        Thread {
            var error: Throwable? = null
            try {
                PluginManager.stopPlugin(plugin)
                PluginManager.startPlugin(plugin)
            } catch (e: Throwable) {
                error = e
            }
            if (error == null) {
                Toasts.toast("${plugin.name} 重载成功")
            } else {
                Toasts.toast("重载失败: ${error.message}")
            }
        }.start()
    }

    private fun startPluginActivity(context: android.content.Context) {
        try {
            val activity = QQCurrentEnv.getActivity()
                ?: (context as? Activity)
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                LogUtils.e("ChatSettingLoader", "skip startPluginActivity: host activity invalid")
                Toasts.toast("当前页面状态异常")
                return
            }
            Parasitics.ensureInitialized(activity)
            runCatching { Parasitics.injectModuleResources(activity.resources) }
            val intent = Intent(activity, SettingActivity::class.java)
            // 直接跳转到模块首页的「拓展脚本」标签页，不受上次停留页面影响
            intent.putExtra("page", "plugin")
            intent.putExtra("home_tab", 1)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            activity.startActivity(intent)
        } catch (e: Throwable) {
            LogUtils.e("ChatSettingLoader", "startPluginActivity failed: " + e.message)
            Toasts.toast("跳转失败: ${e.message}")
        }
    }

    private fun invokeMenuItem(plugin: PluginInfo, methodName: String) {
        try {
            val contact = currentContact
            if (contact.peerUin.isEmpty() || contact.chatType < 0) {
                Toasts.toast("获取聊天信息失败")
                return
            }
            val callback = plugin.getCompiler().getCallback()
                ?: error("插件未注册Callback: ${plugin.name}")
            callback.invokeMenuItem(
                methodName,
                contact.chatType,
                contact.peerUin,
                contact.peerName
            )
        } catch (e: Throwable) {
            LogUtils.e("ChatSettingLoader", "invokeMenuItem ${plugin.name}#$methodName failed: ${e.message}")
            Toasts.toast("执行失败: ${e.message}")
        }
    }

    private fun showGroupSwitchDialog(context: android.content.Context, peerUin: String, isGroup: Boolean) {
        try {
            val coldRain = ColdRainCore.getInstance()
            if (!coldRain.isInitialized()) {
                Toasts.toast("冷雨Java未初始化")
                return
            }
            val activity = QQCurrentEnv.getActivity()
                ?: (context as? Activity)
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                LogUtils.e("ChatSettingLoader", "skip showGroupSwitchDialog: host activity invalid")
                Toasts.toast("当前页面状态异常")
                return
            }
            Parasitics.ensureInitialized(activity)
            runCatching { Parasitics.injectModuleResources(activity.resources) }
            ColdRainConfig.init(activity)

            val features = ColdRainConfig.allFeatures.filter {
                coldRain.isFeatureEnabled(it.key) &&
                !ColdRainConfig.isPersonalFeature(it.key) &&
                !(isGroup && false || !isGroup && coldRain.isGroupOnlyFeature(it.key))
            }

            runCatching {
                QEdgeBottomDialog(activity) { dismiss ->
                    GroupSwitchContent(
                        peerUin = peerUin,
                        isGroup = isGroup,
                        features = features,
                        onDismiss = dismiss
                    )
                }.show()
            }.onFailure { e ->
                LogUtils.e("ChatSettingLoader", "showGroupSwitchDialog dialog show failed: ${e.message}")
                Toasts.toast("打开失败: ${e.message}")
            }
        } catch (e: Throwable) {
            LogUtils.e("ChatSettingLoader", "showGroupSwitchDialog failed: ${e.message}")
            Toasts.toast("打开失败: ${e.message}")
        }
    }

    private fun showQuickMusicDialog(
        context: android.content.Context,
        peerUin: String,
        chatType: Int
    ) {
        try {
            val activity = QQCurrentEnv.getActivity()
                ?: (context as? Activity)
            if (activity == null || activity.isFinishing || activity.isDestroyed) {
                LogUtils.e("ChatSettingLoader", "skip showQuickMusicDialog: host activity invalid")
                Toasts.toast("当前页面状态异常")
                return
            }
            Parasitics.ensureInitialized(activity)
            runCatching { Parasitics.injectModuleResources(activity.resources) }

            runCatching {
                QEdgeBottomDialog(activity) { dismiss ->
                    QuickMusicContent(peerUin, chatType, dismiss)
                }.show()
            }.onFailure { e ->
                LogUtils.e("ChatSettingLoader", "showQuickMusicDialog show failed: ${e.message}")
                Toasts.toast("打开失败: ${e.message}")
            }
        } catch (e: Throwable) {
            LogUtils.e("ChatSettingLoader", "showQuickMusicDialog failed: ${e.message}")
            Toasts.toast("打开失败: ${e.message}")
        }
    }

    sealed class PluginMenuItem {
        data class Header(val name: String, val pluginId: String) : PluginMenuItem()
        data class Action(val name: String, val pluginId: String, val onClick: () -> Unit) : PluginMenuItem()
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun PluginMenuContent(
    menuItems: List<ChatSettingLoader.PluginMenuItem>,
    loading: Boolean,
    onDismiss: () -> Unit,
    onTitleLongClick: () -> Unit,
    onReloadPlugin: (String) -> Unit
) {
    val colors = QEdgeTheme.colors
    Column(
        Modifier
            .fillMaxWidth()
            .padding(Dimens.PaddingLarge)
    ) {
        Text(
            "脚本菜单",
            Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .combinedClickable(
                    interactionSource = remember {
                        androidx.compose.foundation.interaction.MutableInteractionSource()
                    },
                    indication = null,
                    onLongClick = onTitleLongClick,
                    onClick = {}
                )
                .padding(vertical = 4.dp),
            colors.textPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Dimens.PaddingSmall))
        Text(
            "点击脚本名称可重载脚本",
            Modifier.fillMaxWidth(),
            colors.textSecondary,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = colors.textSecondary.copy(0.1f))
        Spacer(Modifier.height(20.dp))
        if (menuItems.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 40.dp), Alignment.Center
            ) {
                Text(
                    if (loading) "正在加载脚本菜单…" else "暂无运行中的脚本菜单",
                    fontSize = 14.sp,
                    color = colors.textSecondary
                )
            }
        } else {
            LazyColumn(
                Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(Dimens.PaddingMedium)
            ) {
                // 显式 key：sealed class 混合列表时，自增索引会导致 diff 阶段
                // IndexOutOfBoundsException（LazyList 在动画结束下一次 recompose 时崩溃）
                items(
                    menuItems,
                    key = { item ->
                        when (item) {
                            is ChatSettingLoader.PluginMenuItem.Header ->
                                "header_${item.pluginId}_${item.name}"
                            is ChatSettingLoader.PluginMenuItem.Action ->
                                "action_${item.pluginId}_${item.name}"
                        }
                    }
                ) { item ->
                    when (item) {
                        is ChatSettingLoader.PluginMenuItem.Header -> PluginHeaderItem(item.name) {
                            runCatching { onReloadPlugin(item.pluginId) }.onFailure { e ->
                                LogUtils.e("ChatSettingLoader", "PluginHeaderItem onClick failed: ${e.message}")
                                Toasts.toast("重载失败: ${e.message}")
                            }
                        }

                        is ChatSettingLoader.PluginMenuItem.Action -> PluginActionItem(item.name) {
                            runCatching {
                                item.onClick()
                                onDismiss()
                            }.onFailure { e ->
                                LogUtils.e("ChatSettingLoader", "PluginActionItem onClick failed: ${e.message}")
                                Toasts.toast("执行失败: ${e.message}")
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PluginHeaderItem(name: String, onClick: () -> Unit) {
    Text(
        name,
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(12.dp, 14.dp),
        AccentGreen,
        fontSize = 16.sp,
        fontWeight = FontWeight.Bold
    )
}

@Composable
private fun PluginActionItem(name: String, onClick: () -> Unit) {
    val colors = QEdgeTheme.colors
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(colors.cardBackground)
            .clickable(onClick = onClick)
            .padding(Dimens.CardCornerRadius, 18.dp), Alignment.Center
    ) {
        Text(name, fontSize = 15.sp, color = colors.textPrimary)
    }
}

@Composable
private fun GroupSwitchContent(
    peerUin: String,
    isGroup: Boolean,
    features: List<ColdRainConfig.FeatureItem>,
    onDismiss: () -> Unit
) {
    val colors = QEdgeTheme.colors
    val coldRain = ColdRainCore.getInstance()
    val label = if (isGroup) "本群" else "好友"

    val switchStates = remember {
        mutableStateMapOf<String, Boolean>().also { map ->
            features.forEach { feature ->
                map[feature.key] = coldRain.isGroupFeatureEnabled(feature.key, peerUin)
            }
        }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(Dimens.PaddingLarge)
    ) {
        Text(
            "功能开关设置",
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            colors.textPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Dimens.PaddingSmall))
        Text(
            "共 ${features.size} 个功能",
            Modifier.fillMaxWidth(),
            colors.textSecondary,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = colors.textSecondary.copy(0.1f))
        Spacer(Modifier.height(20.dp))

        if (features.isEmpty()) {
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 40.dp), Alignment.Center
            ) {
                Text("暂无可设置的功能", fontSize = 14.sp, color = colors.textSecondary)
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(features, key = { it.key }) { feature ->
                    val enabled = switchStates[feature.key] ?: false
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.cardBackground)
                            .padding(Dimens.CardCornerRadius, 12.dp),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = feature.name,
                                color = colors.textPrimary,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium
                            )
                            Text(
                                text = feature.description,
                                color = colors.textSecondary,
                                fontSize = 12.sp
                            )
                        }
                        Switch(
                            checked = enabled,
                            onCheckedChange = { checked ->
                                switchStates[feature.key] = checked
                                runCatching {
                                    coldRain.setGroupFeatureEnabled(feature.key, peerUin, checked)
                                }.onFailure { e ->
                                    LogUtils.e(
                                        "ChatSettingLoader",
                                        "setGroupFeatureEnabled ${feature.key} failed: ${e.message}"
                                    )
                                    Toasts.toast("设置失败: ${e.message}")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickMusicContent(
    peerUin: String,
    chatType: Int,
    onDismiss: () -> Unit
) {
    val colors = QEdgeTheme.colors
    val platforms = remember { MusicMenuFeature.quickPlatforms().toList() }
    var platform by remember { mutableStateOf(platforms.firstOrNull() ?: "qq") }
    var keyword by remember { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var sending by remember { mutableStateOf(false) }
    // 发送阶段文案 + 进度（0~100；-1 表示无法确定进度，显示为滚动条）
    var progressStage by remember { mutableStateOf("") }
    var progressPercent by remember { mutableStateOf(-1) }
    // 关闭进度卡片后任务继续在后台跑
    var progressVisible by remember { mutableStateOf(false) }
    // 卡片发送失败时的兜底方式：""（不兜底）/文件/语音/链接，三选一
    var fallbackMode by remember { mutableStateOf("") }
    // 超过 30MB 的确认弹窗
    var pendingSize by remember { mutableStateOf(0L) }
    var pendingConfirm by remember { mutableStateOf<((Boolean) -> Unit)?>(null) }
    // 未配置/失效 Key 时，输入框和音源 Tab 换成 Key 输入区
    var needApiKey by remember { mutableStateOf(!MusicMenuFeature.quickHasApiKey()) }
    var apiKeyInput by remember { mutableStateOf("") }
    var savingKey by remember { mutableStateOf(false) }
    var songs by remember { mutableStateOf<List<MusicMenuFeature.QuickSong>>(emptyList()) }
    var selected by remember { mutableStateOf<MusicMenuFeature.QuickSong?>(null) }
    // 不同音源音质档位不同，随当前音源切换
    val qualities = listOf("" to "接口默认音质") +
        MusicMenuFeature.quickQualityTable(platform).map { it.key to it.value }

    fun doSearch() {
        val kw = keyword.trim()
        if (kw.isEmpty()) {
            Toasts.toast("请输入歌名")
            return
        }
        if (searching) return
        searching = true
        val currentPlatform = platform
        ModuleScope.launchIO("QuickMusic") {
            try {
                val result = MusicMenuFeature.quickSearch(currentPlatform, kw)
                ModuleScope.postToMain {
                    songs = result
                    searching = false
                    if (result.isEmpty()) Toasts.toast("未搜索到歌曲")
                }
            } catch (e: Throwable) {
                ModuleScope.postToMain {
                    searching = false
                    if (MusicMenuFeature.quickIsApiKeyError(e.message)) {
                        needApiKey = true
                    }
                    Toasts.toast("搜索失败: ${e.message}")
                }
            }
        }
    }

    fun doSend(song: MusicMenuFeature.QuickSong, quality: String) {
        if (sending) return
        sending = true
        progressStage = "正在发送，请稍候…"
        progressPercent = -1
        progressVisible = true
        val currentPlatform = platform
        val currentFallback = fallbackMode
        ModuleScope.launchIO("QuickMusic") {
            try {
                MusicMenuFeature.quickSend(
                    currentPlatform, peerUin, chatType, song, quality,
                    MusicMenuFeature.ProgressListener { stage, percent ->
                        ModuleScope.postToMain {
                            progressStage = stage
                            progressPercent = percent
                        }
                    },
                    currentFallback,
                    MusicMenuFeature.ConfirmListener { size ->
                        // 超 30MB 时回到主线程弹确认框，阻塞等待用户选择
                        val latch = java.util.concurrent.CountDownLatch(1)
                        val accepted = java.util.concurrent.atomic.AtomicBoolean(false)
                        ModuleScope.postToMain {
                            pendingSize = size
                            pendingConfirm = { ok ->
                                accepted.set(ok)
                                pendingConfirm = null
                                pendingSize = 0L
                                latch.countDown()
                            }
                        }
                        latch.await(2, java.util.concurrent.TimeUnit.MINUTES)
                        accepted.get()
                    }
                )
                ModuleScope.postToMain {
                    sending = false
                    progressVisible = false
                    Toasts.toast("已发送: ${song.title}")
                    onDismiss()
                }
            } catch (e: Throwable) {
                ModuleScope.postToMain {
                    sending = false
                    progressVisible = false
                    if (MusicMenuFeature.quickIsApiKeyError(e.message)) {
                        needApiKey = true
                    }
                    Toasts.toast("发送失败: ${e.message}")
                }
            }
        }
    }

    // 音频超过上传通道 30MB 上限时确认
    if (pendingConfirm != null) {
        AlertDialog(
            onDismissRequest = { pendingConfirm?.invoke(false) },
            title = { Text("音频超过 30MB") },
            text = {
                Text(
                    "该音频约 ${pendingSize / (1024 * 1024)} MB，超过上传通道 30MB 上限，" +
                            "上传有概率失败，是否继续上传？"
                )
            },
            confirmButton = {
                TextButton(onClick = { pendingConfirm?.invoke(true) }) {
                    Text("继续上传", color = AccentGreen)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingConfirm?.invoke(false) }) {
                    Text("取消", color = colors.textSecondary)
                }
            }
        )
    }

    Column(
        Modifier
            .fillMaxWidth()
            .fillMaxHeight()
            .padding(Dimens.PaddingLarge)
    ) {
        Text(
            "快捷点歌",
            Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            colors.textPrimary,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(Dimens.PaddingSmall))
        Text(
            if (chatType == 2) "发送到当前群聊" else "发送到当前好友",
            Modifier.fillMaxWidth(),
            colors.textSecondary,
            fontSize = 12.sp,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(20.dp))
        HorizontalDivider(color = colors.textSecondary.copy(0.1f))
        Spacer(Modifier.height(16.dp))
        // 卡片发送失败时的兜底方式（只能勾选一个）
        Row(
            Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("卡片失败改用", fontSize = 12.sp, color = colors.textSecondary)
            listOf("文件", "语音", "链接").forEach { kind ->
                Row(
                    Modifier
                        .padding(start = 6.dp)
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(enabled = !sending) {
                            fallbackMode = if (fallbackMode == kind) "" else kind
                        },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = fallbackMode == kind,
                        onCheckedChange = null,
                        modifier = Modifier.size(20.dp),
                        colors = CheckboxDefaults.colors(checkedColor = AccentGreen)
                    )
                    Text(
                        kind,
                        Modifier.padding(start = 2.dp),
                        fontSize = 12.sp,
                        color = colors.textPrimary
                    )
                }
            }
        }
        Spacer(Modifier.height(12.dp))
        // 发送/解密/上传阶段进度：下载给确定进度，其余阶段显示滚动条
        if (sending && progressVisible) {
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(AccentGreen.copy(alpha = 0.10f))
                    .padding(12.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        if (progressPercent in 0..100) "$progressStage $progressPercent%"
                        else progressStage,
                        Modifier.weight(1f),
                        fontSize = 13.sp,
                        color = colors.textPrimary
                    )
                    // 关闭进度卡片，任务继续在后台执行
                    TextButton(onClick = { progressVisible = false }) {
                        Text("取消", fontSize = 12.sp, color = AccentGreen)
                    }
                }
                if (progressPercent in 0..100) {
                    LinearProgressIndicator(
                        progress = { progressPercent / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = AccentGreen
                    )
                } else {
                    LinearProgressIndicator(
                        Modifier.fillMaxWidth(),
                        color = AccentGreen
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        if (needApiKey) {
            // 未配置/失效 Key：隐藏输入框和音源 Tab，直接在本页填写
            val context = LocalContext.current
            Text(
                "未配置或已失效的音源 API Key，请填写后再点歌",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = apiKeyInput,
                onValueChange = { apiKeyInput = it.trim() },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                enabled = !savingKey,
                label = { Text("音源 API Key（mk_ 开头）") }
            )
            Spacer(Modifier.height(4.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(
                            Intent(Intent.ACTION_VIEW, Uri.parse("https://m.yuafeng.cn"))
                        )
                    }
                }) {
                    Text("去申请", fontSize = 13.sp, color = AccentGreen)
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    enabled = !savingKey,
                    onClick = {
                        if (apiKeyInput.isBlank()) {
                            onDismiss()
                        } else {
                            savingKey = true
                            val key = apiKeyInput.trim()
                            ModuleScope.launchIO("QuickMusic") {
                                try {
                                    MusicMenuFeature.quickSaveApiKey(key)
                                    ModuleScope.postToMain {
                                        savingKey = false
                                        apiKeyInput = ""
                                        needApiKey = false
                                        Toasts.toast("音源密钥已保存，可以开始点歌了")
                                    }
                                } catch (e: Throwable) {
                                    ModuleScope.postToMain {
                                        savingKey = false
                                        Toasts.toast("保存失败: ${e.message}")
                                    }
                                }
                            }
                        }
                    }
                ) {
                    Text(
                        if (apiKeyInput.isBlank()) "取消" else "保存",
                        fontSize = 13.sp,
                        color = if (apiKeyInput.isBlank()) colors.textSecondary else AccentGreen
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "注册地址 m.yuafeng.cn（20元/年），在用户后台生成「音乐接口 API Key」。",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        } else {
        val song = selected
        // 音源切换：各音源音质档位不同，选中歌曲后不再允许切换
        LazyRow(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(platforms) { key ->
                val active = key == platform
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(
                            if (active) AccentGreen.copy(alpha = 0.18f) else colors.cardBackground
                        )
                        .clickable(enabled = song == null && !searching && !sending) {
                            if (key != platform) {
                                platform = key
                                songs = emptyList()
                            }
                        }
                        .padding(horizontal = 14.dp, vertical = 8.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        MusicMenuFeature.quickPlatformName(key),
                        fontSize = 13.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        color = if (active) AccentGreen else colors.textSecondary
                    )
                }
            }
        }
        Spacer(Modifier.height(16.dp))

        if (song == null) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = keyword,
                    onValueChange = { keyword = it },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !searching,
                    label = { Text("歌名或歌手") }
                )
                TextButton(
                    onClick = { doSearch() },
                    enabled = !searching,
                    modifier = Modifier.padding(start = 8.dp)
                ) {
                    Text(if (searching) "搜索中" else "搜索", color = AccentGreen)
                }
            }
            Spacer(Modifier.height(12.dp))
            if (songs.isEmpty()) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(vertical = 30.dp), Alignment.Center
                ) {
                    Text(
                        if (searching) "搜索中..." else "输入歌名后点击搜索",
                        fontSize = 14.sp,
                        color = colors.textSecondary
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(songs) { item ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(colors.cardBackground)
                                .clickable { selected = item }
                                .padding(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            SongCover(item.cover, 48.dp)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(
                                    item.title,
                                    fontSize = 15.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = colors.textPrimary,
                                    maxLines = 1
                                )
                                Text(
                                    item.singer,
                                    fontSize = 12.sp,
                                    color = colors.textSecondary,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        } else {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                SongCover(song.cover, 72.dp)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song.title,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary,
                        maxLines = 2
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        song.singer,
                        fontSize = 13.sp,
                        color = colors.textSecondary,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "选择音质",
                Modifier.fillMaxWidth(),
                colors.textSecondary,
                fontSize = 12.sp
            )
            Spacer(Modifier.height(8.dp))
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(qualities) { (value, label) ->
                    Text(
                        if (value.isEmpty()) label else "$value——$label",
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(colors.cardBackground)
                            .clickable(enabled = !sending) { doSend(song, value) }
                            .padding(12.dp),
                        fontSize = 15.sp,
                        color = colors.textPrimary
                    )
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center
            ) {
                TextButton(onClick = { selected = null }, enabled = !sending) {
                    Text("返回")
                }
            }
        }
        }
    }
}

/** 封面内存缓存：同一首歌在列表与选中态复用，避免重复下载 */
private val songCoverCache = android.util.LruCache<String, android.graphics.Bitmap>(48)

private suspend fun loadSongCover(url: String): android.graphics.Bitmap? {
    if (url.isEmpty()) return null
    songCoverCache.get(url)?.let { return it }
    return withContext(Dispatchers.IO) {
        runCatching {
            val conn = java.net.URL(url).openConnection() as java.net.HttpURLConnection
            conn.connectTimeout = 8000
            conn.readTimeout = 8000
            conn.inputStream.use { android.graphics.BitmapFactory.decodeStream(it) }
        }.getOrNull()?.also { songCoverCache.put(url, it) }
    }
}

@Composable
private fun SongCover(url: String, size: Dp) {
    val colors = QEdgeTheme.colors
    val bitmap by produceState<android.graphics.Bitmap?>(initialValue = null, key1 = url) {
        value = loadSongCover(url)
    }
    Box(
        Modifier
            .size(size)
            .clip(RoundedCornerShape(10.dp))
            .background(colors.cardBackground),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bmp.asImageBitmap(),
                null,
                Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text("♪", fontSize = 18.sp, color = colors.textSecondary)
        }
    }
}