package me.lengyu.qedge.hook.item

import de.robv.android.xposed.XposedHelpers
import android.os.Parcel
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseApiHookItem
import me.lengyu.qedge.hook.base.Listener
import me.lengyu.qedge.utils.HookUtils
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.json.ProtoData
import java.io.File
import java.io.FileWriter
import java.lang.reflect.Field
import java.util.Collections
import java.util.WeakHashMap
import java.util.concurrent.BlockingQueue
import java.util.concurrent.LinkedBlockingQueue

/**
 * @Author 冷雨
 * @Description 包体拦截：hook MsfServiceSdk.sendMsg / MsfCore.sendSsoMsg 抓 To 方向，
 * FromServiceMsg 的构造 / readFromParcel / putWupBuffer / getWupBuffer 抓 From 方向，
 * 把 WupBuffer 用 ProtoData 解析成可读 JSON，写入
 * QEdge/log/ProtoBuffer/to.log、from.log（噪音命令单独记到 to_filtered.log、from_filtered.log）。
 *
 * 关键点：
 *  - 必须在所有进程生效。主进程只负责自己发起的请求和收到的响应，:MSF 进程才是
 *    原始包体的落地点，其他子进程也各有收发。
 *  - To 方向 hook 真正的发送出口，而不是 putWupBuffer：putWupBuffer 只赋值、同一条请求
 *    会被重复调用两次（原始包 + req_pb_protocol_flag 包），而且在 :MSF 里从 Binder
 *    重建 ToServiceMsg 时走 readFromParcel 直接赋值，根本不触发。所以业务进程 hook
 *    MsfServiceSdk.sendMsg（src=sdk），:MSF 进程 hook MsfCore.sendSsoMsg（src=msf）；
 *    只有这两个都装不上时才回退 putWupBuffer（src=put）保证有数据。
 *  - From 方向同理：:MSF 收到网络包是用带 byte[] 的构造函数直接塞入（src=ctor），
 *    业务进程从 Binder 反序列化走 readFromParcel（src=parcel），都绕开了 putWupBuffer，
 *    所以只 hook putWupBuffer 会一条都抓不到；再加 getWupBuffer 兜底（src=get）。
 *    同一条 FromServiceMsg 只记一次（WeakHashMap 去重）。
 *  - 原插件每条包体新开线程解析写文件，这里改为单后台线程 + 有界队列批量写入，
 *    队列满时直接丢弃，绝不阻塞 QQ 网络线程。
 */
@HookItemAnnotation(
    value = "ProtoBuffer 包体拦截",
    category = "item",
    tag = "包体拦截",
    desc = "拦截 QQ 收发的 WupBuffer，解析为 JSON 写入 log/ProtoBuffer/"
)
object ProtoBufferInterceptor : BaseApiHookItem<Listener>() {

    private const val TAG = "ProtoBuffer"

    private const val TO_MSG_CLASS = "com.tencent.qphone.base.remote.ToServiceMsg"
    private const val FROM_MSG_CLASS = "com.tencent.qphone.base.remote.FromServiceMsg"

    /** 业务进程最终出口：所有 Java 层请求都经这里交给 :MSF */
    private const val MSF_SDK_CLASS = "com.tencent.mobileqq.msf.sdk.MsfServiceSdk"

    /** :MSF 进程里所有 ToServiceMsg 的统一入口（Binder 收到的包都从这里出去） */
    private const val MSF_CORE_CLASS = "com.tencent.mobileqq.msf.core.MsfCore"

    private const val DIR = "log/ProtoBuffer"
    private const val FILE_TO = "to"
    private const val FILE_TO_FILTERED = "to_filtered"
    private const val FILE_FROM = "from"
    private const val FILE_FROM_FILTERED = "from_filtered"

    /** 开关：是否拦截包体（config.dat） */
    const val KEY_ENABLE = "proto_buffer_capture"

    /** 过滤列表：英文逗号分隔的 serviceCmd（userdata.dat），留空表示不过滤 */
    const val KEY_FILTER = "proto_buffer_filter"

    /** 队列上限：高频包体下宁可丢日志，也不能把内存撑爆或阻塞网络线程 */
    private const val QUEUE_CAPACITY = 2048

    /** 解析失败时最多输出多少字节的 hex，避免大包把日志撑爆 */
    private const val HEX_LIMIT = 4096

