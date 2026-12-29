package me.lengyu.qedge.ui.pages.coldrain

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.view.View
import android.view.WindowManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.IconButton
import androidx.compose.material3.ripple
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.produceState
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogWindowProvider
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupProperties
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import com.liquidglass.java.miba.ActivityBackdropManager
import com.liquidglass.java.miba.Highlight
import com.liquidglass.java.miba.LiquidBottomTab
import com.liquidglass.java.miba.LiquidBottomTabs
import com.liquidglass.java.miba.LiquidGlassView
import com.liquidglass.java.miba.Shadow
import me.lengyu.qedge.R
import me.lengyu.qedge.coldrain.ai.ColdRainAi
import me.lengyu.qedge.coldrain.ai.McpClient
import me.lengyu.qedge.coldrain.ai.McpServer
import me.lengyu.qedge.coldrain.ai.McpWindow
import me.lengyu.qedge.coldrain.ai.ToolLog
import me.lengyu.qedge.hook.item.keepalive.KeepAliveHook
import me.lengyu.qedge.plugin.view.MediaPanelLoader
import me.lengyu.qedge.ui.components.atoms.QEdgeCard
import me.lengyu.qedge.ui.components.atoms.QEdgeSwitch
import me.lengyu.qedge.ui.components.dialogs.GlassDialog
import me.lengyu.qedge.ui.components.dialogs.glassDialogSurface
import me.lengyu.qedge.ui.core.adaptive.ContentMaxWidth
import me.lengyu.qedge.ui.core.adaptive.dialogWidth
import me.lengyu.qedge.ui.core.compatibility.QEdgeBottomDialog
import me.lengyu.qedge.ui.core.theme.AccentBlue
import me.lengyu.qedge.ui.core.theme.AccentRed
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.ui.core.theme.isBgImageActive
import me.lengyu.qedge.ui.core.theme.resolveDarkTheme
import me.lengyu.qedge.ui.widget.glass.GlassBackdropHost
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.HttpUtils
import me.lengyu.qedge.utils.qq.ExtraTool
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.utils.qq.TroopTool
import java.io.File
import java.io.FileOutputStream
import me.lengyu.qedge.utils.Toasts

