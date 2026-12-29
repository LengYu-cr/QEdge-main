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
 * @Description 精简「我的」页（抽屉页）：按业务 id 移除不需要的入口，默认移除免流量推广入口
 */
@HookItemAnnotation(
    value = "精简我的页",
    category = "item",
    tag = "界面",
    desc = "移除QQ「我的」页中不需要的入口，可在设置里勾选要移除的项目"
)
object SimplifyDrawer : BaseSwitchHookItem() {

    private const val TAG = "SimplifyDrawer"
    const val KEY_ENABLE = "simplify_drawer"
    const val KEY_REMOVE_IDS = "simplify_drawer_remove_ids"
    const val DEFAULT_REMOVE_IDS = ""

    private const val SETTING_ME_CONFIG_BEAN = "com.tencent.mobileqq.activity.qqsettingme.config.QQSettingMeMenuConfigBeanV3"
    private const val SETTING_ME_BIZ_BEAN = "com.tencent.mobileqq.activity.qqsettingme.config.QQSettingMeBizBean"
    private const val SETTING_ME_MENU_PART = "com.tencent.mobileqq.parts.QQSettingMeMenuPanelPartV3"

    private val ID_REGEX = Regex("^[a-z][a-z0-9_]{2,}$")

    private fun effectiveRemoveIds(): Set<String> = getRemoveIds()

    private fun isEnabled() = HostInfo.isQQ && ModuleConfig.getBoolean(KEY_ENABLE, false)

    /** 当前配置中要移除的业务 id 集合 */
    fun getRemoveIds(): Set<String> {
        val raw = ModuleConfig.getString(KEY_REMOVE_IDS, DEFAULT_REMOVE_IDS)
        return raw.split(",").map { it.trim() }.filter { it.isNotEmpty() }.toSet()
    }

    fun putRemoveIds(ids: Set<String>) {
        ModuleConfig.putString(KEY_REMOVE_IDS, ids.joinToString(","))
    }

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun onHook() {
        val classLoader = ReflectUtils.hostClassLoader ?: return
        hookSettingMeConfig(classLoader)
        hookSettingMeMenuList(classLoader)
    }

