package me.lengyu.qedge.hook.item.purify

import android.view.View
import android.widget.TextView
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.dexkit.DexKitTask
import org.luckypray.dexkit.query.FindClass
import org.luckypray.dexkit.query.base.BaseFinder

/**
 * @Author 冷雨
 * @Description 屏蔽消息尾巴上的 AI 表情 / 超级表情标签（EmoticonTailHolder）。
 *
 * AI 表情、超级表情、Z-plan 表情发送后，气泡旁边会多一条可点击的尾标（如「AI 生成」），
 * 点它还会打开对应的表情面板。这里按 DexKit 找到这个尾标 Holder：
 * - 绑定数据后，只要尾标文字有内容就隐藏整条尾标；
 * - 点击尾标直接拦掉，不再打开表情面板。
 *
 * 不硬编码混淆类名/方法名/资源 id：Holder 类用类里的日志字符串定位，
 * 绑定方法和点击方法都按签名（参数类型/名字）在类里匹配。
 */
@HookItemAnnotation(
    value = "屏蔽AI/超级表情尾标",
    category = "item",
    tag = "屏蔽AI/超级表情尾标",
    desc = "聊天页不再显示 AI 表情、超级表情的尾标，点击也不会打开表情面板",
    process = "Main"
)
object HideEmoticonTail : BaseSwitchHookItem(), DexKitTask {

    private const val TAG = "HideEmoticonTail"
    private const val KEY_ENABLE = "hide_emoticon_tail"
    private const val KEY_HOLDER = "emoticon_tail_holder"

    /** 尾标 Holder 所在包（包名未混淆） */
    private const val TAIL_PACKAGE = "com.tencent.mobileqq.aio.msglist.holder.component.msgtail"

    /** 「原生表情包下载」的开关键：两者同开时尾标会在绑定中反复改可见性，这里让它优先 */
    private const val KEY_NATIVE_EMOTION_DOWNLOAD = "native_emotion_download"

    private fun isEnabled() =
        ModuleConfig.getBoolean(KEY_ENABLE, false) && !ModuleConfig.getBoolean(KEY_NATIVE_EMOTION_DOWNLOAD, false)

    override fun isApplicable(): Boolean = HostInfo.isQQ

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun getQueryMap(): Map<String, BaseFinder> = mapOf(
        KEY_HOLDER to FindClass().apply {
            searchPackages(TAIL_PACKAGE)
            matcher {
                usingStrings(
                    "TailItemHolder-EmoticonTailHolder",
                    "onClick zplan"
                )
            }
        }
    )

    override fun onHook() {
        val holder = try {
            requireClass(KEY_HOLDER)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "DexKit resolve holder error: ${e.message}")
            return
        }
        hookBind(holder)
        hookClick(holder)
    }

    /**
     * 绑定数据：AI 表情 / 超级表情 / Z-plan 的尾标都是在这里设置文字，
     * 有文字就隐藏整条尾标（置 GONE，不占位置）；复用到普通消息时恢复。
     */
    private fun hookBind(holder: Class<*>) {
        val bind = holder.declaredMethods.firstOrNull {
            !java.lang.reflect.Modifier.isStatic(it.modifiers) &&
                !it.isBridge && !it.isSynthetic &&
                it.returnType == Void.TYPE &&
                it.parameterTypes.size == 1 &&
                it.parameterTypes[0].name.startsWith(TAIL_PACKAGE)
        } ?: run {
            LogUtils.e(TAG, "bind method not found")
            return
        }
        bind.hookAfter { param ->
            if (!isEnabled()) return@hookAfter
            val self = param.thisObject ?: return@hookAfter
            val text = runCatching { textViewOf(self)?.text?.toString() }.getOrNull()
            val itemView = runCatching { itemViewOf(self) }.getOrNull() ?: return@hookAfter
            itemView.visibility = if (text.isNullOrEmpty()) View.VISIBLE else View.GONE
        }
    }

    /** 点击尾标会打开 AI/超级表情面板，开启开关后一并拦掉 */
    private fun hookClick(holder: Class<*>) {
        holder.declaredMethods.filter {
            it.name == "onClick" &&
                it.parameterTypes.size == 1 &&
                it.parameterTypes[0] == View::class.java
        }.forEach { method ->
            method.hookBefore { param ->
                if (!isEnabled()) return@hookBefore
                param.result = null
            }
        }
    }

    /** Holder 里的尾标文字控件（不按字段名找，按类型）；按类缓存字段，避免每次绑定 getDeclaredFields */
    private fun textViewOf(holder: Any): TextView? = cachedField(holder.javaClass, TextView::class.java)?.let { field ->
        runCatching { field.get(holder) as? TextView }.getOrNull()
    }

    /** RecyclerView.ViewHolder.itemView（androidx 字段，未混淆）；按类缓存 */
    private fun itemViewOf(holder: Any): View? = cachedField(holder.javaClass, View::class.java, "itemView")?.let { field ->
        runCatching { field.get(holder) as? View }.getOrNull()
    }

    private val fieldCache = java.util.concurrent.ConcurrentHashMap<Pair<Class<*>, String>, Any>()
    private val FIELD_NOT_FOUND = Any()

    /** 在类层级里找第一个类型匹配（指定名字时同时按名匹配）的字段，结果按类缓存 */
    private fun cachedField(clazz: Class<*>, type: Class<*>, name: String? = null): java.lang.reflect.Field? {
        val key = clazz to (name ?: type.name)
        val cached = fieldCache[key]
        if (cached != null) return if (cached === FIELD_NOT_FOUND) null else cached as java.lang.reflect.Field
        var found: java.lang.reflect.Field? = null
        var current: Class<*>? = clazz
        while (current != null && found == null) {
            found = current.declaredFields.firstOrNull { f ->
                if (name == null) f.type == type else f.name == name && type.isAssignableFrom(f.type)
            }
            current = current.superclass
        }
        found?.isAccessible = true
        fieldCache.putIfAbsent(key, found ?: FIELD_NOT_FOUND)
        return found
    }
}
