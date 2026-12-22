package me.lengyu.qedge.hook.item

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
 * @Description 清除收藏数据的安全打击标记。
 *
 * 「该收藏暂不支持预览」只在 FavoriteData.mSecurityBeat == 1 时弹出：
 * - com.qqfav.widget.QfavBaseTabView$d.onClick（图片页签点图）
 * - com.qqfav.activity.RichMediaDetailActivity$JavascriptInterface.openImage（详情网页点图）
 * 同一标记还会拦截受限收藏的分享和发送。
 *
 * mSecurityBeat 由服务端下发并持久化在收藏数据库里。这里只做本地改写：
 * 实体读出（postRead）和新建（构造方法）时把标记清零，不碰服务端。
 * 类在 QQ 里属于基础包，TIM 里属于收藏插件，按类名定位，插件晚加载时经 ClassLoader 桥接补挂。
 */
@HookItemAnnotation(
    value = "解除QQ收藏预览/分享拦截",
    category = "item",
    tag = "解除QQ收藏预览/分享拦截",
    desc = "清除收藏的安全打击标记，受限收藏不再提示「该收藏暂不支持预览」，可正常预览、分享和发送",
    process = "All"
)
object FavUnlockPreview : BaseSwitchHookItem() {

    private const val TAG = "FavUnlockPreview"
    private const val KEY_ENABLE = "fav_unlock_preview"

    private const val FAVORITE_DATA = "com.qqfav.data.FavoriteData"
    private const val FAVORITE_SERVICE = "com.qqfav.FavoriteService"
    private const val SECURITY_FIELD = "mSecurityBeat"

    /** 已挂过 Hook 的插件 ClassLoader → 类名集合，避免重复 Hook */
    private val installedClasses = java.util.WeakHashMap<ClassLoader, MutableSet<String>>()

    /** 已经从该 ClassLoader 主动拉起过目标类 */
    private val preparedLoaders: MutableSet<ClassLoader> =
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<ClassLoader, Boolean>())

    fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ || HostInfo.isTIM

    override fun onHook() {
        // QQ：收藏类在基础包里，直接用宿主 ClassLoader 找。
        // TIM：收藏是插件，类可能晚一点才可见，先试宿主，再等 ClassLoader 桥接。
        var installed = 0
        for (name in arrayOf(FAVORITE_DATA, FAVORITE_SERVICE)) {
            val clazz = ReflectUtils.findClassIfExists(name)
                ?: runCatching {
                    Class.forName(name, false, FavUnlockPreview::class.java.classLoader)
                }.getOrNull()
            if (clazz != null) {
                installFor(clazz)
                installed++
            }
        }
        if (installed < 2 || HostInfo.isTIM) {
            hookPluginClassLoader()
        }
    }

    /** TIM 的收藏插件按需加载，在 ClassLoader.loadClass 命中目标类时补挂 Hook */
    private fun hookPluginClassLoader() {
        runCatching {
            val loadClass = ClassLoader::class.java.getDeclaredMethod(
                "loadClass",
                String::class.java,
                Boolean::class.javaPrimitiveType
            )
            loadClass.hookAfter { param ->
                val name = param.args.getOrNull(0) as? String ?: return@hookAfter
                if (!name.startsWith("com.qqfav.")) return@hookAfter
                val clazz = param.result as? Class<*> ?: return@hookAfter
                if (clazz.name != name) return@hookAfter
                val loader = clazz.classLoader ?: return@hookAfter
                installFor(clazz)
                // 插件类可能是提前预加载的，这里主动把目标类从同一个 loader 拉起来补挂
                ensurePluginClassesLoaded(loader)
            }
        }.onFailure { LogUtils.e(TAG, "插件类加载桥接失败: $it") }
    }

    /** 主动从插件 ClassLoader 加载目标类，触发 loadClass 桥接完成挂载 */
    private fun ensurePluginClassesLoaded(loader: ClassLoader) {
        if (!preparedLoaders.add(loader)) return
        for (name in arrayOf(FAVORITE_DATA, FAVORITE_SERVICE)) {
            runCatching { Class.forName(name, false, loader) }.getOrNull()?.let(::installFor)
        }
    }

    private fun installFor(clazz: Class<*>) {
        val name = clazz.name
        if (name != FAVORITE_DATA && name != FAVORITE_SERVICE) return
        val loader = clazz.classLoader ?: return
        val installed = installedClasses.getOrPut(loader) { HashSet() }
        if (!installed.add(name)) return
        when (name) {
            FAVORITE_DATA -> hookFavoriteData(clazz)
            FAVORITE_SERVICE -> hookFavoriteService(clazz)
        }
    }

    /** postRead：实体从数据库读出后的回调；构造方法：新拉取/刷新产生的实例 */
    private fun hookFavoriteData(clazz: Class<*>) {
        clazz.declaredMethods
            .filter { it.name == "postRead" || it.name == "<init>" }
            .forEach { method ->
                method.hookAfter { param ->
                    if (!isEnabled()) return@hookAfter
                    clearSecurityBeat(param.thisObject)
                }
            }
    }

    /**
     * 兜底：收藏服务取单条的入口。QQ 9.3.90 叫 V(JZ)，TIM 收藏插件里叫 f0(JZ)，
     * 按「返回 FavoriteData、参数 long + boolean」定位，不写死混淆后的方法名。
     */
    private fun hookFavoriteService(clazz: Class<*>) {
        val method = clazz.declaredMethods.firstOrNull { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.returnType.name == FAVORITE_DATA &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == Long::class.javaPrimitiveType &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType
        }
        if (method == null) {
            LogUtils.e(TAG, "收藏服务取单条方法未找到")
            return
        }
        method.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            clearSecurityBeat(param.result)
        }
    }

    /** 只本地清零字段，不碰服务端 */
    private fun clearSecurityBeat(data: Any?) {
        if (data == null) return
        runCatching {
            val field = data.javaClass.getField(SECURITY_FIELD)
            if (field.getLong(data) != 0L) {
                field.setLong(data, 0L)
            }
        }
    }
}
