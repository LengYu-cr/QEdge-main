package me.lengyu.qedge.hook.item.chat

import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.TextView
import de.robv.android.xposed.XC_MethodHook
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.utils.qq.FriendTool
import me.lengyu.qedge.utils.qq.QQServiceHelper
import me.lengyu.qedge.utils.qq.TroopTool
import com.tencent.qqnt.ntrelation.friendsinfo.api.IFriendsInfoService
import me.lengyu.qedge.utils.reflect.ClassUtils
import java.io.ByteArrayOutputStream
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

/**
 * @Author 冷雨
 * @Description 防撤回 — 基于 QStory PreventRetractingMessageCore 逻辑
 *
 * 核心思路：
 * 1. Hook onMsfPush 拦截撤回推送
 * 2. InfoSyncPush：移除 syncInfoBody 中的撤回消息，内核收不到撤回通知
 * 3. MsgPush：将撤回操作中的 msgSeq 改为非法值 1，撤回失效
 */
@HookItemAnnotation(value = "防撤回", category = "item", tag = "防撤回", desc = "拦截QQ消息撤回，已撤回的消息依然可见")
class PreventRecall : BaseSwitchHookItem() {

    companion object {
        private const val TAG = "PreventRecall"
        private const val SP_KEY = "prevent_recall"
        // View.setTag(int,Object) 要求 key 的最高字节 >= 2，原来的 0x298382 会抛
        // IllegalArgumentException；用 0x02 段避免和真实资源 id 撞号
        private const val RECALL_PROMPT_VIEW_ID = 0x02298382
        // 记录消息根视图所属的 VB，撤回推送到达时据此直接给可见消息打标签
        private const val VB_OWNER_ID = 0x02298383
        // MsgRecord.msgType：私聊 / 群聊的灰色系统提示
        private const val MSG_TYPE_C2C_TIP = 528
        private const val MSG_TYPE_GROUP_TIP = 732
        private const val AIO_MSG_ITEM_CLASS = "com.tencent.mobileqq.aio.msg.AIOMsgItem"

        /** 撤回者显示名特殊标记：自己撤回自己的消息 / 自己撤回别人的消息 */
        private const val NAME_SELF = "\u0000self"
        private const val NAME_SELF_RECALL_OTHER = "\u0000self_op"

        /** 按 VB 的 Class 缓存 AIOMsgItem 字段（视图复用同一 Class，命中后 O(1)） */
        private val aioMsgItemFieldCache = java.util.concurrent.ConcurrentHashMap<Class<*>, Any>()
        private val FIELD_NOT_FOUND = Any()

        private fun isEnabled(): Boolean {
            return ModuleConfig.getBoolean(SP_KEY, false)
        }
    }

    // ==================== 撤回元数据存储（用于UI提示） ====================

    private data class RecallMeta(
        val operatorUid: String,
        val chatType: Int,  // 1 = C2C, 2 = Group
        val msgSeq: Int,
        val groupUin: String? = null,
        // C2C 的对端 uin，用于拼 lookup key；群聊直接用 groupUin
        val peerKey: String = operatorUid,
        // 被撤回消息的原发送者 uid，用于区分「撤回自己的消息」和「管理员撤回他人消息」
        val senderUid: String = ""
    ) {
        val key: String get() = if (chatType == 2 && groupUin != null) "${groupUin}_$msgSeq" else "${peerKey}_$msgSeq"
    }

    /** 内存索引：key = peerUid/groupUin_msgSeq → RecallMeta */
    private val recallMetaMap = ConcurrentHashMap<String, RecallMeta>()

    /** 撤回者显示名缓存：key = RecallMeta.key */
    private val recallOperatorNames = ConcurrentHashMap<String, String>()

