# QEdge

> 基于 **NT QQ / NT TIM** 的 Xposed 增强模块 + 在线脚本平台。  
> 模块化设计，所有功能开关独立可控；零卡顿设计原则：Hook 全部 O(1)，无遍历/无循环反射/无深度拷贝。

---

## ✨ 功能总览

### 💬 聊天增强（QQ + TIM）

| 功能 | QQ | TIM | 说明 |
|------|:--:|:---:|------|
| 消息图片/视频/语音一键下载 | ✅ | ✅ | 长按菜单项，统一保存到 `/storage/emulated/0/Android/media/<宿主包名>/QEdge/{Pictures,Videos,Ptts}/`（绕过 Scoped Storage） |
| 闪照无限制查看 | ✅ | ✅ | 绕过"查看5秒后销毁"限制，仍可正常保存原图 |
| 半透明头像上传 | ✅ | ✅ | 上传（群）头像 / 名片时绕过头像裁剪检查，把头像场景的 JPEG 压缩改写为 PNG 以保留透明通道（重启 QQ 生效） |
| 自己发送的视频 → 泡泡消息 | ✅ | ❌（TIM 不支持泡泡查看） | 开关打开后，相册或拍摄的视频消息自动转成泡泡消息 Element 发送 |
| TIM Ark 卡片跳转白名单绕过 | ❌ | ✅ | 通过 DexKit 扫描 ark 组件包下所有 boolean 方法，HookAfter 强制返回 true，跳过 TIM 对非白名单卡片的阻断 |
| 音乐卡片 / 小程序卡片发送 | ✅ | ✅ | ExtraTool.sendMusicCard / sendMiniApp，直接构造 Ark Proto 发送 |
| 一键复读 | ✅ | ✅ | 消息气泡旁注入复读入口，点击自动复读该条消息 |
| 防撤回 | ✅ | ✅ | 协议层拦截撤回推送，被撤回消息依然可见并标注「消息已撤回」 |
| 长按发送按钮发卡片 | ✅ | ✅ | 长按发送按钮，将输入框内容作为 Ark 卡片 JSON 发送 |
| 复制卡片消息 | ✅ | ✅ | 卡片消息上方注入「长按复制卡片」按钮，复制卡片 JSON 数据 |
| 屏蔽链接卡片 | ✅ | ✅ | 移除消息中的链接信息卡片 |
| 取消拍一拍延迟 | ✅ | ✅ | 取消拍一拍的时间间隔限制 |
| 语音消息倍速播放 | ✅ | ✅ | 强制固定倍速播放语音（默认 1.5x，可自定义），hook 底层播放器 `setPlaySpeed` |
| 语音消息强制免提 | ✅ | ✅ | 语音消息强制免提播放，不走听筒 |
| 篡改发送图片比例 | ✅ | ✅ | 对所有发送的图片元素强制设置 picWidth/picHeight，可自定义宽高 |
| 图片外显自定义 | ✅ | ✅ | 发送图片时将外显摘要改为随机文案或 HTTP 接口返回内容 |
| 表情包 AI 标签 | ✅ | ✅ | 发送单图纯表情包时带上「AI表情」标签（picType 1000→2000） |
| 输入框无字数限制 | ✅ | ✅ | 解除聊天输入框字数限制（重启 QQ 生效） |
| 强制显示全屏按钮 | ✅ | ✅ | 强制显示输入框全屏按钮 |
| 聊天页脚本菜单入口 | ✅ | ✅ | 长按聊天页指定按钮（默认「更多功能」）打开脚本菜单，入口可在首页切换（重启 QQ 生效） |
| 综合面板（表情/语音/视频） | ✅ | ✅ [待确认] | 长按聊天页指定按钮（默认「相册」）打开表情 / 语音 / 视频综合面板，入口可配置且需与脚本菜单入口错开；「QQ收藏表情」支持多选上传到服务器图床 |
| 原生表情包下载 | ✅ | ❌ | 解除 QQ 原生表情包下载通道限制（DexKit 定位判定方法，开启后图片会带「超级QQ秀表情」标签） |
| APK.1 识别为安装包 | ✅ | ✅ | 宿主把别人发来的 APK 改名为 `xxx.apk.1`（本地重名落盘为 `xxx.apk (1).1`）时，仍按安装包显示并可直接安装 |
| 屏蔽聊天页 Q宠 | ✅ | ❌ | 拦截会话页 / 单聊页贴边 Q宠 的创建，也不再双击进入 Q宠主页（QQ 9.3.30+） |
| 隐藏好友装扮提示 | ✅ | ❌ | 聊天页不再显示对方更换气泡 / 背景等装扮的豆腐块提示 |
| 禁用聊天页左滑 | ✅ | ❌ | 聊天页左滑不再进入「群应用」或「聊天关系」页面（右滑关闭抽屉不受影响） |
| 禁用首页下拉小程序 | ✅ | ❌ | 保留短距离下拉刷新，长距离下拉不再呼出小程序面板 |

