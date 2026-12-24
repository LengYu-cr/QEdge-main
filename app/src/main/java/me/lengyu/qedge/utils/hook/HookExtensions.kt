package me.lengyu.qedge.utils.hook

import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XC_MethodHook.MethodHookParam
import me.lengyu.qedge.hook.base.BaseHookItem
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HookUtils
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.rbsh.engine.NativeBsh
import java.lang.reflect.Member

/**
 * Kotlin 侧 Hook 语法糖。
 *
 * 底层实现统一收敛到 [HookUtils]（Java 侧直接用它），这里只做两件事：
 * 1. 提供 `member.hookAfter { }` 这种更易读的调用方式；
 * 2. 把 Unhook 注册进 Bsh 会话，脚本结束时自动撤销（非脚本环境为 no-op）。
 * owner 用于回调异常日志的 tag，异常统一兜底，不向宿主抛出。
 */

private fun XC_MethodHook.Unhook.registerBshSession() {
    NativeBsh.registerSessionHook { unhook() }
}

private fun tagOf(owner: BaseHookItem?): String {
    val tag = (owner as? BaseSwitchHookItem)?.tag
    return if (!tag.isNullOrEmpty()) tag else owner?.javaClass?.simpleName ?: "HookExtensions"
}

fun Member.hookAfter(
    owner: BaseHookItem? = null,
    block: (MethodHookParam) -> Unit
): XC_MethodHook.Unhook {
    val tag = tagOf(owner)
    return HookUtils.hookAfter(this) { param ->
        try {
            block(param)
        } catch (t: Throwable) {
            LogUtils.e(tag, "hookAfter error: ${t.message}")
        }
    }.also { it.registerBshSession() }
}

fun Member.hookBefore(
    owner: BaseHookItem? = null,
    block: (MethodHookParam) -> Unit
): XC_MethodHook.Unhook {
    val tag = tagOf(owner)
    return HookUtils.hookBefore(this) { param ->
        try {
            block(param)
        } catch (t: Throwable) {
            LogUtils.e(tag, "hookBefore error: ${t.message}")
        }
    }.also { it.registerBshSession() }
}

fun Member.hookReplace(
    owner: BaseHookItem? = null,
    block: (MethodHookParam) -> Any?
): XC_MethodHook.Unhook {
    val tag = tagOf(owner)
    return HookUtils.hookReplace(this) { param ->
        try {
            block(param)
        } catch (t: Throwable) {
            LogUtils.e(tag, "hookReplace error: ${t.message}")
            null
        }
    }.also { it.registerBshSession() }
}

/**
 * 开关开启时让目标方法固定返回 constant，关闭时不干预。
 * 开关在每次调用时实时读取 ModuleConfig，切换后立即生效。
 */
fun Member.returnConstant(
    owner: BaseSwitchHookItem? = null,
    configKey: String,
    constant: Any?
): XC_MethodHook.Unhook {
    val tag = tagOf(owner)
    return HookUtils.hookBefore(this) { param ->
        try {
            if (ModuleConfig.getBoolean(configKey, false)) {
                param.result = constant
            }
        } catch (t: Throwable) {
            LogUtils.e(tag, "returnConstant error: ${t.message}")
        }
    }.also { it.registerBshSession() }
}

fun XC_MethodHook.MethodHookParam.invokeOriginal(): Any? {
    return HookUtils.invokeOriginalMethod(this)
}

/** hook 类中所有同名重载的 after 回调 */
fun Class<*>.hookAllMethods(
    name: String,
    after: (MethodHookParam) -> Unit
): Set<XC_MethodHook.Unhook> = hookAllMethods(name, null, after)

/** hook 类中所有同名重载，支持 before/after */
fun Class<*>.hookAllMethods(
    name: String,
    before: ((MethodHookParam) -> Unit)?,
    after: ((MethodHookParam) -> Unit)?
): Set<XC_MethodHook.Unhook> {
    val beforeCallback = before?.let { block ->
        HookUtils.HookCallback { param -> block(param) }
    }
    val afterCallback = after?.let { block ->
        HookUtils.HookCallback { param -> block(param) }
    }
    return HookUtils.hookAllMethods(this, name, beforeCallback, afterCallback)
        .onEach { it.registerBshSession() }
}

/** hook 类的所有构造方法，支持 before/after */
fun Class<*>.hookAllConstructors(
    before: ((MethodHookParam) -> Unit)?,
    after: ((MethodHookParam) -> Unit)?
): Set<XC_MethodHook.Unhook> {
    val beforeCallback = before?.let { block ->
        HookUtils.HookCallback { param -> block(param) }
    }
    val afterCallback = after?.let { block ->
        HookUtils.HookCallback { param -> block(param) }
    }
    return HookUtils.hookAllConstructors(this, beforeCallback, afterCallback)
        .onEach { it.registerBshSession() }
}

/** 按类 + 方法名 + 参数类型 hook 单个方法 */
fun Class<*>.hookClassMethod(
    name: String,
    paramTypes: Array<Class<*>>? = null,
    before: ((MethodHookParam) -> Unit)? = null,
    after: ((MethodHookParam) -> Unit)? = null
): XC_MethodHook.Unhook {
    val beforeCallback = before?.let { block ->
        HookUtils.HookCallback { param -> block(param) }
    }
    val afterCallback = after?.let { block ->
        HookUtils.HookCallback { param -> block(param) }
    }
    return HookUtils.hookClassMethod(this, name, paramTypes, beforeCallback, afterCallback)
        .also { it.registerBshSession() }
}
