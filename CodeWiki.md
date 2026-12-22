# QEdge Code Wiki

> 基于 **NT QQ / NT TIM** 的 Xposed 增强模块 + 在线脚本平台。模块化设计，所有功能开关独立可控；Hook 全部 O(1)，无遍历/无循环反射/无深度拷贝；配套 PHP 后台（独立服务端工程，不在本仓库）支持脚本上传、下载、反馈、赞助墙、用户中心。

***

## 目录

1. [项目整体架构](#1-项目整体架构)
2. [技术栈与依赖](#2-技术栈与依赖)
3. [模块职责](#3-模块职责)
4. [核心流程与初始化](#4-核心流程与初始化)
5. [Hook 系统](#5-hook-系统)
6. [DexKit 动态查找](#6-dexkit-动态查找)
7. [冷雨功能核心](#7-冷雨功能核心)
8. [在线脚本插件系统](#8-在线脚本插件系统)
9. [UI 层架构](#9-ui-层架构)
10. [基础设施层](#10-基础设施层)
11. [QQ 服务接口封装](#11-qq-服务接口封装)
12. [项目构建与运行](#12-项目构建与运行)
13. [第三方 APP Hook](#13-第三方-app-hook)
14. [PHP 后台架构](#14-php-后台架构)
15. [附录：工程约束与规范](#15-附录工程约束与规范)

***

## 1. 项目整体架构

### 1.1 分层架构

```
┌─────────────────────────────────────────────────────────────┐
│                     UI 层 (Jetpack Compose)                   │
│  MainActivity / HomeScreen / ColdRainScreen / FileManager   │
├─────────────────────────────────────────────────────────────┤
│                      功能业务层                               │
│  ┌──────────────┐  ┌──────────────┐  ┌──────────────────┐   │
│  │ ColdRainCore │  │ PluginManager│  │ QQ/TIM 功能Hook  │   │
│  └──────────────┘  └──────────────┘  └──────────────────┘   │
├─────────────────────────────────────────────────────────────┤
│                     Hook 框架层                              │
│  XposedEntry -> MainHook -> HookRegistry -> BaseHookItem    │
├─────────────────────────────────────────────────────────────┤
│                   DexKit 动态查找层                          │
│  DexKitFinder / DexKitTask / DexKitCache                    │
├─────────────────────────────────────────────────────────────┤
│                     基础设施层                               │
│  ModuleConfig / LogUtils / HttpUtils / QQCurrentEnv / ...   │
├─────────────────────────────────────────────────────────────┤
│              QQ Stub 接口层 (qqinterface)                    │
│  IKernelService / IFriendsInfoService / MsgElement / ...    │
└─────────────────────────────────────────────────────────────┘
```

### 1.2 工程目录结构

```
QEdge/
├── app/                                     # 主模块（Xposed + UI）
│   └── src/main/java/
│       ├── com/liquidglass/java/miba/       # LiquidGlass 液态玻璃组件源码
│       ├── me/lengyu/rbsh/engine/           # rbsh 引擎门面（BshEngine/NativeBsh/JavaBridge → librbsh.so）
│       └── me/lengyu/qedge/
│           ├── coldrain/                    # 冷雨机器人核心（21 功能策略 + 菜单 + 大肥鱼AI）
│           │   ├── ColdRainCore.java / ColdRainFeature.java
│           │   ├── ai/ColdRainAi.java       # 大肥鱼AI（触发/上下文/生图编排/错误上报）
│           │   ├── ai/McpServer.java        # 正向 MCP 服务端（零依赖 HTTP + JSON-RPC）
│           │   ├── ai/McpWindow.kt          # MCP 常驻通知 + 悬浮球（吸附/图标裁剪）
│           │   └── features/                # 各功能策略（At/群管/签到/天气/解析/...）
│           ├── hook/                        # Hook 系统
│           │   ├── XposedEntry.java / MainHook.java / UserData.java / HeartbeatManager.java
│           │   ├── annotation/  # HookItemAnnotation / HookCategory
│           │   ├── api/         # 事件分发（OnReceiveMsg/OnSendMsg/OnMenuBuild/...）
│           │   ├── base/        # 基类 + HookRegistry 注册中心
│           │   ├── item/        # 功能项（防撤回/闪照破解/保活/复读/...46 项）
│           │   ├── entry/       # QQPlusInject / QQSettingInject（设置入口劫持）
│           │   ├── kk/          # KK键盘
│           │   ├── kugou/       # 酷狗音乐（大字版 / 概念版）
│           │   ├── aoruan/      # 傲软抠图
│           │   ├── ifly/        # com.iflytek.inputmethod
│           │   ├── deviceInfoX/ # com.liuzh.deviceinfo
│           │   ├── painlessword/# tech.xiangzi.painless
│           │   └── woodenletter/# com.One.WoodenLetter
│           ├── plugin/                      # 在线脚本引擎（Java/rbsh + JS/Rhino 双引擎）
│           │   ├── PluginManager.java / PluginCompiler.java / PluginCallback.java
│           │   ├── JsRuntime.kt             # JS(Rhino) 运行时
│           │   ├── PluginError.java / FixClassLoader.java
│           │   ├── api/PluginMethod.java    # 暴露给脚本的 180+ 宿主 API
│           │   ├── api/FunctionCalling.java # AI Function Calling 工具层（92 个工具）
│           │   ├── api/EmoStore.java        # AI 表情库元数据（emo/meta.json）
│           │   ├── bean/                    # MsgData/PluginInfo/GroupInfo/MemberInfo/...
│           │   └── view/                    # ChatSettingLoader.kt / MediaPanelLoader.kt
│           ├── ui/                          # Compose UI
│           │   ├── pages/home/              # 新首页（MainScreen 侧滑栏 + 卡片）
│           │   ├── pages/coldrain/          # 冷雨配置页
│           │   ├── pages/file/              # 文件管理/编辑器/音频/图片
│           │   ├── pages/media/             # 表情/语音/视频综合面板
│           │   ├── services/OnlinePluginService.kt  # 在线脚本 HTTP 服务
│           │   ├── widget/glass/            # GlassBackdropHost（液态玻璃背景宿主）
│           │   └── components/ + core/theme/  # 原子组件/对话框/主题
│           ├── lifecycle/                   # 寄生Activity（Parasitics/DynamicRegistry/CounterfeitFactory）
│           ├── utils/                       # 工具集（配置/日志/网络/反射/DexKit/proto/json/qq）
│           ├── activity/                    # SettingActivity / ThemeHelper
│           ├── common/ModuleScope.kt        # IO 协程调度
│           └── MainActivity.kt / LauncherActivity.kt
│
├── qqinterface/                            # QQ接口stub（compileOnly）
├── libs/libxposed/                         # Xposed API
├── libsrc/com/liquidglass/java/miba/       # LiquidGlass 库源码（独立 sourceSet）
├── build.gradle.kts
└── gradle/libs.versions.toml
```

***

## 2. 技术栈与依赖

| 项目                              | 版本                       | 用途                                     |
| ------------------------------- | ------------------------ | -------------------------------------- |
| compileSdk / targetSdk / minSdk | 37 / 37 / 28 (Android 9) | <br />                                 |
| AGP / Kotlin                    | 9.1.1 / 2.4.10           | <br />                                 |
| Compose BOM                     | 2026.06.01               | UI 框架                                  |
| <br />                          | <br />                   | <br />                                 |
| <br />                          | <br />                   | <br />                                 |
| <br />                          | <br />                   | <br />                                 |
| <br />                          | <br />                   | <br />                                 |
| DexKit                          | 2.2.0                    | 动态查找混淆类/方法                             |
| Protobuf JavaLite               | 4.35.1                   | 协议解析                                   |
| Rhino                           | 1.7.15                   | JS 插件脚本引擎（ES6，解释执行）                    |
| rbsh                            | 本地 `librbsh.so`          | Java 插件脚本引擎（Rust 实现，JNI 调用，兼容 Java 语法） |
| Xposed API                      | 82                       | Hook 框架（compileOnly）                   |

**NDK**：`abiFilters = ["arm64-v8a"]`（仅保留 64 位，32 位设备由 `XposedEntry` 拦截并提示）

**资源 ID 隔离**：`--package-id 0x69` 避免与宿主 QQ 资源冲突。

**R8 配置**：`android.enableR8.fullMode=true`，Proguard 保留 `-keep class me.lengyu.qedge.** { *; }` 和 `-dontobfuscate`，禁止 `-dontoptimize`。

***

## 3. 模块职责

### 3.1 app 模块

| 子包           | 职责                                   | 关键类                                                                       |
| ------------ | ------------------------------------ | ------------------------------------------------------------------------- |
| `hook/`      | Xposed Hook 系统，宿主注入入口                | `XposedEntry`, `MainHook`, `HookRegistry`                                 |
| `coldrain/`  | 冷雨 QQ 机器人：消息处理、功能调度、群管               | `ColdRainCore`, `ColdRainFeature`                                         |
| `plugin/`    | Java(rbsh) + JS(Rhino) 双引擎脚本加载/编译/执行 | `PluginManager`, `PluginCompiler`, `JsRuntime`, `PluginCallback`          |
| `ui/`        | Compose UI：新首页/在线脚本/冷雨配置/文件管理        | `home/MainScreen`, `HomeScreen`, `services/OnlinePluginService`           |
| `utils/`     | 基础设施：配置、日志、网络、反射、DexKit              | `ModuleConfig`, `LogUtils`, `QQCurrentEnv`                                |
| `lifecycle/` | 寄生 Activity：在 QQ 进程中启动模块界面           | `Parasitics`, `DynamicActivityRegistry`, `CounterfeitActivityInfoFactory` |

### 3.2 qqinterface 模块

QQ/TIM 接口 Stub 层（compileOnly，不打包）：提供 NT 内核接口、消息数据类、QRoute 路由接口的签名，编译时类型检查，运行时通过宿主 ClassLoader 加载真实类。

***

## 4. 核心流程与初始化

### 4.1 Xposed 注入流程

```
XposedEntry.initZygote()           -- 检测 Hook 框架（LSPosed/EdXposed/Dreamland）
    |
XposedEntry.handleLoadPackage()    -- 按包名分流（32 位设备直接拒绝并 Toast）
    |
    ├─ QQ/TIM: hookBaseApplicationOnCreate(classLoader)
    |       ├─ 同时挂两条临时 hook（谁先命中谁启动，doRealStartup 后 unhook 另一条）：
    |       │  ① QFixApplicationImplProxy.attachBaseContext
    |       │       before: 拦截所有 BaseDexClassLoader 构造，捕获热更 loader
    |       │               （toString 含 com.tencent. 且非模块 / TinkerClassLoader / DelegateLastClassLoader）
    |       │               -> 摘掉构造函数上的临时 hook -> doRealStartup(热更 loader)
    |       │       after : 未捕获热更 loader -> doRealStartup(lpparam.classLoader) 回退
    |       │  ② BaseApplicationImpl.onCreate（直接用 lpparam.classLoader）
    |       ├─ doRealStartup(realClassLoader)（startupHooked CAS 保证仅一次）:
    |       │       unhookTemporaryHooks() -> ReflectUtils.setHostClassLoader(realClassLoader)
    |       │       -> hookApplicationOnCreate(realClassLoader)
    |       └─ BaseApplicationImpl.onCreate 回调（initialized CAS 保证仅一次）:
    |               HostInfo.init() + Parasitics.initForStubActivity()
    |               ├─ DexKitCache.initCache() -> MainHook.registerHookItems()
    |               │       （必须先注册：expectedKeys() 从 HookRegistry 收集任务，
    |               │         否则新增 DexKitTask 的 key 不参与校验，缓存缺项会被误判为完整）
    |               ├─ 缓存有效(validateAllTasks())? 是 -> MainHook.loadHook()
    |               │                              否 -> DexKitFinder.doFind() -> 显示查找弹窗
    |               └─ MainHook.loadHook():
    |                   ├─ ConfigWarmup              异步预热 JsonConfigUtils 类初始化
    |                   ├─ HeartbeatManager.isBanned() 封禁检查
    |                   ├─ registerHookItems()        注册所有 BaseHookItem
    |                   ├─ FromServiceMsgDispatcher.loadHook() 服务消息分发
    |                   ├─ loadApiHook()              加载 API 类 Hook
    |                   ├─ initSwitchHookItem()       初始化开关型 Hook
    |                   ├─ hookAccountChange()        监听账号切换
    |                   ├─ 3s 延迟 -> ChatSettingLoader.loadHook() / MediaPanelLoader.loadHook()
    |                   └─ 5s 延迟 -> loadPluginsIfNeeded() -> ColdRainCore.init()
    |
    ├─ KK 键盘      -> KKHook.loadHook()
    ├─ 酷狗音乐     -> KuGouHook.loadHook()（大字版 com.kugou.android.elder / 概念版 com.kugou.android.lite 分别入口）
    ├─ 傲软抠图     -> AoRuanHook.loadHook()
    ├─ 讯飞输入法   -> IFlyHook.loadHook()
    ├─ 设备信息X    -> DeviceInfoXHook.loadHook()
    ├─ 无痛单词     -> PainlessWordHook.loadHook()
    └─ 木函         -> WoodenLetterHook.loadHook()
```

### 4.2 DexKit 首次查找流程

1. `registerHookItems()` 注册 Hook 项；Hook `SplashActivity.doOnCreate` 与 `onCreate`（取先触发者）显示 Compose 查找进度弹窗
2. 收集所有 `DexKitTask`，过滤 `.filter { it.isApplicable() }`（另含 `TroopTool` / `QZoneLikeTool`）
3. `DexKitBridge.create(sourceDir)` 加载宿主 APK
4. 逐个执行 `getQueryMap()` -> FindClass / FindMethod（无结果时 `putUnresolved` 留痕）
5. 结果存入 `DexKitCache.cacheMap`（key = `TaskTAG->QueryName`）
6. 保存缓存到文件 -> 提示完成 -> 加载 Hook（`MainHook.loadHook()`）

### 4.3 账号切换流程

1. Hook `QQAppInterface` 消息 Facade 初始化方法
2. 3s 延迟执行 `onAccountChanged()`：
   - `QQCurrentEnv.reset()` 清空缓存
   - `processDataForCurrent("init")` 重初始化 Hook 数据
   - `loadPluginsIfNeeded()` 重载插件
   - `HeartbeatManager.startHeartbeat()` 重启心跳

***

## 5. Hook 系统

### 5.1 入口类

#### [XposedEntry.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/XposedEntry.java)

Xposed 模块入口，实现 `IXposedHookLoadPackage` + `IXposedHookZygoteInit`。

| 函数                                               | 说明                                                                                                                                                                    |
| ------------------------------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `initZygote(StartupParam)`                       | 检测 Hook 框架类型，保存 modulePath                                                                                                                                            |
| `handleLoadPackage(LoadPackageParam)`            | 按包名分发：QQ/TIM -> `hookBaseApplicationOnCreate`；第三方 APP -> 立即对应 hook                                                                                                    |
| `hookBaseApplicationOnCreate(classLoader)`       | QQ/TIM 主入口，同时挂 QFix 代理 `attachBaseContext` 与 `BaseApplicationImpl.onCreate` 两条临时 hook                                                                                 |
| `hookQFixAttach(attach, classLoader)`            | QFix 路：`attachBaseContext` before 拦截 `BaseDexClassLoader` 全部构造捕获热更 loader（命中即摘构造函数 hook 并 `doRealStartup(loader)`），after 未捕获则 `doRealStartup(lpparam.classLoader)` 回退 |
| `doRealStartup(realClassLoader)`                 | `startupHooked` CAS 保证仅一次：`unhookTemporaryHooks()` + `ReflectUtils.setHostClassLoader` + `hookApplicationOnCreate`                                                    |
| `hookApplicationOnCreate(classLoader)`           | 挂 `BaseApplicationImpl.onCreate`；回调内 `initialized` CAS 抢占后做 HostInfo/Parasitics 初始化与缓存校验（有效 -> `MainHook.loadHook()`，否则 `DexKitFinder.doFind()`）                      |
| `addTemporaryHook` / `unhookTemporaryHooks`      | `temporaryUnhooks` 列表登记 / 统一卸载临时 hook                                                                                                                                 |
| `getModulePathFromClassLoader()`                 | modulePath 为 null 时从 dexElements 反向查找 .apk 路径                                                                                                                         |
| `is32BitDevice()` / `reject32BitDevice(lpparam)` | 32 位设备仅 Toast 提示「QEdge 不支持 32 位系统版本」，不执行 Hook                                                                                                                         |

三个 AtomicBoolean 分工：`startupHooked` 守护 `doRealStartup` 的挂载动作、`hasCapturedTinker` 守护热更 loader 的首次捕获、`initialized` 守护 onCreate 回调内的真正初始化。三者分离的原因见 [XposedEntry.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/XposedEntry.java#L315-L331) 注释。`loadHooksOffMainThread()`（把缓存读盘/校验/注册移到后台调度器）在类中定义但未找到调用点 —— \[需确认]（见 [XposedEntry.java#L376-L400](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/XposedEntry.java#L376-L400)）。

支持的宿主（`isNameSupported` 用 `startsWith` 匹配）：`com.tencent.mobileqq`, `com.tencent.tim`, `im.weshine.keyboard`, `com.iflytek.inputmethod`, `com.kugou.android`, `com.apowersoft.backgrounderaser`, `com.liuzh.deviceinfo`, `tech.xiangzi.painless`, `com.One.WoodenLetter`

实际分发分支：QQ/TIM -> `hookBaseApplicationOnCreate`；`im.weshine.keyboard` -> `hookKK`；`com.iflytek.inputmethod` -> `hookIFly`；`com.kugou.android.elder` -> `hookKuGouElder`；`com.kugou.android.lite` -> `hookKuGouLite`；`com.apowersoft.backgrounderaser` -> `hookAoRuan`；`com.liuzh.deviceinfo` -> `hookDeviceInfoX`；`tech.xiangzi.painless` -> `hookPainless`；`com.One.WoodenLetter` -> `hookWoodenLetter`。普通版 `com.kugou.android` 虽通过 `isNameSupported` 校验，但无对应分支，实际不 Hook。

#### [MainHook.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/MainHook.java)

Hook 加载调度中心。

| 函数                     | 说明                                                                                                                                                                                |
| ---------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `registerHookItems()`  | 静态注册 56 个 BaseHookItem 到 HookRegistry，见 [MainHook.java#L89-L146](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/MainHook.java#L89-L146) |
| `loadHook()`           | 主入口：ConfigWarmup 预热 -> 检查封禁 -> 注册 -> 服务消息分发 -> 加载 API Hook -> 初始化开关 Hook -> 账号切换 -> 3s 加载 ChatSettingLoader/MediaPanelLoader -> 5s 插件+冷雨                                          |
| `loadApiHook()`        | 遍历所有 BaseApiHookItem，`isInTargetProcess()` 则 `loadHook()`                                                                                                                         |
| `initSwitchHookItem()` | 遍历所有 BaseSwitchHookItem，读取配置启用/禁用                                                                                                                                                 |
| `hookAccountChange()`  | 多策略监听账号切换（优先特定方法 -> 兜底构造函数）                                                                                                                                                       |
| `onAccountChanged()`   | 重置 QQ 环境 -> 重初始化数据 -> 重载插件 -> 重启心跳                                                                                                                                                |

### 5.2 Hook 基类体系

```java
// 所有 Hook 项的根类
public abstract class BaseHookItem {
    protected boolean isEnable = true;
    public boolean isInTargetProcess();  // 根据 HookItemAnnotation 判断当前进程
    public boolean isEnable();
    public void setEnable(boolean enable);
}
```

继承链：

```
BaseHookItem
├── BaseApiHookItem<T extends Listener>     // 观察者模式，事件分发
│   ├── OnGetRKey / OnReceiveMsg / OnSendMsg       // RKey / 收发消息
│   ├── OnMenuBuild / OnPaiYiPai                   // 菜单构建 / 拍一拍
│   ├── OnTroopJoin / OnTroopQuit / OnTroopShutUp  // 进退群 / 禁言
│   ├── OnQZonePush                                // QZone 推送
│   ├── FromServiceMsgDispatcher                   // 服务消息分发
│   ├── FlashPicBypass / DownloadEmotion           // 闪照破解 / 资源下载
│   ├── TransparentAvatar / VideoToBubble          // 透明头像 / 视频转泡泡
│   ├── AntiPokeDelay / TimArkCardBypass           // 取消拍延迟 / TIM 卡片绕过
│   ├── LevelBoost / AutoLikeBack                  // 等级加速 / 名片回赞
│   ├── RemoveLinkInfo / AntiReport / AntiQfixPatch // 屏蔽链接卡片 / 上报·补丁拦截
│   ├── ForceVip / DisableAIAvatar                 // 解锁本地会员 / 屏蔽 QQ秀·AI头像
│   ├── DisableSecCheck / DisableWebSecurityCheck  // 安全校验拦截 / 网页安全 OCR 拦截
│   ├── ForceModuleToast / ForceInputNoLimit       // 强制模块 Toast / 输入无限制
│   ├── ForceFullScreenBtnShow                     // 强制显示全屏按钮
│   ├── SplitScreenScan                            // 分屏允许扫码
│   └── NativeEmotionDownload                      // 原生表情包下载（QQ 专属，DexKit 定位）
│
├── BaseSwitchHookItem                      // 开关型 Hook（UI 开关控制）
│   ├── KeepAliveHook / PreventRecall / RepeatMsg  // 保活 / 防撤回 / 复读
│   ├── CopyArkMessage / LongClickSendCard         // 复制卡片 / 长按发卡片
│   ├── BypassProfileBan / RemoveQrCodeCheck       // 绕过资料卡封禁 / 解除扫码限制
│   ├── SkipScanWaitTime / QLogRedirect            // 跳过扫码确认 / QLog 日志处理
│   ├── RemoveAds / RemoveRiskWebpageBlock         // 去横幅广告 / 解除风险网页拦截
│   ├── VoiceSpeed / ImageRatioOverride            // 语音倍速 / 篡改图片比例
│   ├── ImageSummary / EmotionAiTag                // 图片外显自定义 / 表情包 AI 标签
│   ├── ForceSpeaker                               // 语音消息强制免提
│   ├── HideVirtualAvatar / HideSuperEmotion       // 表情面板移除虚拟形象 / 超级表情页签
│   ├── HideQmateTitleIcon                         // 隐藏好友单聊标题栏合养秋秋人入口
│   ├── HideDressBeancurd / HideAioPet             // 隐藏好友装扮豆腐块 / 屏蔽聊天页 Q宠
│   ├── DisableAioLeftSwipe / DisableHomePullDown  // 禁用聊天页左滑 / 禁用首页下拉小程序
│   ├── Apk1AsApk                                 // .apk.1 归一化为 APK
│   ├── WebJsBridgeAllowlist                       // 浏览器 JS 接口放行
│   └── ...
│
└── BaseClickableHookItem                   // 可点击菜单项
    ├── QQPlusInject                        // QQ+ 注入
    └── QQSettingInject                     // 设置页注入
```

> `QZoneLikeTool` 不是 HookItem，而是 `DexKitTask`——QZone HTTP 接口封装（秒赞/秒评/签到/发说说/日签/大会员），被 `LevelBoost`、`AutoLikeBack` 等调用。

### 5.3 观察者模式（API Hook）

每个 `BaseApiHookItem` 内部维护 `List<T extends Listener>` 监听器：

```java
OnReceiveMsg.INSTANCE.registerListener(msgRecord -> { ... });
```

以 OnReceiveMsg 为例：`loadHook()` 通过 DexKit 三策略查找 `IKernelMsgService` 实现类 -> Hook `onRecvMsg(ArrayList<MsgRecord>)` after -> `notifyListeners(msgRecord)`。

### 5.4 HookRegistry 注册中心

| 方法                              | 说明                              |
| ------------------------------- | ------------------------------- |
| `register(BaseHookItem)`        | 注册单个 Hook 项（按 Class 去重）         |
| `getHookItems()`                | 返回所有 Hook 项副本                   |
| `getHookItemsByClass(Class<T>)` | 按类型过滤（如获取所有 BaseSwitchHookItem） |

### 5.5 核心功能深度解析

#### 5.5.1 防撤回 `PreventRecall`

**Hook 点**：`IQQNTWrapperSession$CppProxy.onMsfPush(cmd, buffer, pushExtraInfo)`

**核心思路**：拦截撤回推送，在协议层修改数据，使 QQ 内核收不到撤回通知，被撤回的消息依然可见。

**两条推送流**：

| 推送               | cmd                                                  | 处理方式                               |
| ---------------- | ---------------------------------------------------- | ---------------------------------- |
| **InfoSyncPush** | `trpc.msg.register_proxy.RegisterProxy.InfoSyncPush` | 从 syncInfoBody 中移除撤回消息条目，内核收不到撤回通知 |
| **MsgPush**      | `trpc.msg.olpush.OlPushService.MsgPush`              | 将撤回操作中的 msgSeq 改为非法值 `1`，撤回失效      |

**撤回识别**（原始字节操作，不依赖 ProtoBuf 序列化库）：

- 私聊撤回：`msgType=528` + `msgSubType=138`
- 群聊撤回：`msgType=732` + `msgSubType=17`

**撤回元数据存储**：`ConcurrentHashMap<String, RecallMeta>`，key = `peerUin/groupUin_msgSeq`，用于后续 UI 提示。

**已撤回提示**：Hook `AIOBubbleMsgItemVB.handleUIState`，在消息视图刷新时查找 `recallMetaMap` 匹配，添加蓝色（`#12B7F5`、14sp、居中）「消息已撤回」标签。

**线程模型**：`recallExecutor`（单线程守护线程池）处理所有 Proto 解析和字节操作，`Future.get(500ms)` 等待结果。

**AIO 刷新**：双重策略查找 RecyclerView（向上父链遍历深度 50 + Activity decorView 递归搜索），缓存 adapter 引用，撤回时主动 `notifyDataSetChanged`。

#### 5.5.2 复制卡片消息 `CopyArkMessage`

**Hook 点**：`AIOBubbleMsgItemVB.handleUIState`

**功能**：检测消息中的 `ArkElement`，在卡片消息上方添加橙红色「长按复制卡片」按钮（`#69F0AE`、13sp），长按将卡片 JSON 数据（`bytesData` 字段）复制到剪贴板。

**复用处理**：非卡片消息时主动移除旧按钮（`removeView`），处理 ListView/RecyclerView 视图复用场景。

**视图获取**：`e` 字段优先 + `getHostView()` 备选，与防撤回共用 `getVBView()` 策略。

**配置**：`copy_ark_message`，默认关闭，UI 位于「聊天功能」卡片中「防撤回」之后。

#### 5.5.3 长按发送按钮发卡片 `LongClickSendCard`

**功能**：开启后，聊天界面长按发送按钮，将输入框内容作为 Ark 卡片 JSON 发送；非 JSON 内容 Toast 提示「卡片格式错误」；发送成功后自动清空输入框。

**三级 Hook 策略**（策略 2 和 3 同时运行，互不干扰）：

| 策略   | Hook 点                                                                               | 说明                                                                          |
| ---- | ------------------------------------------------------------------------------------ | --------------------------------------------------------------------------- |
| 策略 1 | `AIOSendMsgVBDelegate.bindViewAndData` after                                         | 从 binding 字段提取 EditText 和可点击发送按钮                                            |
| 策略 2 | `AIODefaultInputViewBinder` / `GuildAioDefaultInputViewBinder.bindViewAndData` after | 字段遍历 + `e.e`（EditText）/ `e.l/f/g/h/i/j/k/m/n`（按钮）查找                         |
| 策略 3 | `AIODelegate.show` after                                                             | 四次延时扫描视图树（300ms/800ms/1500ms/2500ms），从 decorView 递归查找 EditText + 同级/父级可点击按钮 |

**按钮标记**：`setTag("qedge_send_card_tag")` 防止重复设置长按监听器。

**配置**：`long_click_send_card`，默认关闭，UI 位于「聊天功能」卡片中「复制卡片消息」下方。

#### 5.5.4 聊天设置入口劫持 `ChatSettingLoader`

**功能**：将模块的脚本管理、冷雨配置以 BottomSheet 形式注入到聊天页面的 UI 入口。通过长按聊天页特定元素触发。

**7 个可选入口**（HomeScreen 卡片式 radio 单选，4 个一行，选中蓝色高亮加粗，需重启 QQ 生效）：

| 入口 key          | 对应 UI 元素    |
| --------------- | ----------- |
| `more_features` | 右下角加号       |
| `chat_settings` | 右上角三条杠      |
| `bubble`        | 泡泡（消息拍摄按钮）  |
| `emoji`         | 表情（表情面板按钮）  |
| `camera`        | 相机按钮        |
| `album`         | 相册（图片选择器按钮） |
| `voice`         | 语音（语音面板按钮）  |

**弹窗结构**：`LazyColumn` 列表，展示「脚本管理」列表（每个插件一条，含开关 + 长按菜单）和「冷雨配置」入口。

#### 5.5.5 等级加速 & QZone 定时任务 `LevelBoost`

实现位于 [LevelBoost.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/item/LevelBoost.kt)（`object LevelBoost : BaseApiHookItem<LevelBoost.Listener>()`），QZone HTTP 接口由 `QZoneLikeTool` 提供。

**三重触发机制**（所有等级加速功能必须实现）：

1. **加载时触发**：`loadHook` 启动时检查
2. **开关切换触发**：UI 打开开关时立即检查
3. **00:00 每日触发**：主进程 Timer 定时任务（延迟 5s 启动、周期 60s）

**每日去重**：`isDoneToday(tag)` / `markDoneToday(tag)` 幂等机制，确保同一天只执行一次；`markDoneToday` 会顺带清理 -7\~-4 天的旧 key。

| 功能      | 配置键                           | 说明                                    |
| ------- | ----------------------------- | ------------------------------------- |
| 空间等级签到  | `qzone_daily_checkin_enabled` | QZone 打卡                              |
| QQ 日签打卡 | `qq_daily_sign_enabled`       | ti.qq.com 签到                          |
| 大会员签到   | `qq_bigvip_checkin_enabled`   | QQ 大会员中心                              |
| 自动加好友   | `level_boost_enabled`         | 等级加速加好友（16 个 BOT\_UINS 中随机取 3 个）      |
| 空间浏览    | `space_browse_enabled`        | 提取最多 15 条好友动态链接，带 cookie 以 800ms 间隔访问 |
| 定时说说    | `qzone_schedule_mood_enabled` | 用户自定义时间（HH:mm，默认 08:30）+ 内容           |

#### 5.5.6 保活机制 `KeepAliveHook`

**两种保活策略**（独立开关）：

| 策略    | 配置键                     | 说明                                                        |
| ----- | ----------------------- | --------------------------------------------------------- |
| 悬浮球保活 | `keep_alive_pixel`      | 复用正向 MCP 悬浮球（[McpWindow.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/coldrain/ai/McpWindow.kt)）驻留进程；MCP 悬浮窗开启时视为已开启，共用同一个球不会重复 |
| 后台通知  | `keep_alive_background` | 常驻通知栏「QEdge 保活服务运行中」                                      |

> 前台通知策略与 1×1 像素窗已删除（`keep_alive_foreground` 废弃）。悬浮球显隐由 `McpWindow` 统一判断：`MCP 运行中且悬浮窗开启` 或 `悬浮球保活开启` 即显示；点击提示文案随状态在「QEdge 保活中」/「QEdge MCP 运行中」间切换。

**关键约束**：必须使用主线程 Looper 操作 WindowManager；通知每 3 秒重新下发（QQ 主界面 `onResume` 会触发 `NotificationManager.cancelAll()`）。

#### 5.5.7 复读机 `RepeatMsg`

**Hook 点**：AIO 消息气泡视图（与防撤回/复制卡片共用 `getVBView()` 策略）。

**功能**：开启后，在单聊/群聊消息气泡旁注入「复读」入口，点击即可自动复读该条消息（图片/语音/视频等各类 Element 一并转发）。

**配置**：`repeat_msg`，默认关闭，UI 位于「聊天功能」卡片。

#### 5.5.8 绕过资料卡封禁 `BypassProfileBan`

**配置**：`bypass_profile_ban`，默认关闭，UI 位于「资料卡」卡片。

**功能**：强制显示被封禁用户的 QQ 资料卡主页，绕过封禁拦截弹窗；并修复被 ban 账号资料卡按钮/头像变暗、昵称不显示的问题。

**三个 Hook 出口**：

| Hook 点                                                  | 处理                                                                                                                                                              |
| ------------------------------------------------------- | --------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `ProfileCardForbidAccountHelper.isForbidByAnyType`      | HookReplace 强制返回 `false`（匹配任意封禁码）                                                                                                                               |
| `ProfileCardForbidAccountHelper.isForbidBySpecifyTypes` | 遍历 `declaredMethods` 按方法名 + 返回 boolean 匹配签名（版本差异，绕过具体参数类型），强制返回 `false`                                                                                         |
| `FriendProfileCardActivity.updateForbidState`           | HookBefore 重置 `ProfileCardInfo.card.isForbidAccount=false`，避免按钮/头像变暗；记录首个有效本地昵称，经 `updateNameArrayByCard` 兜底回填 `strNick` / `nameArray[0]` / `allInOne.nickname` |

字段重置同时清空 `card.forbidCode`，彻底规避服务端下发封禁标记导致的界面禁用态。

#### 5.5.9 解除扫码限制 `RemoveQrCodeCheck`

**配置**：`remove_qrcode_check`，默认关闭。

**功能**：解除长按识别或从相册扫描二维码时的风险校验。

**Hook 点**：`com.tencent.open.agent.QrAgentLoginManager` 的扫码风险检查方法。

**实现**：方法名混淆，通过反射遍历方法，按返回类型 void + 参数组合定位后，在 HookReplace 中通过 HookUtils 遍历参数改写**首个 boolean 参数**为 false，兼容 `(boolean,String,Bundle)` 与 `(QrAgentLoginManager,boolean,String,Bundle)` 两种签名。

#### 5.5.10 跳过扫码确认等待 `SkipScanWaitTime`

**配置**：`skip_scan_wait_time`，默认关闭。

**功能**：扫码登录确认页忽略倒计时，可直接点击「确认」按钮。

**Hook 点**：`com.tencent.biz.qrcode.activity.QRLoginAuthActivity.doOnCreate`。

**实现**：HookAfter 遍历视图查找 `QUIButton`（直接类型匹配，非反射），通过 `setEnabled(true)` + 重置类型（`setType`/清除倒计时相关状态）立即启用确认按钮，主线程 Handler 操作。

#### 5.5.11 QLog 日志处理 `QLogRedirect`

**配置**：`qlog_redirect_mode`（`off`/`mute`/`redirect`），UI 为弹窗三选一，开关控制启停。

**功能**：Hook `com.tencent.qphone.base.util.QLog` 的日志汇总点，三种模式：

| 模式              | 行为                                                    |
| --------------- | ----------------------------------------------------- |
| `off`（关闭）       | 完全放行原日志，不影响 QQ                                        |
| `mute`（纯拦截）     | 丢弃 QQ 所有日志（logcat/beacon/文件），不写任何本地文件                 |
| `redirect`（重定向） | 拦截并丢弃原日志，写入 `QEdge/log/QLog/yyyy-MM-dd_HH.log`（按小时分片） |

写入采用异步队列（`LinkedBlockingQueue` + 单线程消费者），保证 O(1) 不阻塞主线程。

#### 5.5.12 语音倍速 / 图片比例 / 图片外显 / 表情标签

| 功能        | 类                    | 配置键                                                        | 说明                                                       |
| --------- | -------------------- | ---------------------------------------------------------- | -------------------------------------------------------- |
| 语音消息倍速播放  | `VoiceSpeed`         | `voice_speed_enable` / `voice_speed_value`（默认 1.5）         | Hook 底层播放器 `setPlaySpeed`，强制固定倍速，UI 弹窗可自定义               |
| 篡改发送图片比例  | `ImageRatioOverride` | `image_ratio` / `image_ratio_width` / `image_ratio_height` | 对所有发送的图片元素（picElement）强制设置 picWidth/picHeight，UI 弹窗输入宽高  |
| 图片外显自定义   | `ImageSummary`       | `image_summary` 相关                                         | 发送图片时将外显摘要改为随机文案或 HTTP 接口返回内容                            |
| 表情包 AI 标签 | `EmotionAiTag`       | `emotion_ai_tag`                                           | 发送单图纯表情包（picType=1000）改为 2000 + picSubType=14，带上「AI表情」标签 |

#### 5.5.13 平台级功能（去广告 / 风控 / 会员 / 上报）

| 功能          | 类                         | 配置键                                                  | 说明                                                       |
| ----------- | ------------------------- | ---------------------------------------------------- | -------------------------------------------------------- |
| 去页面内横幅广告    | `RemoveAds`               | `remove_ads`                                         | 拦截 QQ 主界面顶部横幅（LebaPluginBannerView）等广告数据源                |
| 解除风险网页拦截    | `RemoveRiskWebpageBlock`  | `remove_risk_webpage`                                | 点消息链接时不再被 `c.pc.qq.com` 风险页拦截                            |
| 解锁本地会员      | `ForceVip`                | `force_vip`                                          | 本地强制超级会员/VIP/SVIP，解锁自动语音转文字、表情收藏 500 上限、语音/文件上传限制（主页不显示） |
| 屏蔽 QQ秀/AI头像 | `DisableAIAvatar`         | `disable_ai_avatar`                                  | Hook 相关 boolean 判断方法强制返回 false                           |
| 禁用 QQ 修复补丁  | `AntiQfixPatch`           | `anti_qfix_patch`                                    | 拦截并禁用 QQ 的修复补丁机制                                         |
| 禁用 QQ 日志上报  | `AntiReport`              | `anti_report`                                        | 在最终 SSO 发送前拦截，禁用 QQ 日志/上报链路                              |
| 语音强制免提      | `ForceSpeaker`            | `force_speaker`                                      | 语音消息强制免提播放，不走听筒                                          |
| 拦截安全校验      | `DisableSecCheck`         | `disable_sec_check`                                  | 拦截 QQ 安全校验（SecUtil 重打包/签名校验）                             |
| 拦截网页安全检测    | `DisableWebSecurityCheck` | `disable_web_security_check`                         | 拦截网页安全 OCR 检测                                            |
| 强制模块 Toast  | `ForceModuleToast`        | `force_module_toast`                                 | 强制模块 Toast 提示                                            |
| 输入无限制       | `ForceInputNoLimit`       | `force_input_no_limit`                               | 解除输入框字数限制                                                |
| 强制显示全屏按钮    | `ForceFullScreenBtnShow`  | `force_fullscreen_btn_show`                          | 强制显示全屏按钮                                                 |
| 浏览器 JS 接口放行 | `WebJsBridgeAllowlist`    | `web_js_allowlist_enable` / `web_js_allowlist_rules` | 放行自定义域名的 JS Bridge 命令与 scheme 跳转（详见 5.5.14）              |
| 分屏允许扫码      | `SplitScreenScan`         | `split_screen_scan`                                  | 分屏/小窗下允许打开扫一扫（DexKit 定位混淆判定方法）                           |

#### 5.5.14 浏览器 JS 接口放行 `WebJsBridgeAllowlist`

实现位于 [WebJsBridgeAllowlist.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/item/WebJsBridgeAllowlist.kt)（`object WebJsBridgeAllowlist : BaseSwitchHookItem()`）。

**配置**：`web_js_allowlist_enable`（开关）/ `web_js_allowlist_rules`（逗号分隔域名）。

**Hook 目标**：`com.tencent.biz.AuthorizeConfig`，不硬编码方法名，按参数签名特征匹配两个域名闸口，均在 HookReplace 中判断，命中规则返回 `true`，否则调用原方法：

| 闸口        | 签名特征                                   | 说明                                                       |
| --------- | -------------------------------------- | -------------------------------------------------------- |
| 命令闸口      | `(String, String, boolean) -> boolean` | JS Bridge 命令（`mqq.invoke` / `jsbridge://` 派发前）           |
| scheme 闸口 | `(String, String) -> boolean` 且**非静态** | 自定义 scheme 跳转；静态的 `(String,String)Z` 是域名 pattern 匹配器，须排除 |

两个闸口的第一个参数均为页面 URL；`isAllowlisted` 先取 host（含 `://` 时用 `URI.host`），按「域名相等或 `.后缀` 结尾」匹配，见 [WebJsBridgeAllowlist.kt#L87-L106](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/item/WebJsBridgeAllowlist.kt#L87-L106)。

#### 5.5.15 表情面板与标题栏精简

| 功能        | 类                    | 配置键                     | Hook 点                                                                                                                                                                                       | 说明                                                                                                                                                     |
| --------- | -------------------- | ----------------------- | -------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------ |
| 屏蔽虚拟形象    | `HideVirtualAvatar`  | `hide_virtual_avatar`   | `BasePanelView.filterPanelDataListInLiveChannel`（after）+ `EmoticonTabAdapter.updateData`（before）                                                                                             | 数据层移除 `EmotionPanelInfo.type == 22` 的页签，页签与 ViewPager 一起消失；无 `filterPanelDataListInLiveChannel` 的老版本回退 Hook `initTabView`。`onInit()` = `HostInfo.isQQ` |
| 移除超级表情    | `HideSuperEmotion`   | `hide_super_emotion`    | `BasePanelView.filterPanelDataListInLiveChannel`（before 重置标记 / after 删条目）+ `EmoticonTabAdapter.updateData`（before）+ `EmotionPanelViewPagerAdapter.getItemPosition`（after 返回 `POSITION_NONE`） | 移除 `type == 19` 的页签（收藏左侧）；与虚拟形象共用同一面板，Hook 点重叠                                                                                                         |
| 隐藏合养秋秋人入口 | `HideQmateTitleIcon` | `hide_qmate_title_icon` | `QmateEntryIconManager` 的 `(Z)V` / `(ImageView, ?)V` 方法（before 置空）+ `Right3IvData` 构造函数（`type == "4"` 时改 `visiable=false`）                                                                   | `showQmateIcon` 即使 `visiable=false` 仍会执行 clickAction 把图标 `setVisibility(VISIBLE)`，必须从源头拦截；QQ < 9.3.70 时 `isApplicable()` 返回 false                      |

三者均声明 `process = "Main"`：表情面板与标题栏只在宿主主进程渲染，子进程（`:MSF` / `:qzone` / `:tool` 等）不再加载 `BasePanelView` / `EmoticonTabAdapter` / Qmate 类并安装永不触发的 Hook。`HideVirtualAvatar` 与 `HideQmateTitleIcon` 通过 `onInit()` 收窄为 QQ 专属（TIM 下跳过）。

**删除页签的两处坑**（[HideSuperEmotion.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/item/HideSuperEmotion.kt) 已处理）：

1. **ViewPager 页面不会跟着重排**。`EmotionPanelViewPagerAdapter.instantiateItem` 只在返回 `EmotionPanelListView` 时 `setTag(info)`；Z-plan（type 0x13）/ 动画贴纸（type 0x15，即超级表情页）走 `getZPlanEmoticonLayout` / `getSystemSmallEmoticonRelativeLayout` 分支返回外层 `RelativeLayout`，**没有 tag**，于是 `getItemPosition` 落到 `PagerAdapter` 默认实现返回 `POSITION_UNCHANGED`。删条目后索引整体前移，旧超级表情页原地不动正好顶到「收藏」页签位置 —— 表现为「页签没了、收藏页却是超级表情、收藏表情发不出去」。修复：在本轮确实删过条目时（`filterPanelDataListInLiveChannel` before 重置标记、after 置位）让 `getItemPosition` 返回 `POSITION_NONE(-2)`，强制按新列表重建页面；未删条目的轮次仍走原方法，保留 ViewPager 页面复用。
2. **`type`** **字段不能跨类共用缓存**。`tabType()` 同时接收 `EmotionPanelInfo`（面板项）与 `EmoticonTabAdapter$EmoticonTabItem`（页签项），共用一个缓存 `Field` 时其中一方的 `getInt` 会因声明类不匹配抛异常被吞成 -1，导致过滤静默失效；现改为 `XposedHelpers.getIntField(item, "type")` 按实例取字段。

`onHook()` 内不再前置 `if (!isEnabled()) return`：钩子无条件安装、开关在回调内判断，进程启动后才打开开关也能立即生效，无需重启宿主。

**官方隐藏流程对照**：`BasePanelModel.hideItemByType` 除 `removeAt` 外还会调 `EmoticonStoreTabEntryUtils.removeDisSelectedDataByType(helper.getFrontDisSelectedDataList(), type)` 清理未选中页签排序数据；本模块当前未同步这一步（仅在 `panelDataList` 层删除并重建 ViewPager）。

性能约束落实：

- `EmotionPanelInfo.type` 取值只做一次 `XposedHelpers.getIntField`，不循环按名反射；
- `filterTabItems` 先扫描是否命中目标页签，未命中直接返回，命中才复制列表；
- `HideQmateTitleIcon` / `DisableAioLeftSwipe` 的开关在 `onHook()` 时快照为 `@Volatile enabled` 字段（UI 提示「重启 QQ 后生效」），高频回调不再读配置文件。

#### 5.5.16 APK.1 识别为安装包 `Apk1AsApk`

**配置**：`apk1_as_apk`，默认关闭，UI 位于「QQ净化」卡片。

**问题**：别人通过 QQ 发来的 APK 会被宿主自动改成 `xxx.apk.1`；落到本地时若同目录已有同名文件，还会再插一段重名序号（**带前导空格**），变成 `xxx.apk (1).1` / `xxx.apk (2).1`。两者最后一个点后面的扩展名都是 `1`，文件不再被识别为安装包，既不显示 APK 图标也无法安装。

**实现**：聊天页那条链路的目标类在 `com.tencent.qqnt.aio.element.file.util` 包下且**整体被混淆**（类名、方法名随版本变），因此不使用任何硬编码类名/方法名：DexKit 按「包名 + 类内字符串特征（`.apk.rename` / `.rename` / `[0-9]*`）」`FindClass` 定位类（key `Apk1AsApk->aio_file_util`），再在该类里按「静态、入参 `String`、返回 `String`」取「文件名 -> 扩展名」方法并 Hook 入参做归一化。DexKit 未命中时只记录日志跳过，不安装该条钩子。

文件管理器侧再 Hook `FileUtilImpl.getExtension` 与 `FileUtils.getExtension`（属未混淆的公开类，按类名 + 方法名即可）统一返回 `.apk`。

正则 `(?i)^(.*)\.apk((?:\s*\(\d+\))*)(\.\d+)(\.rename)?$`，分组 1 = 主体，2 = 重名序号 `(n)`（可无、可多段，QQ 落盘时前面会带空格），3 = QQ 的 `.1` 保护后缀，4 = `.rename`。归一化规则（重名序号里的空格会被去掉）：

| 原文件名                           | 归一化结果               |
| ------------------------------ | ------------------- |
| `xxx.apk.1`                    | `xxx.apk`           |
| `xxx.apk (1).1`                | `xxx(1).apk`        |
| `xxx.apk (2).1.rename`         | `xxx(2).apk.rename` |
| `xxx.apk`                      | 不匹配，不动              |
| `xxx.apk .1` / `notes.apk.bak` | 不匹配，不动              |

重名序号必须挪到 `.apk` 之前（`xxx(1).apk`），否则名字仍不是以 `.apk` 结尾、装不上。`.rename` 段原样保留不破坏 QQ 的改名保护。文件管理器侧的扩展名映射表本就含 `.apk` -> 类型 5，扩展名归一化后自然按 APK 显示。

**已知限制**：聊天页卡片标题显示的是发送方的 `FileElement.fileName`（`xxx.apk.1`），而本地落盘的才是 `xxx.apk (1).1`；本功能只归一化「用于判类型/扩展名」的字符串，不改物理文件名与卡片标题，因此两者会不一致，不影响识别为安装包。

#### 5.5.17 QQ 净化类（左滑 / 首页下拉 / Q宠 / 装扮豆腐块）

| 功能        | 类                     | 配置键                      | Hook 点                                                                                                                                                                                        | 说明                                                                                                                                  |
| --------- | --------------------- | ------------------------ | --------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------- |
| 禁用聊天页左滑   | `DisableAioLeftSwipe` | `disable_aio_left_swipe` | `com.tencent.aio.frame.drawer.DrawerFrameViewGroup` 的滑动判定方法（before，`xDetail < 0` 时返回 false）                                                                                                   | 按「参数 `(float, String)`、返回 boolean」运行时定位混淆方法；只拦左滑（露出群应用 / 聊天关系右帧），右滑关闭抽屉与纵向滚动不受影响                                                    |
| 禁用首页下拉小程序 | `DisableHomePullDown` | `disable_home_pull_down` | 下拉头/进度方法的 `(float)` 参数判定（before）                                                                                                                                                              | 保留短距离下拉刷新，长距离下拉不再呼出小程序面板；`onInit()` = `HostInfo.isQQ`                                                                               |
| 屏蔽聊天页 Q宠  | `HideAioPet`          | `hide_aio_pet`           | `TabPetController#createMainFrameQQPet`（`(Activity,int)V`，before 返回 null）+ `com.tencent.mobileqq.qqpet.aio` 下 `AIOPetVB` 的 `doInitC2CPetView`（静态 6 参、首参自身、次参 FragmentActivity，before 返回 null） | 两条创建路径都拦截，聊天页不再出现贴边 Q宠，也没有双击进入 Adelie 的入口；QQ < 9.3.30 时 `isApplicable()` 返回 false                                                   |
| 隐藏好友装扮提示  | `HideDressBeancurd`   | `hide_dress_beancurd`    | `com.tencent.mobileqq.aio.msglist.msgprocessor` 下豆腐块过滤器（after 从结果列表移除装扮项）                                                                                                                     | DexKit 按「入参/返回都是 List + 方法体调用 `IAIOTofuApi.isTheTofuNeedFiltered`」定位；判定依据 `beancurstyle == 8` / `busiid == 17` / 文案含「装扮/气泡/字体/背景」兜底 |

后三者（Q宠 / 装扮豆腐块 / 首页下拉）与 `NativeEmotionDownload` 均按 `HostInfo.isQQ` 收窄：TIM 下不参与 DexKit 查找也不安装钩子。

***

## 6. DexKit 动态查找

### 6.1 设计目标

不同版本 QQ/TIM 类名/方法名混淆不同，DexKit 通过字符串特征（类中包含的方法名、字段字符串）定位目标。

### 6.2 核心组件

#### [DexKitTask.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/dexkit/DexKitTask.kt) 接口

```kotlin
interface DexKitTask {
    val TAG: String
    fun getQueryMap(): Map<String, BaseFinder>   // "name" -> FindClass/FindMethod
    fun isApplicable(): Boolean = true           // 宿主适用性（TIM-only 覆写返回 HostInfo.isTIM）
    fun requireClass(name: String): Class<*>     // 缓存获取 Class
    fun requireMethod(name: String): Method      // 缓存获取 Method
}
```

#### [DexKitFinder.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/dexkit/DexKitFinder.kt)

DexKit 查找执行器：IO 协程中按需加载 DexKit → 执行所有 `DexKitTask` 的 FindClass/FindMethod（任务集合 = `HookRegistry` 的 `DexKitTask` + `TroopTool` + `QZoneLikeTool`，按 `isApplicable()` 过滤）→ 写入 `DexKitCache` → 保存缓存 → 加载 Hook（`MainHook.loadHook()`）。首次/无缓存运行时 `doFind()` 先 `registerHookItems()`，再由 `showFindDialog()` 同时 hook `SplashActivity.doOnCreate` 与 `onCreate`，取先触发者显示 Compose 进度弹窗（`showFindDialogInternal`）。见 [DexKitFinder.kt#L114-L240](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/dexkit/DexKitFinder.kt#L114-L240)。

| 方法                                     | 说明                                                                                                       |
| -------------------------------------- | -------------------------------------------------------------------------------------------------------- |
| `doFind()`                             | 注册 Hook 项后挂 `SplashActivity` hook 显示查找弹窗                                                                 |
| `refind(context, onFinished): Boolean` | 清空缓存（`DexKitCache.clearAll()`）后复用进度弹窗重新查找，完成后主线程回调 `onFinished`；已有弹窗显示中时 Toast「正在查找方法，请稍候」并返回 false（不回调） |
| `abortFind()`                          | 查找异常收尾（libdexkit.so 加载失败 / sourceDir 为空）：关弹窗并在主线程回调，避免「重新查找」按钮一直转圈                                       |

#### [DexKitManager.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/dexkit/DexKitManager.java)

DexKit 原生库加载管理器：解决 Hook 运行在宿主寄生 ClassLoader 中找不到 `libdexkit.so` 的问题 —— 优先 `loadLibrary`，失败则按模块 APK native 库绝对路径 `System.load()` 回退，并缓存加载状态。

#### [DexKitCache.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/dexkit/DexKitCache.kt)

结果缓存（内存 Map + 磁盘 JSON 文件）。

| 方法                                 | 说明                                                                                                                                                                            |
| ---------------------------------- | ----------------------------------------------------------------------------------------------------------------------------------------------------------------------------- |
| `initCache()` / `saveCache()`      | 文件加载 / 写入（saveCache 原子写：先写 `.tmp` 再 `renameTo`）                                                                                                                               |
| `hasCacheFile()`                   | 缓存文件是否已存在（供冷启动分支判断）                                                                                                                                                           |
| `expectedKeys()`                   | 生成该宿主需查找的全部 key，任务集合与 key 拼接与 `DexKitFinder.startFind` 完全一致（`HookRegistry` 的 `DexKitTask` + `TroopTool` + `QZoneLikeTool`，按 `isApplicable()` 过滤，key = `"${task.TAG}->$name"`） |
| `validateAllTasks()`               | 判定 `expectedKeys()` 是否全部命中 `cacheMap`（已改为复用 `expectedKeys()`）                                                                                                                 |
| `clearAll()`                       | 清空内存 `cacheMap` 并删除磁盘缓存文件                                                                                                                                                     |
| `putUnresolved(key)`               | 标记「已查找但无结果」（空串），区分「未查过」与「查过没结果」                                                                                                                                               |
| `getDescriptor(key)`               | 取 `TaskTAG->name` 的 descriptor 字符串                                                                                                                                            |
| `getClass(key)` / `getMethod(key)` | descriptor -> Class / Method                                                                                                                                                  |

缓存 Key 格式：`"OnReceiveMsg->msgService"` / `"TroopTool->getMemberInfo"`

***

## 7. 冷雨功能核心

### 7.1 架构

[ColdRainCore.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/coldrain/ColdRainCore.java) 采用**单例 + 策略模式**，`registerFeatures()` 维护 `Map<String, ColdRainFeature>` 功能策略表（21 个 `feature_*` 策略，见 [ColdRainCore.java#L406-L427](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/coldrain/ColdRainCore.java#L406-L427)），每个功能实现 `shouldHandle(msgData)` + `handle(msgData, core)` 接口。

功能包括：状态查询、问答、签到、群管、黑名单、进退群欢迎、禁言检测、查询、视频解析、图片/视频菜单、音乐菜单、图片、天气、整点报时、头衔、点赞、自动上管、头像菜单、@ 等；「菜单」由 `MenuFeature` 在 `handleMessage` 中单独处理，不占 `feature_*` 键。

大肥鱼AI（[ColdRainAi.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/coldrain/ai/ColdRainAi.java)）位于 `coldrain/ai/`，由 `ColdRainCore.init()` 末尾单独初始化，只受 `ai_enabled` 控制，不经过 `features` 策略表，详见 7.8。

### 7.2 消息处理流水线

```
收到消息 (OnReceiveMsg)
    |
handleMessage(msgRecord)
    ├─ MsgData(msgRecord) 解析消息结构
    ├─ [Q群管家 token 捕获] type=2 && userUin=2854196310 -> 解析 JSON 卡片 -> 保存 token
    ├─ 特殊命令「开机/关机」-> 仅管理员/自己 -> 设置群开关
    ├─ 特殊命令「开启/关闭XX功能」-> 管理员命令 -> 设置群功能开关
    ├─ 「菜单」命令 -> isMenuRestricted() 检查 -> MenuFeature
    └─ 遍历 features.entrySet()
        ├─ feature.shouldHandle(msgData)?
        ├─ canTriggerFeature(featureKey, msgData)?
        │   ├─ master_enabled?（总开关）
        │   ├─ menu_restricted?（仅管理员/自己）
        │   ├─ group_only?（群聊专属功能在私聊不可用）
        │   ├─ group_master_enabled?（单群开机）
        │   ├─ feature_enabled?（全局开关）
        │   └─ group_feature_enabled?（群独立开关）
        └─ feature.handle(msgData, this) -> break（匹配即停止）
```

### 7.3 权限层级

`isAdminOrSelf(msgData)`：任一满足即通过——自己发送 / uin==自己 / uin==主人 / uin 在全局管理员列表 / 群聊场景 uin 在群管理员列表。

候选 QQ 号只取 `MsgData.userUin`（拿不到时用 `userUid` 反查 UIN），**群聊**才额外允许 `peerUin` 匹配本群代管列表。私聊的 `peerUin` / `peerUid` 在部分版本是对方 UID 而不是 QQ 号，不能参与权限判定，否则「全局代管」在私聊会全部失配。私聊会话标识由 `resolvePrivateTarget()` 给出：收到的消息用 `userUin`，自己发出的消息才用 `peerUin`。

### 7.4 配置管理

文件位置：`<QQCurrentEnv.getLocalPath()>/Android/media/<宿主包名>/冷雨Java/config.dat`（首次启动会把旧的 `config.json` 自动迁移过来），独立于 ModuleConfig，支持 `checkAndReloadIfModified()` 热加载。

| 配置键                                                     | 说明                                                  |
| ------------------------------------------------------- | --------------------------------------------------- |
| `master_enabled` / `master_uin`                         | 总开关 / 主人 QQ                                         |
| `menu_restricted` / `menu_name`                         | 菜单限制 / 触发词                                          |
| `global_admins` / `group_admins_<群号>`                   | 管理员（逗号分隔）                                           |
| `group_master_enabled_<群号>` / `group_<featureKey>_<群号>` | 单群开关                                                |
| `feature_<name>`                                        | 功能全局开关（默认 true）                                     |
| `reply_mode`                                            | 回复模式：text/card/image/forward/markdown/reply/guanjia |
| `guanjia_token_<群号>`                                    | Q群管家会话 token（自动获取）                                  |

### 7.5 回复模式

| mode                | 说明                              |
| ------------------- | ------------------------------- |
| text / card / image | 纯文本 / Ark 卡片 / 文字转图片            |
| forward / markdown  | 合并转发卡片 / Markdown 卡片            |
| reply               | 有 msgId 则引用回复，否则纯文本             |
| guanjia             | 群聊专用：通过 Q群管家问答机制间接回复（需群主/管理员权限） |

回复模板变量：`[at]` / `[qq]` / `[uin]` / `[qun]` / `[time]` / `[Name]`

### 7.6 Q群管家机制

```
发送回复请求
    ├─ 检查：群聊 + 群主/管理员 + pskey/skey 存在
    ├─ guanjiaAddQna() 添加临时问答 (question=随机串, answer=实际内容)
    │   └─ POST web.qun.qq.com 需 Headers: qname-service:976321:131072 + qname-space:Production
    │       Body 字段全部 escapeJson()（处理 "、\、\n、\r、\t）
    ├─ 有 token?
    │   ├─ 否 -> 艾特 Q群管家(2854196310) 发"Come on!" -> 等卡片 -> 保存 token
    │   └─ 是 -> guanjiaTriggerQna() -> 成功时清理临时问答
    │           会话过期(ec=70000) -> 重新艾特管家
    └─ 任何失败 -> 回退为纯文本发送
```

### 7.7 音乐点歌与音质 `MusicMenuFeature`

实现位于 [MusicMenuFeature.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/coldrain/features/MusicMenuFeature.java)，`feature_music` 策略。

**两条接口通道**：

| 常量       | 地址                                         | 用途                                                          |
| -------- | ------------------------------------------ | ----------------------------------------------------------- |
| `MY_WEB` | `https://api.yuafeng.cn/API/ly/`           | 旧通道：抖音点歌、逆天语音、随机音乐/随机网易、坤坤音乐等                               |
| `API_V1` | `https://v.yuafeng.cn/QEdge/api/internal/` | 赞助通道：QQ / 网易云 / 酷狗 / 酷我 / 咪咕 / 汽水点歌，请求统一追加 `sponsorParam()` |

**点歌指令**（均为 `前缀+关键词`，触发条件见 `shouldHandle`）：

| 指令                                         | 平台                  | 音质可配 |
| ------------------------------------------ | ------------------- | :--: |
| `点歌`                                       | QQ（默认通道）            |   ✅  |
| `QQ点歌` / `网易点歌` / `酷狗点歌` / `酷我点歌` / `咪咕点歌` | 对应平台                |   ✅  |
| `汽水点歌`                                     | 汽水（`qsmusic.php`）   |   ❌  |
| `抖音点歌`                                     | 抖音（旧通道，原名「汽水点歌」已更正） |   ❌  |

另有 `随机音乐` / `随机网易` / `逆天语音` / `坤坤音乐` / `取消点歌` / `切换卡片·语音·链接·文件·下载·空间·播放点歌`。

**音质配置**：`QUALITY_ALIAS`（平台别名 -> key）/ `QUALITY_NAME` / `QUALITY_TABLE`（音质值 -> 说明）/ `QUALITY_DEFAULT`。

| 平台 key | 档位示例                                                                                                       |
| ------ | ---------------------------------------------------------------------------------------------------------- |
| `qq`   | OGG 96k\~640k、臻品全景声 3.0、M4A、MP3 128k/320k、试听片段、无损 FLAC、Hi-Res、臻品母带、全景声 1.0/2.0                             |
| `wy`   | standard / higher / exhigh / lossless / hires / jyeffect / dolby / jymaster                                |
| `kg`   | 128 / 320 / flac / hires                                                                                   |
| `kw`   | 100kogg / 192kogg / 300kogg / 48kaac / 128kmp3 / 320kmp3 / 2000kflac / 20900kmflac（未设置时默认 `320kmp3`，保持原行为） |
| `mg`   | 128k / 320k / flac / flac24bit / hires / atmos / master                                                    |

- 指令：`设置(QQ|网易|酷狗|酷我|咪咕)音质<值>` / `查看(QQ|网易|酷狗|酷我|咪咕)音质列表`。触发条件放宽为「以 `设置`/`查看` 开头且包含『音质』」，不再要求出现「音质列表」字样。
- 未主动设置时不追加 `type` 参数（仅酷我保留原默认 `320kmp3`），即沿用接口默认音质。
- 配置按聊天维度存储：`<CurrentDir>/data/<群号>音质.txt`（JSON）。

**赞助密钥**：发送 `配置赞助密钥xxxxx`（密钥到用户后台申请，赞助 20）写入 `<CurrentDir>/data/sponsor_key.txt`，静态缓存；`sponsorParam()` 为 `API_V1` 的全部请求追加 `sponsor_key=xxxx`。仅 `v.yuafeng.cn` 通道需要该参数，`api.yuafeng.cn` 通道不受影响。

**汽水 / 抖音**无音质档位，收到相关音质指令时明确回复不支持。

### 7.8 大肥鱼AI（`ColdRainAi`）

独立于冷雨Java 总开关的对话模块，三个类分工：`ColdRainAi` 负责触发/上下文/生图编排，`FunctionCalling` 负责工具层，`EmoStore` 负责 AI 表情库。面板入口在冷雨Java 页顶部「大肥鱼AI」卡片（[ColdRainScreen.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/ui/pages/coldrain/ColdRainScreen.kt)）。

**初始化**：`ColdRainCore.init()` 末尾调用 `ColdRainAi.init(context)`，创建 `冷雨Java/ai`（含 `data/`）目录，构造 `PluginMethod` + `FunctionCalling`，注入管理员判定（`ColdRainCore.isAdminOrSelf`）、默认 TTS 音色（`ai_voice`）与生图提交器，并注册 `OnReceiveMsg` 监听。

**消息处理流水线**：

```
handleMessage(msgRecord)
    ├─ new MsgData(msgRecord)（解析失败 / contact 为空 -> 丢弃）
    ├─ recentMsgs 缓存最近 200 条（引用消息兜底）
    ├─ selfSent = sendType==1 || userUin==本机QQ
    ├─ targetId = 群聊 peerUin / 私聊 resolvePrivateTarget()      # 私聊必须用 userUin
    ├─ admin = ColdRainCore.isAdminOrSelf()
    ├─ selfSent 且未开「允许自己触发」-> return
    ├─ ai_enabled 关闭 -> return（指令也不响应）
    ├─ 代管发 /xxx 指令 -> handleCommand 直接回复，不走 AI
    ├─ 群聊未 /on -> return
    ├─ 触发判定未命中 -> return
    ├─ 引用消息解析（records -> replyMsgId 缓存 -> ReplyElement 摘要）
    ├─ 媒体标记：语音 [语音]3" 文字 / 视频 [视频]5" / 戳一戳 [被戳]|[戳一戳]
    ├─ 空内容（无文字、无图、无引用）-> return（省 token）
    ├─ 3 秒冷却（按 targetId）
    └─ chatPool(targetId).execute(execute)   # 按会话号分片，同会话串行
          ├─ API Key 为空 -> 提示去面板填写
          ├─ FunctionCalling.setCurrentMessage(msg)
          ├─ buildContext + buildMessages（历史最多 20 条）
          ├─ runAgent（最多 4 轮工具调用）
          ├─ 带图请求失败（模型不支持图片）-> 去图重试一次
          └─ sendReply（按换行拆成多条）+ appendHistory
```

**触发规则**：

| 场景 | 条件 |
|------|------|
| 自己发的消息 | 「允许自己触发」开启后必回，不受概率与 @ 限制 |
| 群聊 @ 自己 | 代管 或 本群无限制艾特 或 命中随机概率 |
| 群聊未 @ | 命中本群随机回复概率（`ai_rate_<群号>`，默认 5%） |
| 私聊 | 代管必回；`ai_private_all` 开启后所有人可触发 |

**消息标记**（`MsgData` 解析 + `mediaNote` / `pokeNote`）：

| 元素 | 送入 AI 的文本 |
|------|------|
| TextElement | 原文 |
| FaceElement（普通表情） | `[Emoji]<faceText>`，按 MsgElement 顺序直接拼进正文 |
| FaceElement（带 pokeType / pokeFlag） | `[被戳]`（私聊）/ `[戳一戳]`（群聊）；自己戳出去的不标记 |
| PttElement | `[语音]3" 你好`；转写为空为 `[语音]4" [未识别到文字]` |
| VideoElement | `[视频]5"`（取 `fileTime` 秒数） |
| PicElement | 取直链，作为图片单独喂给模型 |
| ReplyElement | 追加「【对方引用的消息，发送者：xx】」+ 被引用文本 / 图片 |

**工具层**（[FunctionCalling.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/plugin/api/FunctionCalling.java)）：

- 92 个工具，覆盖消息发送（文本/图片/语音/视频/文件/卡片/引用）、群管、查询、记忆、配置、文件、HTTP、随机、时间、编码、图片处理、TTS、生图、表情包。
- `CURRENT_MESSAGE`（ThreadLocal）保存当前消息，未传 target 的工具默认操作当前会话；`NO_CONTEXT` 集合内的工具（查询/记忆/配置/文件/HTTP/表情包等）不依赖上下文。
- `ADMIN_ONLY` 集合（禁言/踢人/改名/上传头像/加好友等）先过 `AdminChecker`，普通群友调用直接返回 `ok:false`。
- 统一返回 `{"ok":true,"tool":"...","result":...}` 或 `{"ok":false,"error":"..."}`。
- 生图：`generate_image` 只提交任务并立即返回（先替 AI 说一句「我开始画图啦」），出图后回排到该会话的聊天线程让 AI 自审；审核回合禁止再次提交（`reviewing` ThreadLocal）。

**表情库 `EmoStore`**（[EmoStore.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/plugin/api/EmoStore.java)）：

- 文件：`<CurrentDir>/emo/meta.json`，顶层 JSON 数组，条目字段 `path / md5 / url / desc / type / createTime`。
- `save_emo`：`MsgTool.handlePicPath` 落本地 → `PluginMethod.addToEmo` 收进 QQ 收藏 → 计算 md5 反查收藏列表 → upsert 元数据；`desc` 必填（画面 + 情绪），`type` 为分类。
- `list_emo`：只返回 `desc` 非空的条目（按 `createTime` 倒序），不返回图片，支持 `keyword` / `type`。
- `send_emo`：`EmoStore.match` 按描述优先、类型兜底随机挑一张，经 `PluginMethod.sendEmotion`（`createPicElement(path, true, 1)`）以表情小图发送；私聊直接用消息自带 `Contact`。
- `del_emo`：按 `path` / `desc` 定位 → `PluginMethod.delEmo` → 删除元数据。

**指令**（仅代管，且需面板总开关开启）：

| 指令 | 说明 |
|------|------|
| `/on` / `/off` | 开启 / 关闭本群 AI（`ai_on_<群号>`） |
| `/on all` / `/off all` | 全部群开关，并清理已有单群开关 |
| `/rate 50` | 本群随机回复概率 0-100，不带参数查看当前状态 |
| `/unlimitedAt` / `/limitedAt` | 所有人艾特都回 / 只有代管艾特必回 |
| `/clear` / `/clear all` | 清空本会话 / 全部会话聊天记忆 |
| `/memory 名字 内容` | 写入一条长期记忆（走 `memory_set`） |
| `/help` | 指令帮助 |

**配置键**（与冷雨Java 共用 `config.dat`）：

| 键 | 说明 |
|----|------|
| `ai_enabled` | 面板总开关（默认关） |
| `ai_persona` | 自定义人设，空则用内置「小雨」 |
| `ai_api_url` / `ai_api_key` / `ai_model` | OpenAI 兼容接口，默认 `https://api.deepseek.com/chat/completions` + `deepseek-flash` |
| `ai_voice` / `ai_voice_name` | TTS 音色 id / 显示名 |
| `ai_private_all` | 私聊允许非代管触发（默认关） |
| `ai_self_trigger` | 允许 AI 响应自己发出的消息（默认关，冷雨Java 页面开关） |
| `ai_on_all` / `ai_on_<群号>` | 全部群 / 单群开关 |
| `ai_rate_<群号>` / `ai_at_<群号>` | 单群随机回复概率 / 无限制艾特 |

会话历史存 `冷雨Java/data/ai_history.json`（每会话最多 20 条），`/clear` 可清空。

**错误上报**：`callAI` 不再吞异常，而是把失败原因写入 `ThreadLocal` 供 `runAgent` 转成回复文本。`friendlyError` 处理网络层（连接超时 / DNS 失败 / 连接被拒绝 / TLS 握手失败 / IO 异常），`httpErrorText` 按状态码给结论（400 参数或文本过长、401/403 Key 无效、402 余额不足、404 地址或模型不存在、413/422 文本过长、429 限流、5xx 服务端故障），再用 `extractErrorMessage` 从响应体挖 `error.message` 附在后面。静默场景（续话题定时器）同一错误 3 分钟限频，避免刷屏。

### 7.9 正向 MCP 服务（McpServer / McpWindow）

**定位**：模块自己在宿主进程内起一个 MCP 服务端，把大肥鱼的工具暴露给外部 AI 客户端（连接信息在面板「正向 MCP 服务」里，点击复制地址）。

[McpServer.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/coldrain/ai/McpServer.java)——零依赖实现（`ServerSocket` + 手写 HTTP + `org.json`），协议为 JSON-RPC 2.0 / Streamable HTTP：

| 项 | 说明 |
|----|------|
| 方法 | `initialize` / `ping` / `tools/list` / `tools/call` / `resources/list` / `prompts/list` |
| 传输 | HTTP POST；通知类请求返回 202；GET 返回 405；带 CORS 头 |
| 鉴权 | `Authorization: Bearer <token>` 或 `?token=`，token 为空则不校验 |
| 工具来源 | `FunctionCalling.externalTools()` → `callExternalTool()`；外部调用经 `FunctionCalling.setExternalMaster(true)`（ThreadLocal）跳过消息上下文与管理员校验 |
| 生命周期 | `ColdRainCore.init()` 末尾调 `sync()`；配置变更后再 `sync()` 重启监听 |

[McpWindow.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/coldrain/ai/McpWindow.kt)——常驻通知与悬浮球：

- **通知**：channel `qedge_mcp_server`、ID `0x6903`，文案「大肥鱼 MCP 运行中 / 端口 x · 外部应用可连接」，每 6 秒补显（QQ `onResume` 会 `cancelAll`）。
- **悬浮球**：`TYPE_APPLICATION_OVERLAY` + `FLAG_NOT_FOCUSABLE | FLAG_LAYOUT_NO_LIMITS`，圆形图标（默认模块资源 `res/drawable/deepsleep.png`，自定义路径存 `ai_mcp_server_icon`，绘制时用 `BitmapShader` 圆形遮罩，无暗色底）。松手 3 秒无操作吸附到最近侧边，只露半个圆（左 `x=-w/2`、右 `x=screenW-w/2`）；点击吸附态先动画弹回完整圆形，再 Toast「QEdge MCP 运行中」（保活场景为「QEdge 保活中」），不复制地址。
- **显隐统一**：`MCP 运行中 && 悬浮窗开关` 或 `悬浮球保活开关` → 显示同一个球，不会出现两个。
- **图标选择**：`ActivityResultContracts.GetContent()` 选图；正方形直接裁 256×256，非正方形弹正方形裁剪框（单指拖动 + 双指缩放 1x～5x + 重置），确认后按可视区域裁剪，`Bitmap.compress` 在 `Dispatchers.IO` 落盘。
- **权限**：缺「显示在其他应用上层」时 Toast 提醒（10 秒限一次），保存设置时跳 `ACTION_MANAGE_OVERLAY_PERMISSION`，`SettingActivity.onResume` 回来后再 `sync()`。

**配置键**（`ColdRainConfig`）：

| 键 | 说明 |
|----|------|
| `ai_mcp_server_enabled` | 服务总开关 |
| `ai_mcp_server_port` | 监听端口，默认 8765 |
| `ai_mcp_server_token` | 访问 token，空则不校验 |
| `ai_mcp_server_notify` / `ai_mcp_server_window` | 常驻通知 / 悬浮窗开关（默认开） |
| `ai_mcp_server_icon` | 自定义悬浮球图标绝对路径，空则用默认 |

**连接预热**：`ColdRainAi.warmUpAsync()` 在初始化和打开供应商配置弹窗时后台探一次 `/models`（4s 超时，401 也算成功，且不 `disconnect()`），防止 DNS 返回多个 IP 时首个死 IP 等满 `connectTimeout` 造成首次请求十几秒才发出去。

***

## 8. 在线脚本插件系统

> 双引擎架构：**Java（rbsh）** 与 **JS（Rhino）** 插件并行，两者 API 能力对齐，均暴露同一套 `PluginMethod` 宿主接口。

### 8.1 架构

[PluginManager.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/plugin/PluginManager.java) 管理所有插件。

```
<ModuleDataPath>/plugin/
├── <插件目录名>/
│   ├── info.prop       # id, pluginName, versionCode, author, type
│   ├── desc.txt        # 描述文本
│   └── main.java       # Java(rbsh) 源码 / main.js (Rhino)
```

`info.prop` 中的 **`type`** 字段区分语言：`js`/`javascript` → JS(Rhino)，缺省或其它 → `java`(rbsh)。

**Java 引擎（rbsh）**：原 Java 版 BeanShell（`bsh/` 目录）已整体移除，改由 Rust 实现的 `librbsh.so` 执行。Kotlin 门面 `BshEngine`（`me/lengyu/rbsh/engine/`）通过 JNI 调用原生会话，`PluginCompiler` / `PluginCallback` / `PluginMethod.loadJava` 均走该门面；Rust 源码位于独立仓库 `rust/native/rbsh`，`.so` 以 STORED 方式打进 APK。目标是完整兼容 Java 语法，存量 `main.java` 插件零改动可直接运行。

### 8.2 语言类型（`PluginInfo`）

| 类型         | 主脚本         | 引擎                 | 说明                                                     |
| ---------- | ----------- | ------------------ | ------------------------------------------------------ |
| `java`（默认） | `main.java` | rbsh（`librbsh.so`） | 完整 Java 语法，`PluginCompiler.start()` → `BshEngine` 解释执行 |
| `js`       | `main.js`   | Rhino（`JsRuntime`） | ES6，解释执行，Android 兼容                                    |

### 8.3 生命周期

| 方法                            | 说明                                                                                |
| ----------------------------- | --------------------------------------------------------------------------------- |
| `loadAll()`                   | 扫描 plugin 目录，构建 `List<PluginInfo>`                                                |
| `startPlugin(PluginInfo)`     | 按 `isJs()` 分支：Java → `PluginCompiler.start()`；JS → `JsRuntime.start()` 执行 main.js |
| `stopPlugin(PluginInfo)`      | 调用 `unLoadPlugin()` 后销毁对应运行时                                                      |
| `reloadPlugin(PluginInfo)`    | stop + start                                                                      |
| `deletePlugin(PluginInfo)`    | stop -> 移除列表 -> 递归删目录                                                             |
| `setAutoLoad(plugin, isAuto)` | 增删 autoLoadList，持久化到 `AutoLoadList.json`                                          |
| `startAutoLoadPlugins()`      | 线程遍历未运行的自动加载（间隔 100ms）                                                            |
| `initAllPluginForCurrent()`   | 全停 -> 全清 -> 重加载 -> 自动启动                                                           |

### 8.4 JS（Rhino）运行时 [JsRuntime.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/plugin/JsRuntime.kt)

- **线程模型**：Rhino 的 Context/Scriptable 不能跨线程共享 —— 每个 JS 插件独占一个单线程 Executor，`start` / 回调 / `loadJs` / `stop` 全部串行执行，天然线程安全。
- **解释执行**：`optimizationLevel = -1`（Android ART 无法运行 Rhino 生成的字节码）+ `languageVersion = VERSION_ES6`。
- **全局裸调**：`PluginMethod` 的全部 public 方法映射为 JS 全局函数（无需 `qe.` 前缀），通过隐藏的 `__api__` 对象（NativeJavaObject）按参数个数 + 运行时类型分派重载。
- **环境变量注入**：`context` / `myUin` / `pluginPath` / `pluginId` / `classLoader`。
- **console**：`console.log/error/warn/info` → 宿主 `LogUtils` + 插件目录 `log.txt`，`error` 额外弹 Toast。
- **loadJs(绝对路径)**：对齐 `loadJava`，把目标 JS 文件加载进同一作用域，`loadedFiles` 去重防循环。
- **约定回调**：脚本内定义同名顶层函数（`onMsg` / `joinGroup` / `quitGroup` / `shutUpGroup` / `getMsg` / `onPaiYiPai` / `unLoadPlugin` 等），由 [PluginCallback.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/plugin/PluginCallback.java) 回调触发；无需返回值的走 `callFunctionAsync`，需返回值的走 `callFunctionSync`。

### 8.5 Java 脚本示例（java 型）

```java
log("脚本开始运行...");
qqToast(2, "Hello World!");

addItem("测试菜单", "onTestClick");

void onTestClick(int chatType, String peerUin, String peerName) {
    qqToast(2, "点击了菜单");
}

void unLoadPlugin() {
    qqToast(0, "脚本停止运行");
}
```

### 8.6 JS 脚本示例（js 型）

```javascript
console.log("JS 脚本开始运行...");
qqToast(2, "Hello World!");

function onMsg(msgData) {
    if (msgData.type == 2 && msgData.msg.indexOf("天气") >= 0) {
        sendGroupMsg(msgData.peerUin, "今天天气很好！");
    }
}

function unLoadPlugin() {
    console.log("JS 脚本停止运行");
}
```

***

## 9. UI 层架构

### 9.1 组件分层

```
ui/
├── components/
│   ├── atoms/          QEdgeCard / QEdgeSwitch / Buttons
│   ├── molecules/      QEdgeTopBar / TabItem / EmptyState / AnimatedComponents
│   └── dialogs/        ConfirmDialog / TextDialog / RawTextDialog / UpdateDialog / PluginMenuDialog / WelcomeDialog / RepeatMsgActionDialog / CenterDialogContainerNoButton / ...（含 File/Audio/Image 弹窗）
├── core/
│   ├── theme/          Color.kt (Light/Dark/OLED) / Dimens.kt / Theme.kt
│   └── compatibility/  XposedComposeDialog.kt (宿主内启动 Compose 弹窗基类)
├── widget/
│   └── glass/          GlassBackdropHost.java（液态玻璃背景宿主）
├── services/
│   └── OnlinePluginService.kt              # 在线脚本 HTTP 接口封装
└── pages/
    ├── HomeScreen.kt                       # 寄生 QQ 的 4 Tab 配置页（模块首页/Java脚本/冷雨Java/文件管理）
    ├── FileManagerScreen.kt                # 文件管理页
    ├── PluginData.java                     # 插件 UI 数据模型
    ├── home/                               # 新首页（MainScreen 侧滑栏）
    │   ├── MainScreen.kt / HomeSideRail.kt / HomeContentPanel.kt
    │   ├── HomeDialogs.kt / HomeSupportDialog.kt / HomeUserCards.kt
    │   ├── HomePageModels.kt / HomePluginPages.kt
    │   ├── HomeSettingsItems.kt / HomeSettingsPage.kt
    │   └── HomeBatteryState.kt             # 电池状态指示器
    ├── coldrain/                           # 冷雨配置（ColdRainScreen / ColdRainConfig / ColdRainConfigSection）
    ├── media/                              # 表情/语音/视频综合面板（MediaPanelContent.kt；收藏表情支持多选上传图床）
    └── file/                               # 文件管理（FileListPanel / FileManagerUtils / TextEditor / AudioPlayer / ImagePreview）
```

### 9.2 模块首页（`HomeScreen.kt`）

寄生于 QQ 的配置页顶部为 `QEdgeTopBar`，顶部下方支持 **顶栏下推面板**（四类卡片**互斥**，点同一按钮收起，展开/收起为下推式而非弹窗）：

| 面板值 | 卡片                                               | 触发按钮                                                                                                    |
| --- | ------------------------------------------------ | ------------------------------------------------------------------------------------------------------- |
| 0   | 无                                                | —                                                                                                       |
| 1   | 用户信息 `UserInfoCard`（头像/昵称/QQ号/角色权限标签/签名/注册时间/版本） | 头像按钮（更新日志按钮左侧，仅 `selectedTab==0` 显示，圆形 40dp，加载失败/加载中显示 👤 占位，点击跳登录页 `https://v.yuafeng.cn/QEdge/user/`） |
| 2   | 更新日志 `UpdateLogCard`（API 拉取，纵向可滚动）               | 更新日志按钮                                                                                                  |
| 3   | 赞助墙 `SponsorCard`（微信赞赏码图片居中）                     | 赞助按钮                                                                                                    |

头像 URL：`https://q.qlogo.cn/headimg_dl?dst_uin=<uin>&spec=100&img_type=png`，以 `ARGB_8888` 解码（见 [HomeScreen.kt#L347-L364](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/ui/pages/HomeScreen.kt#L347-L364)）；`UserInfoCard` 头像容器仅在头像未加载时铺底色、已加载时透明（见 [HomeUserCards.kt#L156-L188](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/ui/pages/home/HomeUserCards.kt#L156-L188)）。

首页功能区（[HomeSettingsPage.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/ui/pages/home/HomeSettingsPage.kt)）按卡片分组，顺序：QQ空间(`card_qzone`) → 聊天功能(`card_chat`) → 资料卡(`card_profile`) → 等级加速(`card_level`) → 应用保活(`card_keepalive`) → QQ净化(`card_purify`) → 基础配置(`card_system`) → 模块配置(`card_module_config`)。`card_module_config` 卡片（`ModuleConfigCard`，[HomeSettingsPage.kt#L748-L861](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/ui/pages/home/HomeSettingsPage.kt#L748-L861)）展示 DexKit 缓存 `已就绪 / 总数` 与逐条缺失项（缺失标红 `accentRed`、全部就绪 `accentGreen`），并提供「重建 DexKit 缓存」点击行，点击调用 `DexKitFinder.refind`。文案常量 `CARD_MODULE_CONFIG` / `REBUILD_DEXKIT_CACHE` 见 [HomeRowText.kt#L210-L216](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/ui/pages/home/HomeRowText.kt#L210-L216)。

### 9.3 主入口

[MainActivity.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/MainActivity.kt) - 独立模块界面，`enableEdgeToEdge()` 沉浸式，启动时自动 `checkUpdate()`。

新首页 [home/MainScreen.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/ui/pages/home/MainScreen.kt)：`HomeScaffold` 侧滑栏页面，主内容 `HomeContentPanel`（Hero：菜单按钮/版本/检查更新/Logo/渐变背景 + Overview：问候语/励志文案/更新状态/英文 footer），左侧 `HomeSideRail` 抽屉经 `drawerOffset/contentOffset/scrimAlpha` 动画控制开合、支持左缘滑动手势，内含文案、`HomeBatteryState` 电池指示器与 `LazyColumn` 操作按钮列表。

***

## 10. 基础设施层

### 10.1 配置存储（禁止 SharedPreferences）

#### [ModuleConfig.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/ModuleConfig.kt)

顶层配置入口（单例 object），底层委托 `JsonConfigUtils`。支持 Boolean/String/Int/Long 类型的 put/get/contains/remove。每个配置名对应一个 `.json` 文件。

冷雨使用独立 `config.json`，不经过 ModuleConfig，原因：多账号路径隔离 + 支持 mtime 热加载。

### 10.2 宿主信息

[HostInfo.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/HostInfo.kt) - 提供 `packageName`、`processName`、`versionCode`、`isQQ`/`isTIM`/`isInHostProcess`、`getHostContext()`、`getModuleDataPath()` 等。

### 10.3 QQ 当前环境

[QQCurrentEnv.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/qq/QQCurrentEnv.java)

| 方法                                                     | 说明                              |
| ------------------------------------------------------ | ------------------------------- |
| `getCurrentUin()`                                      | 当前 QQ 号（多级兜底）                   |
| `getCookieUin()`                                       | Cookie 格式 UIN，自动补零到 10 位，前缀 "o" |
| `getCurrentUid()` / `getCurrentName()`                 | 当前 Uid（NT 新标识）/ 昵称              |
| `getQQAppInterface()`                                  | `QQAppInterface` 实例（多级兜底）       |
| `getKernelMsgService()`                                | NT 内核消息服务                       |
| `getActivity()`                                        | 当前前台 Activity                   |
| `getCurrentDir()` / `getLocalPath()` / `getHostPath()` | 目录路径（自动 mkdirs）                 |
| `reset()`                                              | 账号切换时清空全部缓存                     |

### 10.4 日志 & 网络

[LogUtils.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/LogUtils.java) - 双输出（Logcat + 磁盘文件 `<CurrentDir>/log/yyyy-MM-dd.log`），线程安全 `synchronized(LOCK)`，格式 `yyyy-MM-dd HH:mm:ss.SSS LEVEL TAG: message`。

HttpUtils.java - GET/POST 封装，支持自定义 Headers，用于 Q群管家 API、签到、空间接口、视频解析、更新检查等。

### 10.5 工具集子包（`utils/`）

| 子包/文件                                       | 职责                                                                                                                                                                       |
| ------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| `utils/dexkit/`                             | DexKit 查找与缓存：`DexKitFinder.kt`（执行查找）、`DexKitTask.kt`（任务接口）、`DexKitCache.kt`（结果缓存）、`DexKitManager.java`（native 库加载回退）                                                     |
| `utils/json/`                               | JSON 便捷：`JsonExt.java`（路径取值/`u_` UID 深度查找）、`MessageTool.java`（pbandk 消息反射读写）、`ProtoData.java`（JSON/Protobuf 编解码）                                                         |
| `utils/proto/`                              | 协议发送：`PacketHelper.java`（gzip/WUP/SSOEASY 发包转 JSON）、`packetListener.java` / `protoListener.java`                                                                         |
| `utils/reflect/`                            | 反射工具：`ReflectDSL.kt` / `ReflectExtensions.kt` / `ReflectCache.kt` / `ClassUtils.kt`                                                                                      |
| `utils/hook/`                               | Hook 扩展：`HookExtensions.kt`（Kotlin DSL 包装 XposedBridge）、`HookStatusImpl.java`                                                                                            |
| `utils/qq/`                                 | QQ 能力封装：`QQCurrentEnv.java` / `MsgTool.java` / `TroopTool.kt` / `FriendTool.java` / `CookieTool.java` / `QQServiceHelper.java` / `ExtraTool.java` / `SilkPlayerProxy.kt` |
| `ReflectUtils.java`                         | 反射工具（位于 `utils/` 根目录）                                                                                                                                                    |
| `ObjectStore.java`                          | 跨类共享对象/实例的内存存储                                                                                                                                                           |
| `JarLoader.java` / `HybridClassLoader.java` | 宿主/插件 dex 加载                                                                                                                                                             |
| `ModulePathHolder.java`                     | 模块 APK 路径持有                                                                                                                                                              |
| `ZipUtil.java`                              | ZIP 解压/读取（脚本包解析）                                                                                                                                                         |
| `Toasts.java`                               | 统一 Toast 封装                                                                                                                                                              |
| `HookUtils.java`                            | Hook 通用辅助                                                                                                                                                                |

### 10.6 协程调度

[common/ModuleScope.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/common/ModuleScope.kt) - 全局 IO/主线程协程作用域（`launchIO` 等），插件回调、网络与冷雨功能均在其上异步执行。

### 10.7 设置页与主题

[activity/SettingActivity.kt](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/activity/SettingActivity.kt) - 独立设置界面（QQ+ 入口 / 桌面图标启动时打开）；[activity/ThemeHelper.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/activity/ThemeHelper.java) - 主题切换辅助。

***

## 11. QQ 服务接口封装

### 11.1 QQServiceHelper

[QQServiceHelper.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/qq/QQServiceHelper.java) - 统一 QQ 服务获取入口，优先直接调用。

| 方法                            | 说明                                                        |
| ----------------------------- | --------------------------------------------------------- |
| `getApi(Class<T>)`            | QRouteApi 接口：优先 `QRoute.api()` -> 兜底反射                    |
| `getRuntime(Class<T>)`        | getApi 兜底 -> QQAppInterface 中查找匹配返回类型                     |
| `getRuntimeService(Class<T>)` | `runtime.getRuntimeService(serviceClass, "")`（直接泛型调用，无反射） |

### 11.2 MsgTool

消息发送工具（`utils/qq/MsgTool.java`）：`sendMsg` / `sendReplyMsg` / `sendPic` / `sendEmotion`（表情小图，内部 `createPicElement(path, true, 1)`，与 `sendPic` 的大图子类型 0 区分）/ `sendVideo` / `sendPtt` / `sendCard` / `sendMarkDown` / `recallMsg`。`MsgTool.sendPai` 走 `PaiYiPaiHandler`，实测私聊发不出，戳一戳统一改用 [ExtraTool.sendPai](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/utils/qq/ExtraTool.java)（`OidbSvc.0xed3` 群/私戳包）。

### 11.3 群/好友/Cookie 工具

| 工具         | 主要方法                                                                                                   |
| ---------- | ------------------------------------------------------------------------------------------------------ |
| TroopTool  | `getGroupInfo()` / `getMemberInfo()` / `shutUp()` / `kickMember()` / `setAdmin()` / `setUniqueTitle()` |
| FriendTool | `getUidFromUin()` / `getFriendInfo()` / `likeProfile()` / `addFriend()` / `delFriend()`                |
| CookieTool | `getSkey()` / `getPskey(domain)` / `getBkn(skey)` / `getFullCookie(domain)`                            |

***

## 12. 项目构建与运行

### 12.1 构建命令

```bash
./gradlew :app:assembleDebug              # Debug 构建
./gradlew :app:assembleRelease            # Release 构建（R8 优化 + 签名）
./gradlew installDebugAndRestartQQ        # 安装 Debug 并重启 QQ
```

自定义 Gradle 任务：`killQQ` / `openQQ` / `restartQQ` / `installDebugAndRestartQQ`。

签名配置：`storeFile` 指向 `app/qedge.jks`，口令与别名改从 `local.properties`（已 gitignore）读取 —— `qedge.storePassword` / `qedge.keyAlias` / `qedge.keyPassword`，不再硬编码进 `build.gradle.kts`；缺失时构建直接报错提示。

### 12.2 运行要求

| 项目        | 要求                                                 |
| --------- | -------------------------------------------------- |
| 模块版本      | 0.3.3（versionCode 33）                              |
| Android   | 9.0 \~ 16 (API 28 \~ 37)，仅 arm64-v8a               |
| Xposed 框架 | LSPosed / LSPatch / FPA / 原子 / 无极（Zygisk 模式）       |
| NT QQ     | 8.9.58 \~ 9.3.xx                                   |
| NT TIM    | 3.9.0 \~ 4.1.0                                     |
| 作用域       | LSPosed 中勾选：QQ/TIM/KK 键盘/酷狗/傲软/讯飞输入法/设备信息X/无痛单词/木函 |

### 12.3 首次启动

1. 安装 APK -> LSPosed 勾选 QQ/TIM 作用域
2. 重启 QQ -> 首次弹出 DexKit 查找进度对话框
3. 查找完成 -> 点击确定杀进程 -> 再次打开 QQ -> 注入成功
4. QQ 首页下拉 -> QQ Plus -> QEdge 设置入口 / 或桌面 QEdge 图标进入

***

## 13. 第三方 APP Hook

### 13.1 KK 键盘 ([KKHook.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/kk/KKHook.java))

解锁 SVIP/VIP（皮肤/字体/表情全可用），关闭所有广告，DexKit 查找退出拦截 + 全局兜底防崩溃。

### 13.2 酷狗音乐 ([KuGouHook.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/kugou/KuGouHook.java))

大字版 Hook `KGTinkerApplication.onCreate`，概念版 Hook `KGApplication.onCreate`。跳过所有开屏广告（GdtSplashActivity / AdContainerActivity -> 直接跳 MediaActivity，gotoAd 方法返回跳过）。

### 13.3 傲软抠图 ([AoRuanHook.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/aoruan/AoRuanHook.java))

Hook `VipManager` 的 `isVip()`/`isVipValid()`/`isExpire()`/`isVipValidOrBalance()` 全返回 true，`getDeadlineDate()` 改写为长有效期，抠图不限次数。

### 13.4 讯飞输入法 ([IFlyHook.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/ifly/IFlyHook.java))

破解会员：Hook `VipAidlUtils` 经 `IVipCoreService$Wrapper` / `VipCoreServiceBinder` 的会员判定链路，强制返回会员态，覆盖 `vip_resource` / `vip_lianai` / `vip_youbang` 三种会员种类。

### 13.5 设备信息X ([DeviceInfoXHook.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/deviceInfoX/DeviceInfoXHook.java))

解锁专业版：以 `hu3.b()` 为唯一判定源头强制返回 true；DexKit 通过 `"is_pro_user"` 字符串定位 Vip 模型与相关方法，并以 SharedPreferences 兜底。

### 13.6 无痛单词 ([PainlessWordHook.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/painlessword/PainlessWordHook.java))

解锁专业版：Hook `UserBean` 的 `isPro()` / `getPro()` / `getProExpire()` / `getProType()`，返回永久专业版（PRO\_FOREVER）。

### 13.7 木函 ([WoodenLetterHook.java](file:///c:/Users/ASUS/AndroidStudioProjects/QEdge/app/src/main/java/me/lengyu/qedge/hook/woodenletter/WoodenLetterHook.java))

解锁会员：DexKit 通过 `"user_gid"` 字符串定位 `util.a.f()` / `k()` 判定方法并强制返回会员态，并以本地存储兜底返回 3。

***

## 14. PHP 后台架构

> 说明：PHP 后台为**独立服务端工程**，不在本仓库中（本仓库仅含 Android 模块）。以下为服务端能力说明，供对照理解模块侧的接口调用。

### 14.1 环境与目录

- PHP 7.3+ / MySQL 5.7+ / MariaDB
- 目录：`admin/`（管理后台）、`user/`（用户中心）、`api/`（REST API，JSON 返回）、`online_plugin/`（脚本平台前端）、`update/`（版本检查）、`heartbeat/`（心跳）、`Secluded/`（第三方 QQ 平台登录，出码/验证接口在此复用）

### 14.2 安全特性

| 特性         | 实现                                                     |
| ---------- | ------------------------------------------------------ |
| SQL 注入防护   | 全部用户输入 PDO 预处理                                         |
| XSS 防护     | `htmlspecialchars(ENT_QUOTES, 'UTF-8')` 输出转义           |
| Session 安全 | 私有存储路径 + 7 天有效期 + 滑动窗口续期                               |
| 脚本上传校验     | ZIP 内部读取 `info.prop`（id/name/version/author）           |
| 版本唯一约束     | 数据库 `idx_plugin_version(plugin_id, version_code)` 唯一索引 |

### 14.3 核心数据表

- `users` - 用户表（含 permission: user/admin）
- `plugins` - 脚本表（plugin\_id, plugin\_name, version\_code, author, desc, download\_count, review\_status）
- `plugin_reviews` / `feedback` / `sponsors` / `sessions` - 评论/反馈/赞助/Session
- `hangup_users` - 电脑代挂表（`qq` PK、`mid`、`start_time`、`auto_online`、`last_fail`、`created_at`）；模块端入口已移除，服务端数据保留

### 14.4 电脑代挂（QEdge/user/，模块端入口已移除）

> 模块首页「电脑代挂」卡片已下线，手机端不再提供入口；以下为服务端遗留能力说明。

纯服务器端逻辑，复用主系统 `require.php` 的数据库连接与赞助判断（`users.is_sponsor` + `sponsor_users`），不占用手机端性能。文件均嵌于 `QEdge/user/`：

| 文件                       | 职责                                                                                                              |
| ------------------------ | --------------------------------------------------------------------------------------------------------------- |
| `hangup.php`             | 代挂页面：未登录自动 302 到 `login.php`；登录后经 session `login_qq` 取 QQ 号；二维码框初始 `display:none`，出码成功后 `inline-block`，登录/失败后隐藏 |
| `hangup_common.php`      | 公共工具：`ensureHangupTable` 建表、`hangupOnline`/`hangupOffline` 上游上线/下线、`hangupSign` 签名                              |
| `hangup_auto_online.php` | 每日 00:00 定时任务：拉起 `auto_online=1` 的账号上线，失败写 `last_fail`                                                          |
| `hangup_check.php`       | 每 10 分钟定时任务：下线在线超 2 小时的账号（`start_time` 置 NULL 而非删记录，保留次日自动上线）                                                   |
| `isOnline.php?uin=`      | 供模块/后台查询指定 QQ 是否在线（内部调用上游 `uin-list-get`）                                                                       |

出码与登录复用 `Secluded/get_qrcode.php` 与 `verify_login.php`。非赞助用户触达时立即调用上游 `set-online online=false` 强制下线并提示「仅赞助用户可用」。

***

## 15. 附录：工程约束与规范

| 约束                               | 说明                                                                                                                                                                                                                       |
| -------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------ |
| **禁止 SharedPreferences**         | 所有配置使用 JsonConfigUtils / ColdRainCore.config.json 集中式 JSON                                                                                                                                                               |
| **禁止 Build.CPU\_ABI**            | 必须使用 `Build.SUPPORTED_ABIS[0]` 并检查数组长度                                                                                                                                                                                   |
| **禁止 MODE\_MULTI\_PROCESS**      | 必须使用 MODE\_PRIVATE                                                                                                                                                                                                       |
| **禁止 -dontoptimize**             | Proguard 中不得包含，必须开启 R8 优化                                                                                                                                                                                                |
| **必须 R8 fullMode**               | `android.enableR8.fullMode=true`                                                                                                                                                                                         |
| **必须 -dontobfuscate**            | Xposed 模块不得混淆代码                                                                                                                                                                                                          |
| **必须 keep 模块代码**                 | `-keep class me.lengyu.qedge.** { *; }`                                                                                                                                                                                  |
| **DexKitTask 必须 isApplicable()** | 宿主专属功能覆写，任务列表必须 `.filter { it.isApplicable() }`                                                                                                                                                                          |
| **HTTP/IO 必须异步**                 | 所有 Hook 回调 O(1)，耗时操作丢新 Thread                                                                                                                                                                                            |
| **Hook 进程收窄**                    | 只在主进程生效的功能加 `process = "Main"`，避免子进程加载无关宿主类、装无效 Hook                                                                                                                                                                     |
| **定时任务仅主进程**                     | `HostInfo.processName == HostInfo.packageName` 判断                                                                                                                                                                        |
| **QQServiceHelper 直接泛型调用**       | `getRuntimeService` 禁止反射，QRouteApi 必须用 `getApi()`                                                                                                                                                                        |
| **多账号路径隔离**                      | 禁止硬编码 `/storage/emulated/0/`，使用 `QQCurrentEnv.getLocalPath()`                                                                                                                                                            |
| **菜单限制**                         | 触发冷雨功能 + 显示菜单都必须通过 `isMenuRestricted()` 检查                                                                                                                                                                               |
| **Q群管家**                         | 需群主/管理员 + 仅群聊(mtype=2) + 首次艾特 Q群管家(2854196310)                                                                                                                                                                           |
| **LogUtils 异常日志**                | 必须重定向到 `QEdge/log/yyyy-MM-dd.log`，禁止 `XposedBridge.log(throwable)`                                                                                                                                                       |
| **JS 插件**                        | Rhino 单线程 Executor、解释执行(opt=-1)+ES6；`console` 走 LogUtils；回调走 `callFunctionAsync/Sync`                                                                                                                                    |
| **KeepAliveHook**                | 必须主线程 Looper，通知每 3 秒重新下发（QQ onResume 会 cancelAll）                                                                                                                                                                        |
| **QQ 专属功能宿主门禁**                  | `HideVirtualAvatar` / `HideQmateTitleIcon` / `HideAioPet` / `HideDressBeancurd` / `DisableHomePullDown` / `NativeEmotionDownload` 等 QQ 专属项必须用 `HostInfo.isQQ`（`isApplicable()` / `onInit()`）收窄，TIM 下既不参与 DexKit 查找也不安装钩子 |
| **删除列表项需兼容 ViewPager**           | 在数据层删除面板条目后，必须确认关联的 PagerAdapter 会重建页面；对未 `setTag` 的外层 View（Z-plan/贴纸分支）要让 `getItemPosition` 返回 `POSITION_NONE`，否则页面与数据错位                                                                                                |
| **混淆类/方法禁止硬编码**                  | 被混淆的宿主类名、方法名（如 `xxx.util.a#b`）随版本变化，必须用 DexKit 按「包名 + 类内字符串/调用特征」定位，禁止写死混淆名；只有未混淆的公开类（如 `com.tencent.mobileqq.utils.FileUtils`）才可按名查找。查找失败只记日志跳过，不设硬编码回退                                                                 |

### 等级加速三重触发

所有等级加速功能（空间签到/日签/大会员/自动加好友/空间浏览）必须三重触发：

1. **加载时触发**：loadHook 启动时检查
2. **开关切换触发**：UI 打开开关时立即检查
3. **00:00 每日触发**：Timer 定时任务

每日去重：`isDoneToday(tag)` / `markDoneToday(tag)` 幂等机制。

***

## 16. 扫描快照

- 扫描时间：2026-10-18
- 扫描范围：QEdge 模块本体（`app/`、`qqinterface/`、根 Gradle 脚本；不含 `QStory/`、`QFun-main/` 参照工程与 `build/` 产物）
- 文件统计（实际计数）：
  - `app/src` 下 `.java` = 286
  - `app/src` 下 `.kt` = 101
  - `qqinterface/src` 下 `.java` = 579（QQ 接口 stub）
  - `app/src/main/java/me/lengyu/qedge/hook/item/` 下功能项文件 = 46
  - `.kts`：根目录 2（`build.gradle.kts` / `settings.gradle.kts`）+ `app/` 1 + `qqinterface/` 1 = 4
  - `AndroidManifest.xml`：`app/src` 1 + `qqinterface/src` 1 = 2
- 使用工具：PowerShell `Get-ChildItem` 精确计数、Read、Grep

### 本次未确认项

- 无。

