package me.lengyu.qedge.hook.item

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import de.robv.android.xposed.XC_MethodHook
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.hook.hookAfter
import me.lengyu.qedge.utils.hook.hookReplace
import me.lengyu.qedge.utils.hook.invokeOriginal
import me.lengyu.qedge.utils.qq.MsgTool
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import java.io.File
import java.io.FileOutputStream
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * @Author 冷雨
 * @Description 收藏多选发送时接管语音。
 *
 * 收藏列表勾选语音后点发送，官方在 FavoritesListActivity 的批量发送方法里先做类型检查，
 * 语音命中「该类型暂不支持发送」的弹窗（QQCustomDialog），根本进不了发送流程。
 * 这里替换该批量发送方法：
 * - 勾选项里没有语音时原样交给官方；
 * - 有语音时把语音挑出来自己发（取收藏语音字节 → 落盘 → MsgTool 发 PTT），
 *   其余类型仍交官方处理（原来的弹框/发送逻辑不变）。
 *
 * 定位只用稳定信息，不写死混淆后的名字：
 * - 批量发送方法：FavoritesListActivity（稳定类名）里「单参 List、返回 void」的实例方法，且泛型是 Long；
 * - 收藏实体：FavoriteService 里「(long, boolean) → FavoriteData」的查询方法（方法名混淆，按签名找）；
 * - 语音字节：FavoriteData.getCollectionContent()（未混淆）→ audio_content.data（protobuf 字段名）；
 * - 目标会话：活动里类型为 SessionInfo 的字段（打开收藏页时宿主通过 intent 塞进来的会话），
 *   其 uin/uinType 字段名混淆，按「新构造对象里 uin 同时写在两个字符串字段、类型码是合法会话类型」识别。
 *
 * 收藏页跑在 :qqfav 子进程，那个进程没有 QQAppInterface，发消息必须交给主进程，
 * 所以语音文件落盘后通过模块私有广播转交，由主进程的接收器调用 MsgTool 发送。
 */
@HookItemAnnotation(
    value = "收藏语音多选发送",
    category = "item",
    tag = "收藏语音多选发送",
    desc = "收藏列表勾选语音后发送时，语音改由本模块取出音频直接发出，不再提示「该类型暂不支持发送」",
    process = "All"
)
object FavAudioSend : BaseSwitchHookItem() {

    private const val KEY_ENABLE = "fav_audio_send"

    /** 收藏列表页，类名未混淆 */
    private const val FAV_LIST_ACTIVITY = "com.qqfav.activity.FavoritesListActivity"

    /** 收藏实体、运行时接口与服务，类名未混淆（内部方法名被混淆，按签名定位） */
    private const val FAV_DATA = "com.qqfav.data.FavoriteData"
    private const val FAV_APP_INTERFACE = "com.qqfav.QfavAppInterface"
    private const val FAV_SERVICE = "com.qqfav.FavoriteService"

    /** 打开收藏页时宿主传进来的会话，字段名混淆但类型稳定 */
    private const val SESSION_INFO = "com.tencent.mobileqq.activity.aio.SessionInfo"

    /** 语音落盘目录，和收藏语音导出共用 QEdge 目录 */
    private const val PTT_DIR = "FavPtt"

    /** 跨进程把语音交给主进程发送（收藏页在 :qqfav 子进程里） */
    private const val ACTION_SEND_PTT = "me.lengyu.qedge.action.SEND_PTT"
    private const val EXTRA_UIN = "uin"
    private const val EXTRA_CHAT_TYPE = "chat_type"
    private const val EXTRA_PATH = "path"

    /** 纯数字的 uin：扣扣号与群号都是数字 */
    private val UIN_REGEX = Regex("^\\d{5,12}$")

    /**
     * 宿主的合法会话类型码（AIOContact 类型经 com.tencent.nt.adapter.session.c.c(I) 映射而来）。
     * 只认这些值：SessionInfo 里另一个整型字段的默认值就是 3999，用「非 0」判定会误判类型。
     */
    private val UIN_TYPES = setOf(0, 1, 1000, 1004, 1005, 1006, 1008, 1020, 1021, 1022, 1023, 3000, 10021)

