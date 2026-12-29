package me.lengyu.qedge.hook.item.purify

import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils

/**
 * @Author 冷雨
 * @Description 移除QQ首页和聊天页广告：拦截 QQ 主界面顶部横幅(LebaPluginBannerView)等广告数据源，
 * 通过清空广告数据使横幅不展示，避免因隐藏 View 造成的布局异常。
 */
@HookItemAnnotation(
    value = "移除QQ首页和聊天页广告",
    category = "item",
    tag = "移除QQ首页和聊天页广告",
    desc = "移除QQ首页和聊天页广告：首页顶部横幅、SSO 广告数据源、资料卡挂件推广文案，以及元宝入口广告"
)
object RemoveAds : BaseSwitchHookItem() {

    private const val TAG = "RemoveAds"
    private const val KEY_ENABLE = "remove_ads"

    // 主界面顶部横幅广告 ViewK（Kotlin 源码类名稳定）
    private const val LABA_BANNER_VIEW = "com.tencent.mobileqq.leba.banner.LebaPluginBannerView"

    // SSO 广告加载 Servlet：cmd = "QqAd.getAd"，是所有走 SSO 拉取的广告数据唯一出口
    private const val SSO_LOAD_AD_SERVLET = "com.tencent.ad.common.SSOLoadAdServlet"

    // 资料卡自定义背景（VAS 挂件）布局：9.3.90 里类名和方法名都未混淆，
    // 顶部那句推广文案就是它的 getUserSlogan()/getUserLabel() 取出来画的
    private const val VAS_CUSTOM_BG_LAYOUT = "com.tencent.mobileqq.profilecard.view.vas.VasCustomBgLayout"

    // 元宝广告入口（聊天消息长按菜单里的「元宝」项，点进去是广告）：屏蔽部分元宝入口广告
    private const val YUANBAO_ENTRY_IMPL = "com.tencent.mobileqq.ad.yuanbao.api.impl.YuanbaoAdEntryApiImpl"

    // 资料卡挂件文案里的广告关键词：QQ 会把部分号的个性签名/个性标签预置成小游戏推广语
    private val VAS_AD_WORDS = arrayOf(
        "红包", "今天领了吗", "别错过", "小游戏", "领会员", "免费领", "限时领取"
    )

    private fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun onHook() {
        val classLoader = ReflectUtils.hostClassLoader ?: return
        hookLebaBanner(classLoader)
        hookSsoAdLoad(classLoader)
        hookProfileCardVasText(classLoader)
        hookYuanbaoAdEntry(classLoader)
    }