### 🛰️ QQ 空间系列

| 功能 | 说明 |
|------|------|
| **空间秒赞** | 好友发说说推送到达即点赞，黑名单 & 冷却控制 |
| **空间秒评** | 好友说说推送到达即评论，评论内容可自定义（弹窗输入） |
| **名片自动回赞** | 收到"资料卡赞 N 次"推送 → 回赞 N 次（上限 20 防刷） |
| **定时发说说** | 用户自定义 HH:mm + 文本内容，到点自动发布，支持多进程幂等去重（三保险：主进程 Timer + SP 日 key + 成功才写标记） |

### 🪪 资料卡 · 扫码 · 净化（QQ 专属）

| 功能 | 说明 |
|------|------|
| **绕过资料卡封禁** | Hook `ProfileCardForbidAccountHelper` 封禁判断，强制返回未封禁状态，强制显示被封禁用户的资料卡主页；并在数据刷新时重置 `Card.isForbidAccount`、回填本地昵称兜底，避免按钮/头像变暗与昵称空缺 |
| **屏蔽虚拟形象** | 表情面板数据层移除「虚拟形象」页签（`EmotionPanelInfo.type == 22`），页签与页面一起消失（TIM 下跳过） |
| **移除超级表情** | 移除表情面板「收藏」左侧的「超级表情」页签（`type == 19`）；删除后同步重建 ViewPager 页面，避免收藏页被超级表情页顶替、收藏表情发不出去 |
| **隐藏合养秋秋人入口** | 隐藏好友单聊标题栏右侧的「合养秋秋人」图标（`QmateEntryIconManager` 源头拦截，QQ 9.3.70+） |
| **解除扫码限制** | Hook `QrAgentLoginManager` 扫码风险检查，改写首个 boolean 参数，解除长按识别 / 相册扫描二维码时的风险校验 |
| **跳过扫码确认等待** | Hook `QRLoginAuthActivity`，直接启用确认按钮（QUIButton）并忽略倒计时，可立即点击确认 |
| **QLog 日志处理** | Hook `com.tencent.qphone.base.util.QLog`，三种模式：关闭（放行）/ 纯拦截（丢弃 QQ 日志）/ 重定向（拦截并写入 `QEdge/log/QLog/yyyy-MM-dd_HH.log`） |
| **解锁本地会员** | 强制本地 QQ 超级会员/VIP/SVIP，可开启自动语音转文字、解除表情包收藏 500 上限、解除语音发送时长/每日文件上传限制（主页不显示会员） |
| **屏蔽 QQ秀/AI头像** | Hook 相关判断方法强制返回 false，屏蔽 QQ秀与 AI 头像显示 |
| **解除风险网页拦截** | 点击消息中链接时不再被 `c.pc.qq.com` 风险页拦截 |
| **去页面内横幅广告** | 拦截 QQ 主界面顶部横幅（LebaPluginBannerView）等广告数据源 |
| **禁用 QQ 修复补丁** | 拦截并禁用 QQ 的修复补丁机制 |
| **禁用 QQ 日志上报** | 在最终 SSO 发送前拦截，禁用 QQ 日志/上报链路 |
| **拦截安全校验** | 拦截 QQ 安全校验（SecUtil 重打包/签名校验）与网页安全 OCR 检测 |
| **浏览器 JS 接口放行** | 自定义域名白名单，命中后放行 QQ 内置浏览器 `AuthorizeConfig` 的域名闸口，允许这些域名用 JS 调用 QQ 的 mqq 及内部接口（点击弹窗配置规则） |
| **分屏允许扫码** | 强制分屏判定返回 true，在分屏 / 小窗下也能打开扫一扫 |
| **强制模块 Toast** | 接管 QQ 原生 `QQToast`，改用模块样式弹出提示 |

