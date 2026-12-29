package me.lengyu.qedge.hook.item.purify

import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils

/**
 * @Author 冷雨
 * @Description 屏蔽 TIM「我的」页底部的游戏中心和经典农场入口
 *
 * TIM 的「我的」页功能项由 FunctionItemInfo 枚举驱动，
 * 列表最终经由 MineVM 里返回 List 的方法生成（配置映射 / 青少年模式过滤）。
 * 这里不写死混淆方法名，统一拦截 MineVM 返回 List 的方法，
 * 把 GAMECENTER、FARM 两个枚举项从结果里剔除。
 */
@HookItemAnnotation(
    value = "屏蔽TIM我的页游戏中心/农场",
    category = "item",
    tag = "界面",
    desc = "隐藏TIM「我的」页底部的游戏中心和经典农场入口"
)
object TimMineFunctionHide : BaseSwitchHookItem() {

    private const val TAG = "TimMineFunctionHide"
    const val KEY_ENABLE = "tim_mine_hide_game_farm"

    private const val MINE_VM = "com.tencent.mobileqq.activity.tim.mine.MineVM"
    private const val FUNCTION_ITEM_INFO = "com.tencent.tim.function.FunctionItemInfo"

    private fun isEnabled() = HostInfo.isTIM && ModuleConfig.getBoolean(KEY_ENABLE, true)

    override fun onInit(): Boolean = HostInfo.isTIM

    override fun onHook() {
        try {
            val classLoader = ReflectUtils.hostClassLoader ?: return
            val mineVm = Class.forName(MINE_VM, false, classLoader)
            val functionItemInfo = Class.forName(FUNCTION_ITEM_INFO, false, classLoader)
            val hidden = resolveHidden(functionItemInfo)
            if (hidden.isEmpty()) {
                LogUtils.e(TAG, "GAMECENTER/FARM not found")
                return
            }

            for (method in mineVm.declaredMethods) {
                if (!List::class.java.isAssignableFrom(method.returnType)) continue
                method.isAccessible = true
                method.hookAfter { param ->
                    if (!isEnabled()) return@hookAfter
                    val list = param.result as? List<*> ?: return@hookAfter
                    val filtered = filterList(list, hidden) ?: return@hookAfter
                    param.result = filtered
                }
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "onHook error: ${t.message}")
        }
    }

    /** 按枚举常量名解析要隐藏的项，不依赖枚举顺序 */
    private fun resolveHidden(functionItemInfo: Class<*>): Set<Any> {
        val constants = functionItemInfo.enumConstants ?: return emptySet()
        return constants.filter { item ->
            item is Enum<*> && (item.name == "GAMECENTER" || item.name == "FARM")
        }.toSet()
    }

    /**
     * 只过滤元素确实是 FunctionItemInfo 的列表；
     * 没命中目标时返回 null，避免无意义地替换列表对象。
     */
    private fun filterList(list: List<*>, hidden: Set<Any>): List<Any?>? {
        val first = list.firstOrNull { it != null } ?: return null
        if (first.javaClass.name != FUNCTION_ITEM_INFO) return null
        if (list.none { hidden.contains(it) }) return null
        return list.filterNot { hidden.contains(it) }
    }
}