    /**
     * 屏蔽部分元宝入口广告：聊天消息长按菜单里的「元宝」入口点进去就是广告。
     *
     * - isEntryEnabled(AIOMsgItem) 是入口是否显示的唯一开关，恒返回 false，入口直接不出现；
     * - onMenuClick(Context, AIOMsgItem) 是点击入口的跳转，一并吞掉防止别的路径唤起；
     * - getMenuTitle / getMenuSubTitle / getMenuIconRes / getMenuItemId 置空兜底，
     *   避免某些页面不判 isEntryEnabled 直接按文案/图标画入口。
     */
    private fun hookYuanbaoAdEntry(classLoader: ClassLoader) {
        try {
            val clazz = Class.forName(YUANBAO_ENTRY_IMPL, false, classLoader)

            clazz.declaredMethods.firstOrNull {
                it.name == "isEntryEnabled" && it.returnType == Boolean::class.javaPrimitiveType
            }?.let { method ->
                method.hookBefore { param ->
                    if (!isEnabled()) return@hookBefore
                    param.result = false
                }
            }

            clazz.declaredMethods.firstOrNull {
                it.name == "onMenuClick" && it.returnType == Void.TYPE
            }?.let { method ->
                method.hookBefore { param ->
                    if (!isEnabled()) return@hookBefore
                    param.result = null
                }
            }

            for (name in arrayOf("getMenuTitle", "getMenuSubTitle")) {
                clazz.declaredMethods.firstOrNull {
                    it.name == name && it.returnType == String::class.java
                }?.let { method ->
                    method.hookBefore { param ->
                        if (!isEnabled()) return@hookBefore
                        param.result = ""
                    }
                }
            }

            for (name in arrayOf("getMenuIconRes", "getMenuItemId")) {
                clazz.declaredMethods.firstOrNull {
                    it.name == name && it.returnType == Int::class.javaPrimitiveType
                }?.let { method ->
                    method.hookBefore { param ->
                        if (!isEnabled()) return@hookBefore
                        param.result = 0
                    }
                }
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookYuanbaoAdEntry error: ${e.message}")
        }
    }

    /** 主界面顶部横幅：数据为空时会走隐藏分支，安全不崩 */
    private fun hookLebaBanner(classLoader: ClassLoader) {
        try {
            val clazz = Class.forName(LABA_BANNER_VIEW, false, classLoader)
            val method = XposedHelpers.findMethodExact(clazz, "setData", List::class.java)
            method.hookReplace { param ->
                if (!isEnabled()) return@hookReplace param.invokeOriginal()
                // 传入空列表 -> setData 内部走隐藏分支
                param.args[0] = ArrayList<Any>()
                param.invokeOriginal()
            }
            // LogUtils.i(TAG, "已 hook 主界面顶部横幅: $LABA_BANNER_VIEW")
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookLebaBanner error: ${e.message}")
        }
    }

    /**
     * SSO 广告加载出口（cmd=QqAd.getAd）：
     * hook SSOLoadAdServlet.onReceive，强制把 FromServiceMsg 置为失败(resultCode!=0)，
     * 使其走 onReceive 的失败分支 notifyObserver(false)，广告数据不再解析/下发，
     * 从而在数据源头拦截所有经 SSO 拉取的广告。方法名混淆，按方法名+参数个数匹配。
     */
    private fun hookSsoAdLoad(classLoader: ClassLoader) {
        try {
            val clazz = Class.forName(SSO_LOAD_AD_SERVLET, false, classLoader)
            val method = clazz.declaredMethods
                .filter { it.name == "onReceive" && it.parameterTypes.size == 2 }
                .firstOrNull()
                ?: return
            method.hookBefore { param ->
                if (!isEnabled()) return@hookBefore
                val from = param.args?.getOrNull(1) ?: return@hookBefore
                try {
                    // 成功码为 0，置为 1 -> isSuccess()=false -> onReceive 走失败分支
                    XposedHelpers.callMethod(from, "setResultCode", 1)
                } catch (_: Throwable) {
                }
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookSsoAdLoad error: ${e.message}")
        }
    }

    /**
     * 资料卡顶部挂件文案（截图里那句「今天领了吗？/小游戏红包别错过」）。
     *
     * VasCustomBgLayout.updateTextAround 会调用私有方法 getUserSlogan()/getUserLabel()
     * 取文字，再交给 SurroundContentView 渲成位图贴到 VAS 环绕挂件上。
     * 这里把命中广告词的返回值置空 —— SurroundContentView 对空串会直接 setVisibility(8)，
     * 文字消失且不留空白行；挂件图片本身不在这两个方法里，仍会保留。
     */
    private fun hookProfileCardVasText(classLoader: ClassLoader) {
        try {
            val clazz = Class.forName(VAS_CUSTOM_BG_LAYOUT, false, classLoader)
            for (name in arrayOf("getUserSlogan", "getUserLabel")) {
                // 两个都是 private 无参、返回 String，按名字+签名匹配，避开重载
                val method = clazz.declaredMethods.firstOrNull {
                    it.name == name && it.parameterTypes.isEmpty() &&
                        it.returnType == String::class.java
                } ?: continue
                method.isAccessible = true
                method.hookAfter { param ->
                    if (!isEnabled()) return@hookAfter
                    val result = param.result as? String ?: return@hookAfter
                    if (result.isNotEmpty() && VAS_AD_WORDS.any { result.contains(it) }) {
                        param.result = ""
                    }
                }
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookProfileCardVasText error: ${e.message}")
        }
    }
}