### 🔋 应用保活（QQ + TIM）

两种保活策略可单独开关，开启后可能增加耗电：

| 功能 | 说明 |
|------|------|
| **悬浮球保活** | 复用正向 MCP 的悬浮球驻留进程；MCP 悬浮窗开启时自动视为已开启，共用同一个球不会重复 |
| **后台通知** | 低优先级通知，轻量保活（定时重发避免被回收） |

### ⚡ 等级加速类（每日 **00:00** 自动执行）

等级加速全部功能走**三重触发**（loadHook 启动 / 开关切换 / 每日 00:00 Timer），并用 `isDoneToday`/`markDoneToday` 幂等去重：

- **空间等级签到** 
- **QQ 日签打卡**
- **大会员签到**
- **自动加好友**（LevelBoost，随机挑选账号加好友）
- **空间浏览**（提取好友动态链接带 cookie 定时访问）

### 🧩 在线脚本平台

- **双脚本引擎**：Java（rbsh `main.java`，Rust 实现 `librbsh.so`，兼容完整 Java 语法）+ JS（Rhino `main.js`，es6/解释执行），两者共享同一套 `PluginMethod` 宿主 API（180+）
- 脚本 ZIP 上传自动校验 `info.prop` 字段（脚本名 / ID / 版本号 / 作者 / `type`），`desc.txt` 作为介绍从 ZIP 内部读取
- 同一脚本 ID + 版本号**无论作者都驳回**
- 用户反馈系统：用户提交反馈 → 管理员回复处理结果 → 用户侧可见处理状态与回复
- 赞助墙：微信/支付宝收款码（赞助说明出现在首页赞助墙列表）

### 🐟 大肥鱼AI（冷雨）

- **独立开关**：冷雨Java 页顶部「大肥鱼AI」卡片，`ai_enabled` 默认关闭；总开关关闭时连 `/指令` 也不响应
- **多模型接入**：OpenAI 兼容接口（默认 `https://api.deepseek.com/chat/completions` + `deepseek-flash`），面板可改 API 地址 / Key / 模型 / 人设 / TTS 音色
- **触发方式**：群内 @ 必回、未 @ 按概率（`/rate` 调整，默认 5%）、代管必回；私聊代管必回，可选「私聊允许非代管触发」；面板另可开关「允许自己触发」（默认关）
- **Function Calling**：92 个工具（发文本/图片/语音/视频/文件/卡片/引用、群管、查询、记忆、配置、文件、HTTP、TTS、生图、表情包）；禁言 / 踢人 / 改名等管理员工具对普通群友直接拒绝
- **AI 表情库**：`save_emo` / `list_emo` / `send_emo` / `del_emo`，路径 / 描述 / 类型 / md5 存 `emo/meta.json`，只把有描述的条目列给 AI，发送走表情小图而非大图
- **消息理解**：语音 `[语音]3" 你好`、视频 `[视频]5"`、表情 `[Emoji]xxx`、戳一戳 `[被戳]` / `[戳一戳]`；纯空消息（无文字无图）直接跳过，不浪费 token
- **生图自审**：`generate_image` 只提交任务立即返回，出图后回排到该会话让 AI 自己审一遍，审核回合禁止再次提交
- **会话记忆**：每会话最多 20 条历史，`/clear` 清空；`/memory 名字 内容` 写入长期记忆
- **指令**（仅代管）：`/on` `/off`（含 `all`）、`/rate`、`/unlimitedAt` `/limitedAt`、`/clear`、`/memory`、`/help`
- **报错可见**：余额不足、Key 失效、限流、文本过长、网络异常等请求失败会直接以消息形式回给用户，并附服务商原始说明（续话题等静默场景同一错误 3 分钟限频）
- **正向 MCP 服务**：模块自建零依赖 HTTP + JSON-RPC 服务端（默认端口 8765，可改），把大肥鱼工具暴露给外部 AI 连接；面板显示连接地址（点击复制）、支持 Bearer token
- **常驻通知 + 悬浮球**：MCP 开启时挂常驻通知（定时补显防 QQ `cancelAll`），并可显示悬浮球；松手 3 秒自动吸附屏幕侧边只露半个圆，点击弹回完整圆形并提示运行状态
- **悬浮球图标**：默认 `res/drawable/deepsleep.png`，可自定义；选图支持正方形裁剪框，单指拖动 + 双指缩放，最终按圆形显示
- **连接预热**：启动时后台探一次 `/models`，规避 DNS 多 IP 时首个死 IP 等满超时导致的首次请求卡顿

