# QEdge 页面构建指南

> 本文档描述 QEdge 当前 UI 层的实际构建方式，作为新增页面、卡片、设置行、弹窗时的统一参考。
> 所有示例均对应当前代码，修改 UI 前请先阅读本文档与对应源文件。

---

## 1. 整体结构

UI 层全部使用 Jetpack Compose（Material 3 仅提供基础组件，视觉样式由项目自绘），目录位于：

```
app/src/main/java/me/lengyu/qedge/ui/
├── core/
│   ├── theme/               Color.kt / Dimens.kt / Theme.kt
│   └── compatibility/       XposedComposeDialog.kt（宿主进程内弹窗宿主）
├── components/
│   ├── atoms/               QEdgeCard / QEdgeSwitch / 按钮
│   ├── molecules/           QEdgeTopBar / TabItem / 入场动画 / 空态
│   └── dialogs/             通用弹窗（确认、输入、更新日志等）
├── pages/
│   ├── HomeScreen.kt        宿主内主界面（四个 Tab）
│   ├── FileManagerScreen.kt 文件管理
│   ├── home/                新首页（卡片 + 搜索 + 侧栏 + 弹窗）
│   ├── coldrain/            冷雨 Java 配置页
│   ├── file/                文件管理的子页面（文本编辑、图片、音频）
│   └── media/               聊天页综合面板
├── widget/glass/            GlassBackdropHost（液态玻璃底部导航条）
└── services/                OnlinePluginService
```

分层约定：

| 层级 | 职责 | 禁止 |
|---|---|---|
| `pages/*` | 页面骨架、状态、事件绑定 | 直接写宿主 Hook 逻辑 |
| `components/*` | 可复用的纯展示组件 | 读写业务配置 |
| `core/theme` | 颜色、尺寸、亮暗解析 | 页面私有配色 |
| `widget/glass` | 与 Compose 外的原生 View 桥接 | 页面内布局 |

---

## 2. 页面宿主与导航

项目有两个 UI 入口，不要混用：

### 2.1 独立 App 入口（`MainActivity`）

[MainActivity.kt](app/src/main/java/me/lengyu/qedge/MainActivity.kt) 使用 [MainScreen.kt](app/src/main/java/me/lengyu/qedge/ui/pages/home/MainScreen.kt)，页面骨架为：

```
MainScreen
└── HomeScaffold              // HomeSideRail.kt：左侧抽屉 + 主内容区
    ├── HomeContentPanel      // HomeContentPanel.kt：渐变 Hero + 介绍区
    └── HomeSupportDialog     // 适配列表弹窗
```

- `HomeScaffold` 负责抽屉位移、内容缩放/圆角、遮罩淡入淡出、左边缘滑动手势。
- 抽屉宽度固定 110dp，内容区随抽屉打开右移 18% 宽度并缩放到 0.96。
- 动画值全部在 `graphicsLayer {}` 的 lambda 内读取（绘制阶段），避免动画期间每帧重组。

### 2.2 宿主内入口（`SettingActivity`）

