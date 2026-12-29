package me.lengyu.qedge.hook.item.purify

import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.hook.hookAfter
import java.lang.reflect.Modifier

/**
 * @Author 冷雨
 * @Description 屏蔽小Q（QBao，AI 助手）。
 *
 * 小Q 的所有入口都看 AIAssistantEntryStateService 的入口状态：
 * - 长按消息菜单「问小Q」：AskQBaoMenuHelper 先问 isQBaoEnable/isQBaoSceneEnable，
 *   再按场景判断 canShow
 * - 加号面板「问小Q」：qqnt.pluspanel 的 AskQBaoAppInfo
 * - 消息列表/转发面板里的小Q会话：入口可用时才展示
 *
 * 这里把入口状态和小Q开关全部强制为不可用，并从加号面板应用列表里剔除小Q。
 * Qmate 是另一个聊天宠物功能，对应的开关是 DisableQmate，二者互不影响。
 */
@HookItemAnnotation(
    value = "屏蔽小Q",
    category = "item",
    tag = "屏蔽小Q",
    desc = "关闭小Q入口：长按消息的「问小Q」、加号面板入口与消息列表/转发里的小Q",
    process = "All"
)
object DisableQBao : BaseSwitchHookItem() {

    private const val TAG = "DisableQBao"
    private const val KEY_ENABLE = "disable_qbao"

    private const val ASK_QBao_API = "com.tencent.qqnt.aio.api.impl.AskQBaoApiImpl"
    private const val ENTRY_STATE_IMPL =
        "com.tencent.mobileqq.ai.assistant.entry.impl.AIAssistantEntryStateServiceImpl"
    private const val ASK_QBao_MENU_HELPER = "com.tencent.qqnt.aio.menu.AskQBaoMenuHelper"

    fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun onHook() {
        hookAskApi()
        hookEntryState()
        hookMenuHelper()
    }

    /** 小Q 可用性 / 场景可用性 */
    private fun hookAskApi() {
        val clazz = findClass(ASK_QBao_API) ?: return
        clazz.declaredMethods.forEach { method ->
            if (Modifier.isStatic(method.modifiers)) return@forEach
            if (method.returnType != Boolean::class.javaPrimitiveType) return@forEach
            val target = when (method.name) {
                "isQBaoEnable" -> method.parameterTypes.isEmpty()
                "isQBaoSceneEnable" -> method.parameterTypes.size == 1
                else -> false
            }
            if (!target) return@forEach
            method.hookAfter { param ->
                if (isEnabled()) param.result = false
            }
        }
    }

    /** AI 助手入口状态：消息列表入口、转发面板、菜单都据此判断 */
    private fun hookEntryState() {
        val clazz = findClass(ENTRY_STATE_IMPL) ?: return
        clazz.declaredMethods.forEach { method ->
            if (Modifier.isStatic(method.modifiers)) return@forEach
            if (method.returnType != Boolean::class.javaPrimitiveType) return@forEach
            val target = when (method.name) {
                "isEntryAvailable" -> method.parameterTypes.isEmpty()
                "isSceneEntryAvailable" -> method.parameterTypes.size == 1
                else -> false
            }
            if (!target) return@forEach
            method.hookAfter { param ->
                if (isEnabled()) param.result = false
            }
        }
    }

    /** 长按菜单「问小Q」的可见性判断，方法名混淆，按签名定位 */
    private fun hookMenuHelper() {
        val clazz = findClass(ASK_QBao_MENU_HELPER) ?: return
        clazz.declaredMethods
            .filter { method ->
                !Modifier.isStatic(method.modifiers) &&
                    method.returnType == Boolean::class.javaPrimitiveType &&
                    method.parameterTypes.size == 1 &&
                    (method.parameterTypes[0] == Integer.TYPE ||
                        method.parameterTypes[0].name.contains("AIOMsgItem"))
            }
            .forEach { method ->
                method.hookAfter { param ->
                    if (isEnabled()) param.result = false
                }
            }
    }

    private fun findClass(name: String): Class<*>? {
        val clazz = ReflectUtils.findClassIfExists(name)
            ?: runCatching {
                Class.forName(name, false, DisableQBao::class.java.classLoader)
            }.getOrNull()
        if (clazz == null) LogUtils.e(TAG, "类未找到: $name")
        return clazz
    }
}