### 🎵 音乐点歌（冷雨）

- **多平台点歌**：`点歌` / `QQ点歌` / `网易点歌` / `酷狗点歌` / `酷我点歌` / `咪咕点歌` / `汽水点歌` / `抖音点歌`（后两者无音质档位）
- **音质切换**：`设置(QQ|网易|酷狗|酷我|咪咕)音质<值>`、`查看(QQ|网易|酷狗|酷我|咪咕)音质列表`；配置按聊天独立保存，未设置时沿用接口默认音质
- **播放方式切换**：`切换卡片/语音/链接/文件/下载/空间/播放点歌`
- **赞助密钥**：`配置赞助密钥xxxxx`（密钥到用户后台申请，赞助 20）——仅 `v.yuafeng.cn` 音乐接口需要，配置后 QQ / 网易云 / 酷狗 / 酷我 / 咪咕 / 汽水点歌才可用
- 酷我音乐卡片发送失败时仅 Toast 提示，功能照常尝试发送

### 🎨 模块 UI

- Material 3 配色（Light/Dark 双主题，暗色为 OLED 纯黑，首启跟随系统）
- 首页卡片分组：QQ空间 → 聊天功能 → 资料卡 → 等级加速 → 应用保活 → QQ净化 → 基础配置 → 模块配置
- 所有设置项点击即时写入，无需退出页面
- 模块内页底部液态玻璃导航条：模块首页 / 拓展脚本 / 冷雨Java / 文件管理；顶栏含用户信息、更新日志、赞助墙与首页功能搜索
- 模块配置卡片：展示 DexKit 缓存就绪/缺失情况（缺失项标红），支持「重建 DexKit 缓存」（清缓存后重新扫描，完成后重启 QQ 生效）
- 自定义背景图：从相册选图作为首页背景（拷贝到模块数据目录），未选图时回落默认明暗主题
- 桌面图标 / 模块设置入口的独立首页：侧滑抽屉（QQ 交流群 / Telegram / 用户后台 / 更新日志 / 适配列表），右上角显示版本号并检测更新

### 🎧 第三方 APP 增强（非 QQ / TIM 作用域同样生效）

| APP | 包名 | Hook 能力 |
|-----|------|-----------|
| **KK 键盘** | `im.weshine.keyboard` | 解锁 SVIP / VIP，皮肤 / 字体 / 表情全部可用；关闭所有广告；DexKit 找退出拦截逻辑加全局兜底防崩溃 |
| **酷狗音乐（大字版 + 概念版）** | `com.kugou.android.elder`<br>`com.kugou.android.lite` | ① **跳过所有开屏广告**：GdtSplashActivity / AdContainerActivity / 大字版&概念版 gotoAd 直接跳主界面 `MediaActivity`|
| **傲软抠图** | `com.apowersoft.backgrounderaser` | 解锁 VIP：`VipManager.isVip` / `isVipValid` / `isExpire` / `isVipValidOrBalance` 全部返回 true；`getDeadlineDate` 改写为长有效期；抠图不限次数 |
| **讯飞输入法** | `com.iflytek.inputmethod` | 解锁会员：Hook `VipAidlUtils` → `IVipCoreService$Wrapper` / `VipCoreServiceBinder` 会员判定链路，覆盖 `vip_resource` / `vip_lianai` / `vip_youbang` 三种会员种类 |
| **设备信息X** | `com.liuzh.deviceinfo` | 解锁专业版：以 `hu3.b()` 为唯一判定源头强制返回 true；DexKit 通过 `is_pro_user` 字符串定位 Vip 模型，SharedPreferences 兜底 |
| **无痛单词** | `tech.xiangzi.painless` | 解锁专业版：Hook `UserBean` 的 `isPro()` / `getPro()` / `getProExpire()` / `getProType()`，返回永久专业版（PRO_FOREVER） |
| **木函** | `com.One.WoodenLetter` | 解锁会员：DexKit 通过 `user_gid` 字符串定位 `util.a.f()` / `k()` 判定方法并强制返回会员态，本地存储兜底返回 3 |

