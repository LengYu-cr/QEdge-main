package me.lengyu.qedge.hook.item

import android.app.Activity
import android.media.MediaScannerConnection
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.hook.hookAfter
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Modifier
import java.util.WeakHashMap
import kotlin.concurrent.thread

/**
 * @Author 冷雨
 * @Description 收藏语音长按导出。
 *
 * 收藏里的语音没有下载/分享链接，语音字节直接存在收藏实体的
 * CollectionContent.audio_content.data（protobuf bytes）里。
 * 这里在语音条上挂长按：取字节写入 QEdge/Ptts 统一目录，成功后 Toast 提示路径。
 *
 * 挂点只用稳定信息，不写死混淆后的名字：
 * - 列表页：com.qqfav.activity.BaseItemViewHolder 的绑定方法，按「返回 View、(View, FavoriteData) 入参」定位；
 * - 详情页：AudioDetailActivity 的 onCreate（框架生命周期，名字不会被混淆），
 *   之后在 decorView 里按类名找 PttAudioWaveView；
 * - 数据：FavoriteData.getCollectionContent()（未混淆）→ audio_content.data（protobuf 字段名）。
 * 语音控件与收藏数据都按类名/类型找，不依赖字段名。
 */
@HookItemAnnotation(
    value = "收藏语音长按导出",
    category = "item",
    tag = "收藏语音长按导出",
    desc = "在收藏列表或语音详情页长按语音条，自动把语音保存到 QEdge/Ptts 目录并提示保存路径",
    process = "All"
)
object FavAudioExport : BaseSwitchHookItem() {

    private const val TAG = "FavAudioExport"
    private const val KEY_ENABLE = "fav_audio_export"

    /** 收藏条目基类，列表里所有条目共用；绑定数据时能同时拿到条目视图和 FavoriteData */
    private const val BASE_ITEM_VIEW_HOLDER = "com.qqfav.activity.BaseItemViewHolder"
    /** 语音详情页 */
    private const val AUDIO_DETAIL_ACTIVITY = "com.qqfav.activity.AudioDetailActivity"
    private const val FAVORITE_DATA = "com.qqfav.data.FavoriteData"
    /** 语音波形控件，列表项与详情页共用；按类名匹配以兼容插件类加载器 */
    private const val PTT_WAVE_VIEW = "com.tencent.mobileqq.activity.aio.item.PttAudioWaveView"

    /** 已挂过 Hook 的 ClassLoader → 类名集合，避免重复 Hook */
    private val installedClasses = WeakHashMap<ClassLoader, MutableSet<String>>()

    /** 已经从该 ClassLoader 主动拉起过目标类 */
    private val preparedLoaders: MutableSet<ClassLoader> =
        java.util.Collections.newSetFromMap(WeakHashMap<ClassLoader, Boolean>())

    fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ || HostInfo.isTIM

    override fun onHook() {
        // QQ：收藏类在基础包里；TIM：收藏是插件，可能晚一点才可见，先试宿主再等 ClassLoader 桥接
        var installed = 0
        for (name in arrayOf(BASE_ITEM_VIEW_HOLDER, AUDIO_DETAIL_ACTIVITY)) {
            val clazz = ReflectUtils.findClassIfExists(name)
                ?: runCatching {
                    Class.forName(name, false, FavAudioExport::class.java.classLoader)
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

    /** TIM 的收藏插件按需加载，在 ClassLoader.loadClass 命中 com.qqfav 类时补挂 */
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
                ensurePluginClassesLoaded(loader)
            }
        }.onFailure { LogUtils.e(TAG, "插件类加载桥接失败: $it") }
    }

    private fun ensurePluginClassesLoaded(loader: ClassLoader) {
        if (!preparedLoaders.add(loader)) return
        for (name in arrayOf(BASE_ITEM_VIEW_HOLDER, AUDIO_DETAIL_ACTIVITY)) {
            runCatching { Class.forName(name, false, loader) }.getOrNull()?.let(::installFor)
        }
    }

    private fun installFor(clazz: Class<*>) {
        val name = clazz.name
        if (name != BASE_ITEM_VIEW_HOLDER && name != AUDIO_DETAIL_ACTIVITY) return
        val loader = clazz.classLoader ?: return
        val installed = installedClasses.getOrPut(loader) { HashSet() }
        if (!installed.add(name)) return
        when (name) {
            BASE_ITEM_VIEW_HOLDER -> hookItemBind(clazz)
            AUDIO_DETAIL_ACTIVITY -> hookDetailActivity(clazz)
        }
    }

