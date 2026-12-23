# QEdge Hook 简洁化改造方案

目标：参考 QFun 的简洁 Hook 写法，把 QEdge 中重复的类加载、反射查找、`setAccessible`、异常捕获、日志、开关判断下沉到公共工具/基类，让新增 Hook 只需写核心逻辑，同时保留 QEdge 现有的容错、多进程控制和实时开关能力。

## 一、现状与差距

QEdge 现有相关文件：

- `app/src/main/java/me/lengyu/qedge/utils/HookUtils.java`：底层 Xposed 封装，只有方法级 Hook，不处理类名加载、开关、异常日志。
- `app/src/main/java/me/lengyu/qedge/utils/hook/HookExtensions.kt`：Kotlin 语法糖，`owner` 参数目前没有实际使用，未做开关判断和异常隔离。
- `app/src/main/java/me/lengyu/qedge/hook/base/BaseSwitchHookItem.java`：只负责 `onInit()` / `onHook()` 生命周期和 `isAvailable`，`isEnable` 字段不自动读取 `ModuleConfig`。
- `app/src/main/java/me/lengyu/qedge/hook/annotation/HookItemAnnotation.java`：注解只有 `value/tag/desc/category/process`，没有配置 key。
- `app/src/main/java/me/lengyu/qedge/utils/ReflectUtils.java`：已有宿主 ClassLoader、`findClassIfExists`、`findMethod` 等能力，但各 Hook 项仍在手写 `Class.forName` / `getDeclaredMethod` / `setAccessible`。
- 典型样例：`app/src/main/java/me/lengyu/qedge/hook/item/AllowViewBlockedTroop.java` 和 `DisableAIAvatar.java`，每个 Hook 都有大量模板代码。

QFun 简洁的原因：Kotlin 扩展函数把「反射取成员 + Hook + 返回值替换 + 开关检查 + 异常处理」合成一行；QEdge 目前这些步骤都散落在每个 Hook 项里。

## 二、改造原则

1. 不改变现有 Hook 行为：开关默认值、生效时机、QQ/TIM 限制、目标进程都要保持一致。
2. 不引入 SharedPreferences，配置仍走 `ModuleConfig`。
3. 开关必须实时读取 `ModuleConfig.getBoolean(key, false)`，不要启动时缓存，保证页面切换后立即生效。
4. 公共工具统一兜底异常并打日志，Hook 项内部只写业务逻辑；不能让单个 Hook 加载失败拖垮宿主。
5. Kotlin 侧现有 `HookExtensions` 的 Bsh 会话自动撤销逻辑要保留。
6. 只封装重复模式，复杂 Hook（监听器注册、UI 改造、多方法批量 Hook）不强行塞进一行 DSL。

## 三、阶段 1：补公共工具层

### 1. 扩展 `HookUtils.java` 或新增 `HookItemHelper.java`

建议新增 `HookItemHelper.java`（或放在 `HookUtils` 中），提供以下 Java 可直接调用的方法：

```java
// 加载宿主类，失败抛异常或返回 null，统一使用 ReflectUtils.hostClassLoader 并做回退
public static Class<?> loadHostClass(String className)

// 查找无参方法并 setAccessible，找不到记录日志
public static Method findDeclaredMethod(Class<?> clazz, String methodName)

// 开关开启时让目标方法固定返回 constant；关闭时不干预
public static void hookReturnConstant(
    BaseHookItem owner,
    String configKey,
    String className,
    String methodName,
    Object constant
)

// 更通用的带开关 before Hook，工具内部统一 try/catch + LogUtils.e(owner.getTag(), ...)
public static void hookBeforeIfEnabled(
    BaseHookItem owner,
    String configKey,
    String className,
    String methodName,
    Class<?>[] paramTypes,
    HookUtils.HookCallback callback
)
```

实现要点：

- 使用 `ReflectUtils.hostClassLoader`，为 null 时回退到调用类 ClassLoader。
- 方法通过 `getDeclaredMethod` 查找后 `setAccessible(true)`。
- 配置读取使用 `ModuleConfig.INSTANCE.getBoolean(configKey, false)`。
- 回调异常捕获后记录 `owner.getTag()` 和具体异常，不向外抛。
- `BaseHookItem` 没有 `getTag()` 方法（只有 `BaseSwitchHookItem` 有），工具方法参数类型可以改为 `BaseSwitchHookItem`，或增加重载传入 `String tag`。

### 2. 扩展 Kotlin `HookExtensions.kt`