---

## 📦 技术特性

1. **NT QQ / NT TIM 原生**
   - 完全不做旧版 QQ 适配，只针对 NT 架构的接口和协议
   - DexKit 动态查找类/方法，应对不同版本 QQ / TIM 的混淆差异

2. **零卡顿**
   - 所有 Hook 回调时间复杂度 O(1)
   - 避免 List 遍历、深度拷贝、循环反射；耗时操作（HTTP/IO）一律丢新 Thread
   - 定时任务仅主进程启动 Timer（通过 `HostInfo.processName == HostInfo.packageName` 判定），从源头减少子进程重复工作
3. **安全**
   - 用户输入统一 PDO 预处理，防止 SQL 注入；XSS 通过 `htmlspecialchars(ENT_QUOTES, 'UTF-8')` 转义
   - ZIP 上传直接读取内部 `info.prop` / `desc.txt`，避免 multipart 中文字段编码问题

---

## 📋 支持版本

| 平台 | 推荐版本 | 包名 |
|------|----------|------|
| NT QQ | 8.9.58 - 9.3.xx | `com.tencent.mobileqq` |
| NT TIM | 3.9.0 - 4.1.0（已适配卡片跳转绕过） | `com.tencent.tim` |
| KK 键盘（全版本） | 最新版即可 | `im.weshine.keyboard` |
| 酷狗音乐（大字版 / 概念版） | 最新版即可 | `com.kugou.android.elder` / `com.kugou.android.lite` |
| 傲软抠图（全版本） | 最新版即可 | `com.apowersoft.backgrounderaser` |
| 讯飞输入法 | 最新版即可 | `com.iflytek.inputmethod` |
| 设备信息X | 最新版即可 | `com.liuzh.deviceinfo` |
| 无痛单词 | 最新版即可 | `tech.xiangzi.painless` |
| 木函 | 最新版即可 | `com.One.WoodenLetter` |
| Android | 10.0 ~ 16 | — |
| Xposed 框架 | LSPosed / LSPatch / FPA / 原子 / 无极（Zygisk 模式）等 | — |

---

## 🧭 目录结构