    /** 已挂过 Hook 的类（不同 ClassLoader 的同名类要分开对待） */
    private val checkedClasses = ConcurrentHashMap.newKeySet<Class<*>>()

    @Volatile
    private var receiverRegistered = false

    /** 防止「自己调原方法」再次进入替换逻辑 */
    private val inOriginal = object : ThreadLocal<Boolean>() {
        override fun initialValue() = false
    }

    fun isEnabled() = ModuleConfig.getBoolean(KEY_ENABLE, false)

    override fun onInit(): Boolean = HostInfo.isQQ || HostInfo.isTIM

    override fun onHook() {
        registerSendReceiver()
        val clazz = ReflectUtils.findClassIfExists(FAV_LIST_ACTIVITY)
            ?: runCatching {
                Class.forName(FAV_LIST_ACTIVITY, false, FavAudioSend::class.java.classLoader)
            }.getOrNull()
        if (clazz != null) hookBatchSend(clazz)
        // 收藏页是按需打开的，模块 Hook 装好时活动类通常还没加载，靠类加载桥接补挂
        hookClassLoader()
    }

    /** 收藏列表页加载时补挂批量发送入口（挂上后立刻摘掉，避免长期拖慢类加载） */
    private fun hookClassLoader() {
        var unhook: XC_MethodHook.Unhook? = null
        runCatching {
            val loadClass = ClassLoader::class.java.getDeclaredMethod(
                "loadClass",
                String::class.java,
                Boolean::class.javaPrimitiveType
            )
            unhook = loadClass.hookAfter { param ->
                val name = param.args.getOrNull(0) as? String ?: return@hookAfter
                if (name != FAV_LIST_ACTIVITY) return@hookAfter
                val clazz = param.result as? Class<*> ?: return@hookAfter
                if (clazz.name != name) return@hookAfter
                hookBatchSend(clazz)
                runCatching { unhook?.unhook() }
            }
        }
    }

    /**
     * 批量发送入口：FavoritesListActivity 里唯一的「单参 List、返回 void」实例方法，
     * 参数泛型是 Long（勾选的收藏 id 列表）。方法名混淆，完全按结构定位。
     */
    private fun hookBatchSend(clazz: Class<*>) {
        if (!checkedClasses.add(clazz)) return
        val candidates = clazz.declaredMethods.filter { m ->
            !Modifier.isStatic(m.modifiers) &&
                m.returnType == Void.TYPE &&
                m.parameterCount == 1 &&
                List::class.java.isAssignableFrom(m.parameterTypes[0])
        }
        // 只认唯一的 Long 列表入口：同名结构还有可能是「删除选中」，挂错会误伤官方流程
        val longLists = candidates.filter(::takesLongList)
        val target = when {
            longLists.size == 1 -> longLists[0]
            candidates.size == 1 -> candidates[0]
            else -> null
        }
        if (target == null) return
        target.hookReplace { param -> handleBatchSend(param) }
    }

    private fun takesLongList(m: Method): Boolean {
        val generic = m.genericParameterTypes.getOrNull(0) as? java.lang.reflect.ParameterizedType ?: return false
        return (generic.actualTypeArguments.getOrNull(0) as? Class<*>)?.let {
            it == Long::class.javaObjectType || it == Long::class.javaPrimitiveType
        } == true
    }

    private fun handleBatchSend(param: XC_MethodHook.MethodHookParam): Any? {
        if (!isEnabled() || inOriginal.get() == true) return param.invokeOriginal()
        val checked = param.args.getOrNull(0) as? List<*> ?: return param.invokeOriginal()
        val activity = param.thisObject ?: return param.invokeOriginal()
        if (checked.isEmpty()) return param.invokeOriginal()

        val fav = resolveFavorites(activity) ?: return param.invokeOriginal()

        val voices = ArrayList<VoiceItem>()
        val rest = ArrayList<Any?>()
        for (item in checked) {
            val id = (item as? Number)?.toLong()
            if (id == null) {
                rest.add(item)
                continue
            }
            val bytes = fav.audioBytes(id)
            if (bytes == null || bytes.isEmpty()) rest.add(item) else voices.add(VoiceItem(id, bytes))
        }
        if (voices.isEmpty()) return param.invokeOriginal()

        // 非语音项继续走官方（该弹框就弹框、该发送就发送）
        if (rest.isNotEmpty()) {
            param.args[0] = rest
            try {
                inOriginal.set(true)
                param.invokeOriginal()
            } finally {
                inOriginal.set(false)
                param.args[0] = checked
            }
        }

        val session = resolveSession(activity)
        if (session == null) {
            Toasts.toast("收藏语音发送失败：取不到当前会话")
            return null
        }
        thread { sendVoices(session, voices) }
        return null
    }