[SettingActivity.kt](app/src/main/java/me/lengyu/qedge/activity/SettingActivity.kt#L384) 通过 `setContent` 承载 [HomeScreen.kt](app/src/main/java/me/lengyu/qedge/ui/pages/HomeScreen.kt#L193)，由 `currentPage` 字符串切换页面：

| page | 页面 |
|---|---|
| `plugin`（默认） | `HomeScreen` 内部四 Tab |
| `file_manager` | [FileManagerScreen.kt](app/src/main/java/me/lengyu/qedge/ui/pages/FileManagerScreen.kt#L66) |
| `cold_rain` | [ColdRainScreen.kt](app/src/main/java/me/lengyu/qedge/ui/pages/coldrain/ColdRainScreen.kt#L94) |

`HomeScreen` 内部用 `selectedTab` 切换四个子页，对应底部玻璃导航条：

| index | 页面 |
|---|---|
| 0 | `HomePage`（功能卡片首页） |
| 1 | `JavaPluginsPage`（本地/在线脚本） |
| 2 | `ColdRainScreen` |
| 3 | 仅渲染空态占位；底部导航条直接切到 `FileManagerScreen`，不在 Tab 内驻留 |

`SettingActivity` 的顶层页面（`plugin` / `file_manager` / `cold_rain`）切换**只做水平位移，不叠加淡入淡出**。原因：窗口底色在背景图模式下为纯黑，fade 中段半透明会露出黑底，表现为切页黑闪。

`HomeScreen` 内部的 Tab 切换则是「位移 + 150ms 淡入 + 0.94 缩放」，滑动方向由 `targetState > initialState` 判断。它属于同一页面内的子内容切换，不会透出窗口底色，因此可以叠加淡入。

```kotlin
AnimatedContent(targetState = currentPage, transitionSpec = {
    val forward = targetState != "plugin" && initialState == "plugin"
    val easing = Easing { x -> x * x * (3f - 2f * x) }   // smoothstep
    if (forward) {
        slideInHorizontally(tween(300, easing = easing), initialOffsetX = { it }) togetherWith
            slideOutHorizontally(tween(300, easing = easing), targetOffsetX = { -it / 3 })
    } else {
        slideInHorizontally(tween(300, easing = easing), initialOffsetX = { -it }) togetherWith
            slideOutHorizontally(tween(300, easing = easing), targetOffsetX = { it / 3 })
    }
}) { page -> /* when (page) */ }
```

`HomeScreen` 额外在切 Tab 时做一次「整页抬起」：

```kotlin
val lift = pageLift.value.coerceAtLeast(0f)   // 必须 coerce，负值会让 RoundedCornerShape 抛异常
clip = true
shape = RoundedCornerShape(lift)
scaleX = 1f - (lift / 24f) * 0.02f
scaleY = scaleX
```

---

## 3. 主题系统

### 3.1 入口

```kotlin
QEdgeTheme(darkTheme = isDarkTheme) {
    // 页面内容
}
val colors = QEdgeTheme.colors
```

- [Theme.kt](app/src/main/java/me/lengyu/qedge/ui/core/theme/Theme.kt) 通过 `LocalQEdgeColors` 提供 `QEdgeColors`（background / cardBackground / textPrimary / textSecondary / ripple / 开关轨道色 / accentGreen / accentBlue / accentRed / isDark）。
- 颜色切换有 300ms `animateColorAsState`，页面会平滑过渡。
- Material3 的 `MaterialTheme` 仅作为底层 colorScheme，业务代码一律读 `QEdgeTheme.colors`。

### 3.2 亮暗解析

```kotlin
// theme = 1 强制暗色，0 强制亮色，-1 跟随宿主
fun resolveDarkTheme(): Boolean

// 背景图开关 + 已选图
fun isBgImageActive(): Boolean
```

规则：

- 页面根节点由宿主决定 `darkTheme`，页面内不要自行判断系统夜间模式。
- 弹窗必须使用 `QEdgeTheme(darkTheme = resolveDarkTheme())` 重新提供配色，不能沿用背景图模式下的 `ForcedDarkColors`，否则弹窗会整块变黑。
- 有背景图时页面使用 `ForcedDarkColors`，通过 `CompositionLocalProvider(LocalQEdgeColors provides effectiveColors)` 覆盖，而不是全局 `QEdgeTheme`。

### 3.3 尺寸与颜色常量

- 尺寸统一取 [Dimens.kt](app/src/main/java/me/lengyu/qedge/ui/core/theme/Dimens.kt)：`CardCornerRadius = 20dp`、`CardCornerRadiusSmall = 12dp`、`PaddingMedium = 16dp`、`IconSize = 24dp` 等。
- 强调色统一取 [Color.kt](app/src/main/java/me/lengyu/qedge/ui/core/theme/Color.kt)：`AccentBlue`、`AccentGreen`、`AccentRed`、`AccentOrange`。
- 页面内不写新的十六进制颜色；确实需要时（如 Hero 渐变、抽屉底色）集中写在页面顶部常量或局部 `val` 中。

---

## 4. 标准页面骨架

### 4.1 内嵌页面（Tab 内容）

```kotlin
Column(
    modifier = Modifier
        .fillMaxSize()
        .then(pageBackground)                    // 背景图模式不要铺不透明底色
        .windowInsetsPadding(WindowInsets.statusBars)
) {
    Column(
        modifier = Modifier
            .weight(1f)
            .verticalScroll(rememberScrollState())
            .padding(
                start = 16.dp, top = 12.dp,
                end = 16.dp,
                bottom = GlassBackdropHost.CONTENT_BOTTOM_DP.dp
            ),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // 卡片
    }
}
```

要点：

- 页面级根节点必须避开状态栏：`windowInsetsPadding(WindowInsets.statusBars)` 或 `statusBarsPadding()`；作为 Tab 子页时宿主已处理，避免重复留白。
- 页面底部（Tab 子页）必须预留 `GlassBackdropHost.CONTENT_BOTTOM_DP`，否则内容会被悬浮玻璃导航条覆盖；`HomeScreen` 的底部另有渐隐层负责卡片淡出。
- 背景图判定：

```kotlin
val pageBackground = if (isBgImageActive()) Modifier else Modifier.background(colors.background)
```

- 长列表页面优先 `LazyColumn`（首帧只组合可见项），短配置页可用 `Column + verticalScroll`。

### 4.2 列表型页面

```kotlin
LazyColumn(
    modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp),
    contentPadding = PaddingValues(bottom = GlassBackdropHost.CONTENT_BOTTOM_DP.dp),
    verticalArrangement = Arrangement.spacedBy(12.dp)
) {
    item(key = "card_chat") { /* ... */ }
}
```

- 每个 `item` 必须给稳定 `key`，否则列表更新会错位。
- 卡片间距统一 12dp，页面左右内边距 16dp，卡片内部 20dp。

---

## 5. 基础组件规范

### 5.1 QEdgeCard

[QEdgeCard.kt](app/src/main/java/me/lengyu/qedge/ui/components/atoms/QEdgeCard.kt#L43)

```kotlin
QEdgeCard(
    modifier = Modifier.fillMaxWidth(),
    glass = false,            // true = 液态玻璃质感
    animateContentSize = false,
    cornerRadius = Dimens.CardCornerRadius,
    onClick = null
) { /* BoxScope 内容 */ }
```

- 普通卡片：竖向渐变霜面 + 左上径向高光 + 1dp 渐变描边 + 按压缩放到 0.94（暗色无投影，亮色 5dp 软投影）。
- `glass = true`：霜面下亮上暗、下沿棱边高光、底部 4dp 内辉光、11dp 软投影，暗色额外叠一层黑色底衬压住背景图亮部；**不使用库的 Portal 采样**，避免页面内卡片被搬出 Compose 造成文字重影。
- 页面内卡片、首页手风琴卡片、顶栏按钮统一使用它，不要自绘背景。

### 5.2 QEdgeSwitch

[QEdgeSwitch.kt](app/src/main/java/me/lengyu/qedge/ui/components/atoms/QEdgeSwitch.kt#L35)

```kotlin
QEdgeSwitch(checked = state, onCheckedChange = { ... }, enabled = true)
```

- 52×30dp，滑块 24dp，开/关轨道色取自主题；切换时滑块横向拉伸回弹。
- 不要在设置行里直接用 Material3 `Switch`。

### 5.3 按钮

[Buttons.kt](app/src/main/java/me/lengyu/qedge/ui/components/atoms/Buttons.kt)

| 组件 | 用途 |
|---|---|
| `ActionButton(text, style)` | 卡片内小按钮，Primary/Success/Danger 只改文字色 |
| `ConfigButton(text)` | 通栏配置按钮 |
| `DialogButton(text, isPrimary)` | 弹窗底部按钮，主按钮蓝底白字 |

按钮统一落在 `QEdgeCard` 上，不再使用 Material `Button`。

### 5.4 QEdgeTopBar

[QEdgeTopBar.kt](app/src/main/java/me/lengyu/qedge/ui/components/molecules/QEdgeTopBar.kt#L31)

- 标题、返回、搜索、创建、文档、头像、更新日志、赞助、主题切换都是独立布尔开关。
- 右侧图标按钮统一包在 40dp 的玻璃 `QEdgeCard` 中，图标 24dp。
- 主题按钮旋转 300ms 过渡。

### 5.5 其它

| 组件 | 文件 | 说明 |
|---|---|---|
| `TabItem` | [TabItem.kt](app/src/main/java/me/lengyu/qedge/ui/components/molecules/TabItem.kt) | 选中项文字变绿 + 24dp 下划线，250ms 过渡 |
| `AnimatedListItem` | [AnimatedComponents.kt](app/src/main/java/me/lengyu/qedge/ui/components/molecules/AnimatedComponents.kt) | 列表项交错淡入上浮，延迟 `min(index * 30, 180)` |
| `PageEnterAnimation` | 同上 | 页面进入弹簧上浮 + 淡入 |
| `EmptyStateView` | [EmptyState.kt](app/src/main/java/me/lengyu/qedge/ui/components/molecules/EmptyState.kt) | 居中弱色文案，400ms 淡入，可点击重试 |

耗时加载不要只放静态文字，至少配一个 `CircularProgressIndicator` 或上述入场动画。

---

## 6. 首页卡片体系（重点）

首页是「注解驱动 + 手风琴卡片 + 行级搜索」的结构，新增功能必须遵循同一套流程。

### 6.1 文案唯一来源：HomeRowText

[HomeRowText.kt](app/src/main/java/me/lengyu/qedge/ui/pages/home/HomeRowText.kt#L11) 用 `@RowText` 注解登记每一行：

```kotlin
@field:RowText(title = "聊天功能", subtitle = "闪照破解、视频转泡泡等", card = "card_chat", cardHeader = true)
val CARD_CHAT = "聊天功能"

@field:RowText(title = "防撤回", subtitle = "拦截QQ消息撤回，已撤回的消息依然可见", card = "card_chat")
val PREVENT_RECALL = "防撤回"
```

- 字段值作为常量 key，调用处只引用常量。
- 搜索关键词、整卡命中、行标题索引全部由注解自动聚合，**不要另写关键词表**。
- 动态副标题在调用处传 `subtitle` 覆盖静态文案。

### 6.2 状态与回调提升

首页状态集中在 [HomePageModels.kt](app/src/main/java/me/lengyu/qedge/ui/pages/home/HomePageModels.kt#L107)：

```kotlin
data class HomePageState(val qzoneAutoLike: Boolean, /* ... */)
data class HomePageCallbacks(val onLikeToggle: (Boolean) -> Unit, /* ... */)
```

- `HomeScreen` 持有 `remember { mutableStateOf(...) }` 与写配置逻辑，把状态与回调向下传。
- 页面本身不直接读 `ModuleConfig`，保持纯展示；唯一例外是页面级只读常量（如保存路径）。
- 项目不使用 ViewModel，跨 Activity 的持久状态靠 `ModuleConfig` / `ColdRainConfig`。

### 6.3 卡片模板

[HomeSettingsPage.kt](app/src/main/java/me/lengyu/qedge/ui/pages/home/HomeSettingsPage.kt#L151) 中每张卡：

```kotlin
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
                        title = HomeRowText.PREVENT_RECALL,
                        checked = state.preventRecall,
                        onCheckedChange = callbacks.onPreventRecallToggle
                    )
                    SettingGap(12)
                }
            }
        }
    }
}
```

组件说明（均定义在 [HomeSettingsItems.kt](app/src/main/java/me/lengyu/qedge/ui/pages/home/HomeSettingsItems.kt)）：

| 组件 | 行为 |
|---|---|
| `HomeAccordionCard` | 玻璃卡片，展开时圆角 20dp → 28dp 弹簧过渡 |
| `CardHeader` | 18sp 粗体标题 + 13sp 副标题 + 旋转箭头，点击切换展开 |
| `CollapsibleContent` | `AnimatedVisibility` + `expandVertically` / `shrinkVertically`，自上而下展开 |
| `SettingSwitchItem` | 16sp 标题 + 12sp 副标题 + 右侧 `QEdgeSwitch`，整行可点击触发配置 |
| `SettingClickItem` | 纯点击行，右侧 `›`，用于打开弹窗/选择 |
| `SettingGap(n)` | 行间距，通常 12 |
| `SettingGroupDivider()` | 分组分隔线 |

手风琴规则：同一时间只允许一张卡展开（`expandedCard: String?`），点击已展开的卡收起；搜索态下所有命中的卡强制展开且标题不可折叠。

### 6.4 搜索机制

```kotlin
internal val LocalHomeSearchQuery = compositionLocalOf { "" }
internal val LocalHomeCardSearchText = compositionLocalOf { "" }

internal fun searchHit(query: String, vararg texts: String): Boolean
internal fun annotationSearchHit(query: String, rowTitle: String): Boolean
internal fun isCardVisibleForSearch(query: String, key: String): Boolean
```

- 搜索框由 `QEdgeTopBar` 的搜索按钮切换 `homeSearchActive`，随后在标题下方用 `CollapsibleContent` 推出 `HomeSearchBar`（定义在 `HomeSettingsItems.kt`），不使用弹窗。
- 行组件内部自动过滤：未命中直接 `return`，因此新增行不需要手写过滤。
- 卡片级：`isCardVisibleForSearch` 决定整卡是否渲染；卡片标题或副标题命中时整卡全部行显示。
- 切到其它 Tab 时清空搜索词（`HomeScreen` 的 `LaunchedEffect(selectedTab)`）。

### 6.5 新增一行功能的最小改动

1. 在 `HomeRowText` 增加常量 + `@RowText` 注解（`card` 指向现有卡片，或新增 `cardHeader` 卡片）。
2. 在 `HomePageState` 增加字段，在 `HomePageCallbacks` 增加回调。
3. 在 `HomeScreen` 增加 `remember { mutableStateOf(读配置) }` 与写配置回调，传给 `HomePage`。
4. 在 `HomeSettingsPage` 对应卡片的 `CollapsibleContent` 内加入 `SettingSwitchItem` / `SettingClickItem`，行间 `SettingGap(12)`。
5. 需要重启才生效的开关，在开启时 Toast 提示；冲突项（如 AI 表情标签 / 图片外显）在另一方已开启时提示。
6. 若功能有 Hook，必须同时注册到 `MainHook.registerHookItems()`。

### 6.6 新增一张卡片

1. `HomeRowText` 增加 `cardHeader = true` 的标题行 + 若干功能行。
2. `HomeSettingsPage` 增加一个 `item(key = "card_x")`，套用 6.3 模板。
3. 卡片 key 命名统一 `card_xxx`；首页卡片顺序由 `LazyColumn` 中 `item` 顺序决定。
4. 搜索索引、可见性、行标题全部自动生效，无需改其它文件。

---

## 7. 弹窗体系

### 7.1 页面内弹窗（Compose `Dialog`）

以 [HomeDialogs.kt](app/src/main/java/me/lengyu/qedge/ui/pages/home/HomeDialogs.kt#L1173) 为标准模板：

```kotlin
@Composable
fun HomeXxxDialog(
    show: Boolean,
    current: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    if (!show) return
    val colors = QEdgeTheme.colors
    var selected by remember(current) { mutableStateOf(current) }

    Dialog(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(20.dp))
                .background(colors.cardBackground)
                .padding(20.dp)
        ) {
            Text("标题", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = colors.textPrimary)
            Spacer(Modifier.height(4.dp))
            Text("说明", fontSize = 12.sp, color = colors.textSecondary)
            Spacer(Modifier.height(16.dp))

            // 选项：12dp 圆角，选中项 AccentGreen 12% 底 + 圆形选点
            // 点击选项即时生效并关闭
            // 底部居中「取消」，文字 textSecondary，无背景
        }
    }
}
```

约定：

- 入参以 `show: Boolean` + `onDismiss` + `onConfirm` 为主，由调用页面用 `mutableStateOf` 控制显隐。
- 选项是**纵向单选列表**，不用横向滚动的网格/下拉菜单；点击即生效。
- 选中态使用强调色 12% 透明底 + 圆形选点，未选中底为 `cardBackground.copy(alpha = 0.5f)`，避免在背景图上发黑。
- 输入类弹窗用 `BasicTextField` + 自绘边框，不用 Material `OutlinedTextField`。
- 弹窗宽度限制（如视频长按弹窗 ≤ 78% 屏宽且 ≤ 300dp），避免大屏过宽。

### 7.2 宿主进程内弹窗（`XposedComposeDialog`）

聊天页脚本菜单、媒体面板等运行在 QQ 进程内、没有现成 Activity 时使用：

```kotlin
class XxxDialog(context: Context) : XposedComposeDialog(context) {
    @Composable
    override fun DialogContent() {
        // QEdgeTheme 已由基类提供
    }
}
```

基类 [XposedComposeDialog.kt](app/src/main/java/me/lengyu/qedge/ui/core/compatibility/XposedComposeDialog.kt#L57) 已处理：

- 全屏透明窗口 + `FLAG_DIM_BEHIND`，`dimAmount = 0.5f`；
- `ComposeView` 挂载 `LifecycleOwner / SavedStateRegistryOwner / ViewModelStoreOwner`；
- 状态栏/导航栏透明，`SOFT_INPUT_ADJUST_RESIZE`；
- 关闭带 200ms 动画延迟，重复 dismiss 安全。

### 7.3 冷雨页自定义弹窗

[ColdRainScreen.kt](app/src/main/java/me/lengyu/qedge/ui/pages/coldrain/ColdRainScreen.kt#L1111) 的 `ColdRainGlassDialog` 展示了两个关键点：

- `NoDialogDim()` 关掉 Dialog 默认整页压暗；
- 在弹窗内部重新 `QEdgeTheme(darkTheme = resolveDarkTheme())`，避免背景图模式的强制暗色把弹窗染黑。

弹窗统一宽度 `fillMaxWidth(0.92f)`，圆角 22dp，标题 18sp Bold，底部右对齐文本按钮。

### 7.4 通用弹窗组件

`ui/components/dialogs/` 已有可直接复用的弹窗：`ConfirmDialog`、`TextDialog`、`RawTextDialog`、`UpdateDialog`、`WelcomeDialog`、`PluginMenuDialog`、`RepeatMsgActionDialog`、`VideoParseSheet`。新建弹窗前先检查是否已有同类实现。

---

## 8. 动画与性能规范

### 8.1 展开/收起

- 卡片内容展开必须使用 `CollapsibleContent`（`AnimatedVisibility` + `expandVertically` / `shrinkVertically`），**不要用 `animateContentSize` 承载长内容**，否则首帧要一次测量全部子项，容易掉帧。
- 展开弹簧：`dampingRatio = 0.65f, stiffness = 1300f`；收起：`dampingRatio = 0.88f, stiffness = 1500f`。
- 箭头旋转使用单一字符 + `graphicsLayer { rotationZ = ... }`，不要切换字符。

### 8.2 重组控制

- 动画值放在 `graphicsLayer {}` 内读取（绘制阶段），避免每帧重组；参考 `HomeScaffold` 的抽屉实现。
- 全屏遮罩常驻，只改图层 `alpha`；关闭时不要挂 `clickable`，否则会吞掉内容区点击。
- 列表数据只在首次组合构建（`remember { ... }`），不要在组合体内 `addAll`。

### 8.3 图片

- 大图按目标尺寸采样解码（约 256px），并做 path + mtime 缓存；失败回退默认图标。
- GIF/动图单独走 `AnimatedImage`，不要每帧重新解码。
- 视频缩略图使用 `extractVideoFrame` 抽帧后缩放。

### 8.4 其它

- 耗时操作必须离开主线程：`ModuleScope.launchIOJava` 或 `withContext(Dispatchers.IO)`。
- 加载态使用进度指示器或入场动画，不要只显示干巴巴的「加载中」。
- 列表页避免嵌套 `verticalScroll` 与外层滚动冲突；需要嵌套时使用固定高度或改为 Lazy 布局。

---

## 9. 其它页面范式

### 9.1 冷雨页

`Column(verticalScroll)` + 若干 `QEdgeCard(glass = true)`，顶部「大肥鱼AI」卡片可展开，配置项按 `FeatureSwitchItemColdRain` / `SwitchItemColdRain` / `ConfigItemColdRain` 三类行复用。弹窗见 7.3。

### 9.2 文件管理页

- 用单一 `currentPage` 状态机（`BROWSER / EDITOR` 等）在同一页面内切换，不新开 Activity。
- 双栏路径 `leftPath / rightPath` + `activePanel`，当前路径通过 `derivedStateOf` 计算。
- 底部固定操作栏 `BottomActionBar`，顶栏 `TopBarActionButton`。
- 子预览页（文本/图片/音频）各自独立 Composable，由路径状态驱动。

### 9.3 综合面板（聊天页）

`MediaPanelContent` 内部用 `nav`（0 主界面 / 1 本地图库 / 2 合集详情 / 3 收藏表情）+ `tab`（表情 / 语音 / 视频）双状态驱动，详情用弹窗而不是新页面。搜索结果显示在面板内，不再弹窗。

---

## 10. 液态玻璃底部导航条

[GlassBackdropHost.java](app/src/main/java/me/lengyu/qedge/ui/widget/glass/GlassBackdropHost.java#L33)

- 由 `SettingActivity` 在 `setContent` 之后 `GlassBackdropHost.attach(this, contentRoot, isDarkTheme)` 挂载。
- 仅在 `currentPage == "plugin"` 时可见；`HomeScreen` 通过 `setOnSelect` / `setSelected` 与 Compose 状态双向同步。
- 高度 64dp、左右 12dp、距系统导航栏 10dp；内容底部预留 `CONTENT_BOTTOM_DP = 64 + 10 + 12 = 86dp`。
- 配色只通过 `setDark(boolean)` 切换，不要在页面里直接改原生 View。
- 必须使用项目内 `com.liquidglass.java.miba` 构建，禁止用 Compose 重写。

---

## 11. 新增页面/功能检查清单

- [ ] 页面根节点避开状态栏，底部预留 `CONTENT_BOTTOM_DP`
- [ ] 只使用 `QEdgeTheme.colors` 与 `Dimens`，没有硬编码新颜色
- [ ] 卡片使用 `QEdgeCard`，需要玻璃质感时 `glass = true`
- [ ] 首页功能行已登记 `@RowText` 注解，并接入 `HomePageState / HomePageCallbacks`
- [ ] 需要重启的开关有 Toast 提示，冲突开关有提示
- [ ] 弹窗使用纵向单选 + 圆角 + 取消按钮，跟随主题亮暗
- [ ] 展开动画使用 `AnimatedVisibility`，没有长内容 `animateContentSize`
- [ ] 列表有稳定 `key`，图片有采样与缓存
- [ ] 背景图模式下页面透明、弹窗不被强制暗色
- [ ] 有 Hook 的功能已注册到 `MainHook.registerHookItems()`
- [ ] `gradlew :app:assembleDebug` 编译通过

---

## 12. 常见反模式

| 反模式 | 后果 | 正确做法 |
|---|---|---|
| 页面切换叠 `fadeIn/fadeOut` | 切页中段黑闪、多一层合成 | 只做 `slideIn/OutHorizontally` |
| 用 `animateContentSize` 展开长列表 | 首帧一次性测量，掉帧 | `AnimatedVisibility` + `expandVertically` |
| 弹窗直接读外层 `colors` | 背景图模式下弹窗纯黑 | 弹窗内 `QEdgeTheme(resolveDarkTheme())` |
| 卡片背景铺 `colors.cardBackground` | 背景图被整块盖住 | 背景图时只给透明 Modifier |
| `RoundedCornerShape` 传入动画负值 | 宿主直接崩溃 | 使用前 `coerceAtLeast(0f)` |
| 在组合体里反复 `addAll` 列表 | 列表无限增长、Key 重复崩溃 | `remember { ... }` 只构建一次 |
| 关闭状态的遮罩仍挂 `clickable` | 吞掉整页点击 | 仅在打开时挂点击 |
| 设置行直接用 Material `Switch` | 与项目视觉不一致 | 使用 `QEdgeSwitch` |
| 新增功能只写 Hook 不加首页开关 | 用户无法开关，视为未完成 | 同步加 `@RowText` 行与状态回调 |