    /** 名称解析可能要走群成员/好友接口，不能阻塞推送线程和主线程 */
    private val nameResolveExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "PreventRecallName").apply { isDaemon = true }
    }

    // ==================== 实时视图刷新 ====================

    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentAIOAdapter: WeakReference<Any>? = null

    /** 当前会话的消息列表（QQ 的 AIORecycleView） */
    private var currentAIOList: WeakReference<ViewGroup>? = null

    /** 最近一次绑定的消息根视图，用于定位当前会话的消息列表 */
    private var lastAioRoot: WeakReference<View>? = null
    private val recallExecutor = Executors.newSingleThreadExecutor { r ->
        Thread(r, "PreventRecall").apply { isDaemon = true }
    }

    override fun onInit(): Boolean {
        return true
    }

    override fun onHook() {
        val hostCL = ReflectUtils.hostClassLoader
        if (hostCL == null) {
            LogUtils.e(TAG, "onHook: hostClassLoader is null, skip hook")
            return
        }
        try {
            val className = "com.tencent.qqnt.kernel.nativeinterface.IQQNTWrapperSession\$CppProxy"
            val sessionClass = XposedHelpers.findClass(className, hostCL)

            val pushExtraInfoClass = Class.forName(
                "com.tencent.qqnt.kernel.nativeinterface.PushExtraInfo",
                false,
                hostCL
            )

            sessionClass.hookClassMethod("onMsfPush",
                arrayOf(String::class.java, ByteArray::class.java, pushExtraInfoClass),
                { param ->
                    val cmd = param.args[0] as? String ?: return@hookClassMethod
                    try {
                        if (!isEnabled()) return@hookClassMethod
                        val buffer = param.args[1] as? ByteArray ?: return@hookClassMethod
                        when (cmd) {
                            "trpc.msg.register_proxy.RegisterProxy.InfoSyncPush" ->
                                handleInfoSyncPush(buffer, param)
                            "trpc.msg.olpush.OlPushService.MsgPush" ->
                                handleMsgPush(buffer, param)
                        }
                    } catch (e: Exception) {
                        LogUtils.e(TAG, "beforeHookedMethod error: ${e.message}")
                        LogUtils.e(TAG, e)
                    }
                },
                null
            )
        } catch (e: Exception) {
            LogUtils.e(TAG, "Hook failed: ${e.message}")
        }

        // Hook AIO 消息视图更新，用于添加「已撤回」提示
        hookAIOMsgUpdate()
    }

    // ==================== InfoSyncPush 处理 ====================

    /**
     * 处理 InfoSyncPush：移除 syncInfoBody 中的撤回消息条目
     * 使用原始字节操作（与 QStory 一致），避免 ProtoData 重编码改变字段顺序
     *
     * 纯字节数组扫描(无 IO/阻塞)，直接在推送线程内联执行同步拦截。
     * 此前是提交到单线程池再 future.get(500ms) 等待，多个推送包会串行排队并阻塞推送线程，
     * 内联后既保持同步拦截语义，又消除了排队与最多 500ms 的阻塞。
     */
    private fun handleInfoSyncPush(buffer: ByteArray, param: XC_MethodHook.MethodHookParam) {
        val newBuffer = try {
            val (outer, inner) = findSyncContainers(buffer) ?: return
            val payloadBytes = buffer.copyOfRange(inner.payloadStart, inner.payloadEnd)
            val newPayload = rewriteSyncInfoBody(payloadBytes) ?: return
            // 由内向外重算 syncRecallContent 的长度
            val newOuter = spliceField(buffer, outer.payloadStart, inner.tagStart, inner.payloadEnd, newPayload)
            spliceField(buffer, 0, outer.tagStart, outer.payloadEnd, newOuter)
        } catch (e: Exception) {
            LogUtils.e(TAG, "handleInfoSyncPush error: ${e.message}")
            null
        }
        if (newBuffer != null) {
            param.args[1] = newBuffer
        }
    }

    /**
     * 重写 syncInfoBody 的每个条目，移除撤回消息
     * 返回 null 表示没有修改
     */
    private fun rewriteSyncInfoBody(bytes: ByteArray): ByteArray? {
        val output = ByteArrayOutputStream(bytes.size)
        var index = 0
        var changed = false

        while (index < bytes.size) {
            val fieldStart = index
            val key = readVarInt(bytes, index) ?: return null
            index = key.nextIndex
            val fieldNumber = key.value ushr 3
            val wireType = key.value and 0x07

            val fieldEnd = when (wireType) {
                0 -> readVarInt(bytes, index)?.nextIndex ?: return null
                1 -> (index + 8).coerceAtMost(bytes.size)
                2 -> {
                    val length = readVarInt(bytes, index) ?: return null
                    (length.nextIndex + length.value).coerceAtMost(bytes.size)
                }
                5 -> (index + 4).coerceAtMost(bytes.size)
                else -> return null
            }

            // field 8, wire type 2 是消息体，检查是否为撤回消息
            if (fieldNumber == 8 && wireType == 2) {
                val length = readVarInt(bytes, index) ?: return null
                val msgStart = length.nextIndex
                val msgEnd = msgStart + length.value
                val msgBytes = bytes.copyOfRange(msgStart, msgEnd)

                if (isRecallMessage(msgBytes)) {
                    changed = true
                    // 跳过这条撤回消息，不写入 output
                } else {
                    output.write(bytes, fieldStart, fieldEnd - fieldStart)
                }
            } else {
                output.write(bytes, fieldStart, fieldEnd - fieldStart)
            }
            index = fieldEnd
        }

        // if (changed) LogUtils.d(TAG, "InfoSync recall entry removed: ${bytes.size} -> ${output.size()} bytes")
        return if (changed) output.toByteArray() else null
    }

    /**
     * 判断消息体是否为撤回消息
     * msgType=528 + msgSubType=138 → 私聊撤回
     * msgType=732 + msgSubType=17 → 群聊撤回
     */
    private fun isRecallMessage(bytes: ByteArray): Boolean {
        var index = 0
        var msgType = 0
        var msgSubType = 0
        var subSeqField3 = 0

        while (index < bytes.size) {
            val key = readVarInt(bytes, index) ?: break
            index = key.nextIndex
            val fieldNumber = key.value ushr 3
            val wireType = key.value and 0x07

            when (wireType) {
                0 -> {
                    val value = readVarInt(bytes, index) ?: break
                    index = value.nextIndex
                    // field 2 = messageContentInfo, field 1 = msgType, field 2 = msgSubType
                    // 但 messageContentInfo 是嵌套消息，需要递归解析
                }
                2 -> {
                    val length = readVarInt(bytes, index) ?: break
                    val subStart = length.nextIndex
                    val subEnd = subStart + length.value
                    index = subEnd

                    if (fieldNumber == 2) {
                        // messageContentInfo 嵌套消息
                        val subBytes = bytes.copyOfRange(subStart, subEnd)
                        val (t, s2, s3) = parseMsgTypeAndSubType(subBytes)
                        msgType = t
                        msgSubType = s2
                        subSeqField3 = s3
                    }
                }
                else -> {
                    val skipEnd = when (wireType) {
                        1 -> (index + 8).coerceAtMost(bytes.size)
                        5 -> (index + 4).coerceAtMost(bytes.size)
                        else -> break
                    }
                    index = skipEnd
                }
            }
        }

        return isRecallType(msgType, msgSubType, subSeqField3)
    }

    /**
     * 从 messageContentInfo 子消息中解析 msgType 和 msgSubType
     */
    private fun parseMsgTypeAndSubType(bytes: ByteArray): Triple<Int, Int, Int> {
        var msgType = 0
        var msgSubType = 0
        var subSeq = 0
        var index = 0

        while (index < bytes.size) {
            val key = readVarInt(bytes, index) ?: break
            index = key.nextIndex
            val fieldNumber = key.value ushr 3
            val wireType = key.value and 0x07

            when {
                wireType == 0 -> {
                    val value = readVarInt(bytes, index) ?: break
                    index = value.nextIndex
                    when (fieldNumber) {
                        1 -> msgType = value.value
                        2 -> msgSubType = value.value
                        3 -> subSeq = value.value
                    }
                }
                wireType == 2 -> {
                    val length = readVarInt(bytes, index) ?: break
                    index = length.nextIndex + length.value
                }
                else -> {
                    val skipEnd = when (wireType) {
                        1 -> (index + 8).coerceAtMost(bytes.size)
                        5 -> (index + 4).coerceAtMost(bytes.size)
                        else -> break
                    }
                    index = skipEnd
                }
            }
        }

        return Triple(msgType, msgSubType, subSeq)
    }

    /**
     * 撤回推送的判定：msgType + 子类型。
     * 子类型可能在 field 2（msgSubType）也可能在 field 3（subSeq），两个都认
     */
    private fun isRecallType(msgType: Int, subTypeField2: Int, subTypeField3: Int): Boolean {
        if (msgType == 528) return subTypeField2 == 138 || subTypeField3 == 138
        if (msgType == 732) return subTypeField2 == 17 || subTypeField3 == 17
        return false
    }

    /**
     * 在 buffer 中定位两层容器：InfoSyncPush(1: syncRecallContent(1: syncInfoBody))
     * 返回 (syncRecallContent, syncInfoBody) 各自的 tag / payload 范围
     */
    private fun findSyncContainers(buffer: ByteArray): Pair<FieldRange, FieldRange>? {
        var index = 0
        // 跳过 InfoSyncPush.syncRecallContent (field 1, wire type 2)
        while (index < buffer.size) {
            val outerTagStart = index
            val key = readVarInt(buffer, index) ?: return null
            val fn = key.value ushr 3
            val wt = key.value and 0x07
            index = key.nextIndex

            if (fn == 1 && wt == 2) {
                // 进入 syncRecallContent
                val length = readVarInt(buffer, index) ?: return null
                val outer = FieldRange(outerTagStart, length.nextIndex, length.nextIndex + length.value)
                // 在 syncRecallContent 内找 syncInfoBody (field 1, wire type 2)
                val innerTagStart = length.nextIndex
                val subKey = readVarInt(buffer, innerTagStart) ?: return null
                val subFn = subKey.value ushr 3
                val subWt = subKey.value and 0x07
                if (subFn == 1 && subWt == 2) {
                    val subLength = readVarInt(buffer, subKey.nextIndex) ?: return null
                    val inner = FieldRange(innerTagStart, subLength.nextIndex, subLength.nextIndex + subLength.value)
                    return outer to inner
                }
                return null
            }

            // 跳过其他字段
            val skipEnd = when (wt) {
                0 -> readVarInt(buffer, index)?.nextIndex ?: return null
                1 -> (index + 8).coerceAtMost(buffer.size)
                2 -> {
                    val length = readVarInt(buffer, index) ?: return null
                    length.nextIndex + length.value
                }
                5 -> (index + 4).coerceAtMost(buffer.size)
                else -> return null
            }
            index = skipEnd
        }
        return null
    }

    /** 一个 length-delimited 字段的绝对位置：tag 起点、payload 起止 */
    private data class FieldRange(val tagStart: Int, val payloadStart: Int, val payloadEnd: Int)

    /**
     * 找到字段的结束位置（跳过整个字段包括其 payload）
     */
    private fun findFieldEnd(buffer: ByteArray, tagIndex: Int): Int? {
        val key = readVarInt(buffer, tagIndex) ?: return null
        val wireType = key.value and 0x07
        var index = key.nextIndex

        return when (wireType) {
            0 -> readVarInt(buffer, index)?.nextIndex
            1 -> (index + 8).coerceAtMost(buffer.size)
            2 -> {
                val length = readVarInt(buffer, index) ?: return null
                length.nextIndex + length.value
            }
            5 -> (index + 4).coerceAtMost(buffer.size)
            else -> null
        }
    }

    // ==================== MsgPush 处理 ====================

    private data class RewriteResult(
        val buffer: ByteArray?,
        val recallMeta: RecallMeta?
    )

    /**
     * 处理 MsgPush：将撤回操作中的 msgSeq 改为非法值 1，使撤回失效
     *
     * 重写逻辑是纯字节扫描(无 IO/阻塞)，直接在推送线程内联同步执行拦截，
     * 消除了原先单线程池排队 + future.get(500ms) 的阻塞。后续 AIO 视图刷新仍走异步。
     */
    private fun handleMsgPush(buffer: ByteArray, param: XC_MethodHook.MethodHookParam) {
        val result = try {
            rewriteMsgPush(buffer)
        } catch (e: Exception) {
            LogUtils.e(TAG, "handleMsgPush error: ${e.message}")
            null
        } ?: return

        if (result.buffer != null) {
            param.args[1] = result.buffer
        }
        if (result.recallMeta != null) {
            recallMetaMap[result.recallMeta.key] = result.recallMeta
            resolveRecallOperatorName(result.recallMeta)
            mainHandler.postDelayed({
                if (currentAIOList?.get() == null) {
                    // 消息列表还没定位到，等待视图绑定后再刷新
                    recallExecutor.execute {
                        try { Thread.sleep(150) } catch (_: Exception) {}
                        mainHandler.post { refreshVisibleRecallLabels() }
                    }
                } else {
                    refreshVisibleRecallLabels()
                }
            }, 200)
        }
    }

    /**
     * 重写 MsgPush 中的撤回操作
     * 返回 null 表示不是撤回消息，无需处理
     */
    private fun rewriteMsgPush(buffer: ByteArray): RewriteResult? {
        var index = 0
        // 三层 length-delimited 容器的位置，改写后要由内向外重算长度
        var qqTagStart = -1
        var qqPayloadStart = -1
        var qqPayloadEnd = -1
        var bodyTagStart = -1
        var bodyPayloadStart = -1
        var bodyPayloadEnd = -1
        var opTagStart = -1
        var opPayloadStart = -1
        var opPayloadEnd = -1
        var msgType = 0
        var subType2 = 0
        var subType3 = 0

        // 第一遍扫描：找到 msgType、子类型和 operationInfo 的位置
        while (index < buffer.size) {
            val tagStart = index
            val key = readVarInt(buffer, index) ?: break
            val fieldNumber = key.value ushr 3
            val wireType = key.value and 0x07
            index = key.nextIndex

            when (wireType) {
                0 -> {
                    val value = readVarInt(buffer, index) ?: break
                    index = value.nextIndex
                }
                2 -> {
                    val length = readVarInt(buffer, index) ?: break
                    val subStart = length.nextIndex
                    val subEnd = subStart + length.value
                    index = subEnd

                    if (fieldNumber == 1) {
                        // qqMessage 嵌套消息
                        qqTagStart = tagStart
                        qqPayloadStart = subStart
                        qqPayloadEnd = subEnd
                        val layout = parseMsgPushQQMessage(buffer.copyOfRange(subStart, subEnd))
                        msgType = layout.msgType
                        subType2 = layout.subType2
                        subType3 = layout.subType3
                        if (layout.opTagStart >= 0) {
                            bodyTagStart = subStart + layout.bodyTagStart
                            bodyPayloadStart = subStart + layout.bodyPayloadStart
                            bodyPayloadEnd = subStart + layout.bodyPayloadEnd
                            opTagStart = subStart + layout.opTagStart
                            opPayloadStart = subStart + layout.opPayloadStart
                            opPayloadEnd = subStart + layout.opPayloadEnd
                        }
                    }
                }
                else -> {
                    val skipEnd = when (wireType) {
                        1 -> (index + 8).coerceAtMost(buffer.size)
                        5 -> (index + 4).coerceAtMost(buffer.size)
                        else -> break
                    }
                    index = skipEnd
                }
            }
        }

        if (opTagStart < 0) return null
        if (!isRecallType(msgType, subType2, subType3)) return null

        // 提取原始撤回元数据（在修改前）
        val recallMeta = extractRecallMeta(buffer, opPayloadStart, opPayloadEnd, msgType)

        // 第二遍：修改 operationInfo 里的 msgSeq
        val opPayload = buffer.copyOfRange(opPayloadStart, opPayloadEnd)
        val newOpPayload = when (msgType) {
            528 -> rewriteC2CRecallMsgSeq(opPayload)
            732 -> {
                if (opPayload.size > 7) {
                    val rewritten = rewriteGroupRecallMsgSeq(opPayload.copyOfRange(7, opPayload.size))
                    if (rewritten != null) opPayload.copyOfRange(0, 7) + rewritten else null
                } else null
            }
            else -> null
        }
        // LogUtils.d(TAG, "recall push: type=$msgType sub2=$subType2 sub3=$subType3 " +
        //     "size=${buffer.size} rewritten=${newOpPayload != null} meta=${recallMeta?.key}")

        // 由内向外重算 messageBody、qqMessage 的长度，保证改写后的 MsgPush 仍是合法 protobuf
        val newBuffer = if (newOpPayload != null) {
            val body = spliceField(buffer, bodyPayloadStart, opTagStart, opPayloadEnd, newOpPayload)
            val qqMessage = spliceField(buffer, qqPayloadStart, bodyTagStart, bodyPayloadEnd, body)
            spliceField(buffer, 0, qqTagStart, qqPayloadEnd, qqMessage)
        } else null

        return RewriteResult(newBuffer, recallMeta)
    }

    /**
     * 用新的 payload 替换 [tagStart, payloadEnd) 这一个字段，保留原 tag 字节，重写长度前缀
     */
    private fun spliceField(
        buffer: ByteArray,
        regionStart: Int,
        tagStart: Int,
        payloadEnd: Int,
        payload: ByteArray
    ): ByteArray {
        val output = ByteArrayOutputStream(buffer.size + payload.size)
        output.write(buffer, regionStart, tagStart - regionStart)
        output.write(buffer[tagStart].toInt()) // 这几个字段的 tag 都是单字节
        writeVarInt(output, payload.size)
        output.write(payload)
        output.write(buffer, payloadEnd, buffer.size - payloadEnd)
        return output.toByteArray()
    }

    /**
     * 从 qqMessage 子消息中解析 msgType, subSeq 和 operationInfo 位置
     */
    private fun parseMsgPushQQMessage(bytes: ByteArray): MsgPushLayout {
        var msgType = 0
        var subType2 = 0
        var subType3 = 0
        var bodyTagStart = -1
        var bodyPayloadStart = -1
        var bodyPayloadEnd = -1
        var opTagStart = -1
        var opPayloadStart = -1
        var opPayloadEnd = -1
        var index = 0

        while (index < bytes.size) {
            val tagStart = index
            val key = readVarInt(bytes, index) ?: break
            val fieldNumber = key.value ushr 3
            val wireType = key.value and 0x07
            index = key.nextIndex

            when (wireType) {
                0 -> {
                    val value = readVarInt(bytes, index) ?: break
                    index = value.nextIndex
                }
                2 -> {
                    val length = readVarInt(bytes, index) ?: break
                    val subStart = length.nextIndex
                    val subEnd = subStart + length.value

                    when (fieldNumber) {
                        2 -> {
                            // messageContentInfo
                            val (t, s2, s3) = parseMsgTypeAndSubType(bytes.copyOfRange(subStart, subEnd))
                            msgType = t
                            subType2 = s2
                            subType3 = s3
                        }
                        3 -> {
                            // messageBody → 找 operationInfo
                            bodyTagStart = tagStart
                            bodyPayloadStart = subStart
                            bodyPayloadEnd = subEnd
                            val subBytes = bytes.copyOfRange(subStart, subEnd)
                            var si = 0
                            while (si < subBytes.size) {
                                val sTagStart = si
                                val sk = readVarInt(subBytes, si) ?: break
                                val sfn = sk.value ushr 3
                                val swt = sk.value and 0x07
                                si = sk.nextIndex
                                if (sfn == 2 && swt == 2) {  // operationInfo is field 2 of MessageBody
                                    val sl = readVarInt(subBytes, si) ?: break
                                    opTagStart = subStart + sTagStart
                                    opPayloadStart = subStart + sl.nextIndex
                                    opPayloadEnd = subStart + sl.nextIndex + sl.value
                                    break
                                }
                                when (swt) {
                                    0 -> { val sv = readVarInt(subBytes, si) ?: break; si = sv.nextIndex }
                                    1 -> si = (si + 8).coerceAtMost(subBytes.size)
                                    2 -> {
                                        val sl = readVarInt(subBytes, si) ?: break
                                        si = sl.nextIndex + sl.value
                                    }
                                    5 -> si = (si + 4).coerceAtMost(subBytes.size)
                                    else -> break
                                }
                            }
                        }
                    }
                    index = subEnd
                }
                else -> {
                    val skipEnd = when (wireType) {
                        1 -> (index + 8).coerceAtMost(bytes.size)
                        5 -> (index + 4).coerceAtMost(bytes.size)
                        else -> break
                    }
                    index = skipEnd
                }
            }
        }

        return MsgPushLayout(
            msgType, subType2, subType3,
            bodyTagStart, bodyPayloadStart, bodyPayloadEnd,
            opTagStart, opPayloadStart, opPayloadEnd
        )
    }

    /** qqMessage 内各层容器的位置（相对 qqMessage payload 的偏移） */
    private data class MsgPushLayout(
        val msgType: Int,
        val subType2: Int,
        val subType3: Int,
        val bodyTagStart: Int,
        val bodyPayloadStart: Int,
        val bodyPayloadEnd: Int,
        val opTagStart: Int,
        val opPayloadStart: Int,
        val opPayloadEnd: Int
    )

    // ==================== 撤回元数据提取 ====================

    /**
     * 从 operationInfo 字节中提取撤回元数据
     */
    private fun extractRecallMeta(
        buffer: ByteArray,
        payloadStart: Int,
        payloadEnd: Int,
        msgType: Int
    ): RecallMeta? {
        val payload = buffer.copyOfRange(payloadStart, payloadEnd)
        return when (msgType) {
            528 -> extractC2CRecallMeta(payload)
            732 -> {
                if (payload.size > 7) {
                    extractGroupRecallMeta(payload.copyOfRange(7, payload.size))
                } else null
            }
            else -> null
        }
    }

    /**
     * 从 C2CRecallOperationInfo 中提取撤回元数据
     * 结构：C2CRecallOperationInfo(1: info(1: operatorUid, 2: peerUid, 20: msgSeq, ...))
     * 
     * 注意：peerUid 是撤回操作中的聊天对方，当对方撤回时 peerUid 是当前用户的 uid
     * 需要判断哪个 uid 才是真正的聊天对方（peer），与 MsgRecord.getPeerUin() 保持一致
     */
    private fun extractC2CRecallMeta(bytes: ByteArray): RecallMeta? {
        // 定位 info 子消息 (field 1, wire 2)
        val inner = extractLengthDelimited(bytes, 1) ?: return null

        var operatorUid = ""
        var peerUid = ""
        var msgSeq = 0
        var index = 0
        while (index < inner.size) {
            val key = readVarInt(inner, index) ?: break
            val fn = key.value ushr 3
            val wt = key.value and 0x07
            index = key.nextIndex
            when {
                fn == 1 && wt == 2 -> {
                    val l = readVarInt(inner, index) ?: break
                    operatorUid = String(inner, l.nextIndex, l.value, Charsets.UTF_8)
                    index = l.nextIndex + l.value
                }
                fn == 2 && wt == 2 -> {
                    val l = readVarInt(inner, index) ?: break
                    peerUid = String(inner, l.nextIndex, l.value, Charsets.UTF_8)
                    index = l.nextIndex + l.value
                }
                fn == 20 && wt == 0 -> {
                    val v = readVarInt(inner, index) ?: break
                    msgSeq = v.value
                    index = v.nextIndex
                }
                else -> {
                    index = when (wt) {
                        0 -> readVarInt(inner, index)?.nextIndex ?: break
                        1 -> (index + 8).coerceAtMost(inner.size)
                        2 -> {
                            val l = readVarInt(inner, index) ?: break
                            l.nextIndex + l.value
                        }
                        5 -> (index + 4).coerceAtMost(inner.size)
                        else -> break
                    }
                }
            }
        }
        if (peerUid.isEmpty()) return null

        val currentUin = QQCurrentEnv.getCurrentUin()
        val peerUin = FriendTool.getUinFromUid(peerUid)
        val operatorUin = if (operatorUid.isNotEmpty()) FriendTool.getUinFromUid(operatorUid) else ""

        // 如果 peerUid 是当前用户，说明是对方撤回的，用 operatorUid 作为 peer
        // 否则 peerUid 就是对方
        val keyUin = if (peerUin == currentUin) operatorUin else peerUin
        // LogUtils.d(TAG, "c2c meta: peer=$peerUid->$peerUin op=$operatorUid->$operatorUin seq=$msgSeq key=${keyUin}_$msgSeq")

        return RecallMeta(operatorUid, 1, msgSeq, peerKey = keyUin)
    }

    /**
     * 从 GroupRecallOperationInfo 中提取撤回元数据（不含前7字节头部）
     * 结构：GroupRecallOperationInfo(4: peerId, 11: info(1: operatorUid, 3: msgInfo(1: msgSeq, 6: senderUid)))
     */
    private fun extractGroupRecallMeta(bytes: ByteArray): RecallMeta? {
        var groupUin: String? = null
        var operatorUid: String? = null
        var senderUid = ""
        var msgSeq = 0
        var index = 0
        while (index < bytes.size) {
            val key = readVarInt(bytes, index) ?: break
            val fn = key.value ushr 3
            val wt = key.value and 0x07
            index = key.nextIndex
            when {
                fn == 4 && wt == 0 -> {
                    val value = readVarInt(bytes, index) ?: break
                    groupUin = value.value.toString()
                    index = value.nextIndex
                }
                fn == 11 && wt == 2 -> {
                    val length = readVarInt(bytes, index) ?: break
                    val subStart = length.nextIndex
                    val subEnd = subStart + length.value
                    val subBytes = bytes.copyOfRange(subStart, subEnd)
                    var si = 0
                    while (si < subBytes.size) {
                        val sk = readVarInt(subBytes, si) ?: break
                        val sfn = sk.value ushr 3
                        val swt = sk.value and 0x07
                        si = sk.nextIndex
                        when {
                            sfn == 1 && swt == 2 -> {
                                val sl = readVarInt(subBytes, si) ?: break
                                operatorUid = String(subBytes, sl.nextIndex, sl.value, Charsets.UTF_8)
                                si = sl.nextIndex + sl.value
                            }
                            sfn == 3 && swt == 2 -> {
                                // msgInfo 嵌套消息
                                val sl = readVarInt(subBytes, si) ?: break
                                val ms = sl.nextIndex
                                val me = ms + sl.value
                                val msgInfoBytes = subBytes.copyOfRange(ms, me)
                                var mi = 0
                                while (mi < msgInfoBytes.size) {
                                    val mk = readVarInt(msgInfoBytes, mi) ?: break
                                    val mfn = mk.value ushr 3
                                    val mwt = mk.value and 0x07
                                    mi = mk.nextIndex
                                    if (mfn == 1 && mwt == 0) {
                                        val mv = readVarInt(msgInfoBytes, mi) ?: break
                                        msgSeq = mv.value
                                        mi = mv.nextIndex
                                    } else if (mfn == 6 && mwt == 2) {
                                        val mv = readVarInt(msgInfoBytes, mi) ?: break
                                        senderUid = String(msgInfoBytes, mv.nextIndex, mv.value, Charsets.UTF_8)
                                        mi = mv.nextIndex + mv.value
                                    } else {
                                        mi = skipProtoField(msgInfoBytes, mi, mwt) ?: break
                                    }
                                }
                                si = me
                            }
                            else -> {
                                si = skipProtoField(subBytes, si, swt) ?: break
                            }
                        }
                    }
                    index = subEnd
                }
                else -> {
                    index = skipProtoField(bytes, index, wt) ?: break
                }
            }
        }
        if (groupUin == null || operatorUid == null) return null
        return RecallMeta(operatorUid, 2, msgSeq, groupUin, senderUid = senderUid)
    }

    /**
     * 跳过 protobuf 字段，返回下一个字段的起始位置
     */
    private fun skipProtoField(bytes: ByteArray, index: Int, wireType: Int): Int? {
        return when (wireType) {
            0 -> skipVarInt(bytes, index)
            1 -> (index + 8).coerceAtMost(bytes.size)
            2 -> {
                val length = readVarInt(bytes, index) ?: return null
                length.nextIndex + length.value
            }
            5 -> (index + 4).coerceAtMost(bytes.size)
            else -> null
        }
    }

    /**
     * 修改 C2CRecallOperationInfo 中的 msgSeq 为 1
     * 结构：C2CRecallOperationInfo(1: info(1 operatorUid, 2 peerUid, 5 msgTime, 6 msgRandom, 20 msgSeq))
     */
    private fun rewriteC2CRecallMsgSeq(bytes: ByteArray): ByteArray? {
        var index = 0
        while (index < bytes.size) {
            val key = readVarInt(bytes, index) ?: break
            val fn = key.value ushr 3
            val wt = key.value and 0x07
            val tagStart = index
            index = key.nextIndex

            if (fn == 1 && wt == 2) {
                // info 嵌套消息 (field 1)，进入内部改 msgSeq (field 20)
                val length = readVarInt(bytes, index) ?: break
                val subStart = length.nextIndex
                val subEnd = subStart + length.value
                val subBytes = bytes.copyOfRange(subStart, subEnd)

                // msgSeq (20) 改为 1，msgRandom (6) 置 0，让内核按这两个标识都定位不到原消息
                var newSubBytes = subBytes
                rewriteMsgSeqField(newSubBytes, 20)?.let { newSubBytes = it }
                rewriteMsgSeqField(newSubBytes, 6, 0)?.let { newSubBytes = it }
                if (newSubBytes === subBytes) return null

                val output = ByteArrayOutputStream(bytes.size)
                output.write(bytes, 0, tagStart)
                writeVarInt(output, (fn shl 3) or 2)
                writeVarInt(output, newSubBytes.size)
                output.write(newSubBytes)
                output.write(bytes, subEnd, bytes.size - subEnd)
                return output.toByteArray()
            }
            index = when (wt) {
                0 -> readVarInt(bytes, index)?.nextIndex ?: break
                1 -> (index + 8).coerceAtMost(bytes.size)
                2 -> {
                    val l = readVarInt(bytes, index) ?: break
                    l.nextIndex + l.value
                }
                5 -> (index + 4).coerceAtMost(bytes.size)
                else -> break
            }
        }
        return null
    }

    /**
     * 读取指定字段 (wire type 2) 的 length-delimited 内容字节
     */
    private fun extractLengthDelimited(bytes: ByteArray, targetField: Int): ByteArray? {
        var index = 0
        while (index < bytes.size) {
            val key = readVarInt(bytes, index) ?: break
            val fn = key.value ushr 3
            val wt = key.value and 0x07
            index = key.nextIndex

            if (fn == targetField && wt == 2) {
                val length = readVarInt(bytes, index) ?: break
                val start = length.nextIndex
                val end = start + length.value
                if (end > bytes.size) return null
                return bytes.copyOfRange(start, end)
            }
            index = when (wt) {
                0 -> readVarInt(bytes, index)?.nextIndex ?: break
                1 -> (index + 8).coerceAtMost(bytes.size)
                2 -> {
                    val l = readVarInt(bytes, index) ?: break
                    l.nextIndex + l.value
                }
                5 -> (index + 4).coerceAtMost(bytes.size)
                else -> break
            }
        }
        return null
    }

    /**
     * 修改 GroupRecallOperationInfo 中的 msgSeq 为 1
     * 结构：GroupRecallOperationInfo(4: peerId, 11: info(1: operatorUid, 3: msgInfo(1: msgSeq)), 37: msgSeq)
     */
    private fun rewriteGroupRecallMsgSeq(bytes: ByteArray): ByteArray? {
        var index = 0
        while (index < bytes.size) {
            val key = readVarInt(bytes, index) ?: break
            val fn = key.value ushr 3
            val wt = key.value and 0x07
            val tagStart = index
            index = key.nextIndex

            if (fn == 11 && wt == 2) {
                // info 嵌套消息 (field 11)，进入内部找 msgInfo (field 3)
                val length = readVarInt(bytes, index) ?: break
                val subStart = length.nextIndex
                val subEnd = subStart + length.value
                val subBytes = bytes.copyOfRange(subStart, subEnd)

                val newSubBytes = rewriteMsgInfoSeq(subBytes) ?: return null

                val output = ByteArrayOutputStream(bytes.size)
                output.write(bytes, 0, tagStart)
                writeVarInt(output, (fn shl 3) or 2)
                writeVarInt(output, newSubBytes.size)
                output.write(newSubBytes)
                output.write(bytes, subEnd, bytes.size - subEnd)
                // 顶层的 msgSeq (field 37) 若存在也一并改为 1
                return rewriteMsgSeqField(output.toByteArray(), 37) ?: output.toByteArray()
            }
            index = when (wt) {
                0 -> readVarInt(bytes, index)?.nextIndex ?: break
                1 -> (index + 8).coerceAtMost(bytes.size)
                2 -> {
                    val l = readVarInt(bytes, index) ?: break
                    l.nextIndex + l.value
                }
                5 -> (index + 4).coerceAtMost(bytes.size)
                else -> break
            }
        }
        return null
    }

    /**
     * 在 info 消息中找 msgInfo (field 3)，然后找 msgSeq (field 1) 并设为 1
     */
    private fun rewriteMsgInfoSeq(bytes: ByteArray): ByteArray? {
        var index = 0
        while (index < bytes.size) {
            val key = readVarInt(bytes, index) ?: break
            val fn = key.value ushr 3
            val wt = key.value and 0x07
            val tagStart = index
            index = key.nextIndex

            if (fn == 3 && wt == 2) {
                // msgInfo 嵌套消息 (field 3)
                val length = readVarInt(bytes, index) ?: break
                val subStart = length.nextIndex
                val subEnd = subStart + length.value
                val subBytes = bytes.copyOfRange(subStart, subEnd)

                val newSubBytes = rewriteMsgSeqField(subBytes, 1) ?: return null

                val output = ByteArrayOutputStream(bytes.size)
                output.write(bytes, 0, tagStart)
                writeVarInt(output, (fn shl 3) or 2)
                writeVarInt(output, newSubBytes.size)
                output.write(newSubBytes)
                output.write(bytes, subEnd, bytes.size - subEnd)
                return output.toByteArray()
            }
            index = when (wt) {
                0 -> readVarInt(bytes, index)?.nextIndex ?: break
                1 -> (index + 8).coerceAtMost(bytes.size)
                2 -> {
                    val l = readVarInt(bytes, index) ?: break
                    l.nextIndex + l.value
                }
                5 -> (index + 4).coerceAtMost(bytes.size)
                else -> break
            }
        }
        return null
    }

    /**
     * 将消息中的 msgSeq 字段（field 1, wire type 0）设为 1
     */
    private fun rewriteMsgSeqField(bytes: ByteArray, targetField: Int, value: Int = 1): ByteArray? {
        var index = 0
        while (index < bytes.size) {
            val key = readVarInt(bytes, index) ?: break
            val fn = key.value ushr 3
            val wt = key.value and 0x07
            index = key.nextIndex

            if (fn == targetField && wt == 0) {
                // 找到目标字段，改写其值（只重写这一层，外层长度由调用方重算）
                val oldValue = readVarInt(bytes, index) ?: return null
                val output = ByteArrayOutputStream(bytes.size)
                output.write(bytes, 0, index)
                writeVarInt(output, value)
                output.write(bytes, oldValue.nextIndex, bytes.size - oldValue.nextIndex)
                return output.toByteArray()
            }

            index = when (wt) {
                0 -> readVarInt(bytes, index)?.nextIndex ?: break
                1 -> (index + 8).coerceAtMost(bytes.size)
                2 -> {
                    val l = readVarInt(bytes, index) ?: break
                    l.nextIndex + l.value
                }
                5 -> (index + 4).coerceAtMost(bytes.size)
                else -> break
            }
        }
        return null
    }

    // ==================== 撤回者名称解析 ====================

    /**
     * 异步解析撤回者显示名，结果写回 recallOperatorNames 并刷新界面标签。
     * 群聊取群名片/群昵称；私聊取好友备注/昵称；本人撤回统一显示「你」
     */
    private fun resolveRecallOperatorName(meta: RecallMeta) {
        nameResolveExecutor.execute {
            val name = try {
                lookupRecallOperatorName(meta)
            } catch (e: Exception) {
                LogUtils.e(TAG, "lookupRecallOperatorName error: ${e.message}")
                null
            }
            if (!name.isNullOrEmpty() && recallOperatorNames.putIfAbsent(meta.key, name) == null) {
                mainHandler.post { refreshVisibleRecallLabels() }
            }
        }
    }

    private fun lookupRecallOperatorName(meta: RecallMeta): String? {
        var currentUin = QQCurrentEnv.getCurrentUin().orEmpty()
        val currentUid = QQCurrentEnv.getCurrentUid()

        // QQCurrentEnv.getCurrentUid() 在不同版本可能取不到，用 uin 反查兜底
        val selfUids = HashSet<String>()
        if (!currentUid.isNullOrEmpty()) selfUids.add(currentUid)
        if (currentUin.isNotEmpty()) {
            val uidFromUin = FriendTool.getUidFromUin(currentUin)
            if (!uidFromUin.isNullOrEmpty() && FriendTool.isValidUid(uidFromUin)) {
                selfUids.add(uidFromUin)
            }
        }
        // uin 没取到时用 uid 反查兜底
        if (currentUin.isEmpty()) {
            val selfUid = selfUids.firstOrNull() ?: ""
            if (selfUid.isNotEmpty()) {
                val uinFromUid = FriendTool.getUinFromUid(selfUid) ?: ""
                if (FriendTool.isValidUin(uinFromUid)) currentUin = uinFromUid
            }
        }

        val operatorUin = resolveOperatorUin(meta.operatorUid)
        val operatorIsSelf = (meta.operatorUid.isNotEmpty() && selfUids.contains(meta.operatorUid)) ||
            (operatorUin.isNotEmpty() && currentUin.isNotEmpty() && operatorUin == currentUin)

        if (meta.chatType != 2) {
            // 私聊只能撤回自己发的消息，撤回人就是发送者
            return NAME_SELF
        }

        // 群聊：撤回人和消息发送者是同一个人就显示自己
        if (meta.senderUid.isNotEmpty() && meta.senderUid == meta.operatorUid) return NAME_SELF
        if (operatorIsSelf) return NAME_SELF_RECALL_OTHER

        val groupUin = meta.groupUin ?: return null
        if (operatorUin.isNotEmpty()) {
            val memberName = try {
                TroopTool.getMemberInfo(groupUin, operatorUin).uinName
            } catch (_: Exception) {
                ""
            }
            if (!memberName.isNullOrEmpty()) return memberName
        }
        return lookupFriendName(meta.operatorUid)
    }

    private fun resolveOperatorUin(operatorUid: String): String {
        if (operatorUid.isEmpty()) return ""
        val cached = FriendTool.getUinFromUidWithCache(operatorUid) ?: ""
        if (cached.isNotEmpty()) return cached
        val direct = FriendTool.getUinFromUid(operatorUid) ?: ""
        return if (FriendTool.isValidUin(direct)) direct else ""
    }

    /**
     * 判定撤回操作者是不是自己（用于「别人的消息被我撤回」）
     */
    private fun isSelfOperator(meta: RecallMeta): Boolean {
        val operatorUid = meta.operatorUid
        if (operatorUid.isEmpty()) return false
        val currentUid = QQCurrentEnv.getCurrentUid()
        if (!currentUid.isNullOrEmpty() && operatorUid == currentUid) return true
        val currentUin = QQCurrentEnv.getCurrentUin().orEmpty()
        if (currentUin.isEmpty()) return false
        val uidFromUin = FriendTool.getUidFromUin(currentUin)
        if (!uidFromUin.isNullOrEmpty() && uidFromUin == operatorUid) return true
        val operatorUin = resolveOperatorUin(operatorUid)
        return operatorUin.isNotEmpty() && operatorUin == currentUin
    }

    /**
     * 判定撤回人和发消息人是不是同一个人：是就显示「自己」
     */
    private fun isSenderRecall(meta: RecallMeta, msgRecord: Any): Boolean {
        if (meta.operatorUid.isEmpty()) return false
        val senderUid = try {
            ReflectUtils.callMethod(msgRecord, "getSenderUid") as? String
        } catch (_: Exception) {
            null
        }
        if (senderUid.isNullOrEmpty()) return false
        return senderUid == meta.operatorUid
    }

    /** 好友备注优先，其次好友昵称；查不到返回 null */
    private fun lookupFriendName(uid: String): String? {
        if (uid.isEmpty()) return null
        return try {
            val service = QQServiceHelper.getApi(IFriendsInfoService::class.java) ?: return null
            val remark = service.getRemarkWithUid(uid, "")
            if (!remark.isNullOrEmpty()) return remark
            val nick = service.getNickWithUid(uid, "")
            if (!nick.isNullOrEmpty()) return nick
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun buildRecallPromptText(key: String): String {
        val name = recallOperatorNames[key] ?: return "消息已撤回"
        return when (name) {
            NAME_SELF -> "消息已被自己撤回"
            NAME_SELF_RECALL_OTHER -> "消息已被我撤回"
            else -> "消息已被${name}撤回"
        }
    }

    // ==================== AIO 消息视图 Hook（已撤回提示） ====================

    private var aioViewHookDone = false

    /**
     * Hook AIO 消息视图更新，用于在撤回消息上添加「已撤回」提示标签
     */
    private fun hookAIOMsgUpdate() {
        if (aioViewHookDone) return
        val hostCL = ReflectUtils.hostClassLoader ?: return
        try {
            val vbClass = XposedHelpers.findClass(
                "com.tencent.mobileqq.aio.msglist.holder.AIOBubbleMsgItemVB",
                hostCL
            )
            val mviUiStateClass = XposedHelpers.findClass(
                "com.tencent.mvi.base.mvi.MviUIState",
                hostCL
            )
            vbClass.hookClassMethod("handleUIState", arrayOf(mviUiStateClass),
                null
            ) { param -> onAIOMsgUpdate(param) }
            aioViewHookDone = true
        } catch (e: Exception) {
            LogUtils.e(TAG, "hookAIOMsgUpdate failed: ${e.message}")
        }
    }

    /**
     * AIO 消息视图更新回调：检查是否为已撤回消息，添加提示标签
     */
    private fun onAIOMsgUpdate(param: XC_MethodHook.MethodHookParam) {
        try {
            applyRecallLabel(param.thisObject)
        } catch (e: Exception) {
            LogUtils.e(TAG, "onAIOMsgUpdate: error - ${e.message}")
        }
    }

    /**
     * 给一条消息视图加上或摘掉「已撤回」标签；视图绑定和撤回推送到达时都走这里
     */
    private fun applyRecallLabel(vb: Any) {
        if (!isEnabled()) return

        // 获取消息视图：优先用 e 字段（实际内容视图），备选 getHostView()
        val itemView = getVBView(vb) ?: return
        val rootView = itemView as? ViewGroup ?: return

        // 记录视图所属的 VB，撤回推送到达时可直接对可见消息打标签，不依赖列表重新绑定
        if (rootView.getTag(VB_OWNER_ID) !== vb) {
            rootView.setTag(VB_OWNER_ID, vb)
        }

        // 记录最近一次绑定的消息根视图，据此定位当前会话的消息列表
        if (lastAioRoot?.get() !== rootView) {
            lastAioRoot = WeakReference(rootView)
        }

        // 仅在列表未缓存时尝试捕获（避免每次消息更新都遍历视图树）
        if (currentAIOList?.get() == null) {
            captureAIOList(rootView)
        }

        val existing = rootView.getTag(RECALL_PROMPT_VIEW_ID) as? View

        // 没有撤回记录时直接返回，避免无谓的反射
        if (recallMetaMap.isEmpty()) {
            removeRecallPromptView(rootView, existing)
            return
        }

        // 获取 AIOMsgItem 字段（按 Class 缓存，命中后不再扫描字段）
        val aioMsgItem = findAioMsgItem(vb) ?: return

        // 获取 msgRecord
        val msgRecord = ReflectUtils.callMethod(aioMsgItem, "getMsgRecord") ?: return

        // 获取 peerUid 和 msgSeq
        val peerUinLong = ReflectUtils.callMethod(msgRecord, "getPeerUin") as? Long
        val msgSeqLong = ReflectUtils.callMethod(msgRecord, "getMsgSeq") as? Long
        if (peerUinLong == null || msgSeqLong == null) return
        val peerUin = peerUinLong.toString()
        val msgSeq = msgSeqLong.toInt()

        val lookupKey = "${peerUin}_$msgSeq"
        val recallMeta = recallMetaMap[lookupKey]
        val matched = recallMeta != null

        if (matched && !isRecallableMessage(rootView, msgRecord, existing)) {
            return
        }

        if (!matched) {
            // 视图被复用给了一条未撤回的消息：残留的标签必须摘掉，否则会标到别的消息上
            removeRecallPromptView(rootView, existing)
            return
        }

        // 撤回人就是消息发送者时直接显示自己，不依赖全局账号缓存
        if (recallMeta != null) {
            if (isSenderRecall(recallMeta, msgRecord)) {
                recallOperatorNames[lookupKey] = NAME_SELF
            } else {
                val currentName = recallOperatorNames[lookupKey]
                if (currentName != NAME_SELF && currentName != NAME_SELF_RECALL_OTHER && isSelfOperator(recallMeta)) {
                    recallOperatorNames[lookupKey] = NAME_SELF_RECALL_OTHER
                }
            }
        }

        // 防止重复添加（tag 查找 O(1)，不再遍历子树）；已有标签时同步文字（撤回者名称异步解析完成后会更新）
        val promptText = buildRecallPromptText(lookupKey)
        if (existing is TextView && existing.parent === rootView) {
            if (existing.text?.toString() != promptText) existing.text = promptText
            return
        }

        // 添加「已撤回」提示标签
        addRecallPromptView(rootView, promptText)
    }

    /**
     * 排除不是「一条被撤回的消息」的条目：灰色系统提示、刚发出的消息
     */
    private fun isRecallableMessage(rootView: ViewGroup, msgRecord: Any, promptView: View?): Boolean {
        try {
            // 灰色系统提示（撤回提示、进群提示等）的 msgType 是 528 / 732，没有可标记的内容
            val msgType = ReflectUtils.callMethod(msgRecord, "getMsgType") as? Int
            if (msgType == MSG_TYPE_C2C_TIP || msgType == MSG_TYPE_GROUP_TIP) return false

            // 发送不到 2 秒的消息不判断，避免误判
            val msgTime = ReflectUtils.callMethod(msgRecord, "getMsgTime") as? Long
            if (msgTime != null && System.currentTimeMillis() / 1000 - msgTime < 2) return false
        } catch (_: Exception) {}

        // 灰色提示的根视图只有一两个子 View，正常消息的根视图有头像、昵称、内容等多个槽位
        var slots = 0
        for (i in 0 until rootView.childCount) {
            if (rootView.getChildAt(i) !== promptView) slots++
        }
        return slots >= 5
    }

    private fun removeRecallPromptView(rootView: ViewGroup, existing: View?) {
        if (existing == null) return
        (existing.parent as? ViewGroup)?.removeView(existing)
        if (rootView.getTag(RECALL_PROMPT_VIEW_ID) === existing) {
            rootView.setTag(RECALL_PROMPT_VIEW_ID, null)
        }
    }

    /**
     * 撤回推送到达后，直接给当前可见的消息视图打标签，不依赖列表重新绑定
     */
    private fun refreshVisibleRecallLabels() {
        try {
            val list = currentAIOList?.get()
            if (list == null || !list.isAttachedToWindow) {
                triggerAIORefresh()
                return
            }
            var handled = 0
            for (i in 0 until list.childCount) {
                val child = list.getChildAt(i) ?: continue
                val vb = findViewBinderOwner(child, 0) ?: continue
                applyRecallLabel(vb)
                handled++
            }
            // 一个可见消息都没处理过（列表刚打开还没走绑定），退回让列表重新绑定
            if (handled == 0) triggerAIORefresh()
        } catch (e: Exception) {
            LogUtils.e(TAG, "refreshVisibleRecallLabels: error - ${e.message}")
        }
    }

    /** 在消息条目的视图树里找打了 VB_OWNER 标记的根视图 */
    private fun findViewBinderOwner(view: View, depth: Int): Any? {
        view.getTag(VB_OWNER_ID)?.let { return it }
        if (depth >= 8 || view !is ViewGroup) return null
        for (i in 0 until view.childCount) {
            val child = view.getChildAt(i) ?: continue
            val owner = findViewBinderOwner(child, depth + 1)
            if (owner != null) return owner
        }
        return null
    }

    /**
     * 从 AIOBubbleMsgItemVB 获取视图，优先使用 e 字段
     */
    private fun getVBView(thisObject: Any): View? {
        // 策略1：反射获取 e 字段（private final android.view.View），字段查找走 ClassUtils 缓存
        try {
            val field = ClassUtils.findFieldOrNull(thisObject.javaClass, "e")
            if (field != null) {
                val view = field.get(thisObject) as? View
                if (view != null) return view
            }
        } catch (_: Exception) {}

        // 策略2：调用 getHostView()
        try {
            return ReflectUtils.callMethod(thisObject, "getHostView") as? View
        } catch (_: Exception) {}

        return null
    }

    /**
     * 捕获当前 AIO 的消息列表及其 Adapter
     */
    private fun captureAIOList(view: View) {
        try {
            val hadList = currentAIOList?.get() != null

            // 策略1：从当前 view 向上遍历父链
            if (findMsgListInParentChain(view)) {
                if (!hadList) refreshVisibleRecallLabels()
                return
            }

            // 策略2：view 可能还没 attach，尝试从 Activity 的 decorView 中查找
            val activity = tryGetActivity(view)
            if (activity != null) {
                try {
                    val window = ReflectUtils.callMethod(activity, "getWindow")
                    if (window != null) {
                        val decorView = ReflectUtils.callMethod(window, "getDecorView") as? ViewGroup
                        if (decorView != null && findMsgListInTree(decorView, 0)) {
                            if (!hadList) refreshVisibleRecallLabels()
                            return
                        }
                    }
                } catch (_: Exception) {}
            }
        } catch (e: Exception) {
            LogUtils.e(TAG, "captureAIOList: error - ${e.message}")
        }
    }

    /** 绑定视图的最近一层 RecyclerView 祖先就是消息列表 */
    private fun findMsgListInParentChain(view: View): Boolean {
        var parent: Any? = view.parent
        var depth = 0
        while (parent != null && depth < 50) {
            if (parent is ViewGroup && isRecyclerView(parent)) {
                bindMsgList(parent)
                return true
            }
            parent = (parent as? ViewGroup)?.parent
            depth++
        }
        return false
    }

    /**
     * 在 ViewGroup 树中递归查找消息列表。
     * 界面里还有通知列表、表情推荐等 RecyclerView，所以必须按条目类型确认是消息列表
     */
    private fun findMsgListInTree(root: ViewGroup, depth: Int): Boolean {
        if (depth > 30) return false
        for (i in 0 until root.childCount) {
            val child = root.getChildAt(i) ?: continue
            if (child is ViewGroup && isRecyclerView(child) && hasMsgItemChild(child)) {
                bindMsgList(child)
                return true
            }
            if (child is ViewGroup) {
                if (findMsgListInTree(child, depth + 1)) return true
            }
        }
        return false
    }

    private fun bindMsgList(list: ViewGroup) {
        val adapter = ReflectUtils.callMethod(list, "getAdapter") ?: return
        currentAIOList = WeakReference(list)
        currentAIOAdapter = WeakReference(adapter)
    }

    private fun hasMsgItemChild(list: ViewGroup): Boolean {
        for (i in 0 until list.childCount) {
            val name = list.getChildAt(i)?.javaClass?.name ?: continue
            if (name.contains("aio.holder.template") || name.contains("aio.msglist")) return true
        }
        return false
    }

    /**
     * QQ 的消息列表是 androidx.recyclerview.widget.AIORecycleView，按类名匹配 "RecyclerView" 会漏掉它，
     * 所以用宿主类加载器里的 RecyclerView 类型做 instanceof
     */
    private fun isRecyclerView(view: View): Boolean {
        // 系统 View 的 classLoader 为 null，直接走类名回退；不用 XposedHelpers，避免找不到类时打印整段堆栈
        val loader = view.javaClass.classLoader ?: return view.javaClass.name.contains("Recycle")
        return try {
            Class.forName("androidx.recyclerview.widget.RecyclerView", false, loader).isInstance(view)
        } catch (_: Exception) {
            view.javaClass.name.contains("Recycle")
        }
    }

    /**
     * 尝试从 view 获取所属的 Activity
     */
    private fun tryGetActivity(view: View): Any? {
        try {
            val visited = HashSet<Any>()
            var ctx: Any? = view.context
            while (ctx != null && visited.add(ctx)) {
                val name = ctx.javaClass.name
                if (name.contains("Activity")) {
                    return ctx
                }
                ctx = try {
                    ReflectUtils.callMethod(ctx, "getBaseContext")
                } catch (_: Exception) { null }
            }
        } catch (_: Exception) {}
        return null
    }

    /**
     * 让消息列表重新绑定可见条目（兜底：正常情况下撤回推送到达后直接打标签，不走这里）
     */
    private fun triggerAIORefresh() {
        try {
            lastAioRoot?.get()?.takeIf { it.isAttachedToWindow }?.let {
                findMsgListInParentChain(it)
            }
            val adapter = currentAIOAdapter?.get()
            if (adapter == null) {
                return
            }
            ReflectUtils.callMethod(adapter, "notifyDataSetChanged")
        } catch (_: Exception) {}
    }

    /**
     * 在消息根视图中添加「已撤回」提示标签
     */
    private fun addRecallPromptView(rootView: ViewGroup, promptText: String) {
        val context = rootView.context
        val textView = TextView(context).apply {
            text = promptText
            textSize = 12f
            setTextColor(0xFF12B7F5.toInt()) // QQ蓝
            gravity = Gravity.CENTER
            id = RECALL_PROMPT_VIEW_ID
            isClickable = false
        }
        // 根视图是 FrameLayout 时贴底显示，避免盖住昵称行
        val params = if (rootView is FrameLayout) {
            FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
            )
        } else {
            ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }
        rootView.addView(textView, params)
        rootView.setTag(RECALL_PROMPT_VIEW_ID, textView)
    }

    /**
     * 在对象中查找 AIOMsgItem 字段的值；字段本身按 Class 缓存，命中后不再扫描字段
     */
    private fun findAioMsgItem(obj: Any): Any? {
        val clazz = obj.javaClass
        val cached = aioMsgItemFieldCache[clazz]
        val field: java.lang.reflect.Field = when {
            cached === FIELD_NOT_FOUND -> return null
            cached != null -> cached as java.lang.reflect.Field
            else -> {
                val found = findFirstFieldOfType(clazz, AIO_MSG_ITEM_CLASS)
                aioMsgItemFieldCache.putIfAbsent(clazz, found ?: FIELD_NOT_FOUND)
                found
            }
        } ?: return null
        return try {
            field.get(obj)
        } catch (_: Exception) {
            null
        }
    }

    /**
     * 在类及其父类中查找第一个指定类型的字段
     */
    private fun findFirstFieldOfType(clazz: Class<*>, typeName: String): java.lang.reflect.Field? {
        try {
            val hostCL = ReflectUtils.hostClassLoader ?: return null
            val targetType = XposedHelpers.findClass(typeName, hostCL)
            var current: Class<*>? = clazz
            while (current != null) {
                for (field in current.declaredFields) {
                    if (targetType.isAssignableFrom(field.type)) {
                        field.isAccessible = true
                        return field
                    }
                }
                current = current.superclass
            }
        } catch (e: Exception) {
            // ignore
        }
        return null
    }

    // ==================== VarInt 工具 ====================

    data class ProtoVarInt(val value: Int, val nextIndex: Int)

    private fun readVarInt(bytes: ByteArray, startIndex: Int): ProtoVarInt? {
        // 用 Long 累加以支持 10 字节的 int64 varint（uid 等字段），超出 Int 的部分截断，只保证跳过长度正确
        var result = 0L
        var shift = 0
        var index = startIndex
        while (index < bytes.size && shift < 64) {
            val byte = bytes[index].toInt() and 0xFF
            result = result or ((byte and 0x7F).toLong() shl shift)
            index++
            if ((byte and 0x80) == 0) {
                return ProtoVarInt(result.toInt(), index)
            }
            shift += 7
        }
        return null
    }

    private fun skipVarInt(bytes: ByteArray, startIndex: Int): Int? {
        var index = startIndex
        while (index < bytes.size) {
            if ((bytes[index].toInt() and 0x80) == 0) {
                return index + 1
            }
            index++
        }
        return null
    }

    private fun writeVarInt(output: ByteArrayOutputStream, value: Int) {
        var v = value
        while (v and 0xFFFFFF80.toInt() != 0) {
            output.write((v and 0x7F) or 0x80)
            v = v ushr 7
        }
        output.write(v and 0x7F)
    }

    // ==================== 调试工具 ====================

    private fun ByteArray.toHex(): String {
        return joinToString("") { String.format("%02X", it) }
    }

    private fun dumpProtoFields(bytes: ByteArray): String {
        val sb = StringBuilder()
        var index = 0
        while (index < bytes.size) {
            val key = readVarInt(bytes, index) ?: break
            val fn = key.value ushr 3
            val wt = key.value and 0x07
            index = key.nextIndex
            sb.append("f$fn(w$wt)")
            when (wt) {
                0 -> {
                    val v = readVarInt(bytes, index)
                    if (v != null) {
                        sb.append("=${v.value}")
                        index = v.nextIndex
                    } else {
                        // 大整数溢出，跳过该字段
                        index = skipVarInt(bytes, index) ?: break
                    }
                }
                1 -> {
                    if (index + 8 <= bytes.size) {
                        sb.append("=64bit")
                        index += 8
                    } else break
                }
                2 -> {
                    val l = readVarInt(bytes, index) ?: break
                    sb.append("=${l.value}B")
                    index = l.nextIndex + l.value
                }
                5 -> {
                    if (index + 4 <= bytes.size) {
                        sb.append("=32bit")
                        index += 4
                    } else break
                }
                else -> break
            }
            if (index < bytes.size) sb.append(", ")
        }
        return sb.toString()
    }
}