@Composable
fun ColdRainScreen(
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // 正常情况 SettingActivity 启动时已经在后台预热完成，这里直接跳过；
    // 只有刚打开应用立刻切进来才会补一次，保证下面 remember 读到的不是默认值
    if (!ColdRainConfig.isReady()) {
        ColdRainConfig.init(context)
    }

    var masterEnabled by remember { mutableStateOf(ColdRainConfig.isMasterEnabled) }
    var menuRestricted by remember { mutableStateOf(ColdRainConfig.menuRestricted) }
    var menuName by remember { mutableStateOf(ColdRainConfig.menuName) }
    var replyMode by remember { mutableStateOf(ColdRainConfig.replyMode) }
    var globalAdmins by remember { mutableStateOf(ColdRainConfig.globalAdmins) }
    var welcomeJoinMsg by remember { mutableStateOf(ColdRainConfig.welcomeJoinMsg) }
    var welcomeQuitMsg by remember { mutableStateOf(ColdRainConfig.welcomeQuitMsg) }
    var hourlyCustom by remember { mutableStateOf(ColdRainConfig.hourlyCustom) }
    var quickMusicEnabled by remember { mutableStateOf(ColdRainConfig.getBoolean("quick_music_enabled", false)) }
    var groupAdminEntries by remember { mutableStateOf(ColdRainConfig.getGroupAdminEntries()) }
    val listState = rememberLazyListState()

    // 冷雨AI：独立配置，与冷雨Java 总开关无关
    var aiExpanded by remember { mutableStateOf(false) }
    var aiEnabled by remember { mutableStateOf(ColdRainConfig.getBoolean("ai_enabled", false)) }
    var aiPersona by remember { mutableStateOf(ColdRainConfig.getString("ai_persona", "")) }
    var aiApiUrl by remember { mutableStateOf(ColdRainConfig.getString("ai_api_url", ColdRainAi.DEFAULT_API_URL)) }
    var aiApiKey by remember { mutableStateOf(ColdRainConfig.getString("ai_api_key", "")) }
    var aiAutoCompleteUrl by remember {
        mutableStateOf(ColdRainConfig.getBoolean("ai_api_auto_complete", false))
    }
    var aiModel by remember { mutableStateOf(ColdRainConfig.getString("ai_model", ColdRainAi.DEFAULT_MODEL)) }
    var aiVoiceId by remember { mutableStateOf(ColdRainConfig.getString(ColdRainAi.CFG_VOICE, "")) }
    var aiVoiceName by remember { mutableStateOf(ColdRainConfig.getString(ColdRainAi.CFG_VOICE_NAME, "")) }
    var aiPrivateAll by remember { mutableStateOf(ColdRainConfig.getBoolean("ai_private_all", false)) }
    // 自动断句：开（默认）按换行拆成多条发；关则整段作为一条消息发
    var aiAutoSplit by remember {
        mutableStateOf(ColdRainConfig.getBoolean(ColdRainAi.CFG_AUTO_SPLIT, true))
    }
    var aiSelfTrigger by remember {
        mutableStateOf(ColdRainConfig.getBoolean(ColdRainAi.CFG_SELF_TRIGGER, false))
    }
    var aiSelfPrefix by remember { mutableStateOf(ColdRainAi.getSelfPrefix()) }
    var aiThinking by remember {
        mutableStateOf(ColdRainConfig.getBoolean(ColdRainAi.CFG_THINKING, true))
    }
    var aiThinkingEffort by remember { mutableStateOf(ColdRainAi.globalThinkingEffort()) }

    // 外部 MCP 工具：总开关 + 多个服务
    var mcpEnabled by remember { mutableStateOf(ColdRainConfig.getBoolean(McpClient.CFG_ENABLED, false)) }
    var mcpServers by remember { mutableStateOf<List<McpClient.ServerConfig>>(emptyList()) }
    var showAiMcpDialog by remember { mutableStateOf(false) }
    var showAiToolLogDialog by remember { mutableStateOf(false) }

    // 正向 MCP：模块自己当服务端，把工具接口暴露给外部应用
    var fwdMcpEnabled by remember {
        mutableStateOf(ColdRainConfig.getBoolean(McpServer.CFG_ENABLED, false))
    }
    var fwdMcpPort by remember { mutableStateOf(McpServer.configuredPort()) }
    var showFwdMcpDialog by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        mcpServers = withContext(Dispatchers.IO) { McpClient.servers() }
    }

    var showMenuNameDialog by remember { mutableStateOf(false) }
    var showReplyModeDialog by remember { mutableStateOf(false) }
    var showGlobalAdminsDialog by remember { mutableStateOf(false) }
    var showGroupAdminsDialog by remember { mutableStateOf(false) }
    var showWelcomeJoinDialog by remember { mutableStateOf(false) }
    var showWelcomeQuitDialog by remember { mutableStateOf(false) }
    var showHourlyCustomDialog by remember { mutableStateOf(false) }
    var showAiPersonaDialog by remember { mutableStateOf(false) }
    var showAiPrefixDialog by remember { mutableStateOf(false) }
    var showThinkingDialog by remember { mutableStateOf(false) }
    var showAiApiConfigDialog by remember { mutableStateOf(false) }
    var showAiClearDialog by remember { mutableStateOf(false) }
    // 测试连通性弹窗：内容只用状态变量暂存，关闭即丢，不写配置
    var showAiTestDialog by remember { mutableStateOf(false) }

    // 自定义背景图由页面容器画在底层，页面自己再铺一层不透明主题底色会把图整块盖住；
    // 无背景图时保持原来的主题底色，行为不变
    val pageBackground = if (isBgImageActive()) Modifier else Modifier.background(colors.background)

    Column(
        modifier = modifier
            .fillMaxSize()
            .then(pageBackground)
            .windowInsetsPadding(WindowInsets.statusBars),
        // 平板适配：宽屏时让内容列收窄后水平居中（背景仍铺满整屏）
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // 懒加载：切页动画里只组合屏幕内的卡片，
        // 避免十几张玻璃卡片 + 几十个开关在滑动时一次性组合造成掉帧
        LazyColumn(
            state = listState,
            modifier = Modifier
                .weight(1f)
                // 平板：最宽 ContentMaxWidth，手机上是满宽，布局不变
                .widthIn(max = ContentMaxWidth)
                .fillMaxWidth(),
            contentPadding = PaddingValues(
                start = 16.dp,
                top = 12.dp,
                end = 16.dp,
                bottom = GlassBackdropHost.CONTENT_BOTTOM_DP.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
            QEdgeCard(modifier = Modifier.fillMaxWidth(), glass = true) {
                Column {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = ripple(color = colors.ripple),
                                onClick = { aiExpanded = !aiExpanded }
                            )
                            .padding(20.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Image(
                            painterResource(R.drawable.deepseek),
                            "大肥鱼AI",
                            Modifier
                                .size(48.dp)
                                .clip(RoundedCornerShape(14.dp)),
                            contentScale = ContentScale.Crop
                        )
                        Spacer(modifier = Modifier.width(16.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                "大肥鱼AI",
                                fontSize = 18.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                when {
                                    !aiEnabled -> "已关闭"
                                    ColdRainConfig.getBoolean("ai_on_all", false) -> "运行中 · 全部群已开启"
                                    else -> "运行中 · 群内发送 /on 开启"
                                },
                                fontSize = 13.sp,
                                color = if (aiEnabled) AccentBlue else colors.textSecondary
                            )
                        }
                        Icon(
                            painterResource(R.drawable.ic_chevron_right),
                            "expand",
                            Modifier
                                .size(20.dp)
                                .rotate(if (aiExpanded) 90f else 0f),
                            colors.textSecondary
                        )
                    }

                    if (aiExpanded) {
                        Column(modifier = Modifier.padding(start = 20.dp, end = 20.dp, bottom = 20.dp)) {
                            SwitchItemColdRain(
                                title = "总开关",
                                description = "开启后还需在群内发送 /on 单群开启",
                                checked = aiEnabled,
                                onCheckedChange = {
                                    aiEnabled = it
                                    ColdRainConfig.setBoolean("ai_enabled", it)
                                }
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            SwitchItemColdRain(
                                title = "私聊允许非代管触发",
                                description = "开启后所有好友私聊都能触发；也可在私聊里发 /on 单独开启",
                                checked = aiPrivateAll,
                                onCheckedChange = {
                                    aiPrivateAll = it
                                    ColdRainConfig.setBoolean("ai_private_all", it)
                                }
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            SwitchItemColdRain(
                                title = "自动断句",
                                description = if (aiAutoSplit) {
                                    "按换行把回复拆成多条消息发出（当前行为）"
                                } else {
                                    "等 AI 完整输出后整段作为一条消息发出，无内容不发送"
                                },
                                checked = aiAutoSplit,
                                onCheckedChange = {
                                    aiAutoSplit = it
                                    ColdRainConfig.setBoolean(ColdRainAi.CFG_AUTO_SPLIT, it)
                                }
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            SwitchItemColdRain(
                                title = "允许自己触发",
                                description = "开启后自己发的消息需带 ${aiSelfPrefix} 前缀（如 ${aiSelfPrefix}在吗）才会触发，/ 指令照常直接用",
                                checked = aiSelfTrigger,
                                onCheckedChange = {
                                    aiSelfTrigger = it
                                    ColdRainConfig.setBoolean(ColdRainAi.CFG_SELF_TRIGGER, it)
                                }
                            )

                            ConfigItemColdRain(
                                title = "自触前缀",
                                value = aiSelfPrefix,
                                onClick = { showAiPrefixDialog = true }
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            ConfigItemColdRain(
                                title = "人设设定",
                                value = if (aiPersona.isEmpty()) "默认人设（大肥鱼）"
                                else aiPersona.take(24) + if (aiPersona.length > 24) "..." else "",
                                onClick = { showAiPersonaDialog = true }
                            )

                            ConfigItemColdRain(
                                title = "供应商配置",
                                value = if (aiApiKey.isEmpty()) "$aiModel（未填 Key）" else aiModel,
                                onClick = { showAiApiConfigDialog = true }
                            )

                            ConfigItemColdRain(
                                title = "思考配置（全局）",
                                value = if (!aiThinking) "已关闭思考"
                                else "思考强度：" + THINKING_LABELS[thinkingEffortIndex(aiThinkingEffort)],
                                onClick = { showThinkingDialog = true }
                            )

                            ConfigItemColdRain(
                                title = "外部 MCP 工具",
                                value = when {
                                    !mcpEnabled -> "未开启"
                                    mcpServers.none { it.enabled } -> "已开启，但没有启用的服务"
                                    else -> "已开启 · ${mcpServers.count { it.enabled }} 个服务"
                                },
                                onClick = { showAiMcpDialog = true }
                            )

                            ConfigItemColdRain(
                                title = "正向 MCP 服务",
                                value = when {
                                    !fwdMcpEnabled -> "未开启"
                                    !McpServer.getInstance().isRunning ->
                                        "已开启 · 端口 $fwdMcpPort 未监听（被占用？）"
                                    else -> "已开启 · 端口 $fwdMcpPort，外部应用可连接"
                                },
                                onClick = { showFwdMcpDialog = true }
                            )

                            ConfigItemColdRain(
                                title = "工具调用日志",
                                value = "查看 / 一键清空 QEdge/log/tools",
                                onClick = { showAiToolLogDialog = true }
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.End,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                TextButton(onClick = { showAiTestDialog = true }) {
                                    Text(
                                        "测试AI模型的连通性",
                                        fontSize = 13.sp,
                                        color = AccentBlue
                                    )
                                }
                            }

                            ConfigItemColdRain(
                                title = "音色模型",
                                value = if (aiVoiceId.isEmpty()) "默认（甜妹）"
                                else aiVoiceName.ifEmpty { aiVoiceId },
                                onClick = {
                                    showVoicePickerSheet(context, aiVoiceId) { id, name ->
                                        aiVoiceId = id
                                        aiVoiceName = name
                                        ColdRainConfig.setString(ColdRainAi.CFG_VOICE, id)
                                        ColdRainConfig.setString(ColdRainAi.CFG_VOICE_NAME, name)
                                    }
                                }
                            )

                            ConfigItemColdRain(
                                title = "清理所有历史对话",
                                value = "清空全部会话记忆，不可恢复",
                                onClick = { showAiClearDialog = true }
                            )

                            Spacer(modifier = Modifier.height(8.dp))

                            Text(
                                "【一、第一次使用（照顺序做）】\n" +
                                "1. 点「供应商配置」，三样都要填：\n" +
                                "   · 接口地址：服务商给的地址，例如 https://api.deepseek.com/\n" +
                                "     打开「自动补齐」会帮你补成https://api.deepseek.com/chat/completions\n" +
                                "   · API Key：服务商后台复制的密钥，原样粘贴\n" +
                                "   · 模型：点「获取列表」从下拉里选，或手动输入，例如 deepseek-chat\n" +
                                "   填完点「确定」保存\n" +
                                "2. 点「测试连通性」，在弹窗里随便发一句话，能正常返回内容才算配好；\n" +
                                "   失败会直接显示 HTTP 状态码和接口原始返回，一般是地址写错、Key 失效或地址少了 /v1\n" +
                                "3. 打开上面「总开关」，然后配置全局代管QQ（在下面冷雨Java里面配置），再在群里发一次 /on，本群才开始响应\n" +
                                "\n" +
                                "【二、群里怎么让它说话】\n" +
                                "· 直接艾特它：默认所有人艾特都必回\n" +
                                "· 不艾特也想让它接话：/rate 30 表示 30% 概率自己回，/rate 0 关闭\n" +
                                "· 想看本群当前设置：发 /rate（不带数字）\n" +
                                "\n" +
                                "【三、艾特回复频率】\n" +
                                "· 默认无限制：任何人艾特都 100% 回\n" +
                                "· /limitedAt：只有代管艾特必回，普通群友按频率回\n" +
                                "· /atRate 30：设置限制模式下的艾特回复频率 0-100\n" +
                                "· /unlimitedAt：改回所有人艾特都必回\n" +
                                "（代管 = 主人 / 全局代管 / 本群代管）\n" +
                                "\n" +
                                "【四、群开关（每个群单独）】\n" +
                                "· /on 本群开启，/off 本群关闭（关闭后连艾特和指令都不响应）\n" +
                                "· /on all 全部群开启，/off all 全部群关闭\n" +
                                "· 面板「总开关」关闭时，所有群都静默\n" +
                                "· 本功能和「冷雨Java」总开关互相独立，各管各的\n" +
                                "\n" +
                                "【五、记忆与清理】\n" +
                                "· /clear 清空本群聊天记忆，/clear all 清空全部群\n" +
                                "· /memory 群规 不许发广告：让 AI 长期记住这条信息\n" +
                                "\n" +
                                "【六、其它面板设置】\n" +
                                "· 人设设定：改 AI 的性格与说话风格\n" +
                                "· 开启思考 / 思考强度：控制模型是否推理、推理多深（全局生效）\n" +
                                "· 单群 / 单个好友私聊可在会话里发 /think low|high|max 覆盖强度，/think 默认 恢复跟随全局\n" +
                                "· 音色模型：语音回复用哪个音色\n" +
                                "· 私聊允许非代管触发：即私聊 /on all，所有好友都能触发；私聊发 /on 可单独开启某个好友\n" +
                                "· 允许自己触发：开启后 AI 也会回复自己发的消息\n" +
                                "\n" +
                                "【七、指令忘了】群里发 /help 查看全部指令",
                                fontSize = 12.sp,
                                color = colors.textSecondary,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }
            }

            item {
            QEdgeCard(modifier = Modifier.fillMaxWidth(), glass = true) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        painterResource(R.drawable.logo),
                        "冷雨Java",
                        Modifier.size(48.dp),
                        tint = Color.Unspecified
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            "冷雨Java",
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            if (masterEnabled) "运行中" else "已关闭",
                            fontSize = 13.sp,
                            color = if (masterEnabled) AccentBlue else colors.textSecondary
                        )
                    }
                    QEdgeSwitch(
                        checked = masterEnabled,
                        onCheckedChange = {
                            masterEnabled = it
                            ColdRainConfig.setBoolean("master_enabled", it)
                        }
                    )
                }
            }
            }

            item {
            QEdgeCard(modifier = Modifier.fillMaxWidth(), glass = true) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        "基础配置",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    ConfigItemColdRain(
                        title = "菜单召唤词",
                        value = menuName,
                        onClick = { showMenuNameDialog = true }
                    )

                    ConfigItemColdRain(
                        title = "回复模式",
                        value = when (replyMode) {
                            "text" -> "文字模式"
                            "card" -> "卡片模式"
                            "forward" -> "转发模式"
                            "markdown" -> "MarkDown"
                            "guanjia" -> "管家模式"
                            else -> "文字模式"
                        },
                        onClick = { showReplyModeDialog = true }
                    )

                    SwitchItemColdRain(
                        title = "菜单限制",
                        description = "仅管理员可使用菜单",
                        checked = menuRestricted,
                        onCheckedChange = {
                            menuRestricted = it
                            ColdRainConfig.setBoolean("menu_restricted", it)
                        }
                    )

                    ConfigItemColdRain(
                        title = "全局代管",
                        value = parseAdminList(globalAdmins).let {
                            if (it.isEmpty()) "未设置" else "${it.size} 人"
                        },
                        onClick = { showGlobalAdminsDialog = true }
                    )

                    ConfigItemColdRain(
                        title = "本群代管",
                        value = if (groupAdminEntries.isEmpty()) "未设置"
                        else "${groupAdminEntries.size} 个群已配置",
                        onClick = { showGroupAdminsDialog = true }
                    )
                }
            }
            }

            item {
            QEdgeCard(modifier = Modifier.fillMaxWidth(), glass = true) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        "功能配置",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(12.dp))

                    ConfigItemColdRain(
                        title = "进群欢迎语",
                        value = if (welcomeJoinMsg.isEmpty()) "默认" else welcomeJoinMsg.take(20) + if (welcomeJoinMsg.length > 20) "..." else "",
                        onClick = { showWelcomeJoinDialog = true }
                    )

                    ConfigItemColdRain(
                        title = "退群提示语",
                        value = if (welcomeQuitMsg.isEmpty()) "默认" else welcomeQuitMsg.take(20) + if (welcomeQuitMsg.length > 20) "..." else "",
                        onClick = { showWelcomeQuitDialog = true }
                    )

                    ConfigItemColdRain(
                        title = "自定义报时内容",
                        value = if (hourlyCustom.isEmpty()) "未设置" else hourlyCustom.take(20) + if (hourlyCustom.length > 20) "..." else "",
                        onClick = { showHourlyCustomDialog = true }
                    )

                    SwitchItemColdRain(
                        title = "快捷点歌",
                        description = "开启后聊天页脚本菜单显示快捷QQ点歌按钮",
                        checked = quickMusicEnabled,
                        onCheckedChange = {
                            quickMusicEnabled = it
                            ColdRainConfig.setBoolean("quick_music_enabled", it)
                        }
                    )
                }
            }
            }

            item {
            QEdgeCard(modifier = Modifier.fillMaxWidth(), glass = true) {
                Column(modifier = Modifier.padding(20.dp)) {
                    Text(
                        "功能说明",
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        "• 全局开关控制脚本是否加载\n" +
                        "• 功能开关控制是否启用该功能\n" +
                        "• 群内发送「开机」或「关机」控制单群是否可用\n" +
                        "• 群内发送「开启XX」或「关闭XX」控制单群功能开关\n"+ 
                        "• 聊天页面长按右下角加号或右上角三条杠，即可打开冷雨Java菜单栏",
                        fontSize = 12.sp,
                        color = colors.textSecondary,
                        lineHeight = 18.sp
                    )
                }
            }
            }

            ColdRainConfig.categories.forEach { category ->
                val features = ColdRainConfig.allFeatures.filter { it.category == category }
                if (features.isNotEmpty()) {
                    item {
                    QEdgeCard(modifier = Modifier.fillMaxWidth(), glass = true) {
                        Column(modifier = Modifier.padding(20.dp)) {
                            Text(
                                category,
                                fontSize = 16.sp,
                                fontWeight = FontWeight.Bold,
                                color = colors.textPrimary
                            )
                            Spacer(modifier = Modifier.height(12.dp))

                            features.forEach { feature ->
                                FeatureSwitchItemColdRain(feature = feature)
                                if (feature != features.last()) {
                                    Spacer(modifier = Modifier.height(8.dp))
                                }
                            }
                        }
                    }
                    }
                }
            }

            item { Spacer(modifier = Modifier.height(20.dp)) }
        }
    }

    if (showMenuNameDialog) {
        var inputText by remember { mutableStateOf(menuName) }
        ColdRainGlassDialog(
            title = "菜单召唤词",
            onDismiss = { showMenuNameDialog = false },
            onConfirm = {
                if (inputText.isNotBlank()) {
                    menuName = inputText.trim()
                    ColdRainConfig.setString("menu_name", menuName)
                }
                showMenuNameDialog = false
            }
        ) {
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                singleLine = true,
                label = { Text("请输入召唤词") }
            )
        }
    }

    if (showReplyModeDialog) {
        val modes = listOf(
            "text" to "文字模式",
            "card" to "卡片模式",
            "forward" to "转发模式",
            "markdown" to "MarkDown",
            "guanjia" to "管家模式"
        )
        ColdRainGlassDialog(
            title = "回复模式",
            onDismiss = { showReplyModeDialog = false },
            confirmText = "关闭",
            onConfirm = { showReplyModeDialog = false }
        ) {
            val colors = QEdgeTheme.colors
            modes.forEach { (key, label) ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            replyMode = key
                            ColdRainConfig.setString("reply_mode", key)
                            showReplyModeDialog = false
                        }
                        .padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        label,
                        fontSize = 15.sp,
                        color = if (replyMode == key) AccentBlue else colors.textPrimary
                    )
                    Spacer(modifier = Modifier.weight(1f))
                    if (replyMode == key) {
                        Icon(
                            painterResource(R.drawable.ic_check_circle),
                            "selected",
                            Modifier.size(20.dp),
                            AccentBlue
                        )
                    }
                }
            }
        }
    }

    if (showGlobalAdminsDialog) {
        var adminList by remember { mutableStateOf(parseAdminList(ColdRainConfig.globalAdmins)) }
        var addingAdmin by remember { mutableStateOf(false) }
        var addInput by remember { mutableStateOf("") }
        var addError by remember { mutableStateOf("") }
        val selfUin = remember { runCatching { QQCurrentEnv.getCurrentUin() }.getOrDefault("") }
        val saveAdmins: (List<String>) -> Unit = { list ->
            adminList = list
            val joined = list.joinToString(",")
            globalAdmins = joined
            ColdRainConfig.setString("global_admins", joined)
        }
        ColdRainGlassDialog(
            title = "全局代管（${adminList.size}）",
            onDismiss = { showGlobalAdminsDialog = false },
            showFooter = false,
            headerAction = {
                IconButton(onClick = {
                    addingAdmin = !addingAdmin
                    if (!addingAdmin) {
                        addInput = ""
                        addError = ""
                    }
                }) {
                    Text(
                        if (addingAdmin) "×" else "＋",
                        fontSize = 20.sp,
                        color = AccentBlue
                    )
                }
            },
            topContent = {
                AnimatedVisibility(visible = addingAdmin) {
                    Column {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            OutlinedTextField(
                                value = addInput,
                                onValueChange = {
                                    addInput = it.filter { c -> c.isDigit() }.take(11)
                                    addError = ""
                                },
                                singleLine = true,
                                label = { Text("QQ号") },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(onClick = {
                                val qq = addInput.trim()
                                when {
                                    qq.isEmpty() -> addError = "请输入 QQ 号"
                                    qq == selfUin -> addError = "不能添加自己"
                                    qq.length !in 5..11 -> addError = "QQ 号格式不对"
                                    adminList.contains(qq) -> addError = "该 QQ 已在全局代管里，不能重复添加"
                                    else -> {
                                        saveAdmins(adminList + qq)
                                        addInput = ""
                                        addError = ""
                                        addingAdmin = false
                                    }
                                }
                            }) {
                                Text("保存", color = AccentBlue)
                            }
                        }
                        if (addError.isNotEmpty()) {
                            Text(addError, fontSize = 12.sp, color = AccentRed)
                        }
                        Spacer(modifier = Modifier.height(10.dp))
                    }
                }
            },
            onConfirm = {}
        ) {
            val colors = QEdgeTheme.colors
            if (adminList.isEmpty()) {
                Text(
                    "暂无全局代管，点右上角 ＋ 添加",
                    fontSize = 13.sp,
                    color = colors.textSecondary
                )
            }
            adminList.forEach { uin ->
                GlobalAdminRow(uin = uin, onDelete = { saveAdmins(adminList - uin) })
                Spacer(modifier = Modifier.height(8.dp))
            }
        }
    }

    if (showGroupAdminsDialog) {
        // 两级页面：群列表 -> 某个群的代管列表
        var groups by remember { mutableStateOf<List<Pair<String, String>>>(emptyList()) }
        var loadingGroups by remember { mutableStateOf(true) }
        var selectedGroup by remember { mutableStateOf("") }
        var selectedGroupName by remember { mutableStateOf("") }
        var groupAdminList by remember { mutableStateOf<List<String>>(emptyList()) }
        var addingAdmin by remember { mutableStateOf(false) }
        var addInput by remember { mutableStateOf("") }
        var addError by remember { mutableStateOf("") }
        val selfUin = remember { runCatching { QQCurrentEnv.getCurrentUin() }.getOrDefault("") }
        // 两页各自的滚动状态：返回列表时停在原来的位置
        val listScroll = rememberScrollState()
        val detailScroll = rememberScrollState()

        LaunchedEffect(Unit) {
            loadingGroups = true
            groups = withContext(Dispatchers.IO) {
                runCatching {
                    TroopTool.getGroupList().map { it.group to it.groupName }
                }.getOrDefault(emptyList())
            }
            loadingGroups = false
        }

        val saveGroupAdmins: (List<String>) -> Unit = { list ->
            groupAdminList = list
            if (selectedGroup.isNotEmpty()) {
                if (list.isEmpty()) {
                    ColdRainConfig.removeGroupAdmins(selectedGroup)
                } else {
                    ColdRainConfig.setGroupAdmins(selectedGroup, list.joinToString(","))
                }
                groupAdminEntries = ColdRainConfig.getGroupAdminEntries()
            }
        }

        fun backToGroupList() {
            selectedGroup = ""
            selectedGroupName = ""
            groupAdminList = emptyList()
            addingAdmin = false
            addInput = ""
            addError = ""
        }

        val inDetail = selectedGroup.isNotEmpty()
        ColdRainGlassDialog(
            title = if (inDetail) {
                "${selectedGroupName.ifEmpty { "群 $selectedGroup" }}（${groupAdminList.size}）"
            } else {
                "本群代管（${groups.size} 个群）"
            },
            onDismiss = { showGroupAdminsDialog = false },
            showFooter = false,
            contentScrollState = if (inDetail) detailScroll else listScroll,
            headerLeading = {
                // 返回键只出现在详情页，且位于滑动区域外的左上角
                if (inDetail) {
                    TextButton(onClick = { backToGroupList() }) {
                        Text("‹ 返回", color = AccentBlue, fontSize = 14.sp)
                    }
                }
            },
            headerAction = {
                if (inDetail) {
                    IconButton(onClick = {
                        addingAdmin = !addingAdmin
                        if (!addingAdmin) {
                            addInput = ""
                            addError = ""
                        }
                    }) {
                        Text(if (addingAdmin) "×" else "＋", fontSize = 20.sp, color = AccentBlue)
                    }
                }
            },
            topContent = {
                if (inDetail) {
                    AnimatedVisibility(visible = addingAdmin) {
                        Column {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                OutlinedTextField(
                                    value = addInput,
                                    onValueChange = {
                                        addInput = it.filter { c -> c.isDigit() }.take(11)
                                        addError = ""
                                    },
                                    singleLine = true,
                                    label = { Text("QQ号") },
                                    shape = RoundedCornerShape(14.dp),
                                    modifier = Modifier.weight(1f)
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                                TextButton(onClick = {
                                    val qq = addInput.trim()
                                    when {
                                        qq.isEmpty() -> addError = "请输入 QQ 号"
                                        qq == selfUin -> addError = "不能添加自己"
                                        qq.length !in 5..11 -> addError = "QQ 号格式不对"
                                        groupAdminList.contains(qq) -> addError = "该 QQ 已在本群代管里，不能重复添加"
                                        else -> {
                                            saveGroupAdmins(groupAdminList + qq)
                                            addInput = ""
                                            addError = ""
                                            addingAdmin = false
                                        }
                                    }
                                }) {
                                    Text("保存", color = AccentBlue)
                                }
                            }
                            if (addError.isNotEmpty()) {
                                Text(addError, fontSize = 12.sp, color = AccentRed)
                            }
                            Spacer(modifier = Modifier.height(10.dp))
                        }
                    }
                }
            },
            onConfirm = {}
        ) {
            val colors = QEdgeTheme.colors
            if (!inDetail) {
                // ---------- 群列表 ----------
                if (loadingGroups) {
                    Text("正在读取群列表…", fontSize = 13.sp, color = colors.textSecondary)
                } else if (groups.isEmpty()) {
                    Text("没有读取到群列表", fontSize = 13.sp, color = colors.textSecondary)
                }
                groups.forEach { (groupUin, groupName) ->
                    val admins = parseAdminList(
                        runCatching { ColdRainConfig.getString("group_admins_$groupUin") }.getOrDefault("")
                    )
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (colors.isDark) Color.White.copy(alpha = 0.08f)
                                else Color.Black.copy(alpha = 0.04f)
                            )
                            .clickable {
                                selectedGroup = groupUin
                                selectedGroupName = groupName
                                groupAdminList = admins
                                addingAdmin = false
                                addInput = ""
                                addError = ""
                            }
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        GroupAvatar(groupUin)
                        Spacer(modifier = Modifier.width(10.dp))
                        Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(
                                    groupName.ifEmpty { "群 $groupUin" },
                                    fontSize = 14.sp,
                                    color = colors.textPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                AdminCountBadge(admins.size)
                            }
                            Text(
                                groupUin,
                                fontSize = 11.sp,
                                color = colors.textSecondary
                            )
                        }
                        Text("›", fontSize = 18.sp, color = colors.textSecondary)
                    }
                    Spacer(modifier = Modifier.height(8.dp))
                }
            } else {
                // ---------- 某个群的代管列表 ----------
                if (groupAdminList.isEmpty()) {
                    Text(
                        "本群暂无代管，点右上角 ＋ 添加",
                        fontSize = 13.sp,
                        color = colors.textSecondary
                    )
                }
                groupAdminList.forEach { uin ->
                    GlobalAdminRow(uin = uin, onDelete = { saveGroupAdmins(groupAdminList - uin) })
                    Spacer(modifier = Modifier.height(8.dp))
                }
            }
        }
    }

    if (showWelcomeJoinDialog) {
        var inputText by remember { mutableStateOf(welcomeJoinMsg) }
        ColdRainGlassDialog(
            title = "进群欢迎语",
            onDismiss = { showWelcomeJoinDialog = false },
            onConfirm = {
                welcomeJoinMsg = inputText.trim()
                ColdRainConfig.setString("welcome_join_msg", welcomeJoinMsg)
                showWelcomeJoinDialog = false
            }
        ) {
            val colors = QEdgeTheme.colors
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                label = { Text("请输入欢迎语") }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "可用变量：{qq} 新成员QQ",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
    }

    if (showWelcomeQuitDialog) {
        var inputText by remember { mutableStateOf(welcomeQuitMsg) }
        ColdRainGlassDialog(
            title = "退群提示语",
            onDismiss = { showWelcomeQuitDialog = false },
            onConfirm = {
                welcomeQuitMsg = inputText.trim()
                ColdRainConfig.setString("welcome_quit_msg", welcomeQuitMsg)
                showWelcomeQuitDialog = false
            }
        ) {
            val colors = QEdgeTheme.colors
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                label = { Text("请输入提示语") }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "可用变量：{qq} 退群成员QQ",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
    }

    if (showHourlyCustomDialog) {
        var inputText by remember { mutableStateOf(hourlyCustom) }
        ColdRainGlassDialog(
            title = "自定义报时内容",
            onDismiss = { showHourlyCustomDialog = false },
            onConfirm = {
                hourlyCustom = inputText.trim()
                ColdRainConfig.setString("hourly_custom", hourlyCustom)
                showHourlyCustomDialog = false
            }
        ) {
            val colors = QEdgeTheme.colors
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                label = { Text("请输入报时内容") }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "可用变量：{time} 当前时间",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
    }

    if (showAiPersonaDialog) {
        var inputText by remember { mutableStateOf(aiPersona.ifBlank { ColdRainAi.DEFAULT_PERSONA }) }
        ColdRainGlassDialog(
            title = "人设设定",
            onDismiss = { showAiPersonaDialog = false },
            onConfirm = {
                val text = inputText.trim()
                aiPersona = if (text == ColdRainAi.DEFAULT_PERSONA.trim()) "" else text
                ColdRainConfig.setString("ai_persona", aiPersona)
                showAiPersonaDialog = false
            }
        ) {
            val colors = QEdgeTheme.colors
            OutlinedTextField(
                value = inputText,
                onValueChange = { inputText = it },
                label = { Text("自定义人设与提示词") },
                modifier = Modifier.fillMaxWidth().heightIn(min = 160.dp, max = 280.dp)
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "留空或与默认内容一致时使用内置人设（大肥鱼）",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
    }

    if (showAiPrefixDialog) {
        var prefixInput by remember { mutableStateOf(aiSelfPrefix) }
        ColdRainGlassDialog(
            title = "自触前缀",
            onDismiss = { showAiPrefixDialog = false },
            onConfirm = {
                val prefix = prefixInput.trim()
                    .ifEmpty { ColdRainAi.DEFAULT_SELF_PREFIX }
                    .take(10)
                aiSelfPrefix = prefix
                ColdRainConfig.setString(ColdRainAi.CFG_SELF_PREFIX, prefix)
                showAiPrefixDialog = false
            }
        ) {
            val colors = QEdgeTheme.colors
            OutlinedTextField(
                value = prefixInput,
                onValueChange = { if (it.length <= 10) prefixInput = it },
                label = { Text("前缀（最多 10 个字符）") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                "自己发的消息以此前缀开头才会触发 AI；留空恢复默认 #",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
    }

    if (showThinkingDialog) {
        ColdRainGlassDialog(
            title = "思考配置（全局）",
            onDismiss = { showThinkingDialog = false },
            confirmText = "完成",
            dismissText = "关闭",
            liquidGlass = true,
            onConfirm = { showThinkingDialog = false }
        ) {
            val colors = QEdgeTheme.colors
            SwitchItemColdRain(
                title = "开启思考（全局）",
                description = "关闭后所有群直接回答，速度更快；单群只可覆盖强度，开关跟随这里",
                checked = aiThinking,
                onCheckedChange = {
                    aiThinking = it
                    ColdRainConfig.setBoolean(ColdRainAi.CFG_THINKING, it)
                }
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                "思考强度（全局）",
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            Spacer(modifier = Modifier.height(8.dp))
            ThinkingEffortBar(
                selectedIndex = thinkingEffortIndex(aiThinkingEffort),
                enabled = aiThinking,
                dark = colors.isDark,
                onSelect = { index ->
                    val effort = THINKING_EFFORTS[index]
                    if (effort != aiThinkingEffort) {
                        aiThinkingEffort = effort
                        ColdRainConfig.setString(ColdRainAi.CFG_THINKING_EFFORT, effort)
                    }
                }
            )
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                if (aiThinking) "低 / 高 / 最高；单群可用 /think low|high|max 覆盖"
                else "未开启思考时强度不可选",
                fontSize = 11.sp,
                color = colors.textSecondary
            )
        }
    }

    if (showAiApiConfigDialog) {
        var urlInput by remember { mutableStateOf(aiApiUrl) }
        var keyInput by remember { mutableStateOf(aiApiKey) }
        var modelInput by remember { mutableStateOf(aiModel) }
        var autoComplete by remember { mutableStateOf(aiAutoCompleteUrl) }
        var modelOptions by remember { mutableStateOf(emptyList<String>()) }
        var fetchingModels by remember { mutableStateOf(false) }
        var modelError by remember { mutableStateOf("") }
        var showModelMenu by remember { mutableStateOf(false) }
        var fetchingBalance by remember { mutableStateOf(false) }
        var balanceText by remember { mutableStateOf("") }
        var balanceFailed by remember { mutableStateOf(false) }
        ColdRainGlassDialog(
            title = "AI 接口配置",
            onDismiss = { showAiApiConfigDialog = false },
            onConfirm = {
                var url = urlInput.trim().ifEmpty { ColdRainAi.DEFAULT_API_URL }
                if (autoComplete) url = appendChatCompletions(url)
                aiApiUrl = url
                aiApiKey = keyInput.trim()
                aiModel = modelInput.trim().ifEmpty { ColdRainAi.DEFAULT_MODEL }
                aiAutoCompleteUrl = autoComplete
                ColdRainConfig.setString("ai_api_url", aiApiUrl)
                ColdRainConfig.setString("ai_api_key", aiApiKey)
                ColdRainConfig.setString("ai_model", aiModel)
                ColdRainConfig.setBoolean("ai_api_auto_complete", autoComplete)
                showAiApiConfigDialog = false
            }
        ) {
            // 弹窗一打开就在后台预热连接，用户点「获取列表」时直接命中已建好的连接
            LaunchedEffect(Unit) {
                warmUpApiConnection(urlInput.trim().ifEmpty { ColdRainAi.DEFAULT_API_URL })
            }
            // 弹窗内容在弹窗自己的 QEdgeTheme 里，必须重新取色；
            // 直接用外层的 colors 会拿到背景图模式的 ForcedDarkColors，下拉就变黑了
            val colors = QEdgeTheme.colors
            SwitchItemColdRain(
                title = "自动补齐完整接口",
                description = "保存时自动追加 chat/completions",
                checked = autoComplete,
                onCheckedChange = { autoComplete = it }
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = urlInput,
                onValueChange = { urlInput = it },
                singleLine = true,
                label = { Text("接口地址") }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                if (autoComplete) {
                    "保存时会补成 ${appendChatCompletions(urlInput.trim())}"
                } else {
                    "需兼容 OpenAI Chat Completions，默认 ${ColdRainAi.DEFAULT_API_URL}"
                },
                fontSize = 12.sp,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = keyInput,
                onValueChange = { keyInput = it },
                singleLine = true,
                label = { Text("API Key") }
            )
            Spacer(modifier = Modifier.height(12.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(modifier = Modifier.weight(1f)) {
                    OutlinedTextField(
                        value = modelInput,
                        onValueChange = { modelInput = it },
                        singleLine = true,
                        label = { Text("模型名称") },
                        modifier = Modifier.fillMaxWidth()
                    )
                    // 模型下拉：自己画 Surface，颜色跟主题走；固定宽高，列表长了内部滚动
                    if (showModelMenu && modelOptions.isNotEmpty()) {
                        val density = LocalDensity.current
                        Popup(
                            alignment = Alignment.TopStart,
                            offset = IntOffset(0, with(density) { 56.dp.roundToPx() }),
                            onDismissRequest = { showModelMenu = false },
                            properties = PopupProperties(focusable = true)
                        ) {
                            Surface(
                                color = colors.cardBackground,
                                shape = RoundedCornerShape(12.dp),
                                shadowElevation = 8.dp
                            ) {
                                LazyColumn(
                                    modifier = Modifier
                                        .width(220.dp)
                                        .heightIn(max = 240.dp)
                                ) {
                                    items(modelOptions) { id ->
                                        Text(
                                            id,
                                            fontSize = 13.sp,
                                            color = if (id == modelInput) AccentBlue
                                            else colors.textSecondary,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clickable {
                                                    modelInput = id
                                                    showModelMenu = false
                                                }
                                                .padding(horizontal = 16.dp, vertical = 10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
                TextButton(
                    enabled = !fetchingModels,
                    modifier = Modifier.width(76.dp),
                    onClick = {
                        fetchingModels = true
                        modelError = ""
                        scope.launch {
                            val (list, err) = fetchModelList(
                                urlInput.trim().ifEmpty { ColdRainAi.DEFAULT_API_URL },
                                keyInput.trim()
                            )
                            modelOptions = list
                            modelError = err
                            fetchingModels = false
                            if (list.isNotEmpty()) showModelMenu = true
                        }
                    }
                ) {
                    Text(
                        if (fetchingModels) "获取中..." else "获取列表",
                        fontSize = 13.sp,
                        color = if (fetchingModels) colors.textSecondary else AccentBlue
                    )
                }
            }
            // 一直保留这一行：首次获取成功后如果这行消失，弹窗会重新测量高度，
            // 视觉上就像整个弹窗闪了一下
            Text(
                when {
                    modelError.isNotEmpty() -> "获取失败：$modelError"
                    modelOptions.isNotEmpty() -> "共 ${modelOptions.size} 个模型，点上方列表选择"
                    else -> "可直接输入，或点“获取列表”自动读取，例如 deepseek-chat"
                },
                fontSize = 12.sp,
                maxLines = 1,
                color = if (modelError.isNotEmpty()) AccentRed else colors.textSecondary,
                modifier = Modifier.height(18.dp)
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(
                    enabled = !fetchingBalance,
                    onClick = {
                        fetchingBalance = true
                        balanceText = ""
                        scope.launch {
                            val (text, ok) = fetchBalance(
                                urlInput.trim().ifEmpty { ColdRainAi.DEFAULT_API_URL },
                                keyInput.trim()
                            )
                            balanceText = text
                            balanceFailed = !ok
                            fetchingBalance = false
                        }
                    }
                ) {
                    Text(
                        if (fetchingBalance) "查询中..." else "获取余额",
                        fontSize = 13.sp,
                        color = if (fetchingBalance) colors.textSecondary else AccentBlue
                    )
                }
            }
            if (balanceText.isNotEmpty()) {
                Text(
                    balanceText,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = if (balanceFailed) AccentRed else colors.textSecondary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 120.dp)
                        .verticalScroll(rememberScrollState())
                )
            }
        }
    }

    // 测试连通性：发一条用户自定义的消息，原样展示返回/报错，方便排查。
    // 这里是一次性测试：不带工具、不写会话记忆，关闭弹窗内容即丢
    if (showAiTestDialog) {
        var testInput by remember { mutableStateOf("你好") }
        var testSending by remember { mutableStateOf(false) }
        var testReply by remember { mutableStateOf("") }
        var testFailed by remember { mutableStateOf(false) }

        val sendTest: () -> Unit = {
            val prompt = testInput.trim()
            if (prompt.isNotEmpty() && !testSending) {
                testSending = true
                testReply = ""
                testFailed = false
                scope.launch {
                    val result = testAiChat(
                        aiApiUrl.trim(), aiApiKey.trim(), aiModel.trim(), prompt
                    )
                    testSending = false
                    testFailed = result.startsWith("失败")
                    testReply = result
                }
            }
        }

        ColdRainGlassDialog(
            title = "测试连通性",
            onDismiss = { showAiTestDialog = false },
            confirmText = "发送",
            dismissText = "关闭",
            confirmEnabled = !testSending && testInput.isNotBlank(),
            onConfirm = sendTest
        ) {
            val colors = QEdgeTheme.colors
            Text(
                "接口：${aiApiUrl.trim().ifEmpty { ColdRainAi.DEFAULT_API_URL }}\n" +
                    "模型：${aiModel.trim().ifEmpty { ColdRainAi.DEFAULT_MODEL }}\n" +
                    "测试请求不带任何工具调用，结果只显示在本弹窗，关闭即清空",
                fontSize = 11.sp,
                lineHeight = 16.sp,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedTextField(
                value = testInput,
                onValueChange = { testInput = it },
                label = { Text("要发送的内容") },
                maxLines = 4,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(modifier = Modifier.height(12.dp))
            if (testSending) {
                Text("请求中，等待接口返回…", fontSize = 12.sp, color = colors.textSecondary)
            } else if (testReply.isNotEmpty()) {
                Text("返回结果", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = colors.textPrimary)
                Spacer(modifier = Modifier.height(6.dp))
                SelectionContainer {
                    Text(
                        testReply,
                        fontSize = 12.sp,
                        lineHeight = 17.sp,
                        color = if (testFailed) AccentRed else colors.textPrimary
                    )
                }
            }
        }
    }

    if (showAiMcpDialog) {
        var masterEnabled by remember { mutableStateOf(mcpEnabled) }
        var serverList by remember { mutableStateOf(mcpServers) }
        var editIndex by remember { mutableStateOf(-1) }
        var formVisible by remember { mutableStateOf(false) }
        var nameInput by remember { mutableStateOf("") }
        var urlInput by remember { mutableStateOf("") }
        var tokenInput by remember { mutableStateOf("") }
        var permInput by remember { mutableStateOf(1) }
        var testing by remember { mutableStateOf(false) }
        var testText by remember { mutableStateOf("") }
        var probing by remember { mutableStateOf(false) }

        LaunchedEffect(Unit) {
            probing = true
            val saved = withContext(Dispatchers.IO) { McpClient.probeServers() }
            serverList = saved
            mcpServers = saved
            probing = false
        }

        // probe=false 时不重连探测（关掉服务、删除服务没必要再连一次）
        // 注意：这里只改弹窗内的 serverList，不碰页面上的 mcpServers；
        // 否则每次点开关都会连整页一起重组，弹窗玻璃底跟着重画，看起来就是闪一下
        fun persist(updated: List<McpClient.ServerConfig>, probe: Boolean = true) {
            serverList = updated
            if (!probe) {
                scope.launch(Dispatchers.IO) {
                    McpClient.saveServers(updated)
                    McpClient.resetStates()
                }
                return
            }
            probing = true
            scope.launch {
                val probed = withContext(Dispatchers.IO) {
                    McpClient.saveServers(updated)
                    McpClient.resetStates()
                    McpClient.probeServers()
                }
                serverList = probed
                probing = false
            }
        }

        fun openEditor(index: Int) {
            // 点的就是当前展开的那张卡，再点一次收起
            if (formVisible && editIndex == index) {
                formVisible = false
                editIndex = -1
                testText = ""
                return
            }
            val server = serverList.getOrNull(index) ?: return
            editIndex = index
            nameInput = server.name
            urlInput = server.url
            tokenInput = server.token
            permInput = server.minPerm
            testText = ""
            formVisible = true
        }

        ColdRainGlassDialog(
            title = "MCP 服务",
            // 关闭时才把结果同步给页面，避免开关每点一次整页重组
            onDismiss = {
                mcpServers = serverList
                showAiMcpDialog = false
            },
            onConfirm = {
                mcpServers = serverList
                showAiMcpDialog = false
            }
        ) {
            val colors = QEdgeTheme.colors
            SwitchItemColdRain(
                title = "启用 MCP",
                description = "总开关；每个服务下面还有自己的开关（仅主人/代管可用）",
                checked = masterEnabled,
                onCheckedChange = {
                    masterEnabled = it
                    mcpEnabled = it
                    ColdRainConfig.setBoolean(McpClient.CFG_ENABLED, it)
                    if (it) {
                        // 打开总开关时立刻探一遍，连不上的服务直接停用
                        probing = true
                        scope.launch {
                            val probed = withContext(Dispatchers.IO) { McpClient.probeServers() }
                            serverList = probed
                            mcpServers = probed
                            probing = false
                        }
                    }
                }
            )
            Spacer(modifier = Modifier.height(8.dp))

            // 固定高度占位：探测状态出现/消失时弹窗高度不变，避免整块玻璃跟着窗口重排闪一下
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(18.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (probing) {
                    Text("正在检测连接...", fontSize = 11.sp, color = colors.textSecondary)
                }
            }

            if (serverList.isEmpty()) {
                Text(
                    "还没有 MCP 服务，点下面的「新增 MCP」添加",
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }

            serverList.forEachIndexed { index, server ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { openEditor(index) }
                        .padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            server.name.ifEmpty { "MCP" },
                            fontSize = 14.sp,
                            color = colors.textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            "${mcpPermLabel(server.minPerm)} · ${server.url}",
                            fontSize = 11.sp,
                            color = colors.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (server.lastError.isNotEmpty()) {
                            Text(
                                (if (server.enabled) "上次错误：" else "已停用：") + server.lastError,
                                fontSize = 11.sp,
                                color = AccentRed,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    QEdgeSwitch(
                        checked = server.enabled,
                        onCheckedChange = { checked ->
                            // 换成新对象，Compose 才能看到变化（直接改字段列表还是同一个引用，不会重组）
                            val updated = serverList.toMutableList()
                            val replacement = McpClient.ServerConfig(
                                server.name, server.url, server.token, checked, server.minPerm
                            )
                            // 保留上次错误：开关本身不改变内容行数，弹窗高度就不会跳
                            replacement.lastError = server.lastError
                            updated[index] = replacement
                            persist(updated, probe = checked)
                        }
                    )
                    TextButton(
                        onClick = {
                            val updated = serverList.toMutableList()
                            updated.removeAt(index)
                            persist(updated, probe = false)
                            if (editIndex == index) {
                                formVisible = false
                                editIndex = -1
                            }
                        }
                    ) {
                        Text("删除", fontSize = 12.sp, color = AccentRed)
                    }
                }
            }

            TextButton(
                onClick = {
                    if (formVisible && editIndex < 0) {
                        formVisible = false
                        testText = ""
                    } else {
                        editIndex = -1
                        nameInput = ""
                        urlInput = ""
                        tokenInput = ""
                        permInput = 1
                        testText = ""
                        formVisible = true
                    }
                }
            ) {
                Text("+ 新增 MCP", fontSize = 13.sp, color = AccentBlue)
            }

            if (formVisible) {
                Text(
                    if (editIndex >= 0) "编辑服务" else "新增服务",
                    fontSize = 13.sp,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = nameInput,
                    onValueChange = { nameInput = it },
                    singleLine = true,
                    label = { Text("服务名（英文，用于工具前缀）") }
                )
                Spacer(modifier = Modifier.height(8.dp))
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    singleLine = true,
                    label = { Text("MCP 地址") }
                )
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    "填 Streamable HTTP 地址，例如 http://127.0.0.1:8080/mcp；" +
                    "MT管理器里打开 MCP 服务后，把它显示的地址原样粘进来",
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(12.dp))
                OutlinedTextField(
                    value = tokenInput,
                    onValueChange = { tokenInput = it },
                    singleLine = true,
                    label = { Text("Token（可选）") }
                )
                Spacer(modifier = Modifier.height(10.dp))
                Text(
                    "最低使用权限：低于这个身份的人看不到也用不了这组工具",
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
                Spacer(modifier = Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(
                        0 to "普通群友",
                        1 to "本群代管",
                        2 to "全局代管"
                    ).forEach { (value, label) ->
                        val active = permInput == value
                        Text(
                            label,
                            fontSize = 12.sp,
                            color = if (active) colors.textPrimary else colors.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) AccentBlue.copy(alpha = 0.16f) else colors.cardBackground)
                                .clickable { permInput = value }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End
                ) {
                    TextButton(
                        enabled = !testing,
                        onClick = {
                            testing = true
                            testText = ""
                            scope.launch {
                                val text = withContext(Dispatchers.IO) {
                                    McpClient.testConnection(
                                        nameInput.trim().ifEmpty { McpClient.DEFAULT_NAME },
                                        urlInput.trim(),
                                        tokenInput.trim()
                                    )
                                }
                                testText = text
                                testing = false
                            }
                        }
                    ) {
                        Text(
                            if (testing) "连接中..." else "测试连接",
                            fontSize = 12.sp,
                            color = if (testing) colors.textSecondary else AccentBlue
                        )
                    }
                    TextButton(
                        onClick = {
                            formVisible = false
                            editIndex = -1
                            testText = ""
                        }
                    ) {
                        Text("取消", fontSize = 12.sp, color = colors.textSecondary)
                    }
                    TextButton(
                        onClick = {
                            val name = nameInput.trim().ifEmpty { McpClient.DEFAULT_NAME }
                            val url = urlInput.trim()
                            if (url.isEmpty()) {
                                testText = "地址不能为空"
                                return@TextButton
                            }
                            val duplicate = serverList.withIndex().any { (i, s) ->
                                i != editIndex && s.name.equals(name, ignoreCase = true)
                            }
                            if (duplicate) {
                                testText = "服务名重复了，换一个"
                                return@TextButton
                            }
                            val updated = serverList.toMutableList()
                            if (editIndex in updated.indices) {
                                updated[editIndex] = McpClient.ServerConfig(
                                    name, url, tokenInput.trim(), updated[editIndex].enabled, permInput
                                )
                            } else {
                                updated.add(
                                    McpClient.ServerConfig(name, url, tokenInput.trim(), true, permInput)
                                )
                            }
                            persist(updated)
                            formVisible = false
                            editIndex = -1
                            testText = ""
                        }
                    ) {
                        Text(
                            if (editIndex >= 0) "保存修改" else "添加",
                            fontSize = 12.sp,
                            color = AccentBlue
                        )
                    }
                }
                if (testText.isNotEmpty()) {
                    Text(
                        testText,
                        fontSize = 12.sp,
                        lineHeight = 16.sp,
                        color = if (testText.startsWith("连接成功")) colors.textSecondary else AccentRed,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 160.dp)
                            .verticalScroll(rememberScrollState())
                    )
                }
            }
        }
    }

    if (showFwdMcpDialog) {
        var enabledInput by remember { mutableStateOf(fwdMcpEnabled) }
        var portInput by remember { mutableStateOf(fwdMcpPort.toString()) }
        var tokenInput by remember { mutableStateOf(McpServer.configuredToken()) }
        var notifyInput by remember { mutableStateOf(McpWindow.isNotifyEnabled()) }
        var windowInput by remember { mutableStateOf(McpWindow.isWindowEnabled()) }
        var errorText by remember { mutableStateOf("") }
        var iconPath by remember { mutableStateOf(McpWindow.configuredIconPath()) }
        var cropSource by remember { mutableStateOf<Bitmap?>(null) }
        val hostContext = LocalContext.current
        val launchIconPicker = me.lengyu.qedge.ui.pages.rememberSystemFilePicker("image/*") { uri ->
            scope.launch {
                val bitmap = withContext(Dispatchers.IO) { decodePickedImage(hostContext, uri) }
                if (bitmap == null) {
                    Toasts.toast("读取图片失败")
                    return@launch
                }
                if (abs(bitmap.width - bitmap.height) <= 1) {
                    val saved = withContext(Dispatchers.IO) { saveBallIcon(squareScale(bitmap, 256)) }
                    if (saved != null) {
                        iconPath = saved
                        Toasts.toast("图标已设置")
                    } else {
                        Toasts.toast("保存图标失败")
                    }
                } else {
                    cropSource = bitmap
                }
            }
        }

        ColdRainGlassDialog(
            title = "正向 MCP 服务",
            liquidGlass = true,
            onDismiss = { showFwdMcpDialog = false },
            confirmText = "保存",
            onConfirm = {
                val port = portInput.trim().toIntOrNull()
                if (port == null || port < 1024 || port > 65535) {
                    errorText = "端口要填 1024-65535 之间的数字"
                } else {
                    val token = tokenInput.trim()
                    val icon = iconPath
                    fwdMcpEnabled = enabledInput
                    fwdMcpPort = port
                    showFwdMcpDialog = false
                    // 配置是整份 JSON 落盘，多次写会阻塞主线程，统一放到 IO 里做
                    scope.launch {
                        withContext(Dispatchers.IO) {
                            ColdRainConfig.setBoolean(McpServer.CFG_ENABLED, enabledInput)
                            ColdRainConfig.setInt(McpServer.CFG_PORT, port)
                            ColdRainConfig.setString(McpServer.CFG_TOKEN, token)
                            ColdRainConfig.setBoolean(McpWindow.CFG_NOTIFY, notifyInput)
                            ColdRainConfig.setBoolean(McpWindow.CFG_WINDOW, windowInput)
                            // 保活页的「悬浮球保活」是同一个开关，一起写，两处界面才同步
                            KeepAliveHook.setBallEnabled(windowInput)
                            ColdRainConfig.setString(McpWindow.CFG_ICON, icon)
                            McpServer.getInstance().sync()
                        }
                    }
                    if (windowInput && Build.VERSION.SDK_INT >= Build.VERSION_CODES.M &&
                        !Settings.canDrawOverlays(hostContext)
                    ) {
                        Toasts.toast("给 QQ 开启「显示在其他应用上层」后悬浮窗才会出现")
                        try {
                            hostContext.startActivity(
                                Intent(
                                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                                    Uri.parse("package:${hostContext.packageName}")
                                ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Throwable) {
                        }
                    }
                }
            }
        ) {
            val colors = QEdgeTheme.colors
            SwitchItemColdRain(
                title = "启用正向 MCP",
                description = "模块自己监听一个端口，把大肥鱼的工具接口暴露给外部应用；外部调用按主人身份执行",
                checked = enabledInput,
                onCheckedChange = { enabledInput = it }
            )
            SwitchItemColdRain(
                title = "常驻通知保活",
                description = "MCP 运行时常驻一条低优先级通知，被 QQ 清掉会自动补上",
                checked = notifyInput,
                onCheckedChange = { notifyInput = it }
            )
            SwitchItemColdRain(
                title = "悬浮窗",
                description = "把 MCP 悬浮球挂到屏幕上，切到别的应用也在；松手 3 秒自动贴边成小半圆，点一下弹出。和保活页的「悬浮球保活」是同一个开关",
                checked = windowInput,
                onCheckedChange = { windowInput = it }
            )
            Spacer(modifier = Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clip(CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    val customPreview = remember(iconPath) {
                        if (iconPath.isEmpty()) null
                        else runCatching { BitmapFactory.decodeFile(iconPath) }.getOrNull()
                    }
                    if (customPreview != null) {
                        Image(
                            customPreview.asImageBitmap(),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    } else {
                        Image(
                            painterResource(R.drawable.deepsleep),
                            contentDescription = null,
                            modifier = Modifier.fillMaxSize(),
                            contentScale = ContentScale.Crop
                        )
                    }
                }
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        "悬浮球图标",
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Medium,
                        color = colors.textPrimary
                    )
                    Text(
                        if (iconPath.isEmpty()) "默认图标" else "自定义图标",
                        fontSize = 12.sp,
                        color = colors.textSecondary
                    )
                }
                TextButton(
                    onClick = { launchIconPicker() }
                ) {
                    Text("选择", fontSize = 13.sp, color = AccentBlue)
                }
                if (iconPath.isNotEmpty()) {
                    TextButton(onClick = { iconPath = "" }) {
                        Text("恢复默认", fontSize = 13.sp, color = colors.textSecondary)
                    }
                }
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = portInput,
                onValueChange = {
                    portInput = it.filter { c -> c.isDigit() }.take(5)
                    errorText = ""
                },
                singleLine = true,
                label = { Text("端口（1024-65535）") }
            )
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedTextField(
                value = tokenInput,
                onValueChange = {
                    tokenInput = it
                    errorText = ""
                },
                singleLine = true,
                label = { Text("Token（可选，留空不鉴权）") }
            )
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                "外部 AI 里新增 Streamable HTTP MCP，地址填（点一下复制）：",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
            val previewPort = portInput.toIntOrNull() ?: McpServer.DEFAULT_PORT
            val urls = remember(previewPort) { McpServer.addresses(previewPort) }
            val clipboard = LocalContext.current.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            urls.forEach { url ->
                Text(
                    url,
                    fontSize = 12.sp,
                    lineHeight = 16.sp,
                    color = colors.textPrimary,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            clipboard.setPrimaryClip(ClipData.newPlainText("MCP 地址", url))
                            Toasts.toast("已复制：$url")
                        }
                        .padding(vertical = 6.dp, horizontal = 4.dp)
                )
            }
            Spacer(modifier = Modifier.height(6.dp))
            Text(
                "手机上的应用用 127.0.0.1 那条；电脑或别的设备连手机用局域网那条。" +
                "填了 Token 时，请求头要带 Authorization: Bearer <Token>。",
                fontSize = 12.sp,
                lineHeight = 16.sp,
                color = colors.textSecondary
            )
            if (errorText.isNotEmpty()) {
                Spacer(modifier = Modifier.height(6.dp))
                Text(errorText, fontSize = 12.sp, color = AccentRed)
            }
        }

        val source = cropSource
        if (source != null) {
            BallCropDialog(
                source = source,
                onDismiss = { cropSource = null },
                onConfirm = { cropped ->
                    scope.launch {
                        val saved = withContext(Dispatchers.IO) { saveBallIcon(cropped) }
                        cropSource = null
                        if (saved != null) {
                            iconPath = saved
                            Toasts.toast("图标已设置")
                        } else {
                            Toasts.toast("保存图标失败")
                        }
                    }
                }
            )
        }
    }

    if (showAiToolLogDialog) {
        var logFiles by remember { mutableStateOf(emptyList<String>()) }
        var logSelected by remember { mutableStateOf("") }
        var logContent by remember { mutableStateOf("") }
        var logDirPath by remember { mutableStateOf("") }
        var reloadTick by remember { mutableStateOf(0) }

        LaunchedEffect(reloadTick) {
            val loaded = withContext(Dispatchers.IO) {
                val files = ToolLog.listFiles().toList()
                val pick = if (logSelected.isNotEmpty() && files.contains(logSelected)) {
                    logSelected
                } else {
                    files.firstOrNull().orEmpty()
                }
                Triple(files, pick, if (pick.isEmpty()) "" else ToolLog.read(pick))
            }
            logFiles = loaded.first
            logSelected = loaded.second
            logContent = loaded.third
            logDirPath = withContext(Dispatchers.IO) { ToolLog.dirPath() }
        }

        ColdRainGlassDialog(
            title = "工具调用日志",
            onDismiss = { showAiToolLogDialog = false },
            confirmText = "清空日志",
            dismissText = "关闭",
            confirmEnabled = logFiles.isNotEmpty(),
            onConfirm = {
                scope.launch {
                    val count = withContext(Dispatchers.IO) { ToolLog.clear() }
                    Toasts.toast("已清空 $count 个日志")
                    logSelected = ""
                    reloadTick++
                }
            }
        ) {
            val colors = QEdgeTheme.colors
            if (logDirPath.isNotEmpty()) {
                Text(logDirPath, fontSize = 11.sp, color = colors.textSecondary, maxLines = 2)
                Spacer(modifier = Modifier.height(8.dp))
            }
            if (logFiles.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    logFiles.forEach { name ->
                        val active = name == logSelected
                        Text(
                            name.removeSuffix(".log"),
                            fontSize = 12.sp,
                            color = if (active) colors.textPrimary else colors.textSecondary,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (active) AccentBlue.copy(alpha = 0.16f) else colors.cardBackground)
                                .clickable {
                                    scope.launch {
                                        logSelected = name
                                        logContent = withContext(Dispatchers.IO) { ToolLog.read(name) }
                                    }
                                }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(10.dp))
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 300.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    if (logContent.isEmpty()) "暂无工具调用日志" else logContent,
                    fontSize = 11.sp,
                    lineHeight = 15.sp,
                    fontFamily = FontFamily.Monospace,
                    color = colors.textSecondary
                )
            }
        }
    }

    if (showAiClearDialog) {
        ColdRainGlassDialog(
            title = "清理所有历史对话",
            onDismiss = { showAiClearDialog = false },
            confirmText = "清空",
            onConfirm = {
                val count = ColdRainAi.getInstance().clearAllHistory()
                Toasts.toast("已清空 $count 个会话")
                showAiClearDialog = false
            }
        ) {
            val colors = QEdgeTheme.colors
            Text(
                "将清空全部群聊与私聊的对话记录，操作不可恢复。",
                fontSize = 14.sp,
                color = colors.textPrimary
            )
        }
    }
}

/** 思考强度三档（对应 low / high / max） */
private val THINKING_EFFORTS = listOf("low", "high", "max")
private val THINKING_LABELS = listOf("低", "高", "最高")

// 弹窗内的强度条：容器色同时被库拿去当「选中滑块」的底色，
// 而滑块是画在文字上层的，alpha 高了会把选中的蓝字糊成白色。
// 所以这里必须保持低透明（真玻璃），不要跟弹窗面板一样厚。
private val THINKING_BAR_CONTAINER_LIGHT = 0x40FFFFFF.toInt()
private val THINKING_BAR_CONTAINER_DARK = 0x40141416.toInt()
private val THINKING_BAR_ACCENT_LIGHT = 0xFF007AFF.toInt()
private val THINKING_BAR_ACCENT_DARK = 0xFF0091FF.toInt()
private val THINKING_BAR_CONTENT_LIGHT = 0xFF1D1D1F.toInt()
private val THINKING_BAR_CONTENT_DARK = 0xFFF5F5F7.toInt()

/** 与 GlassBackdropHost.applyTheme 一致：容器色、强调色、正文色，顺序不变。 */
private fun applyThinkingTheme(tabs: LiquidBottomTabs, dark: Boolean) {
    tabs.setContainerColor(if (dark) THINKING_BAR_CONTAINER_DARK else THINKING_BAR_CONTAINER_LIGHT)
    tabs.setAccentColor(if (dark) THINKING_BAR_ACCENT_DARK else THINKING_BAR_ACCENT_LIGHT)
    tabs.setContentColor(if (dark) THINKING_BAR_CONTENT_DARK else THINKING_BAR_CONTENT_LIGHT)
}

/** 与 GlassBackdropHost.applyTabColors 一致：选中项用强调色，其余用正文色。 */
private fun applyThinkingTabColors(tabs: LiquidBottomTabs, dark: Boolean) {
    val accent = if (dark) THINKING_BAR_ACCENT_DARK else THINKING_BAR_ACCENT_LIGHT
    val content = if (dark) THINKING_BAR_CONTENT_DARK else THINKING_BAR_CONTENT_LIGHT
    val selected = tabs.selectedIndex
    for (i in 0 until tabs.tabCount) {
        tabs.getTabAt(i)?.setGeneratedContentColor(if (i == selected) accent else content)
    }
    tabs.refreshCaptureTabs()
}

/** 关闭思考时整条置灰且不可点、不可拖。 */
private fun applyThinkingEnabled(tabs: LiquidBottomTabs, enabled: Boolean) {
    tabs.isEnabled = enabled
    for (i in 0 until tabs.tabCount) {
        tabs.getTabAt(i)?.isEnabled = enabled
    }
}

/**
 * 弹窗里的思考强度条：直接用模块底栏同款 LiquidBottomTabs，
 * 弹簧跟手、松手回弹、按压光斑全部由库提供，这里不改任何参数。
 *
 * 弹窗是独立窗口：显式把宿主 Activity 窗口的录制结果给它当背景，
 * 玻璃里是背后真实页面的虚化，同时不会与录制树形成 RenderNode 环。
 */
@Composable
private fun ThinkingEffortBar(
    selectedIndex: Int,
    enabled: Boolean,
    dark: Boolean,
    onSelect: (Int) -> Unit
) {
    val context = LocalContext.current
    val hostDecor = remember(context) { context.findHostActivity()?.window?.decorView }
    val currentDark = rememberUpdatedState(dark)
    val currentSelected = rememberUpdatedState(selectedIndex)
    val currentEnabled = rememberUpdatedState(enabled)
    val currentOnSelect = rememberUpdatedState(onSelect)

    AndroidView(
        modifier = Modifier
            .fillMaxWidth()
            .height(48.dp)
            .alpha(if (enabled) 1f else 0.45f),
        factory = { ctx ->
            LiquidBottomTabs(ctx).apply {
                setAdaptiveContentColorEnabled(false)
                // 弹窗里按底栏 0.75 比例缩小
                setBarHeightDp(48f, 42f)
                THINKING_LABELS.forEach { label ->
                    val tab = LiquidBottomTab(ctx)
                    tab.setText(label)
                    tab.setTextSizeSp(11f)
                    addTab(tab)
                }
                setOnTabSelectedListener { view, index ->
                    applyThinkingTabColors(view, currentDark.value)
                    currentOnSelect.value(index)
                }
                addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(v: View) {
                        applyThinkingTabColors(v as LiquidBottomTabs, currentDark.value)
                    }

                    override fun onViewDetachedFromWindow(v: View) {
                    }
                })
                applyThinkingTheme(this, currentDark.value)
                if (hostDecor != null) setBackdrop(ActivityBackdropManager.getBackdrop(hostDecor))
                setSelectedIndex(currentSelected.value, false)
                applyThinkingTabColors(this, currentDark.value)
                applyThinkingEnabled(this, currentEnabled.value)
            }
        },
        update = { tabs ->
            applyThinkingTheme(tabs, dark)
            applyThinkingTabColors(tabs, dark)
            if (tabs.selectedIndex != selectedIndex) {
                tabs.setSelectedIndex(selectedIndex, true)
                applyThinkingTabColors(tabs, dark)
            }
            applyThinkingEnabled(tabs, enabled)
        }
    )
}

private fun thinkingEffortIndex(effort: String): Int = when (effort) {
    "low" -> 0
    "max" -> 2
    else -> 1
}

/** 弹窗是独立窗口，玻璃要采样宿主 Activity 窗口的录制结果，先顺着 Context 找到 Activity */
private fun Context.findHostActivity(): Activity? {
    var ctx: Context? = this
    while (ctx is ContextWrapper) {
        if (ctx is Activity) return ctx
        ctx = ctx.baseContext
    }
    return null
}

/**
 * 连通性测试：把用户输入的文本直接发给模型，原样带回结果。
 *
 * 不带工具、不写会话记忆，只用于排查配置问题，所以失败信息尽量给全：
 * HTTP 状态码 + 接口原始返回体，模型正常返回则给出正文。
 */
private suspend fun testAiChat(url: String, key: String, model: String, prompt: String): String =
    withContext(Dispatchers.IO) {
        if (url.isEmpty()) return@withContext "失败：API 地址为空"
        if (key.isEmpty()) return@withContext "失败：API Key 未填写"
        val startedAt = System.currentTimeMillis()
        try {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 15000
                conn.readTimeout = 120000
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Authorization", "Bearer $key")
                val body = JSONObject().apply {
                    put("model", model.ifEmpty { ColdRainAi.DEFAULT_MODEL })
                    put("messages", JSONArray().put(JSONObject().apply {
                        put("role", "user")
                        put("content", prompt)
                    }))
                    put("stream", false)
                }.toString()
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                val cost = System.currentTimeMillis() - startedAt
                if (code !in 200..299) {
                    return@withContext "失败：HTTP $code（${cost}ms）\n" +
                        clipForDialog(text.ifEmpty { "(接口没有返回内容)" })
                }
                // 正常返回优先给正文；解析不出 content 就整段原始响应，方便排查兼容性问题
                val content = try {
                    JSONObject(text).optJSONArray("choices")
                        ?.optJSONObject(0)
                        ?.optJSONObject("message")
                        ?.optString("content")
                        .orEmpty()
                } catch (_: Throwable) {
                    ""
                }
                if (content.isNotBlank()) {
                    "HTTP $code（${cost}ms）\n$content"
                } else {
                    "HTTP $code（${cost}ms），没有解析到 content，以下是接口原始返回：\n" +
                        clipForDialog(text.ifEmpty { "(空响应)" })
                }
            } finally {
                conn.disconnect()
            }
        } catch (e: Throwable) {
            "失败：" + (e.message ?: e.javaClass.simpleName)
        }
    }

/** 弹窗里贴原始报文时截断，避免异常返回撑爆界面 */
private fun clipForDialog(text: String, max: Int = 4000): String =
    if (text.length <= max) text else text.take(max) + "\n…（已截断，共 ${text.length} 字符）"

/** 取模型列表用的地址：去掉末尾的 /chat/completions，换成 /models */
private fun modelsEndpoint(url: String): String {
    val base = url.trim().trimEnd('/')
    val root = if (base.endsWith("/chat/completions")) {
        base.removeSuffix("/chat/completions")
    } else {
        base
    }
    return "$root/models"
}

/**
 * 预热到 API 的 TCP/TLS 连接。
 *
 * DNS 常返回多个 IP，若第一个 IP 不可达，HttpURLConnection 会一直等到 connectTimeout 才换下一个，
 * 表现出来就是「点了按钮过了很久才看到请求」。提前在后台探一次，把可用连接留在连接池里。
 */
private suspend fun warmUpApiConnection(url: String) = withContext(Dispatchers.IO) {
    try {
        val endpoint = modelsEndpoint(url)
        val conn = URL(endpoint).openConnection() as HttpURLConnection
        conn.requestMethod = "GET"
        conn.connectTimeout = 4000
        conn.readTimeout = 4000
        try {
            conn.inputStream?.close()
        } catch (_: Throwable) {
            try { conn.errorStream?.close() } catch (_: Throwable) {}
        }
        // 不能 disconnect：会把刚建好的连接一起关掉
    } catch (_: Throwable) {
    }
}

/** GET /models 读取可用模型，返回 (模型列表, 错误信息) */
private suspend fun fetchModelList(url: String, key: String): Pair<List<String>, String> =
    withContext(Dispatchers.IO) {
        if (key.isEmpty()) return@withContext Pair(emptyList(), "API Key 未填写")
        try {
            val endpoint = modelsEndpoint(url)
            val conn = URL(endpoint).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = "GET"
                conn.connectTimeout = 6000
                conn.readTimeout = 30000
                conn.setRequestProperty("Authorization", "Bearer $key")
                val code = conn.responseCode
                val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                    ?.bufferedReader()?.use { it.readText() }.orEmpty()
                if (code !in 200..299) {
                    return@withContext Pair(
                        emptyList(),
                        "HTTP $code " + text.replace("\n", " ").take(80)
                    )
                }
                val data = JSONObject(text).optJSONArray("data") ?: JSONArray()
                val ids = mutableListOf<String>()
                for (i in 0 until data.length()) {
                    val id = data.optJSONObject(i)?.optString("id").orEmpty()
                    if (id.isNotEmpty()) ids.add(id)
                }
                if (ids.isEmpty()) Pair(emptyList(), "未返回模型列表") else Pair(ids, "")
            } finally {
                conn.disconnect()
            }
        } catch (e: Throwable) {
            Pair(emptyList(), e.message ?: e.javaClass.simpleName)
        }
    }

/** 余额接口候选：各家路径不一样，按常见顺序试，第一个正常返回 JSON 的就停 */
private fun balanceEndpoints(url: String): List<String> {
    val base = url.trim().trimEnd('/')
    val root = if (base.endsWith("/chat/completions")) base.removeSuffix("/chat/completions") else base
    val noV1 = if (root.endsWith("/v1")) root.removeSuffix("/v1") else root
    val out = linkedSetOf<String>()
    out.add("$root/user/balance")                    // DeepSeek
    out.add("$noV1/user/balance")
    out.add("$root/users/me/balance")                // Moonshot
    out.add("$root/account/balance")
    out.add("$root/dashboard/billing/credit_grants") // OpenAI 旧接口
    return out.toList()
}

/** 查余额，返回（展示文本, 是否成功）；结构认不出来就原样返回响应内容 */
private suspend fun fetchBalance(url: String, key: String): Pair<String, Boolean> =
    withContext(Dispatchers.IO) {
        if (key.isEmpty()) return@withContext Pair("API Key 未填写", false)
        var lastError = ""
        for (endpoint in balanceEndpoints(url)) {
            try {
                val conn = URL(endpoint).openConnection() as HttpURLConnection
                try {
                    conn.requestMethod = "GET"
                    conn.connectTimeout = 3000
                    conn.readTimeout = 10000
                    conn.setRequestProperty("Authorization", "Bearer $key")
                    val code = conn.responseCode
                    val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                        ?.bufferedReader()?.use { it.readText() }.orEmpty()
                    if (code in 200..299) {
                        val trimmed = text.trimStart()
                        if (trimmed.startsWith("{") || trimmed.startsWith("[")) {
                            return@withContext Pair(formatBalance(text), true)
                        }
                        // 200 但返回 HTML，多半是这个服务商没有该路径，继续试下一个
                        lastError = "HTTP $code 返回的不是 JSON"
                        continue
                    }
                    if (code == 401 || code == 403) {
                        return@withContext Pair("认证失败（HTTP $code）：" + text.take(160), false)
                    }
                    lastError = "HTTP $code " + text.replace("\n", " ").take(80)
                } finally {
                    conn.disconnect()
                }
            } catch (e: Throwable) {
                lastError = e.message ?: e.javaClass.simpleName
            }
        }
        Pair(lastError.ifEmpty { "未找到可用的余额接口" }, false)
    }

/** 兼容 DeepSeek / Moonshot / 中转站的常见余额结构；全都不认识就返回原始响应 */
private fun formatBalance(raw: String): String {
    val json = try {
        JSONObject(raw)
    } catch (e: Throwable) {
        return raw
    }
    // DeepSeek: balance_infos[]
    json.optJSONArray("balance_infos")?.let { infos ->
        val parts = mutableListOf<String>()
        for (i in 0 until infos.length()) {
            val item = infos.optJSONObject(i) ?: continue
            val total = item.optString("total_balance").ifEmpty { item.optString("balance") }
            if (total.isNotEmpty()) parts.add("$total ${item.optString("currency")}".trim())
        }
        if (parts.isNotEmpty()) return "余额：" + parts.joinToString(" / ")
    }
    // 通用：顶层或 data 里带 balance 的数值字段
    val holder = json.optJSONObject("data") ?: json
    val parts = mutableListOf<String>()
    val keys = holder.keys()
    while (keys.hasNext()) {
        val name = keys.next()
        val value = holder.opt(name)
        if ((value is Number || value is String) && name.contains("balance", true)) {
            parts.add("$name=$value")
        }
    }
    if (parts.isNotEmpty()) return "余额：" + parts.joinToString("，")
    // OpenAI 旧接口：总额度 / 已用 / 剩余
    val available = json.optDouble("total_available", Double.NaN)
    if (!available.isNaN()) {
        return "余额：$available（总额度 ${json.optDouble("total_granted", 0.0)}，" +
                "已用 ${json.optDouble("total_used", 0.0)}）"
    }
    return raw
}

/** 开启「自动补齐」时把地址补成 .../chat/completions，只有末尾不是该结尾才追加 */
private fun appendChatCompletions(url: String): String {
    val base = url.trim().trimEnd('/')
    if (base.isEmpty() || base.endsWith("/chat/completions")) return base
    return "$base/chat/completions"
}

/** MCP 服务最低权限的中文名，0=普通群友，1=本群代管，2=主人/全局代管 */
private fun mcpPermLabel(perm: Int): String = when {
    perm >= 2 -> "主人/全局代管"
    perm == 1 -> "本群代管"
    else -> "普通群友"
}

@Composable
private fun ColdRainGlassDialog(
    title: String,
    onDismiss: () -> Unit,
    confirmText: String = "确定",
    dismissText: String = "取消",
    confirmEnabled: Boolean = true,
    liquidGlass: Boolean = false,
    /** 底部按钮区；纯即时保存的弹窗可以关掉 */
    showFooter: Boolean = true,
    /** 标题行左侧的按钮（例如子页面的返回键，在滑动区域外） */
    headerLeading: (@Composable () -> Unit)? = null,
    /** 标题行右侧的按钮（在滑动区域外） */
    headerAction: (@Composable () -> Unit)? = null,
    /** 滑动区域上方的固定内容（例如添加输入框） */
    topContent: (@Composable () -> Unit)? = null,
    /** 外部托管滚动状态：弹窗内换页时用来记住各页的滚动位置 */
    contentScrollState: ScrollState? = null,
    onConfirm: () -> Unit,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(22.dp)
    val defaultScrollState = rememberScrollState()
    // 固定高度 + 内部滑动：弹窗窗口尺寸不随内容增减变化，避免每次操作整块玻璃重排闪一下
    val screenHeight = LocalConfiguration.current.screenHeightDp.dp
    val dialogHeight = (screenHeight * 0.62f).coerceIn(280.dp, 480.dp)
    GlassDialog(onDismissRequest = onDismiss) {
        // Dialog 默认会给背后整页压一层暗色遮罩，这里把遮罩降到玻璃弹窗需要的亮度
        // 背景图模式会把整页配色强制成暗色，弹窗继承过来就是一片纯黑；
        // 这里按主题原始亮暗重新提供一套配色，和页面其它弹窗保持一致。
        QEdgeTheme(darkTheme = resolveDarkTheme()) {
            val colors = QEdgeTheme.colors
            val dark = colors.isDark
            val context = LocalContext.current
            // 弹窗是单独窗口，若让玻璃在弹窗窗口内自动录制，只会采到弹窗自己（自己的文字会被再模糊一遍）；
            // 直接借用宿主 Activity 窗口的共享录制结果，玻璃里才是背后真实页面的虚化。
            val hostDecor = remember(context) { context.findHostActivity()?.window?.decorView }
            val useLiquid = liquidGlass && hostDecor != null
            Box(
                modifier = Modifier
                    .fillMaxWidth(0.92f)
                    .height(dialogHeight)
                    .then(if (useLiquid) Modifier else Modifier.glassDialogSurface(shape))
            ) {
                if (useLiquid) {
                    val surfaceColor = if (dark) 0xA6141416.toInt() else 0xB3FFFFFF.toInt()
                    AndroidView(
                        modifier = Modifier.matchParentSize(),
                        factory = { ctx ->
                            val density = ctx.resources.displayMetrics.density
                            LiquidGlassView(ctx).apply {
                                setCornerRadiusDp(22f)
                                setEffects(LiquidGlassView.Effects { scope ->
                                    scope.vibrancy()
                                    scope.blur(8f * density)
                                    scope.lens(24f * density, 20f * density)
                                })
                                setSurfaceColor(surfaceColor)
                                setHighlight(Highlight.DEFAULT)
                                setShadow(Shadow.DEFAULT)
                                setBackdrop(ActivityBackdropManager.getBackdrop(hostDecor))
                            }
                        },
                        update = { view ->
                            view.setSurfaceColor(surfaceColor)
                            if (view.getBackdrop() == null) {
                                view.setBackdrop(ActivityBackdropManager.getBackdrop(hostDecor))
                            }
                        }
                    )
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 20.dp, vertical = 18.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        headerLeading?.invoke()
                        Text(
                            title,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = colors.textPrimary,
                            modifier = Modifier.weight(1f)
                        )
                        headerAction?.invoke()
                    }
                    Spacer(modifier = Modifier.height(12.dp))
                    topContent?.invoke()
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .verticalScroll(contentScrollState ?: defaultScrollState)
                    ) {
                        content()
                    }
                    if (showFooter) {
                        Spacer(modifier = Modifier.height(16.dp))
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.End,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            TextButton(onClick = onDismiss) {
                                Text(dismissText, color = colors.textSecondary)
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            TextButton(onClick = onConfirm, enabled = confirmEnabled) {
                                Text(confirmText, color = if (confirmEnabled) AccentBlue else colors.textSecondary)
                            }
                        }
                    }
                }
            }
        }
    }
}

/** 逗号/顿号/分号/空白分隔的代管号串 */
private fun parseAdminList(raw: String): List<String> =
    raw.split(Regex("[,，、;；\\s]+"))
        .map { it.trim() }
        .filter { it.matches(Regex("\\d{5,11}")) }
        .distinct()

private val adminAvatarCache = HashMap<String, ImageBitmap>()
private val adminNickCache = HashMap<String, String>()

/** 代管列表行：头像 + 昵称 + 右侧红色删除 */
@Composable
private fun GlobalAdminRow(uin: String, onDelete: () -> Unit) {
    val colors = QEdgeTheme.colors
    val nick = rememberAdminNick(uin)
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(
                if (colors.isDark) Color.White.copy(alpha = 0.08f)
                else Color.Black.copy(alpha = 0.04f)
            )
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        AdminAvatar(uin)
        Spacer(modifier = Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                nick,
                fontSize = 14.sp,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(uin, fontSize = 11.sp, color = colors.textSecondary)
        }
        TextButton(onClick = onDelete) {
            Text("删除", color = AccentRed)
        }
    }
}

@Composable
private fun AdminAvatar(uin: String) {
    val cached = synchronized(adminAvatarCache) { adminAvatarCache[uin] }
    val bitmap by produceState(initialValue = cached, uin) {
        if (value != null) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL("https://q2.qlogo.cn/headimg_dl?dst_uin=$uin&spec=640").openConnection()
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                BitmapFactory.decodeStream(connection.getInputStream())?.asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) {
            synchronized(adminAvatarCache) { adminAvatarCache[uin] = loaded }
            value = loaded
        }
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(CircleShape)
            .background(Color.White.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(uin.take(2), fontSize = 12.sp, color = Color.White)
        }
    }
}

/** 代管人数小胶囊：非 0 高亮，0 显示「无」 */
@Composable
private fun AdminCountBadge(count: Int) {
    val colors = QEdgeTheme.colors
    val tint = if (count > 0) AccentBlue else colors.textSecondary
    Text(
        text = if (count > 0) "$count 人" else "无",
        fontSize = 10.sp,
        color = tint,
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(tint.copy(alpha = 0.14f))
            .padding(horizontal = 6.dp, vertical = 2.dp)
    )
}

/** 群头像：https://p.qlogo.cn/gh/群号/群号/640 */
private val groupAvatarCache = HashMap<String, ImageBitmap>()

@Composable
private fun GroupAvatar(groupUin: String) {
    val cached = synchronized(groupAvatarCache) { groupAvatarCache[groupUin] }
    val bitmap by produceState(initialValue = cached, groupUin) {
        if (value != null) return@produceState
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val url = "https://p.qlogo.cn/gh/$groupUin/$groupUin/640"
                val connection = URL(url).openConnection()
                connection.connectTimeout = 8000
                connection.readTimeout = 8000
                BitmapFactory.decodeStream(connection.getInputStream())?.asImageBitmap()
            }.getOrNull()
        }
        if (loaded != null) {
            synchronized(groupAvatarCache) { groupAvatarCache[groupUin] = loaded }
            value = loaded
        }
    }
    Box(
        modifier = Modifier
            .size(40.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.White.copy(alpha = 0.12f)),
        contentAlignment = Alignment.Center
    ) {
        val image = bitmap
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text("群", fontSize = 12.sp, color = Color.White)
        }
    }
}

/** 昵称走 ExtraTool.getCard(uin)，取不到就回落到 QQ 号 */
@Composable
private fun rememberAdminNick(uin: String): String {
    val cached = synchronized(adminNickCache) { adminNickCache[uin] }
    val nick by produceState(initialValue = cached ?: uin, uin) {
        if (cached != null) {
            value = cached
            return@produceState
        }
        val loaded = withContext(Dispatchers.IO) {
            runCatching {
                val card = ExtraTool.getCard(uin) ?: return@runCatching uin
                val field = card.javaClass.getField("strNick")
                (field.get(card) as? String)?.takeIf { it.isNotBlank() } ?: uin
            }.getOrDefault(uin)
        }
        if (loaded != uin) {
            synchronized(adminNickCache) { adminNickCache[uin] = loaded }
        }
        value = loaded
    }
    return nick
}

@Composable
private fun FeatureSwitchItemColdRain(
    feature: ColdRainConfig.FeatureItem
) {
    val colors = QEdgeTheme.colors
    var checked by remember { mutableStateOf(ColdRainConfig.isFeatureEnabled(feature.key)) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(RoundedCornerShape(10.dp)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                painterResource(R.drawable.ic_check_circle),
                feature.name,
                Modifier.size(20.dp),
                if (checked) colors.accentBlue else colors.textSecondary
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                feature.name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            Text(
                feature.description,
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
        QEdgeSwitch(
            checked = checked,
            onCheckedChange = {
                checked = it
                ColdRainConfig.setFeatureEnabled(feature.key, it)
            }
        )
    }
}

@Composable
private fun ConfigItemColdRain(
    title: String,
    value: String,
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
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            Text(
                value,
                fontSize = 12.sp,
                color = colors.textSecondary
            )
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            "more",
            Modifier.size(16.dp),
            colors.textSecondary
        )
    }
}

@Composable
private fun SwitchItemColdRain(
    title: String,
    description: String = "",
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    val colors = QEdgeTheme.colors

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary
            )
            if (description.isNotEmpty()) {
                Text(
                    description,
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }
        }
        QEdgeSwitch(
            checked = checked,
            onCheckedChange = onCheckedChange
        )
    }
}

// ---------------------------------------------------------------- 音色选择

/**
 * Compose Dialog 的默认 window 会给自己背后的整页压一层暗色遮罩（blank 区域变暗）。
 * 这里从 LocalView 开始向上找 DialogWindowProvider，把这个遮罩彻底关掉。
 */
@Composable
private fun NoDialogDim() {
    val view = LocalView.current
    LaunchedEffect(view) {
        var node: Any? = view
        var depth = 0
        while (node != null && depth < 8) {
            val provider = node as? DialogWindowProvider
            if (provider != null) {
                provider.window.apply {
                    clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    setDimAmount(0f)
                }
                return@LaunchedEffect
            }
            node = (node as? android.view.View)?.parent
            depth++
        }
    }
}

private data class TtsVoice(
    val id: String,
    val name: String,
    val category: String,
    val cover: String,
    val sample: String
)

private const val TTS_LIST_URL = "https://api-v2.yuafeng.cn/API/kktts.php?action=list"

/** 进程内缓存，避免每次打开弹窗都重新拉 90KB 的列表 */
private var ttsVoiceCache: List<TtsVoice>? = null

private fun loadTtsVoices(): List<TtsVoice>? {
    ttsVoiceCache?.let { return it }
    val raw = HttpUtils.get(TTS_LIST_URL, 15000, 30000) ?: return null
    return try {
        val arr = JSONObject(raw).optJSONArray("list") ?: return null
        val seen = HashSet<String>()
        val out = ArrayList<TtsVoice>(arr.length())
        for (i in 0 until arr.length()) {
            val one = arr.optJSONObject(i) ?: continue
            val id = one.optString("id", "")
            // 同一个音色会出现在多个分类里，按 id 去重
            if (id.isEmpty() || !seen.add(id)) continue
            out.add(
                TtsVoice(
                    id = id,
                    name = one.optString("name", ""),
                    category = one.optString("category", ""),
                    cover = one.optString("cover_url", ""),
                    sample = one.optString("sample_audio_url", "")
                )
            )
        }
        ttsVoiceCache = out
        out
    } catch (e: Throwable) {
        null
    }
}

/**
 * 音色选择：从底部滑出的面板。
 * 不用 Compose Dialog，是因为它会继承本页被强制成暗色的配色，整块面板看起来像一坨黑。
 */
private fun showVoicePickerSheet(
    context: Context,
    selectedId: String,
    onSelect: (String, String) -> Unit
) {
    val dialog = QEdgeBottomDialog(context, wrapContent = true) { onDismiss ->
        VoicePickerSheetContent(
            selectedId = selectedId,
            onSelect = { id, name ->
                onSelect(id, name)
                onDismiss()
            },
            onDismiss = onDismiss
        )
    }
    dialog.show()
    // 面板背后的整页不要被压暗
    dialog.window?.apply {
        clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        setDimAmount(0f)
    }
}

@Composable
private fun VoicePickerSheetContent(
    selectedId: String,
    onSelect: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    val colors = QEdgeTheme.colors

    var voices by remember { mutableStateOf<List<TtsVoice>?>(null) }
    var failed by remember { mutableStateOf(false) }
    var reload by remember { mutableStateOf(0) }
    var query by remember { mutableStateOf("") }
    var playingId by remember { mutableStateOf("") }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    fun stopPlayback() {
        try {
            player?.release()
        } catch (_: Throwable) {
        }
        player = null
        playingId = ""
    }

    fun playSample(voice: TtsVoice) {
        if (playingId == voice.id) {
            stopPlayback()
            return
        }
        stopPlayback()
        if (voice.sample.isEmpty()) return
        try {
            val mp = MediaPlayer()
            mp.setDataSource(voice.sample)
            mp.setOnPreparedListener { it.start() }
            mp.setOnCompletionListener { stopPlayback() }
            mp.setOnErrorListener { _, _, _ ->
                stopPlayback()
                true
            }
            mp.prepareAsync()
            player = mp
            playingId = voice.id
        } catch (e: Throwable) {
            Toasts.toast("试听失败")
            stopPlayback()
        }
    }

    LaunchedEffect(reload) {
        failed = false
        val loaded = withContext(Dispatchers.IO) { loadTtsVoices() }
        if (loaded.isNullOrEmpty()) {
            failed = true
        } else {
            voices = loaded
        }
    }

    DisposableEffect(Unit) {
        onDispose { stopPlayback() }
    }

    val all = voices.orEmpty()
    val shown = remember(all, query) {
        val q = query.trim()
        if (q.isEmpty()) all
        else all.filter { it.name.contains(q, true) || it.category.contains(q, true) }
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

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 18.dp, end = 12.dp, top = 10.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    "音色模型",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    if (voices == null) "正在获取音色列表…" else "共 ${all.size} 个音色，可试听",
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }
            Text(
                "关闭",
                fontSize = 13.sp,
                color = colors.accentBlue,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = colors.ripple),
                        onClick = {
                            stopPlayback()
                            onDismiss()
                        }
                    )
                    .padding(horizontal = 8.dp, vertical = 6.dp)
            )
        }

        HorizontalDivider(
            thickness = 0.5.dp,
            color = colors.textSecondary.copy(alpha = 0.12f)
        )

        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            placeholder = { Text("搜索音色 / 分类", fontSize = 14.sp) }
        )

        when {
            failed -> Text(
                "音色列表加载失败，点击重试",
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { reload++ }
                    .padding(horizontal = 18.dp, vertical = 28.dp),
                fontSize = 14.sp,
                color = colors.accentBlue
            )

            voices == null -> Text(
                "加载中…",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 28.dp),
                fontSize = 14.sp,
                color = colors.textSecondary
            )

            shown.isEmpty() -> Text(
                "没有匹配的音色",
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 18.dp, vertical = 28.dp),
                fontSize = 14.sp,
                color = colors.textSecondary
            )

            else -> LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 440.dp),
                contentPadding = PaddingValues(horizontal = 10.dp)
            ) {
                item(key = "__default__") {
                    VoiceRow(
                        name = "默认（甜妹）",
                        category = "系统默认音色",
                        cover = "",
                        sample = "",
                        selected = selectedId.isEmpty(),
                        playing = false,
                        onSelect = { onSelect("", "") },
                        onSample = {}
                    )
                }
                items(shown, key = { it.id }) { voice ->
                    VoiceRow(
                        name = voice.name,
                        category = voice.category,
                        cover = voice.cover,
                        sample = voice.sample,
                        selected = voice.id == selectedId,
                        playing = voice.id == playingId,
                        onSelect = { onSelect(voice.id, voice.name) },
                        onSample = { playSample(voice) }
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(18.dp))
    }
}