    /** 收藏服务句柄：按 id 查 FavoriteData，再取语音字节 */
    private class Favorites(private val service: Any, private val findData: Method) {

        fun audioBytes(id: Long): ByteArray? {
            // 布尔参数决定是否带上内容，先按列表页的用法取，取不到再要一次带内容的
            for (withContent in booleanArrayOf(false, true)) {
                val data = runCatching { findData.invoke(service, id, withContent) }.getOrNull() ?: continue
                val bytes = readAudioBytes(data)
                if (bytes != null && bytes.isNotEmpty()) return bytes
            }
            return null
        }
    }

    private fun resolveFavorites(activity: Any): Favorites? {
        val app = findFieldValue(activity, FAV_APP_INTERFACE) ?: return null
        val service = invokeNoArg(app, FAV_SERVICE) ?: return null
        val findData = service.javaClass.methods.firstOrNull { m ->
            m.parameterCount == 2 &&
                m.parameterTypes[0] == Long::class.javaPrimitiveType &&
                m.parameterTypes[1] == Boolean::class.javaPrimitiveType &&
                m.returnType.name == FAV_DATA
        } ?: return null
        runCatching { findData.isAccessible = true }
        return Favorites(service, findData)
    }

    /** 收藏语音字节：FavoriteData.getCollectionContent() → audio_content.data（protobuf bytes） */
    private fun readAudioBytes(data: Any): ByteArray? = runCatching {
        val content = data.javaClass.getMethod("getCollectionContent").invoke(data)
            ?: return@runCatching null
        val audio = content.javaClass.getField("audio_content").get(content)
            ?: return@runCatching null
        val dataField = audio.javaClass.getField("data").get(audio)
            ?: return@runCatching null
        val byteString = dataField.javaClass.getMethod("get").invoke(dataField)
            ?: return@runCatching null
        byteString.javaClass.getMethod("toByteArray").invoke(byteString) as? ByteArray
    }.getOrNull()

    /** 目标会话：宿主打开收藏页时通过 intent 塞进活动的 SessionInfo */
    private class Target(val uin: String, val chatType: Int)

    private fun resolveSession(activity: Any): Target? {
        val session = findFieldValue(activity, SESSION_INFO) ?: return null
        val strings = ArrayList<String>()
        val ints = ArrayList<Int>()
        var clazz: Class<*>? = session.javaClass
        while (clazz != null && clazz != Any::class.java) {
            for (field in clazz.declaredFields) {
                if (Modifier.isStatic(field.modifiers)) continue
                runCatching { field.isAccessible = true }
                when (field.type) {
                    String::class.java -> (runCatching { field.get(session) }.getOrNull() as? String)
                        ?.takeIf { it.isNotEmpty() }
                        ?.let { strings.add(it) }
                    Integer.TYPE -> ints.add(runCatching { field.getInt(session) }.getOrDefault(0))
                }
            }
            clazz = clazz.superclass
        }
        // 会话对象是按当前聊天新构造的：uin 同时写进两个字符串字段，其余字符串字段是 uid
        val uins = strings.filter { UIN_REGEX.matches(it) }.distinct()
        if (uins.isEmpty()) return null
        val uin = if (uins.size == 1) uins[0] else uins.maxByOrNull { candidate -> strings.count { it == candidate } } ?: return null
        // 类型码只能取「合法会话类型」：SessionInfo 里另一个整型字段默认就是 3999，
        // 用「非 0」判定会把单聊也读成未知类型
        val types = ints.filter { it != 0 && it in UIN_TYPES }.distinct()
        if (types.size > 1) return null
        val uinType = types.firstOrNull() ?: 0
        val chatType = when (uinType) {
            0 -> 1
            1 -> 2
            else -> return null
        }
        return Target(uin, chatType)
    }