    /**
     * 列表页：收藏条目绑定数据的方法，签名为 View (View, FavoriteData)。
     * 只有条目视图里存在语音波形控件时才挂长按，其它类型的收藏不受影响。
     */
    private fun hookItemBind(clazz: Class<*>) {
        val bind = clazz.declaredMethods.firstOrNull { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.returnType == View::class.java &&
                m.parameterTypes.size == 2 &&
                m.parameterTypes[0] == View::class.java &&
                m.parameterTypes[1].name == FAVORITE_DATA
        }
        if (bind == null) {
            LogUtils.e(TAG, "收藏条目绑定方法未找到")
            return
        }
        bind.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val holder = param.thisObject ?: return@hookAfter
            val boundData = param.args.getOrNull(1)
            val itemView = (param.result as? View) ?: (param.args.getOrNull(0) as? View) ?: return@hookAfter
            val wave = findWaveView(itemView) ?: return@hookAfter
            // 长按时再读一次实体，避免持有过期的绑定参数
            attach(wave) { findFavoriteData(holder) ?: boundData }
        }
    }

    /** 详情页：onCreate 后等一次布局，再在 decorView 里找语音波形控件 */
    private fun hookDetailActivity(clazz: Class<*>) {
        val onCreate = clazz.declaredMethods.firstOrNull { m ->
            m.name == "onCreate" &&
                m.parameterTypes.size == 1 &&
                m.parameterTypes[0] == Bundle::class.java
        }
        if (onCreate == null) {
            LogUtils.e(TAG, "语音详情页 onCreate 未找到")
            return
        }
        onCreate.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val activity = param.thisObject as? Activity ?: return@hookAfter
            val decor = activity.window?.decorView ?: return@hookAfter
            decor.post {
                if (!isEnabled()) return@post
                val wave = findWaveView(decor) ?: return@post
                // 详情页的实体可能晚于 onCreate 才从数据库回填，长按时再取
                attach(wave) { findFavoriteData(activity) }
            }
        }
    }

    /** 按类名在视图树里找语音波形控件（插件类加载器加载的类不能用 is 判断） */
    private fun findWaveView(root: View): View? {
        if (root.javaClass.name == PTT_WAVE_VIEW) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findWaveView(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    /** 沿继承链按类型找收藏实体，避开混淆后的字段名 */
    private fun findFavoriteData(target: Any): Any? {
        var clazz: Class<*>? = target.javaClass
        while (clazz != null && clazz != Any::class.java) {
            for (field in clazz.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                if (field.type.name != FAVORITE_DATA) continue
                val value = runCatching {
                    field.isAccessible = true
                    field.get(target)
                }.getOrNull()
                if (value != null) return value
            }
            clazz = clazz.superclass
        }
        return null
    }

    private fun attach(wave: View, resolve: () -> Any?) {
        wave.setOnLongClickListener {
            if (!isEnabled()) return@setOnLongClickListener false
            val data = resolve()
            if (data == null) {
                Toasts.toast("收藏数据还没加载完成，请稍后再试")
                return@setOnLongClickListener true
            }
            export(data)
            true
        }
    }

    private fun export(data: Any) {
        val bytes = readAudioBytes(data)
        if (bytes == null || bytes.isEmpty()) {
            Toasts.toast("语音内容为空，请先播放一次该语音再长按保存")
            return
        }
        thread {
            try {
                // 与 DownloadEmotion 共用统一目录：Android/media/宿主包名/QEdge/Ptts
                val dir = File(QQCurrentEnv.getMediaPath() + "QEdge", "Ptts").apply { if (!exists()) mkdirs() }
                val file = File(dir, "fav_${System.currentTimeMillis()}.amr")
                FileOutputStream(file).use {
                    it.write(bytes)
                    it.flush()
                }
                val activity = QQCurrentEnv.getActivity()
                if (activity != null) {
                    MediaScannerConnection.scanFile(activity, arrayOf(file.absolutePath), null, null)
                }
                Toasts.toast("已保存到${QQCurrentEnv.getMediaPath()}QEdge/Ptts/${file.name}")
            } catch (e: Throwable) {
                LogUtils.e(TAG, "导出失败: $e")
                Toasts.toast("导出失败: ${e.message}")
            }
        }
    }

    /** 收藏语音字节：FavoriteData.getCollectionContent() → audio_content.data（protobuf bytes） */
    private fun readAudioBytes(data: Any): ByteArray? = runCatching {
        val content = data.javaClass.getMethod("getCollectionContent").invoke(data)
            ?: return@runCatching null
        val audio = content.javaClass.getField("audio_content").get(content)
            ?: return@runCatching null
        val bytesField = audio.javaClass.getField("data").get(audio)
            ?: return@runCatching null
        val byteString = bytesField.javaClass.getMethod("get").invoke(bytesField)
            ?: return@runCatching null
        byteString.javaClass.getMethod("toByteArray").invoke(byteString) as? ByteArray
    }.getOrNull()
}