@Composable
private fun VoiceRow(
    name: String,
    category: String,
    cover: String,
    sample: String,
    selected: Boolean,
    playing: Boolean,
    onSelect: () -> Unit,
    onSample: () -> Unit
) {
    val colors = QEdgeTheme.colors

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(if (selected) AccentBlue.copy(alpha = 0.10f) else Color.Transparent)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = ripple(color = colors.ripple),
                onClick = onSelect
            )
            .padding(horizontal = 8.dp, vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        VoiceCover(cover = cover, fallback = name, modifier = Modifier.size(42.dp))
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                name,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = colors.textPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (category.isNotEmpty()) {
                Text(
                    category,
                    fontSize = 12.sp,
                    color = colors.textSecondary,
                    maxLines = 1
                )
            }
        }
        if (sample.isNotEmpty()) {
            Text(
                if (playing) "停止" else "试听",
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = ripple(color = colors.ripple),
                        onClick = onSample
                    )
                    .padding(horizontal = 10.dp, vertical = 6.dp),
                fontSize = 13.sp,
                color = AccentBlue
            )
        }
        if (selected) {
            Spacer(modifier = Modifier.width(4.dp))
            Icon(
                painterResource(R.drawable.ic_check_circle),
                "已选中",
                Modifier.size(18.dp),
                AccentBlue
            )
        }
    }
}