    /** putWupBuffer 时 serviceCmd 还没赋值的包，不能丢，用占位符标记 */
    private const val CMD_UNSET = "(cmd未设置)"

    /** 默认噪音命令过滤（收发两个方向都生效，命中后只记摘要到 to_filtered.log / from_filtered.log），可在快捷功能卡片里修改 */
    private val DEFAULT_FILTER_CMDS = setOf(
        "TianShu.GetAds",
        "RedTouchSvc.ClientReport",
        "trpc.msg.msg_svc.MsgService.SsoGetPeerSeq",
        "trpc.msg.msg_svc.MsgService.SsoReadedReport",
        "QQClubComm.getNewFlag",
        "QQVASsoReport.UserActionReport",
        "CliLogSvc.UploadReq",
        "scupdate.handle",
        "trpc.group_pro.focus.Focus.ReportFocus",
        "VipCustom.GetCustomOnlineStatus",
        "LightAppSvc.mini_app_report_transfer.DataReport",
        "trpc.msg.olpush.OlPushService.SsoPushAck",
        "OidbSvc.0x480_9_IMCore",
        "SQQzoneSvc.getUndealCount",
        "OidbSvcTrpcTcp.0xfe7_4",
        "OidbSvcTrpcTcp.0x9559_0",
        "OidbSvcTrpcTcp.0x9744_0",
        "GDCTrpcProxy.down",
        "trpc.msg.olpush.OlPushService.MsgPush"
    )

    /** 默认过滤列表的逗号串，供 UI 展示/重置 */
    val DEFAULT_FILTER: String = DEFAULT_FILTER_CMDS.joinToString(",")

    private class Packet(
        val direction: String,
        val serviceCmd: String,
        val serviceName: String?,
        val attributes: String?,
        val meta: String,
        val buffer: ByteArray
    )

    private val queue: BlockingQueue<Packet> = LinkedBlockingQueue(QUEUE_CAPACITY)

    private var writerThread: Thread? = null

    override fun loadHook() {
        val classLoader = ReflectUtils.hostClassLoader ?: javaClass.classLoader

        startWriter()

        try {
            hookToServiceMsg(classLoader)
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook ToServiceMsg.putWupBuffer failed: ${t.message}")
        }

        try {
            hookFromServiceMsg(classLoader)
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook FromServiceMsg.putWupBuffer failed: ${t.message}")
        }
    }

    private class ToFields(clazz: Class<*>) {
        val cmd = field(clazz, "serviceCmd")
        val name = field(clazz, "serviceName")
        val attrs = field(clazz, "attributes")
        val uin = field(clazz, "uin")
        val appId = field(clazz, "appId")
        val appSeq = field(clazz, "appSeq")
        val ssoSeq = field(clazz, "ssoSeq")
        val msf = field(clazz, "msfCommand")
        val trans = field(clazz, "transInfo")
        val wup = field(clazz, "wupBuffer")
    }

    private fun hookToServiceMsg(classLoader: ClassLoader) {
        val clazz = XposedHelpers.findClass(TO_MSG_CLASS, classLoader)
        val fields = ToFields(clazz)
        val inMsf = safeProcessName().contains(":MSF")

        // 业务进程最终出口：AppInterface.sendToService → MsfServiceSdk.sendMsg，
        // 所有 Java 层请求都要从这里交给 :MSF，一条不漏。
        val sdkHooked = if (inMsf) false else {
            hookToExit(clazz, fields, MSF_SDK_CLASS, "sendMsg", "sdk")
        }

        // :MSF 出网点：Binder 收来的包由 MsfCore 统一发出。:MSF 从 Parcel 重建对象时走
        // readFromParcel（直接给 wupBuffer 赋值，不调 putWupBuffer），所以只有 hook 这里
        // 才能看到真正出网的包，而且此时 ssoSeq/appSeq/msfCommand 都已赋好值
        // （业务进程里这些还是 -1/unknown）。
        val msfHooked = inMsf && hookToExit(clazz, fields, MSF_CORE_CLASS, "sendSsoMsg", "msf")

        // 兜底：出网点没装成功时退回 hook putWupBuffer，至少保证有数据。
        if (sdkHooked || msfHooked) return
        val putWupBuffer = XposedHelpers.findMethodExact(clazz, "putWupBuffer", ByteArray::class.java)
        putWupBuffer.isAccessible = true
        HookUtils.hookAfter(putWupBuffer) { param ->
            if (!captureEnabled()) return@hookAfter
            val msg = param.thisObject ?: return@hookAfter
            val buffer = param.args.getOrNull(0) as? ByteArray ?: return@hookAfter
            enqueueTo(fields, msg, buffer, "put")
        }
        LogUtils.w(TAG, "hook ${MSF_SDK_CLASS}.sendMsg failed, fallback to putWupBuffer")
    }

