package me.lengyu.qedge.hook.item.chat

import de.robv.android.xposed.XC_MethodHook.MethodHookParam
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.dexkit.DexKitTask
import me.lengyu.qedge.utils.hook.hookReplace
import me.lengyu.qedge.utils.hook.invokeOriginal
import org.luckypray.dexkit.query.FindMethod
import org.luckypray.dexkit.query.base.BaseFinder
import org.luckypray.dexkit.query.matchers.MethodMatcher

/**
 * 兜底 QQ 自身的闪退（随增强复读开关生效）：消息列表滚动/自动滚到底部触发的 layout 里同步绑定消息并
 * 刷新气泡内"表情回应"栏（AIOGeneralMsgTailContentComponent 对嵌套 RecyclerView 做 DiffUtil 派发或
 * notifyDataSetChanged），而该嵌套 RecyclerView 正处于测量/布局中，RecyclerView 抛
 * IllegalStateException("Cannot call this method while RecyclerView is computing a layout or scrolling")。
 *
 * 刷新入口的方法名被混淆，用 DexKit 按"类内调用了 DiffUtil.dispatchUpdatesTo / Adapter.notifyDataSetChanged"
 * 定位；替换这些方法，只吞掉这一种异常，跳过本次刷新（下次绑定会重新同步），其它异常照常抛出。
 */
@HookItemAnnotation(
    value = "修复表情回应栏刷新闪退",
    category = "item",
    tag = "修复表情回应栏刷新闪退",
    desc = "增强复读开启时生效：消息列表滚动时 QQ 同步刷新气泡内表情回应栏可能触发 RecyclerView 重入闪退，此修复跳过该次刷新",
    process = "Main"
)
object EmoReplyCrashFix : BaseSwitchHookItem(), DexKitTask {

    private const val TAG = "EmoReplyCrashFix"

    private const val KEY_DIFF_DISPATCH = "emo_tail_diff_dispatch#MULTI"
    private const val KEY_NOTIFY_ALL = "emo_tail_notify_all#MULTI"

    private const val COMPONENT_CLASS =
        "com.tencent.mobileqq.aio.msglist.holder.component.msgtail.AIOGeneralMsgTailContentComponent"
    private const val RV_ADAPTER_CLASS = "androidx.recyclerview.widget.RecyclerView\$Adapter"
    private const val CRASH_MESSAGE = "computing a layout or scrolling"

    override fun isApplicable(): Boolean = HostInfo.isQQ

    override fun getQueryMap(): Map<String, BaseFinder> = mapOf(
        KEY_DIFF_DISPATCH to FindMethod().apply {
            matcher {
                declaredClass(COMPONENT_CLASS)
                addInvoke(MethodMatcher().apply { name("dispatchUpdatesTo") })
            }
        },
        KEY_NOTIFY_ALL to FindMethod().apply {
            matcher {
                declaredClass(COMPONENT_CLASS)
                addInvoke(MethodMatcher().apply {
                    declaredClass(RV_ADAPTER_CLASS)
                    name("notifyDataSetChanged")
                })
            }
        }
    )

    override fun onHook() {
        val methods = (requireMethods(KEY_DIFF_DISPATCH) + requireMethods(KEY_NOTIFY_ALL)).distinct()
        if (methods.isEmpty()) {
            LogUtils.w(TAG, "emo tail update methods not found")
            return
        }
        methods.forEach { method ->
            method.hookReplace { param -> guardedInvoke(param) }
        }
    }

    private fun guardedInvoke(param: MethodHookParam): Any? {
        // 仅在增强复读开启时兜底，关闭时原样执行
        if (!RepeatMsg.isEnabled()) return param.invokeOriginal()
        return try {
            param.invokeOriginal()
        } catch (t: Throwable) {
            // 框架调原方法时会把真实异常层层包装（RuntimeException → InvocationTargetException → ...），沿 cause 链查找
            var cause: Throwable? = t
            val chain = ArrayList<Throwable>(4)
            while (cause != null && chain.size < 8 && cause !in chain) {
                chain.add(cause)
                cause = cause.cause
            }
            val hit = chain.any { it is IllegalStateException && it.message.orEmpty().contains(CRASH_MESSAGE) }
            if (!hit) throw t
            LogUtils.w(TAG, "skip emo reply update")
            null
        }
    }
}
