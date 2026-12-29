package me.lengyu.qedge.hook.item.purify

import android.view.View
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils

/**
 * @Author 冷雨
 * @Description 空间信息流去广告：
 * QQ空间信息流广告的 Section 全部由 itemview/ad 下的广告 ItemView 创建，
 * 广告 ItemView 的 viewType 定义在未混淆的 QzoneFeedProType 枚举里（名称含 _AD_）。
 * 这里不碰 section/ad 里大量混淆类，而是按 viewType 在公共绑定入口 setData 处直接跳过绑定，
 * 同时把整行高度置 0，避免广告卡片、Delta 广告、模板广告、轮播、视频号直播和推荐广告展示。
 */
@HookItemAnnotation(
    value = "空间信息流去广告",
    category = "item",
    tag = "空间信息流去广告",
    desc = "屏蔽QQ空间信息流中的卡片广告、Delta广告、模板广告、轮播广告、视频号直播广告与推荐广告"
)
object QzoneFeedAdBlock : BaseSwitchHookItem() {

    private const val TAG = "QzoneFeedAdBlock"
    private const val KEY_ENABLE = "qzone_feed_ad_block"

    // 公共绑定入口：所有空间信息流视图都继承 QZoneBaseWidgetView -> BaseWidgetView
    private const val BASE_WIDGET_VIEW = "com.tencent.biz.richframework.widget.BaseWidgetView"

    // 未混淆的 viewType 枚举：广告类型名称固定包含 _AD_
    private const val FEED_PRO_TYPE = "com.qzone.reborn.feedpro.itemview.QzoneFeedProType"

    // 只处理空间信息流视图，避免影响 QQ 其它模块的同名 setData
    private const val FEED_VIEW_PACKAGE_PREFIX = "com.qzone.reborn.feedpro."

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    private var adViewTypes: Set<Int> = emptySet()

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun onHook() {
        val classLoader = ReflectUtils.hostClassLoader ?: return
        adViewTypes = collectAdViewTypes(classLoader)
        if (adViewTypes.isEmpty()) {
            LogUtils.e(TAG, "未找到空间信息流广告 viewType，跳过")
            return
        }

        try {
            val baseWidgetView = Class.forName(BASE_WIDGET_VIEW, false, classLoader)
            val setData = baseWidgetView.declaredMethods.firstOrNull {
                it.name == "setData" && it.parameterTypes.size == 2 &&
                    it.parameterTypes[0] == Any::class.java &&
                    it.parameterTypes[1] == Int::class.javaPrimitiveType
            } ?: run {
                LogUtils.e(TAG, "未找到 BaseWidgetView.setData(Object, int)")
                return
            }
            setData.isAccessible = true
            setData.hookBefore { param ->
                if (!isEnabled()) return@hookBefore
                val view = param.thisObject as? View ?: return@hookBefore
                if (!view.javaClass.name.startsWith(FEED_VIEW_PACKAGE_PREFIX)) return@hookBefore
                val viewType = runCatching {
                    XposedHelpers.callMethod(view, "getViewType") as? Int
                }.getOrNull() ?: return@hookBefore
                if (viewType !in adViewTypes) return@hookBefore

                // 跳过原始绑定：广告数据不解析、广告 Section 不创建、视频/轮播不加载
                param.result = null
                view.visibility = View.GONE
                view.layoutParams?.let { lp ->
                    if (lp.height != 0) {
                        lp.height = 0
                        view.layoutParams = lp
                    }
                }
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook setData error: ${t.message}")
        }
    }

    /**
     * 从 QzoneFeedProType 枚举收集广告 viewType。
     * 枚举常量名称未混淆，统一带有 _AD_ 标记，新增广告形态会自动包含进来。
     */
    private fun collectAdViewTypes(classLoader: ClassLoader): Set<Int> {
        return try {
            val clazz = Class.forName(FEED_PRO_TYPE, false, classLoader)
            val values = XposedHelpers.callStaticMethod(clazz, "values") as? Array<*> ?: return emptySet()
            values.filterNotNull()
                .filter { it.toString().contains("_AD_") }
                .mapNotNull { constant ->
                    runCatching {
                        XposedHelpers.callMethod(constant, "getMViewType") as? Int
                    }.getOrNull()
                }
                .toSet()
        } catch (t: Throwable) {
            LogUtils.e(TAG, "collectAdViewTypes error: ${t.message}")
            emptySet()
        }
    }
}