    /** hook 指定类的出网方法（参数为 ToServiceMsg），成功返回 true */
    private fun hookToExit(
        msgClazz: Class<*>,
        fields: ToFields,
        className: String,
        methodName: String,
        src: String
    ): Boolean {
        return try {
            val clazz = XposedHelpers.findClass(className, msgClazz.classLoader)
            val method = XposedHelpers.findMethodExact(clazz, methodName, msgClazz)
            method.isAccessible = true
            HookUtils.hookAfter(method) { param ->
                if (!captureEnabled()) return@hookAfter
                val msg = param.args.getOrNull(0) ?: return@hookAfter
                if (!msgClazz.isInstance(msg)) return@hookAfter
                val buffer = read(fields.wup, msg) as? ByteArray ?: return@hookAfter
                if (buffer.isEmpty()) return@hookAfter
                enqueueTo(fields, msg, buffer, src)
            }
            true
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook $className.$methodName failed: ${t.message}")
            false
        }
    }

    private fun enqueueTo(fields: ToFields, msg: Any, buffer: ByteArray, src: String) {
        // 包体已经拿到手了：后面读字段只是补元数据，任何异常都不能把包丢掉，
        // 否则 attributes/transInfo 正被别的线程改（ConcurrentModificationException）时，
        // 这一条请求就凭空消失了。serviceCmd 还没赋值时记占位符，而不是直接丢弃。
        val serviceCmd = read(fields.cmd, msg) as? String ?: CMD_UNSET
        val meta = buildMeta(
            "proc=${safeProcessName()}",
            "src=$src",
            "uin=${read(fields.uin, msg)}",
            "appId=${read(fields.appId, msg)}",
            "appSeq=${read(fields.appSeq, msg)}",
            "ssoSeq=${read(fields.ssoSeq, msg)}",
            "msf=${read(fields.msf, msg)}",
            "len=${buffer.size}",
            "transInfo=${mapHex(read(fields.trans, msg))}"
        )
        enqueue(
            Packet(
                FILE_TO,
                serviceCmd,
                read(fields.name, msg) as? String,
                safeToString(read(fields.attrs, msg)),
                meta,
                buffer.copyOf()
            )
        )
    }

