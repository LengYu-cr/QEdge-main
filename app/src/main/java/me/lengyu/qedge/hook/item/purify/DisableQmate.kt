package me.lengyu.qedge.hook.item.purify

import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.hook.hookAfter
import me.lengyu.qedge.utils.hook.hookBefore
import java.lang.reflect.Modifier

/**
 * @Author 冷雨
 * @Description 屏蔽小Q（QQMate）。
 *
 * 小Q 9.3.90 起由 com.tencent.mobileqq.qmate 统一驱动，所有入口都绕不开两个开关：
 * - QmateApiImpl.isQmateEnable()：全局可用性，聊天设置里的「小Q」项、邀请/共养入口都看它
 * - QmateApiImpl.isQmateSwitchOn(uin)：单聊开关，聊天页标题图标（QmateEntryIconManager）、
 *   悬浮气泡（QmateFloatVM）、聊天设置都按它判断
 * 另外小Q会通过 QmateAwarenessCoordinator 读取当前聊天消息生成互动气泡，
 * QmateUnitedConfig 里的 qmate_aio_awareness 是这个读取行为的总闸。
 *
 * 这里把上述闸门全部强制关闭，并跳过 awareness 对消息列表的处理，从源头停掉入口和读数据。
 * 方法名随版本混淆变化，awareness 按「参数 List / AIOMsgSendSuccessEvent」的签名定位。
 */
@HookItemAnnotation(
    value = "屏蔽QQ宠物小Q",
    category = "item",
    tag = "屏蔽QQ宠物小Q",
    desc = "关闭小Q的全部入口（聊天页图标、悬浮气泡、聊天设置开关），并阻止其读取聊天内容生成互动",
    process = "All"
)
object DisableQmate : BaseSwitchHookItem() {

    private const val TAG = "DisableQmate"
    private const val KEY_ENABLE = "disable_qmate"

    private const val QMATE_API_IMPL = "com.tencent.mobileqq.qmate.api.impl.QmateApiImpl"
    private const val QMATE_SERVICE_IMPL = "com.tencent.mobileqq.qmate.api.impl.QmateServiceImpl"
    private const val QMATE_UNITED_CONFIG = "com.tencent.mobileqq.qmate.config.QmateUnitedConfig"
    private const val QMATE_AWARENESS = "com.tencent.mobileqq.qmate.aio.QmateAwarenessCoordinator"

    fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun onHook() {
        hookBooleanGate(QMATE_API_IMPL)
        hookBooleanGate(QMATE_SERVICE_IMPL)
        hookUnitedConfigSwitches()
        hookAwareness()
    }

    /** 全局/单聊开关统一返回 false：QQ 自己会据此隐藏入口、气泡和设置项 */
    private fun hookBooleanGate(className: String) {
        val clazz = findClass(className) ?: return
        clazz.declaredMethods.forEach { method ->
            if (Modifier.isStatic(method.modifiers)) return@forEach
            if (method.returnType != Boolean::class.javaPrimitiveType) return@forEach
            val target = when (method.name) {
                "isQmateEnable" -> method.parameterTypes.isEmpty()
                "isQmateSwitchOn", "isQmateCoAdopted" ->
                    method.parameterTypes.size == 1 &&
                        method.parameterTypes[0] == Long::class.javaPrimitiveType
                else -> false
            }
            if (!target) return@forEach
            method.hookAfter { param ->
                if (isEnabled()) param.result = false
            }
        }
    }

    /**
     * QmateUnitedConfig 里的布尔开关（qmate_aio_awareness、long shot cover、分享卡片等）
     * 全部置 false，等于把与小Q相关的配置能力一起关掉。
     * 这些 getter 名字逐版本变化，统一按「无参、返回 boolean」定位。
     */
    private fun hookUnitedConfigSwitches() {
        val clazz = findClass(QMATE_UNITED_CONFIG) ?: return
        clazz.declaredMethods
            .filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterTypes.isEmpty()
            }
            .forEach { method ->
                method.hookAfter { param ->
                    if (isEnabled()) param.result = false
                }
            }
    }

    /** 跳过 awareness 对消息列表 / 自己发送消息的处理，小Q读不到聊天内容也就不生成互动 */
    private fun hookAwareness() {
        val clazz = findClass(QMATE_AWARENESS) ?: return
        clazz.declaredMethods
            .filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Void.TYPE &&
                    method.parameterTypes.size == 1 &&
                    (method.parameterTypes[0] == List::class.java ||
                        method.parameterTypes[0].name.contains("AIOMsgSendEvent"))
            }
            .forEach { method ->
                method.hookBefore { param ->
                    if (isEnabled()) param.result = null
                }
            }
    }

    private fun findClass(name: String): Class<*>? {
        val clazz = ReflectUtils.findClassIfExists(name)
            ?: runCatching {
                Class.forName(name, false, DisableQmate::class.java.classLoader)
            }.getOrNull()
        if (clazz == null) LogUtils.e(TAG, "类未找到: $name")
        return clazz
    }
}