```
QEdge/
├── app/
│   ├── src/main/java/me/lengyu/rbsh/engine/  # rbsh 引擎门面（BshEngine / NativeBsh / JavaBridge → librbsh.so）
│   └── src/main/java/me/lengyu/qedge/
│       ├── MainActivity.kt / LauncherActivity.kt  # 独立首页（桌面图标 / 模块设置入口）/ 启动页
│       ├── activity/               # SettingActivity（模块内页）+ ThemeHelper
│       ├── common/                 # ModuleScope（协程/线程调度）
│       ├── coldrain/               # 冷雨 QQ 机器人核心（21 功能策略 + 菜单 + 大肥鱼AI）
│       │   ├── ColdRainCore.java / ColdRainFeature.java
│       │   ├── ai/ColdRainAi.java  # 大肥鱼AI（触发 / 上下文 / 生图编排）
│       │   └── features/           # At / 群管 / 签到 / 天气 / 点歌 / 解析 等功能策略
│       ├── hook/
│       │   ├── base/               # BaseHookItem / BaseApiHookItem / BaseSwitchHookItem / BaseClickableHookItem / HookRegistry
│       │   ├── api/                # 通用 Hook 能力（OnMenuBuild / OnSendMsg / OnQZonePush…）
│       │   ├── entry/              # QQPlusInject / QQSettingInject（设置入口劫持）
│       │   ├── item/               # QQ/TIM 具体功能项（每功能一个文件，46 项）
│       │   │   ├── PreventRecall.kt      # 防撤回（协议层拦截）
│       │   │   ├── KeepAliveHook.kt      # 保活（悬浮球 / 后台通知两策略）
│       │   │   ├── RepeatMsg.kt          # 复读机
│       │   │   ├── LevelBoost.kt         # 等级加速（三签到 + 定时说说 + 自动加好友）
│       │   │   ├── QZoneLikeTool.kt      # 空间 HTTP 接口封装（秒赞/秒评/签到/发说说/日签/大会员）
│       │   │   ├── LongClickSendCard.kt  # 长按发送按钮发卡片（三级 Hook 策略）
│       │   │   ├── CopyArkMessage.kt     # 复制卡片消息
│       │   │   ├── TimArkCardBypass.kt   # TIM Ark 卡片白名单绕过
│       │   │   ├── AutoLikeBack.kt       # 名片自动回赞
│       │   │   ├── RemoveLinkInfo.kt     # 屏蔽链接卡片
│       │   │   ├── AntiPokeDelay.java    # 取消拍一拍时间限制
│       │   │   ├── DownloadEmotion.kt    # 图片/视频/语音长按下载
│       │   │   ├── FlashPicBypass.java   # 闪照绕过
│       │   │   ├── TransparentAvatar.kt  # 透明头像
│       │   │   ├── VideoToBubble.kt      # 视频转泡泡
│       │   │   ├── BypassProfileBan.kt   # 绕过资料卡封禁（含昵称兜底）
│       │   │   ├── RemoveQrCodeCheck.kt  # 解除扫码风险限制
│       │   │   ├── SkipScanWaitTime.java # 跳过扫码确认等待
│       │   │   ├── SplitScreenScan.kt    # 分屏/小窗允许扫码
│       │   │   ├── QLogRedirect.kt       # QLog 日志拦截/重定向
│       │   │   ├── RemoveAds.kt          # 去页面内横幅广告
│       │   │   ├── RemoveRiskWebpageBlock.kt  # 解除风险网页拦截
│       │   │   ├── VoiceSpeed.kt         # 语音消息倍速播放
│       │   │   ├── ImageRatioOverride.kt # 篡改发送图片比例
│       │   │   ├── ImageSummary.kt       # 图片外显自定义
│       │   │   ├── EmotionAiTag.kt       # 表情包 AI 标签
│       │   │   ├── ForceVip.java         # 解锁本地会员
│       │   │   ├── DisableAIAvatar.java  # 屏蔽 QQ秀/AI头像
│       │   │   ├── AntiQfixPatch.java    # 禁用 QQ 修复补丁
│       │   │   ├── AntiReport.java       # 禁用 QQ 日志上报
│       │   │   ├── DisableSecCheck.java  # 拦截 QQ 安全校验（SecUtil 重打包/签名校验）
│       │   │   ├── DisableWebSecurityCheck.java  # 拦截网页安全 OCR 检测
│       │   │   ├── WebJsBridgeAllowlist.kt     # 浏览器 JS 接口放行（自定义域名白名单）
│       │   │   ├── ForceModuleToast.java # 强制模块 Toast
│       │   │   ├── ForceInputNoLimit.java       # 解除输入框字数限制
│       │   │   ├── ForceFullScreenBtnShow.java  # 强制显示输入框全屏按钮
│       │   │   ├── ForceSpeaker.java     # 语音消息强制免提，不走听筒
│       │   │   ├── NativeEmotionDownload.kt  # 原生表情包下载（DexKit，QQ 专属）
│       │   │   ├── HideVirtualAvatar.kt      # 表情面板移除「虚拟形象」页签（QQ 专属）
│       │   │   ├── HideSuperEmotion.kt       # 表情面板移除「超级表情」页签 + ViewPager 重建
│       │   │   ├── HideQmateTitleIcon.kt     # 隐藏单聊标题栏「合养秋秋人」入口（QQ 9.3.70+）
│       │   │   ├── HideDressBeancurd.kt      # 隐藏好友装扮豆腐块提示（DexKit，QQ 专属）
│       │   │   ├── HideAioPet.kt             # 屏蔽聊天页贴边 Q宠（DexKit，QQ 9.3.30+）
│       │   │   ├── DisableAioLeftSwipe.kt    # 禁用聊天页左滑进群应用/聊天关系
│       │   │   ├── DisableHomePullDown.kt    # 禁用首页长距离下拉呼出小程序面板（QQ 专属）
│       │   │   ├── Apk1AsApk.kt              # .apk.1 归一化为 APK（DexKit 定位）
│       │   │   └── ...                   # 详见 CodeWiki
│       │   ├── kk/                       # KK 键盘（im.weshine.keyboard）VIP/去广告 Hook
│       │   ├── kugou/                    # 酷狗音乐（大字版/概念版）开屏跳过 + 乐固签名绕过
│       │   ├── aoruan/                   # 傲软抠图（com.apowersoft.backgrounderaser）VIP 解锁
│       │   ├── ifly/                     # com.iflytek.inputmethod
│       │   ├── deviceInfoX/              # com.liuzh.deviceinfo
│       │   ├── painlessword/             # tech.xiangzi.painless
│       │   └── woodenletter/             # com.One.WoodenLetter
│       ├── plugin/                       # 在线脚本引擎（Java(rbsh) + JS(Rhino) 双引擎）
│       │   ├── JsRuntime.kt              # Rhino JS 运行时（单线程 Executor / ES6 / 解释执行）
│       │   ├── PluginManager.java / PluginCompiler.java / PluginCallback.java
│       │   ├── api/PluginMethod.java     # 暴露给脚本的 180+ 宿主 API
│       │   ├── api/FunctionCalling.java  # AI Function Calling 工具层（92 个工具）
│       │   ├── api/EmoStore.java         # AI 表情库元数据（emo/meta.json）
│       │   ├── bean/                     # MsgData / PluginInfo / GroupInfo / MemberInfo / ...
│       │   └── view/ChatSettingLoader.kt + MediaPanelLoader.kt  # 聊天设置 / 媒体面板入口
│       ├── ui/
│       │   ├── pages/                    # HomeScreen（4 Tab）、home/（首页卡片/设置行/侧滑栏/配置弹窗）、coldrain/、file/、media/
│       │   ├── services/OnlinePluginService.kt  # 在线脚本 HTTP 服务
│       │   ├── widget/glass/GlassBackdropHost.java  # 液态玻璃背景宿主
│       │   ├── components/ + core/       # 原子组件 / 对话框 / 主题
│       ├── lifecycle/                    # 寄生 Activity（Parasitics / DynamicActivityRegistry / CounterfeitActivityInfoFactory）
│       ├── utils/
│       │   ├── ModuleConfig.kt           # 集中式 JSON 配置（禁 SharedPreferences）
│       │   ├── HostInfo.kt               # 进程名/包名
│       │   ├── dexkit/                   # DexKitFinder / DexKitTask / DexKitCache / DexKitManager
│       │   ├── json/ + proto/            # JSON/Protobuf 编解码、协议发包
│       │   ├── reflect/ + hook/          # 反射工具 / Hook 扩展
│       │   └── qq/
│       │       ├── CookieTool.java       # skey / pskey / bkn 读取
│       │       ├── ExtraTool.java        # 音乐卡片 / 小程序卡片 / 消息工具
│       │       ├── FriendTool.java       # 好友操作（点赞/发送消息）
│       │       ├── MsgTool.java          # 发消息/图片/视频/卡片/合并转发
│       │       ├── TroopTool.kt          # 群成员/禁言/踢人/头衔
│       │       └── QQCurrentEnv.java     # 当前登录 QQ 号/Uin/路径
```

---

## ⚠️ 免责声明

1. 本项目**仅供学习交流**，请勿用于商业用途或违反腾讯用户协议的行为
2. 作者不对使用本模块导致的账号封禁、财产损失等承担任何责任
3. 脚本内容由用户上传，平台仅提供存储空间，脚本内容责任归上传者本人

---

<p align="center">Made with Java by LengYu</p>