    private fun hookFromServiceMsg(classLoader: ClassLoader) {
        val clazz = XposedHelpers.findClass(FROM_MSG_CLASS, classLoader)
        val fields = FromFields(clazz)

        // 同一条 FromServiceMsg 在多个钩子点都会出现，只记第一次，避免重复
        val seen = Collections.synchronizedMap(WeakHashMap<Any, Boolean>())

        fun capture(msg: Any?, src: String) {
            if (msg == null || !captureEnabled()) return
            val buffer = read(fields.wup, msg) as? ByteArray ?: return
            if (buffer.isEmpty()) return
            if (!seen.containsKey(msg)) seen[msg] = true else return
            try {
                val serviceCmd = read(fields.cmd, msg) as? String ?: CMD_UNSET
                val meta = buildMeta(
                    "proc=${safeProcessName()}",
                    "src=$src",
                    "uin=${read(fields.uin, msg)}",
                    "appId=${read(fields.appId, msg)}",
                    "appSeq=${read(fields.appSeq, msg)}",
                    "ssoSeq=${read(fields.ssoSeq, msg)}",
                    "msf=${read(fields.msf, msg)}",
                    "len=${buffer.size}",
                    "resultCode=${read(fields.result, msg)}",
                    "errorMsg=${read(fields.error, msg)}",
                    "trpcRet=${read(fields.trpcRet, msg)}",
                    "trpcFuncRet=${read(fields.trpcFunc, msg)}",
                    "trpcErr=${bytesHex(read(fields.trpcErr, msg) as? ByteArray)}",
                    "cookie=${bytesHex(read(fields.cookie, msg) as? ByteArray)}",
                    "transInfo=${mapHex(read(fields.trans, msg))}"
                )
                enqueue(
                    Packet(
                        FILE_FROM,
                        serviceCmd,
                        null,
                        safeToString(read(fields.attrs, msg)),
                        meta,
                        buffer.copyOf()
                    )
                )
            } catch (t: Throwable) {
                LogUtils.e(TAG, "read FromServiceMsg fields failed: ${t.message}")
            }
        }

        // 1) :MSF 收到网络包后就是用这个构造直接塞入原始字节，不走 putWupBuffer
        try {
            val ctor = XposedHelpers.findConstructorExact(
                clazz, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType,
                String::class.java, String::class.java, ByteArray::class.java
            )
            ctor.isAccessible = true
            HookUtils.hookAfter(ctor) { param -> capture(param.thisObject, "ctor") }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook FromServiceMsg ctor failed: ${t.message}")
        }

        // 2) 业务进程从 Binder 反序列化（readFromParcel 直接给 wupBuffer 赋值）
        try {
            val readFromParcel = XposedHelpers.findMethodExact(clazz, "readFromParcel", Parcel::class.java)
            readFromParcel.isAccessible = true
            HookUtils.hookAfter(readFromParcel) { param -> capture(param.thisObject, "parcel") }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook FromServiceMsg.readFromParcel failed: ${t.message}")
        }

        // 3) 业务代码显式写入
        try {
            val putWupBuffer = XposedHelpers.findMethodExact(clazz, "putWupBuffer", ByteArray::class.java)
            putWupBuffer.isAccessible = true
            HookUtils.hookAfter(putWupBuffer) { param -> capture(param.thisObject, "put") }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook FromServiceMsg.putWupBuffer failed: ${t.message}")
        }

        // 4) 兜底：业务代码真正读取包体时补记（上面几个点都没命中时）
        try {
            val getWupBuffer = clazz.getDeclaredMethod("getWupBuffer")
            getWupBuffer.isAccessible = true
            HookUtils.hookAfter(getWupBuffer) { param -> capture(param.thisObject, "get") }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "hook FromServiceMsg.getWupBuffer failed: ${t.message}")
        }
    }

    private class FromFields(clazz: Class<*>) {
        val cmd = field(clazz, "serviceCmd")
        val uin = field(clazz, "uin")
        val result = field(clazz, "resultCode")
        val error = field(clazz, "errorMsg")
        val appId = field(clazz, "appId")
        val appSeq = field(clazz, "appSeq")
        val ssoSeq = field(clazz, "ssoSeq")
        val msf = field(clazz, "msfCommand")
        val attrs = field(clazz, "attributes")
        val trans = field(clazz, "transInfo")
        val cookie = field(clazz, "msgCookie")
        val trpcRet = field(clazz, "trpcRspRetCode")
        val trpcFunc = field(clazz, "trpcRspFuncRetCode")
        val trpcErr = field(clazz, "trpcRspErrorMsg")
        val wup = field(clazz, "wupBuffer")
    }

    private fun enqueue(packet: Packet) {
        queue.offer(packet)
    }

    private fun startWriter() {
        synchronized(this) {
            if (writerThread != null) return
            val t = Thread {
                val batch = ArrayList<Packet>(64)
                while (true) {
                    try {
                        batch.add(queue.take())
                        queue.drainTo(batch, 128)
                        writeBatch(batch)
                        batch.clear()
                    } catch (e: InterruptedException) {
                        Thread.currentThread().interrupt()
                        return@Thread
                    } catch (_: Throwable) {
                        batch.clear()
                    }
                }
            }
            t.isDaemon = true
            t.name = "QEdge-ProtoBuffer"
            writerThread = t
            t.start()
        }
    }

    private fun writeBatch(batch: List<Packet>) {
        if (batch.isEmpty()) return
        val filters = filterCommands()
        val buffers = HashMap<String, StringBuilder>()
        for (p in batch) {
            val filtered = p.serviceCmd in filters
            val target = when {
                !filtered -> p.direction
                p.direction == FILE_TO -> FILE_TO_FILTERED
                p.direction == FILE_FROM -> FILE_FROM_FILTERED
                else -> p.direction
            }
            val sb = buffers.getOrPut(target) { StringBuilder() }
            if (target == FILE_TO_FILTERED || target == FILE_FROM_FILTERED) {
                // 噪音命令不解析内容，只保留一条摘要，避免上报包把磁盘/CPU 吃满
                sb.append('[').append(p.serviceCmd).append("] 噪音命令已过滤 len=")
                    .append(p.buffer.size).append('\n').append(p.meta)
                    .append("\n--------------------\n")
                continue
            }
            try {
                val json = ProtoData().apply { fromBytes(p.buffer) }.toJSON().toString()
                if (target == FILE_TO) {
                    sb.append('[').append(p.serviceCmd).append("] PB解密结果(")
                        .append(p.serviceName).append("): ").append(json)
                } else {
                    sb.append('[').append(p.serviceCmd).append("] PB解密结果: ").append(json)
                }
                sb.append('\n').append(p.meta)
                if (p.attributes != null) sb.append("\nattributes=").append(p.attributes)
                sb.append("\n--------------------\n")
            } catch (t: Throwable) {
                sb.append("[错误] PB解密").append(p.serviceCmd).append("失败: ")
                    .append(t.message).append('\n')
                    .append("hex->").append(bytesHex(p.buffer, HEX_LIMIT)).append('\n')
                    .append(p.meta)
                    .append("\n--------------------\n")
            }
        }
        for ((direction, sb) in buffers) {
            if (sb.isNotEmpty()) append(direction, sb.toString())
        }
    }

    private fun append(direction: String, text: String) {
        try {
            val dir = File(HostInfo.getModuleDataPath(), DIR)
            if (!dir.exists()) dir.mkdirs()
            FileWriter(File(dir, "$direction.log"), true).use { it.write(text) }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "write $direction.log failed: ${t.message}")
        }
    }

    private fun captureEnabled(): Boolean = try {
        ModuleConfig.getBoolean(KEY_ENABLE, false)
    } catch (_: Throwable) {
        false
    }

    @Volatile
    private var filterRaw: String? = null

    @Volatile
    private var filterSet: Set<String> = emptySet()

    private fun filterCommands(): Set<String> {
        val raw = try {
            ModuleConfig.getString(KEY_FILTER, DEFAULT_FILTER)
        } catch (_: Throwable) {
            DEFAULT_FILTER
        }
        if (raw == filterRaw) return filterSet
        val parsed = raw.split(',', '\n', ';', ' ')
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .toSet()
        filterSet = parsed
        filterRaw = raw
        return parsed
    }

    private fun field(clazz: Class<*>, name: String): Field? = try {
        clazz.getDeclaredField(name).apply { isAccessible = true }
    } catch (_: Throwable) {
        null
    }

    private fun read(f: Field?, obj: Any?): Any? = try {
        if (f == null || obj == null) null else f.get(obj)
    } catch (_: Throwable) {
        null
    }

    private fun buildMeta(vararg parts: String): String = parts.joinToString(" ")

    private fun safeProcessName(): String = try {
        HostInfo.processName
    } catch (_: Throwable) {
        "?"
    }

    private fun safeToString(value: Any?): String? = try {
        value?.toString()
    } catch (_: Throwable) {
        null
    }

    @Suppress("UNCHECKED_CAST")
    private fun mapHex(value: Any?): String {
        val map = value as? Map<*, *> ?: return "{}"
        if (map.isEmpty()) return "{}"
        return try {
            map.entries.joinToString(",", "{", "}") { (k, v) ->
                if (v is ByteArray) "$k=hex->${bytesHex(v, 128)}" else "$k=$v"
            }
        } catch (_: Throwable) {
            // transInfo/attributes 可能正在被业务线程修改，遍历时会抛 CME
            "{读取失败}"
        }
    }

    private fun bytesHex(bytes: ByteArray?, limit: Int = Int.MAX_VALUE): String {
        if (bytes == null || bytes.isEmpty()) return ""
        val n = minOf(bytes.size, limit)
        val sb = StringBuilder(n * 2)
        for (i in 0 until n) {
            sb.append(String.format("%02X", bytes[i].toInt() and 0xFF))
        }
        if (n < bytes.size) sb.append("...(${bytes.size})")
        return sb.toString()
    }
}
