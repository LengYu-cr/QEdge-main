package me.lengyu.qedge.hook.item.purify

import android.view.View
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils

/**
 * @Author 冷雨
 * @Description 屏蔽QQ频道信息流广告：
 * 频道信息流里的广告卡片统一由未混淆的 CardAdView 承载，各种广告形态都是它的子类。
 * 这里在构造完成后给广告视图挂 attach 监听，真正挂到窗口时再隐藏并压平高度，
 * 避免构造期间被子类重新置为可见；不改动广告数据流程，风险最低。
 */
@HookItemAnnotation(
    value = "屏蔽频道信息流广告",
    category = "item",
    tag = "屏蔽频道信息流广告",
    desc = "屏蔽QQ频道信息流中的广告卡片（CardAdView 及其子类）"
)
object BlockGuildFeedAd : BaseSwitchHookItem() {

    private const val TAG = "BlockGuildFeedAd"
    private const val KEY_ENABLE = "guild_feed_ad_block"

    // 卡片广告基类：包名和类名均未被混淆，频道各种广告卡片都继承它
    private const val CARD_AD_VIEW = "com.tencent.mobileqq.ad.cardad.views.CardAdView"

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun onHook() {
        val clazz = runCatching { ReflectUtils.findClassIfExists(CARD_AD_VIEW) }.getOrNull()
        if (clazz == null) {
            LogUtils.e(TAG, "未找到 CardAdView，跳过")
            return
        }
        try {
            clazz.hookAllConstructors(null) { param ->
                if (!isEnabled()) return@hookAllConstructors
                val view = param.thisObject as? View ?: return@hookAllConstructors
                bindHide(view)
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook CardAdView 构造失败: ${t.message}")
        }
    }

    /** 等广告视图真正挂到窗口再隐藏，避免构造期间被子类覆盖显示状态 */
    private fun bindHide(view: View) {
        view.addOnAttachStateChangeListener(object : View.OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(v: View) {
                if (!isEnabled()) return
                hide(v)
                // 部分信息流绑定后会再次把广告视图置为可见，延迟一拍再压一次
                v.post { if (isEnabled()) hide(v) }
            }

            override fun onViewDetachedFromWindow(v: View) = Unit

            private fun hide(v: View) {
                v.visibility = View.GONE
                v.alpha = 0f
                v.layoutParams?.let { lp ->
                    if (lp.height != 0) {
                        lp.height = 0
                        v.layoutParams = lp
                    }
                }
            }
        })
    }
}