    /**
     * QQSettingMeMenuConfigBeanV3.a() 返回二维 BizBean 数组，是「我的」页菜单的默认配置。
     * 过滤掉业务 id 在移除集合里的 Bean，整组只剩被移除项时丢弃该组。
     */
    private fun hookSettingMeConfig(classLoader: ClassLoader) {
        try {
            val configClass = Class.forName(SETTING_ME_CONFIG_BEAN, false, classLoader)
            val bizClass = Class.forName(SETTING_ME_BIZ_BEAN, false, classLoader)
            val bizArrayClass = java.lang.reflect.Array.newInstance(bizClass, 0).javaClass
            val method = configClass.declaredMethods.firstOrNull {
                it.parameterTypes.isEmpty() &&
                    it.returnType.isArray &&
                    it.returnType.componentType == bizArrayClass
            } ?: return
            method.isAccessible = true
            method.hookAfter { param ->
                if (!isEnabled()) return@hookAfter
                val ids = effectiveRemoveIds()
                if (ids.isEmpty()) return@hookAfter
                val groups = param.result as? Array<*> ?: return@hookAfter
                val outer = java.lang.reflect.Array.newInstance(bizArrayClass, groups.size)
                groups.forEachIndexed { groupIndex, rawGroup ->
                    val group = rawGroup as? Array<*> ?: return@forEachIndexed
                    if (group.none { it != null && isRemovedBean(it, ids) }) {
                        java.lang.reflect.Array.set(outer, groupIndex, group)
                        return@forEachIndexed
                    }
                    val kept = group.filter { it == null || !isRemovedBean(it, ids) }
                    val newGroup = java.lang.reflect.Array.newInstance(bizClass, kept.size)
                    kept.forEachIndexed { index, bean ->
                        java.lang.reflect.Array.set(newGroup, index, bean)
                    }
                    java.lang.reflect.Array.set(outer, groupIndex, newGroup)
                }
                param.result = outer
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookSettingMeConfig error: ${e.message}")
        }
    }

    /**
     * onInitView 存在服务端/本地配置时会用另一份 List 重新构建整张菜单，
     * 默认数组被整体替换，这里再过滤一次入参 List。
     */
    private fun hookSettingMeMenuList(classLoader: ClassLoader) {
        try {
            val partClass = Class.forName(SETTING_ME_MENU_PART, false, classLoader)
            val method = partClass.declaredMethods.firstOrNull {
                it.parameterTypes.size == 1 &&
                    List::class.java.isAssignableFrom(it.parameterTypes[0]) &&
                    ArrayList::class.java.isAssignableFrom(it.returnType)
            } ?: return
            method.isAccessible = true
            method.hookBefore { param ->
                if (!isEnabled()) return@hookBefore
                val ids = effectiveRemoveIds()
                if (ids.isEmpty()) return@hookBefore
                val groups = param.args.getOrNull(0) as? List<*> ?: return@hookBefore
                var changed = false
                val filtered = groups.mapNotNull { group ->
                    val beans = group as? List<*> ?: return@mapNotNull group
                    if (beans.none { it != null && isRemovedBean(it, ids) }) return@mapNotNull group
                    changed = true
                    val kept = beans.filter { it == null || !isRemovedBean(it, ids) }
                    kept.takeIf { it.isNotEmpty() }
                }
                if (changed) param.args[0] = filtered
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "hookSettingMeMenuList error: ${e.message}")
        }
    }

    /** Bean 的第一个 String 字段是业务 id（d_xxx） */
    private fun beanId(bean: Any): String? {
        for (field in bean.javaClass.declaredFields) {
            if (field.type != String::class.java) continue
            try {
                field.isAccessible = true
                val value = field.get(bean) as? String ?: continue
                if (value.startsWith("d_") && ID_REGEX.matches(value)) return value
            } catch (_: Throwable) {
            }
        }
        return null
    }

    private fun isRemovedBean(bean: Any, ids: Set<String>): Boolean {
        for (field in bean.javaClass.declaredFields) {
            if (field.type != String::class.java) continue
            try {
                field.isAccessible = true
                val value = field.get(bean) as? String ?: continue
                if (ids.contains(value)) return true
            } catch (_: Throwable) {
            }
        }
        return false
    }

    /** QQ「我的」页菜单内置项目（取自 QQSettingMeMenuConfigBeanV3），作为枚举失败时的兜底 */
    private val KNOWN_ITEMS = linkedMapOf(
        "d_album" to "相册",
        "d_favorite" to "收藏",
        "d_document" to "文件",
        "d_qqwallet" to "钱包",
        "d_vip_identity" to "会员中心",
        "d_decoration" to "个性装扮",
        "d_zplan" to "超级QQ秀",
        "d_my_game" to "我的游戏",
        "d_smallworld" to "我的小世界",
        "d_financial" to "小金库",
        "d_intimate_space" to "亲密空间",
        "d_vip_card" to "免流量",
        "d_video" to "我的视频"
    )

    /**
     * 可选项目列表（id -> 显示名）：运行时从 QQ 菜单配置实例枚举，取不到标题时用内置名称兜底。
     */
    fun candidateItems(): List<Pair<String, String>> {
        val result = LinkedHashMap<String, String>()
        try {
            val classLoader = ReflectUtils.hostClassLoader
            if (classLoader != null) {
                val configClass = Class.forName(SETTING_ME_CONFIG_BEAN, false, classLoader)
                val ctor = configClass.declaredConstructors.firstOrNull {
                    it.parameterTypes.size == 1 && it.parameterTypes[0] == Boolean::class.javaPrimitiveType
                }
                val instance = ctor?.let {
                    it.isAccessible = true
                    it.newInstance(false)
                }
                if (instance != null) {
                    // 直接读实例里的 HashMap<String, BizBean>，不走 a()，避免被本 hook 过滤掉已移除项
                    for (field in configClass.declaredFields) {
                        if (!Map::class.java.isAssignableFrom(field.type)) continue
                        field.isAccessible = true
                        val map = field.get(instance) as? Map<*, *> ?: continue
                        for (bean in map.values) {
                            if (bean == null) continue
                            val id = beanId(bean) ?: continue
                            val label = beanTitle(bean) ?: KNOWN_ITEMS[id] ?: id
                            result[id] = label
                        }
                    }
                }
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "candidateItems error: ${e.message}")
        }
        if (result.isEmpty()) {
            result.putAll(KNOWN_ITEMS)
            return result.map { it.key to it.value }
        }
        for ((id, label) in KNOWN_ITEMS) {
            if (!result.containsKey(id)) result[id] = label
        }
        return result.map { it.key to it.value }
    }

    /** 标题藏在 Bean 的嵌套标题对象（QQSettingMeBizBean.b）里，取其中含中文的 String 字段 */
    private fun beanTitle(bean: Any): String? {
        for (field in bean.javaClass.declaredFields) {
            if (field.type == String::class.java || field.type.isPrimitive) continue
            try {
                field.isAccessible = true
                val nested = field.get(bean) ?: continue
                for (sub in nested.javaClass.declaredFields) {
                    if (sub.type != String::class.java) continue
                    sub.isAccessible = true
                    val value = sub.get(nested) as? String ?: continue
                    if (value.isNotEmpty() && value.any { it.code > 0x2E80 }) return value
                }
            } catch (_: Throwable) {
            }
        }
        for (field in bean.javaClass.declaredFields) {
            if (field.type != String::class.java) continue
            try {
                field.isAccessible = true
                val value = field.get(bean) as? String ?: continue
                if (value.isNotEmpty() && value.any { it.code > 0x2E80 }) return value
            } catch (_: Throwable) {
            }
        }
        return null
    }
}