在现有 `Member.hookBefore` / `hookReplace` 基础上新增带开关的常量返回扩展：

```kotlin
fun Member.returnConstant(
    owner: BaseSwitchHookItem? = null,
    configKey: String,
    constant: Any?
): Unhook
```

行为：

- 读取 `ModuleConfig.getBoolean(configKey, false)`，未开启时直接跳过。
- 开启时设置 `param.result = constant`（或 `hookReplace`）。
- 回调和 Hook 加载过程做 `runCatching` + `LogUtils.e`。
- 继续调用 `registerBshSession()`，保证脚本结束自动撤销。

同时修正现有 `hookBefore/hookAfter/hookReplace` 中 `owner` 参数被忽略的问题：要么真正用于异常日志或开关检查，要么在文档和签名中明确保留为兼容参数，避免误导。

## 四、阶段 2：先迁移简单 Hook 作为试点

优先迁移只做 `return constant` 或简单 `setResult` 的 Hook 项，例如：

- `app/src/main/java/me/lengyu/qedge/hook/item/AllowViewBlockedTroop.java`
- 其他类似 `DisableAIAvatar.java` 中批量拦截 boolean 方法的逻辑可保留自定义扫描，不强行套一行 DSL。

`AllowViewBlockedTroop` 改造后目标形态（Java）：

```java
@HookItemAnnotation(value = "查看被封禁群聊", category = "item", tag = "查看被封禁群聊", desc = "解除被封禁群聊无法进入查看资料的限制（仅QQ）")
public class AllowViewBlockedTroop extends BaseSwitchHookItem {

    public static final AllowViewBlockedTroop INSTANCE = new AllowViewBlockedTroop();

    private static final String KEY_ENABLE = "allow_view_blocked_troop";

    @Override
    protected boolean onInit() {
        return HostInfo.INSTANCE.isQQ();
    }

    @Override
    protected void onHook() {
        HookItemHelper.hookReturnConstant(
            this,
            KEY_ENABLE,
            "com.tencent.mobileqq.data.troop.TroopInfo",
            "isUnreadableBlock",
            false
        );
    }
}
```

Kotlin 新功能可写成：

```kotlin
@HookItemAnnotation(value = "查看被封禁群聊", category = "item")
object AllowViewBlockedTroop : BaseSwitchHookItem() {

    private const val KEY_ENABLE = "allow_view_blocked_troop"

    override fun onInit() = HostInfo.isQQ

    override fun onHook() {
        ReflectUtils.findClass("com.tencent.mobileqq.data.troop.TroopInfo")
            .getDeclaredMethod("isUnreadableBlock")
            .returnConstant(this, KEY_ENABLE, false)
    }
}
```

验收：

- 开关关闭：行为与 QQ 原生一致。
- 开关开启：被封禁群资料页可进入查看。
- 关闭后立即恢复，无需重启 QQ。
- 类或方法不存在时日志有明确错误，不崩溃宿主。

## 五、阶段 3：可选优化

1. **UI 开关样板代码收敛**
   目前每加一个开关都要改 `HomeRowText.kt`、`HomePageModels.kt`、`HomeSettingsPage.kt`、`HomeScreen.kt` 四处。可后续引入一个统一 `FeatureSwitch` 描述表，自动生成搜索项和设置行；此改动面较大，建议先完成 Hook 工具层，再评估是否值得做。

2. **Jakarta/Kotlin 方向**
   新 Hook 优先用 Kotlin；Java Hook 保留，但统一调用公共工具，不再复制模板代码。

3. **配置 key 统一**
   可选在 `HookItemAnnotation` 增加 `configKey()`，让 `BaseSwitchHookItem` 提供 `isSwitchOn()` 默认实现；但需要逐项迁移现有 key，暂时不做，避免影响现有配置。

## 六、涉及文件初始清单

必改：

- `app/src/main/java/me/lengyu/qedge/utils/HookUtils.java` 或新增 `HookItemHelper.java`
- `app/src/main/java/me/lengyu/qedge/utils/hook/HookExtensions.kt`
- `app/src/main/java/me/lengyu/qedge/hook/item/AllowViewBlockedTroop.java`（试点）

可选后续迁移：

- `app/src/main/java/me/lengyu/qedge/hook/base/BaseSwitchHookItem.java`
- 现有 Java/Kotlin Hook 项中重复的常量返回逻辑

## 七、验证命令

```bash
bash "QStory/编译安装并强杀QQ.bash"
```

完成后检查编译输出、安装结果，并用 QQ 实测对应功能开关关闭/开启两种状态。
