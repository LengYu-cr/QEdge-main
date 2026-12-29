package me.lengyu.qedge.hook.entry

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.view.View
import me.lengyu.qedge.R
import me.lengyu.qedge.activity.SettingActivity
import me.lengyu.qedge.hook.HeartbeatManager
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseApiHookItem
import me.lengyu.qedge.hook.base.Listener
import me.lengyu.qedge.lifecycle.Parasitics
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts

/**
 * @Author 冷雨
 * @Description 在QQ“我的”页菜单里插入 QEdge 模块入口
 */
@HookItemAnnotation(
    category = "entry",
    process = "Main",
    value = "我的页QEdge入口",
    desc = "在QQ“我的”页菜单顶部添加 QEdge 入口，点击进入模块设置"
)
object QQSettingMeEntry : BaseApiHookItem<Listener>() {

    private const val TAG = "QQSettingMeEntry"

    private const val SETTING_ME_MENU_PART = "com.tencent.mobileqq.parts.QQSettingMeMenuPanelPartV3"
    private const val SETTING_ME_CONFIG_BEAN = "com.tencent.mobileqq.activity.qqsettingme.config.QQSettingMeMenuConfigBeanV3"
    private const val SETTING_ME_BIZ_BEAN = "com.tencent.mobileqq.activity.qqsettingme.config.QQSettingMeBizBean"

    /** 自定义入口 id，点击时用它区分 */
    private const val ENTRY_ID = "qedge_module_entry"
    private const val ENTRY_TITLE = "QEdge"
    private const val ENTRY_SUBTITLE = "模块设置"
    private const val ENTRY_ORDER = 999

    /** 设置页里“隐藏我的页QEdge入口”开关的 key */
    const val KEY_HIDE_ENTRY = "hide_setting_me_entry"

    override fun loadHook() {
        if (!HostInfo.isQQ) return
        val classLoader = ReflectUtils.hostClassLoader ?: return
        try {
            val partClass = Class.forName(SETTING_ME_MENU_PART, false, classLoader)
            val configClass = Class.forName(SETTING_ME_CONFIG_BEAN, false, classLoader)
            val bizClass = Class.forName(SETTING_ME_BIZ_BEAN, false, classLoader)
            val bizArrayClass = java.lang.reflect.Array.newInstance(bizClass, 0).javaClass

            // 行图标是模块资源 id，绑定前必须把模块 APK 的资源挂到当前 Activity 上
            runCatching {
                partClass.getDeclaredMethod("onInitView", View::class.java)
            }.getOrNull()?.let { method ->
                method.isAccessible = true
                method.hookBefore { param ->
                    injectResources((param.args.getOrNull(0) as? View)?.context)
                }
            }

            // 服务端配置存在时，菜单由 na(List) 重建，这里往入参里塞入自定义 Bean
            partClass.declaredMethods.firstOrNull {
                it.parameterTypes.size == 1 &&
                    List::class.java.isAssignableFrom(it.parameterTypes[0]) &&
                    ArrayList::class.java.isAssignableFrom(it.returnType)
            }?.let { method ->
                method.isAccessible = true
                method.hookBefore { param ->
                    if (isEntryHidden()) return@hookBefore
                    val groups = param.args.getOrNull(0) as? List<*> ?: return@hookBefore
                    if (containsEntry(groups)) return@hookBefore
                    injectResources(contextOf(param.thisObject))
                    val bean = createEntryBean(bizClass)
                    param.args[0] = listOf(listOf(bean)) + groups
                }
            }

            // 没有服务端配置时走 QQSettingMeMenuConfigBeanV3.a() 的默认数组
            configClass.declaredMethods.firstOrNull {
                it.parameterTypes.isEmpty() &&
                    it.returnType.isArray &&
                    it.returnType.componentType == bizArrayClass
            }?.let { method ->
                method.isAccessible = true
                method.hookAfter { param ->
                    if (isEntryHidden()) return@hookAfter
                    val groups = param.result as? Array<*> ?: return@hookAfter
                    if (containsEntry(groups)) return@hookAfter
                    injectResources(HostInfo.getContext())
                    val bean = createEntryBean(bizClass)
                    val ourGroup = java.lang.reflect.Array.newInstance(bizClass, 1)
                    java.lang.reflect.Array.set(ourGroup, 0, bean)
                    val outer = java.lang.reflect.Array.newInstance(bizArrayClass, groups.size + 1)
                    java.lang.reflect.Array.set(outer, 0, ourGroup)
                    groups.forEachIndexed { index, group ->
                        java.lang.reflect.Array.set(outer, index + 1, group)
                    }
                    param.result = outer
                }
            }

            // 行点击统一回调 section.a.C(View, pluginID)，命中自定义 id 后自己拉起模块页面
            partClass.declaredMethods.firstOrNull {
                it.parameterTypes.size == 2 &&
                    it.parameterTypes[0] == View::class.java &&
                    it.parameterTypes[1] == String::class.java &&
                    it.returnType == Void.TYPE
            }?.let { method ->
                method.isAccessible = true
                method.hookBefore { param ->
                    if (!isEntryHidden() && param.args.getOrNull(1) == ENTRY_ID) {
                        launch((param.args.getOrNull(0) as? View)?.context)
                        param.result = null
                    }
                }
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "loadHook error: ${e.message}")
        }
    }