@Composable
private fun VoiceCover(
    cover: String,
    fallback: String,
    modifier: Modifier = Modifier
) {
    val colors = QEdgeTheme.colors
    var bitmap by remember(cover) { mutableStateOf<ImageBitmap?>(null) }

    LaunchedEffect(cover) {
        if (cover.isEmpty()) return@LaunchedEffect
        val decoded = withContext(Dispatchers.IO) {
            val path = MediaPanelLoader.MediaImageCache.load(cover) ?: return@withContext null
            decodeVoiceCover(path)
        }
        bitmap = decoded?.asImageBitmap()
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .background(colors.textSecondary.copy(alpha = 0.16f)),
        contentAlignment = Alignment.Center
    ) {
        val bmp = bitmap
        if (bmp != null) {
            Image(
                bmp,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop
            )
        } else {
            Text(
                fallback.take(1),
                fontSize = 18.sp,
                fontWeight = FontWeight.Bold,
                color = colors.textSecondary
            )
        }
    }
}

/** 悬浮球图标裁剪：圆形预览里拖动图片，确认后输出正方形图标 */
@Composable
private fun BallCropDialog(
    source: Bitmap,
    onDismiss: () -> Unit,
    onConfirm: (Bitmap) -> Unit
) {
    val colors = QEdgeTheme.colors
    val imageBitmap = remember(source) { source.asImageBitmap() }
    val boxDp = 240.dp
    val boxPx = with(LocalDensity.current) { boxDp.toPx() }
    val srcW = source.width.toFloat()
    val srcH = source.height.toFloat()
    val coverScale = max(boxPx / srcW, boxPx / srcH)
    val maxZoom = 5f
    var zoom by remember(source) { mutableStateOf(1f) }
    var offset by remember(source) {
        mutableStateOf(Offset(-(srcW * coverScale - boxPx) / 2f, -(srcH * coverScale - boxPx) / 2f))
    }

    fun scaledW(z: Float) = srcW * coverScale * z
    fun scaledH(z: Float) = srcH * coverScale * z
    fun clampOffset(off: Offset, z: Float): Offset {
        val overX = (scaledW(z) - boxPx).coerceAtLeast(0f)
        val overY = (scaledH(z) - boxPx).coerceAtLeast(0f)
        return Offset(off.x.coerceIn(-overX, 0f), off.y.coerceIn(-overY, 0f))
    }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                // 平板适配：宽度上限 DialogMaxWidth，手机仍是 0.88 屏宽
                .dialogWidth(0.88f)
                .glassDialogSurface(RoundedCornerShape(22.dp))
                .padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("裁剪悬浮球图标", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                "单指拖动、双指缩放；方形框内是保留区域，悬浮球会以圆形显示",
                fontSize = 12.sp,
                color = colors.textSecondary
            )
            Spacer(modifier = Modifier.height(14.dp))
            Canvas(
                modifier = Modifier
                    .size(boxDp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black)
                    .border(1.dp, Color(0x662E9BFF), RoundedCornerShape(10.dp))
                    .pointerInput(source) {
                        detectTransformGestures { centroid, pan, zoomChange, _ ->
                            val newZoom = (zoom * zoomChange).coerceIn(1f, maxZoom)
                            val oldW = scaledW(zoom)
                            val oldH = scaledH(zoom)
                            val newW = scaledW(newZoom)
                            val newH = scaledH(newZoom)
                            // 以手势中心为锚点缩放，再叠加平移
                            val nx = centroid.x - ((centroid.x - offset.x) / oldW) * newW + pan.x
                            val ny = centroid.y - ((centroid.y - offset.y) / oldH) * newH + pan.y
                            zoom = newZoom
                            offset = clampOffset(Offset(nx, ny), newZoom)
                        }
                    }
            ) {
                if (size.width <= 0f) return@Canvas
                drawImage(
                    image = imageBitmap,
                    srcOffset = IntOffset.Zero,
                    srcSize = IntSize(source.width, source.height),
                    dstOffset = IntOffset(offset.x.roundToInt(), offset.y.roundToInt()),
                    dstSize = IntSize(scaledW(zoom).roundToInt(), scaledH(zoom).roundToInt()),
                    filterQuality = FilterQuality.Medium
                )
            }
            Spacer(modifier = Modifier.height(14.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                TextButton(
                    onClick = {
                        zoom = 1f
                        offset = Offset(
                            -(srcW * coverScale - boxPx) / 2f,
                            -(srcH * coverScale - boxPx) / 2f
                        )
                    }
                ) {
                    Text("重置", color = colors.textSecondary)
                }
                Row {
                    TextButton(onClick = onDismiss) {
                        Text("取消", color = colors.textSecondary)
                    }
                    Spacer(modifier = Modifier.width(8.dp))
                    TextButton(
                        onClick = {
                            val effScale = coverScale * zoom
                            val side = (boxPx / effScale).roundToInt()
                                .coerceIn(1, min(source.width, source.height))
                            val x = (-offset.x / effScale).roundToInt().coerceIn(0, source.width - side)
                            val y = (-offset.y / effScale).roundToInt().coerceIn(0, source.height - side)
                            val square = Bitmap.createBitmap(source, x, y, side, side)
                            onConfirm(Bitmap.createScaledBitmap(square, 256, 256, true))
                        }
                    ) {
                        Text("使用", color = AccentBlue)
                    }
                }
            }
        }
    }
}