    private class VoiceItem(val id: Long, val bytes: ByteArray)

    private fun sendVoices(target: Target, voices: List<VoiceItem>) {
        val dir = File(QQCurrentEnv.getMediaPath() + "QEdge", PTT_DIR).apply { if (!exists()) mkdirs() }
        for (voice in voices) {
            val file = File(dir, "fav_${voice.id}.amr")
            try {
                if (!file.exists() || file.length() != voice.bytes.size.toLong()) {
                    FileOutputStream(file).use {
                        it.write(voice.bytes)
                        it.flush()
                    }
                }
            } catch (_: Throwable) {
                continue
            }
            deliver(target, file.absolutePath)
        }
    }

    /** 收藏页在 :qqfav 子进程里没有 QQAppInterface，语音消息交给主进程发 */
    private fun deliver(target: Target, path: String) {
        if (runCatching { QQCurrentEnv.getQQAppInterface() }.getOrNull() != null) {
            sendHere(target, path)
            return
        }
        val context = HostInfo.getContext() ?: return
        context.sendBroadcast(
            Intent(ACTION_SEND_PTT)
                .setPackage(context.packageName)
                .putExtra(EXTRA_UIN, target.uin)
                .putExtra(EXTRA_CHAT_TYPE, target.chatType)
                .putExtra(EXTRA_PATH, path)
        )
    }

    private fun sendHere(target: Target, path: String) {
        val contact = MsgTool.makeContact(target.uin, target.chatType)
        if (contact == null) {
            Toasts.toast("收藏语音发送失败：会话标识无效")
            return
        }
        val ok = MsgTool.sendPtt(contact, path)
        Toasts.toast(if (ok) "收藏语音已发送" else "收藏语音发送失败")
    }

    /** 主进程接收子进程转交的语音并真正发出；其它进程收到直接忽略 */
    private fun registerSendReceiver() {
        if (receiverRegistered) return
        val context = HostInfo.getContext() ?: return
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(receiverContext: Context?, intent: Intent?) {
                if (!isEnabled() || intent == null) return
                val uin = intent.getStringExtra(EXTRA_UIN) ?: return
                val chatType = intent.getIntExtra(EXTRA_CHAT_TYPE, -1)
                val path = intent.getStringExtra(EXTRA_PATH) ?: return
                if (runCatching { QQCurrentEnv.getQQAppInterface() }.getOrNull() == null) return
                sendHere(Target(uin, chatType), path)
            }
        }
        runCatching {
            val filter = IntentFilter(ACTION_SEND_PTT)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("UnspecifiedRegisterReceiverFlag")
                context.registerReceiver(receiver, filter)
            }
            receiverRegistered = true
        }
    }

    /** 沿继承链按类型找字段值，避开混淆后的字段名 */
    private fun findFieldValue(target: Any, typeName: String): Any? {
        var clazz: Class<*>? = target.javaClass
        while (clazz != null && clazz != Any::class.java) {
            for (field in clazz.declaredFields) {
                if (Modifier.isStatic(field.modifiers) || field.type.name != typeName) continue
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

    /** 沿继承链按返回类型找无参方法并调用，避开混淆后的方法名 */
    private fun invokeNoArg(target: Any, returnTypeName: String): Any? {
        var clazz: Class<*>? = target.javaClass
        while (clazz != null && clazz != Any::class.java) {
            for (m in clazz.declaredMethods) {
                if (Modifier.isStatic(m.modifiers) || m.parameterCount != 0) continue
                if (m.returnType.name != returnTypeName) continue
                val value = runCatching {
                    m.isAccessible = true
                    m.invoke(target)
                }.getOrNull()
                if (value != null) return value
            }
            clazz = clazz.superclass
        }
        return null
    }
}