    private fun isEntryHidden(): Boolean = ModuleConfig.getBoolean(KEY_HIDE_ENTRY, false)

    private fun createEntryBean(bizClass: Class<*>): Any {
        // 按构造器形状定位“带 int 图标”的 Bean 构造器，并从参数类型反推内部 Title/Action 类，
        // 不硬编码 $a/$b/ActionType 这类混淆名：
        // (String id, int order, Title, int icon, Action, String, String, boolean x6)
        val beanConstructor = bizClass.declaredConstructors.firstOrNull { cons ->
            val p = cons.parameterTypes
            p.size == 13 &&
                p[0] == String::class.java &&
                p[1] == Integer.TYPE &&
                p[2].hasStringPairConstructor() &&
                p[3] == Integer.TYPE &&
                p[4].hasEnumStringConstructor() &&
                p[5] == String::class.java &&
                p[6] == String::class.java &&
                (7..12).all { p[it] == java.lang.Boolean.TYPE }
        } ?: throw NoSuchMethodException("QQSettingMeBizBean icon constructor")

        val titleClass = beanConstructor.parameterTypes[2]
        val actionClass = beanConstructor.parameterTypes[4]

        val titleConstructor = titleClass.declaredConstructors.firstOrNull {
            it.parameterTypes.size == 2 &&
                it.parameterTypes[0] == String::class.java &&
                it.parameterTypes[1] == String::class.java
        } ?: throw NoSuchMethodException("QQSettingMeBizBean title constructor")
        titleConstructor.isAccessible = true
        val title = titleConstructor.newInstance(ENTRY_TITLE, ENTRY_SUBTITLE)

        val actionConstructor = actionClass.declaredConstructors.firstOrNull {
            it.parameterTypes.size == 2 &&
                it.parameterTypes[0].isEnum &&
                it.parameterTypes[1] == String::class.java
        } ?: throw NoSuchMethodException("QQSettingMeBizBean action constructor")
        val actionTypeClass = actionConstructor.parameterTypes[0]
        val actionTypes = actionTypeClass.enumConstants
        val defaultActionType = actionTypes?.firstOrNull {
            (it as? Enum<*>)?.name == "DEFAULT"
        } ?: actionTypes?.firstOrNull()
            ?: throw NoSuchMethodException("QQSettingMeBizBean ActionType")
        actionConstructor.isAccessible = true
        val action = actionConstructor.newInstance(defaultActionType, "")

        beanConstructor.isAccessible = true
        val bean = beanConstructor.newInstance(
            ENTRY_ID,
            ENTRY_ORDER,
            title,
            R.mipmap.ic_launcher,
            action,
            "",
            "",
            true, true, true, true, true, true
        )
        // 关闭 needIconColorFilter：否则 QQ 会用主题色给图标套 ColorFilter，彩色图标会变成黑色
        for (field in bizClass.declaredFields) {
            if (field.type == Boolean::class.javaObjectType) {
                field.isAccessible = true
                field.set(bean, false)
            }
        }
        return bean
    }

    private fun Class<*>.hasStringPairConstructor(): Boolean = declaredConstructors.any {
        it.parameterTypes.size == 2 &&
            it.parameterTypes[0] == String::class.java &&
            it.parameterTypes[1] == String::class.java
    }

    private fun Class<*>.hasEnumStringConstructor(): Boolean = declaredConstructors.any {
        it.parameterTypes.size == 2 &&
            it.parameterTypes[0].isEnum &&
            it.parameterTypes[1] == String::class.java
    }

    private fun containsEntry(value: Any?): Boolean = when (value) {
        is Array<*> -> value.any { containsEntry(it) }
        is List<*> -> value.any { containsEntry(it) }
        else -> isEntryBean(value)
    }

    private fun isEntryBean(bean: Any?): Boolean {
        if (bean == null) return false
        for (field in bean.javaClass.declaredFields) {
            if (field.type != String::class.java) continue
            try {
                field.isAccessible = true
                if (field.get(bean) == ENTRY_ID) return true
            } catch (_: Throwable) {
            }
        }
        return false
    }

    private fun contextOf(owner: Any?): Context? {
        if (owner != null) {
            runCatching {
                owner.javaClass.methods.firstOrNull {
                    it.name == "getContext" && it.parameterCount == 0
                }?.invoke(owner) as? Context
            }.getOrNull()?.let { return it }
        }
        return HostInfo.getContext()
    }

    private fun injectResources(context: Context?) {
        if (context == null) return
        runCatching {
            Parasitics.ensureInitialized(context)
            Parasitics.injectModuleResources(context.resources)
        }.onFailure {
            LogUtils.e(TAG, "inject module resources failed: ${it.message}")
        }
    }

    private fun launch(context: Context?) {
        if (HeartbeatManager.isBanned()) {
            Toasts.toast(HeartbeatManager.getBannedMessage())
            return
        }
        val activity = context as? Activity ?: HostInfo.getContext() as? Activity ?: return
        runCatching {
            Parasitics.ensureInitialized(activity)
            Parasitics.injectModuleResources(activity.resources)
            val intent = Intent(activity, SettingActivity::class.java)
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            intent.addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
            activity.startActivity(intent)
        }.onFailure {
            LogUtils.e(TAG, "launch error: ${it.message}")
        }
    }
}
