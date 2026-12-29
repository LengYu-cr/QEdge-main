package me.lengyu.qedge.hook.item.purify

import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import java.lang.reflect.Modifier

/**
 * @Author 冷雨
 * @Description 屏蔽群聊消息昵称旁的会员铭牌、群聊徽章。
 *
 * 两者都是昵称区块（LazyNickBlock）：
 * - 会员铭牌：com.tencent.mobileqq.vas.vipicon.AIOVipIconProcessor
 * - 群聊徽章：com.tencent.mobileqq.vas.vipicon.AIOVipIconExProcessor（继承上面那个，只重写图标来源）
 *
 * 绑定入口都是父类的「void(消息, List)」方法（子类没有重写），
 * 所以只钩一次，按实例的真实类名决定用哪一项开关：
 * 命中屏蔽就不执行绑定，并把之前绑定过的图标从名字栏摘掉；点击也一并拦掉。
 */
@HookItemAnnotation(
    value = "屏蔽群会员铭牌/徽章",
    category = "item",
    tag = "屏蔽群会员铭牌/徽章",
    desc = "群聊消息昵称旁不再显示会员铭牌和群聊徽章，点击也不会再打开名片",
    process = "Main"
)
object HideGroupVipBadge : BaseSwitchHookItem() {

    private const val TAG = "HideGroupVipBadge"

    /** 会员铭牌 */
    const val KEY_NAMEPLATE = "hide_group_vip_nameplate"

    /** 群聊徽章 */
    const val KEY_BADGE = "hide_group_vip_badge"

    /** 群聊游戏图标 */
    const val KEY_GAME_ICON = "hide_group_game_icon"

    /** 会话列表昵称旁的会员铭牌 */
    const val KEY_RECENT_NAMEPLATE = "hide_recent_vip_nameplate"

    private const val NAMEPLATE_CLASS = "com.tencent.mobileqq.vas.vipicon.AIOVipIconProcessor"
    private const val BADGE_CLASS = "com.tencent.mobileqq.vas.vipicon.AIOVipIconExProcessor"
    private const val GAME_CLASS = "com.tencent.mobileqq.vas.vipicon.AIOGameIconProcessor"

    /** 最近会话列表的铭牌处理器（设置头像右侧的 compound drawable） */
    private const val RECENT_CLASS = "com.tencent.mobileqq.vas.vipicon.RecentVipIconProcessor"

    private fun nameplateBlocked() = ModuleConfig.getBoolean(KEY_NAMEPLATE, false)

    private fun badgeBlocked() = ModuleConfig.getBoolean(KEY_BADGE, false)

    private fun gameBlocked() = ModuleConfig.getBoolean(KEY_GAME_ICON, false)

    private fun recentBlocked() = ModuleConfig.getBoolean(KEY_RECENT_NAMEPLATE, false)

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun onHook() {
        val cl = ReflectUtils.hostClassLoader ?: return
        val cls = try {
            Class.forName(NAMEPLATE_CLASS, false, cl)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "AIOVipIconProcessor not found: ${e.message}")
            return
        }
        hookBind(cls)
        hookClick(cls)
        hookRecent(cl)
    }

    /** 绑定入口：void(AIOMsgItem, List)，子类没重写，这里钩一次就够 */
    private fun hookBind(cls: Class<*>) {
        cls.declaredMethods.filter {
            !Modifier.isStatic(it.modifiers) &&
                it.returnType == Void.TYPE &&
                it.parameterTypes.size == 2 &&
                it.parameterTypes[0].name.endsWith("AIOMsgItem") &&
                it.parameterTypes[1] == List::class.java
        }.forEach { method ->
            method.hookBefore { param ->
                val self = param.thisObject ?: return@hookBefore
                if (!isBlocked(self)) return@hookBefore
                // 跳过绑定（不加载、不挂图标），并清掉复用实例上残留的图标
                param.result = null
                runCatching {
                    iconViewOf(self)?.let { view ->
                        (view.parent as? ViewGroup)?.removeView(view)
                    }
                }
            }
        }
    }

    /** 点击铭牌/徽章会打开名片等页面，屏蔽时一并拦掉 */
    private fun hookClick(cls: Class<*>) {
        cls.declaredMethods.filter {
            it.name == "onClick" &&
                it.parameterTypes.size == 1 &&
                it.parameterTypes[0] == View::class.java
        }.forEach { method ->
            method.hookBefore { param ->
                val self = param.thisObject ?: return@hookBefore
                if (!isBlocked(self)) return@hookBefore
                param.result = null
            }
        }
    }

    /** 群聊徽章 / 游戏图标都是会员铭牌子类，按实例真实类名分流 */
    private fun isBlocked(instance: Any): Boolean = when (instance.javaClass.name) {
        BADGE_CLASS -> badgeBlocked()
        GAME_CLASS -> gameBlocked()
        else -> nameplateBlocked()
    }

    /**
     * 会话列表：RecentVipIconProcessor.updateTitle(item, view) 给昵称右侧挂铭牌 drawable，
     * 屏蔽时直接跳过（文字由其他处理器负责，不受影响）。
     */
    private fun hookRecent(cl: ClassLoader) {
        val cls = try {
            Class.forName(RECENT_CLASS, false, cl)
        } catch (e: Throwable) {
            LogUtils.w(TAG, "RecentVipIconProcessor not found: ${e.message}")
            return
        }
        cls.declaredMethods.filter {
            !Modifier.isStatic(it.modifiers) &&
                it.returnType == Void.TYPE &&
                it.parameterTypes.size == 2 &&
                it.parameterTypes[1].name.endsWith("SingleLineTextView")
        }.forEach { method ->
            method.hookBefore { param ->
                if (recentBlocked()) {
                    // 跳过挂铭牌，但不影响标题文字
                    param.result = null
                }
            }
        }
    }

    /** 图标视图：类里无参、返回 ImageView 的方法（懒创建的那个） */
    private fun iconViewOf(holder: Any): View? {
        var current: Class<*>? = holder.javaClass
        while (current != null) {
            val method = current.declaredMethods.firstOrNull {
                !Modifier.isStatic(it.modifiers) &&
                    it.parameterTypes.isEmpty() &&
                    ImageView::class.java.isAssignableFrom(it.returnType)
            }
            if (method != null) {
                method.isAccessible = true
                return runCatching { method.invoke(holder) as? View }.getOrNull()
            }
            current = current.superclass
        }
        return null
    }
}