/** 读取相册选中的图片（限制最大 1024，避免大图占内存） */
private fun decodePickedImage(context: Context, uri: Uri): Bitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / (sample * 2) >= 1024 && bounds.outHeight / (sample * 2) >= 1024) {
        sample *= 2
    }
    context.contentResolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
    }
} catch (_: Throwable) {
    null
}

/** 居中裁成正方形并缩放到指定边长 */
private fun squareScale(bitmap: Bitmap, size: Int): Bitmap {
    val side = min(bitmap.width, bitmap.height)
    val x = (bitmap.width - side) / 2
    val y = (bitmap.height - side) / 2
    val square = Bitmap.createBitmap(bitmap, x, y, side, side)
    return Bitmap.createScaledBitmap(square, size, size, true)
}

/** 保存悬浮球图标到模块数据目录，返回绝对路径 */
private fun saveBallIcon(bitmap: Bitmap): String? = try {
    val dir = File(HostInfo.getModuleDataPath(), "data").apply { mkdirs() }
    val file = File(dir, "mcp_ball_icon_${System.currentTimeMillis()}.png")
    FileOutputStream(file).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    file.absolutePath
} catch (_: Throwable) {
    null
}

private fun decodeVoiceCover(path: String): android.graphics.Bitmap? {
    return try {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= 96 && bounds.outHeight / (sample * 2) >= 96) {
            sample *= 2
        }
        BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    } catch (e: Throwable) {
        null
    }
}
