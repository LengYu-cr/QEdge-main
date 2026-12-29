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
 * @Description 拦截 QQ 入群提示的「破冰欢迎」（9.3.90+）
 *
 * 涉及两条链路，各自独立：
 *  1. 他人入群：聊天里的「欢迎」灰条卡片
 *     - IceBreakGrayTipsMembers 的 (MsgRecord)->boolean：该条消息算不算破冰场景
 *     - IceBreakGrayTipsPolicy 的 (Any, List)->boolean：是否自动展开
 *  2. 自己入群：NewcomerWelcomeMsgAbility 里「参数 String、返回 fakemsg.troop.newcomer.*」
 *     的方法负责创建新人欢迎卡片，返回 null 就不创建
 *
 * 方法名都是混淆后的单字母，版本一升级就会变，所以全部按「参数/返回类型」匹配，
 * 不写死任何方法名。
 */
@HookItemAnnotation(
    value = "拦截QQ入群提示破冰欢迎",
    category = "item",
    tag = "破冰欢迎",
    desc = "自己入群不再弹「新人欢迎卡片」；他人入群的欢迎入口可隐藏或禁止自动展开"
)
object BlockIceBreakWelcome : BaseSwitchHookItem() {

    private const val TAG = "BlockIceBreakWelcome"

    /** 总开关 */
    const val KEY_ENABLE = "block_icebreak_welcome"

    /** 他人入群处理方式：hide / noExpand / keep */
    const val KEY_OTHERS_MODE = "icebreak_others_mode"

    /** 自己入群是否隐藏欢迎卡片 */
    const val KEY_HIDE_SELF_CARD = "icebreak_hide_self_card"

    const val MODE_HIDE = "hide"
    const val MODE_NO_EXPAND = "noExpand"
    const val MODE_KEEP = "keep"

    /** 9.3.90 的 versionCode，低于它的版本这套类结构不保证一致 */
    private const val MIN_VERSION_CODE = 17048L

    private const val CLS_MEMBERS =
        "com.tencent.mobileqq.aio.msglist.holder.component.graptips.extendcard.business.icebreak.IceBreakGrayTipsMembers"

    private const val CLS_POLICY =
        "com.tencent.mobileqq.aio.msglist.holder.component.graptips.extendcard.business.icebreak.IceBreakGrayTipsPolicy"

    private const val CLS_NEWCOMER =
        "com.tencent.mobileqq.aio.msglist.msgrepo.NewcomerWelcomeMsgAbility"

    /** 新人欢迎卡片的返回类型所在包，用它识别「创建卡片」那个方法 */
    private const val PKG_NEWCOMER_CARD =
        "com.tencent.mobileqq.aio.msglist.holder.component.fakemsg.troop.newcomer."

    private const val MSG_RECORD = "com.tencent.qqnt.kernel.nativeinterface.MsgRecord"

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    fun othersMode(): String = ModuleConfig.getString(KEY_OTHERS_MODE, MODE_HIDE)

    fun hideSelfCard(): Boolean = ModuleConfig.getBoolean(KEY_HIDE_SELF_CARD, true)

    /** 低于 9.3.90 的版本不装，避免匹配到结构不同的方法 */
    override fun onInit(): Boolean {
        return HostInfo.isQQ && HostInfo.versionCode >= MIN_VERSION_CODE
    }

    override fun onHook() {
        val classLoader = ReflectUtils.hostClassLoader ?: return
        hookMembersGate(classLoader)
        hookPolicyAutoExpand(classLoader)
        hookNewcomerCard(classLoader)
    }

    /**
     * 他人入群：Members 里的 (MsgRecord)->boolean 是「这条消息算不算破冰」的门槛。
     * hide 模式下直接判否，卡片不会被匹配出来。
     */
    private fun hookMembersGate(classLoader: ClassLoader): Int {
        return try {
            val clazz = Class.forName(CLS_MEMBERS, false, classLoader)
            val method = clazz.declaredMethods.firstOrNull {
                it.parameterTypes.size == 1 &&
                        it.parameterTypes[0].name == MSG_RECORD &&
                        it.returnType == java.lang.Boolean.TYPE
            } ?: return 0
            method.isAccessible = true
            method.hookBefore { param ->
                if (isEnabled() && othersMode() == MODE_HIDE) param.result = false
            }
            1
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookMembersGate error: ${e.message}")
            0
        }
    }

    /**
     * 他人入群：Policy 里的 (Any, List)->boolean 控制是否自动展开。
     * 除了 keep 模式都返回 false —— 入口保留，但不会自己弹出来。
     */
    private fun hookPolicyAutoExpand(classLoader: ClassLoader): Int {
        return try {
            val clazz = Class.forName(CLS_POLICY, false, classLoader)
            val method = clazz.declaredMethods.firstOrNull {
                it.parameterTypes.size == 2 &&
                        it.parameterTypes[1] == List::class.java &&
                        it.returnType == java.lang.Boolean.TYPE
            } ?: return 0
            method.isAccessible = true
            method.hookBefore { param ->
                if (isEnabled() && othersMode() != MODE_KEEP) param.result = false
            }
            1
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookPolicyAutoExpand error: ${e.message}")
            0
        }
    }

    /**
     * 自己入群：NewcomerWelcomeMsgAbility 里创建新人卡片的方法（参数 String，
     * 返回 fakemsg.troop.newcomer.*），返回 null 即不创建卡片。
     */
    private fun hookNewcomerCard(classLoader: ClassLoader): Int {
        return try {
            val clazz = Class.forName(CLS_NEWCOMER, false, classLoader)
            val method = clazz.declaredMethods.firstOrNull {
                it.parameterTypes.size == 1 &&
                        it.parameterTypes[0] == String::class.java &&
                        it.returnType.name.startsWith(PKG_NEWCOMER_CARD) &&
                        !it.isBridge && !it.isSynthetic
            } ?: return 0
            method.isAccessible = true
            method.hookBefore { param ->
                if (isEnabled() && hideSelfCard()) param.result = null
            }
            1
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookNewcomerCard error: ${e.message}")
            0
        }
    }
}
