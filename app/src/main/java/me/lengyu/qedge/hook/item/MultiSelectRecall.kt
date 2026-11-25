package me.lengyu.qedge.hook.item

import android.os.Handler
import android.os.Looper
import de.robv.android.xposed.XC_MethodHook
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HookUtils
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import java.lang.reflect.Field
import java.lang.reflect.Method
import java.lang.reflect.Modifier

/**
 * @Author 冷雨
 * @Description 解除群多选撤回上限（移植自 bsh 脚本「解除群多选撤回上限」）
 *
 * 1. 拦截 NtAIOShareActionSheet 中 (String, int) 方法 type=1/3 的弹窗
 * 2. Hook 多选 ActionSheet 的点击回调，action==228（撤回）时遍历选中消息逐条撤回
 */
@HookItemAnnotation(
    value = "解除群多选撤回上限",
    category = "item",
    tag = "聊天功能",
    desc = "多选消息后点击撤回，一次性撤回全部选中消息，绕过 QQ 的多选撤回上限"
)
object MultiSelectRecall : BaseSwitchHookItem() {

    private const val TAG = "MultiSelectRecall"
    private const val SP_KEY = "multi_select_recall"

    private const val CLS_SHARE_ACTION_SHEET = "com.tencent.qqnt.aio.helper.multiselect.NtAIOShareActionSheet"
    private const val CLS_ACTION_SHEET_ITEM = "com.tencent.mobileqq.utils.ShareActionSheetBuilder\$ActionSheetItem"
    private const val CLS_SHARE_ACTION_SHEET_VIEW = "com.tencent.mobileqq.widget.share.ShareActionSheet"
    private const val CLS_AIO_MSG_ITEM = "com.tencent.mobileqq.aio.msg.AIOMsgItem"
    private const val CLS_QROUTE = "com.tencent.mobileqq.qroute.QRoute"
    private const val CLS_IMSG_SERVICE = "com.tencent.qqnt.msg.api.IMsgService"
    private const val CLS_CONTACT = "com.tencent.qqnt.kernelpublic.nativeinterface.Contact"

    private const val RECALL_ACTION = 228
    private const val RECALL_INTERVAL_MS = 1500L

    @Volatile
    private var lastRecallTime = 0L

    private val mainHandler by lazy { Handler(Looper.getMainLooper()) }

    private fun isEnabled() = ModuleConfig.getBoolean(SP_KEY, false)

    override fun onInit(): Boolean = true

    override fun onHook() {
        hookZ()
        hookOnItemClick()
    }

    // ==================== hook z(String, int) ====================

    private fun hookZ() {
        val clz = ReflectUtils.findClassIfExists(CLS_SHARE_ACTION_SHEET)
        if (clz == null) {
            LogUtils.e(TAG, "hookZ: 找不到 NtAIOShareActionSheet")
            return
        }

        for (m in clz.declaredMethods) {
            val params = m.parameterTypes
            if (params.size == 2 &&
                params[0] == String::class.java &&
                params[1] == Int::class.javaPrimitiveType &&
                m.returnType == Void.TYPE &&
                !Modifier.isStatic(m.modifiers)
            ) {
                HookUtils.hookBefore(m) { param ->
                    if (!isEnabled()) return@hookBefore
                    onZHook(param)
                }
            }
        }
    }

    private fun onZHook(param: XC_MethodHook.MethodHookParam) {
        try {
            val args = param.args ?: return
            if (args.size < 2) return
            val type = args[1] as? Int ?: return
            if (type == 1 || type == 3) {
                // 拦截多选撤回数量上限的提示/二次确认弹窗
                param.result = null
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "onZHook 异常: $t")
        }
    }

    // ==================== hook onItemClick ====================

    private fun hookOnItemClick() {
        val clz = ReflectUtils.findClassIfExists(CLS_SHARE_ACTION_SHEET)
        if (clz == null) {
            LogUtils.e(TAG, "找不到目标类")
            return
        }
        val itemClz = ReflectUtils.findClassIfExists(CLS_ACTION_SHEET_ITEM)
        val sheetClz = ReflectUtils.findClassIfExists(CLS_SHARE_ACTION_SHEET_VIEW)
        if (itemClz == null || sheetClz == null) {
            LogUtils.e(TAG, "找不到 ActionSheetItem / ShareActionSheet")
            return
        }

        val method = clz.declaredMethods.firstOrNull {
            val params = it.parameterTypes
            params.size == 2 && params[0] == itemClz && params[1] == sheetClz
        }
        if (method == null) {
            LogUtils.e(TAG, "找不到 onItemClick")
            return
        }

        HookUtils.hookAfter(method) { param ->
            if (!isEnabled()) return@hookAfter
            onHookAfter(param)
        }
    }

    private fun onHookAfter(param: XC_MethodHook.MethodHookParam) {
        try {
            val args = param.args
            if (args == null || args.isEmpty() || args[0] == null) return

            val action = getAction(args[0])
            if (action != RECALL_ACTION) return

            val now = System.currentTimeMillis()
            if (now - lastRecallTime < RECALL_INTERVAL_MS) return
            lastRecallTime = now

            val sheet = param.thisObject ?: return

            Thread({ doRecallAll(sheet) }, "QEdge-MultiSelectRecall").start()
        } catch (t: Throwable) {
            LogUtils.e(TAG, "onHookAfter 异常: $t")
        }
    }

    /** ActionSheetItem 的 action 字段可能被混淆，按字段名取不到时退化为取首个大于 0 的 int 字段 */
    private fun getAction(item: Any): Int {
        try {
            val v = ReflectUtils.getFieldValue(item, "action")
            if (v is Int) return v
        } catch (_: Throwable) {
        }

        try {
            var clz: Class<*>? = item.javaClass
            while (clz != null && clz != Any::class.java) {
                for (f: Field in clz.declaredFields) {
                    if (f.type == Int::class.javaPrimitiveType) {
                        f.isAccessible = true
                        val value = f.getInt(item)
                        if (value > 0) return value
                    }
                }
                clz = clz.superclass
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "getAction 异常: $t")
        }
        return -1
    }

    // ==================== 批量撤回 ====================

    private fun doRecallAll(sheet: Any) {
        try {
            val list = findMsgList(sheet)
            if (list == null) {
                LogUtils.e(TAG, "找不到消息列表")
                return
            }
            if (list.isEmpty()) {
                LogUtils.e(TAG, "选中的消息为空")
                return
            }

            val qRouteClz = ReflectUtils.findClassIfExists(CLS_QROUTE)
            val imsgClz = ReflectUtils.findClassIfExists(CLS_IMSG_SERVICE)
            if (qRouteClz == null || imsgClz == null) {
                LogUtils.e(TAG, "找不到 QRoute/IMsgService")
                return
            }

            val imsgService = ReflectUtils.callStaticMethod(qRouteClz, "api", imsgClz)
            if (imsgService == null) {
                LogUtils.e(TAG, "IMsgService 为 null")
                return
            }
            val recallMethod = findRecallMethod(imsgService)
            if (recallMethod == null) {
                LogUtils.e(TAG, "找不到 recallMsg 方法")
                return
            }

            val contactClz = ReflectUtils.findClassIfExists(CLS_CONTACT)

            var ok = 0
            var fail = 0
            for (msgItem in list) {
                try {
                    if (msgItem == null) {
                        fail++
                        continue
                    }
                    val record = ReflectUtils.callMethod(msgItem, "getMsgRecord")
                    if (record == null) {
                        fail++
                        continue
                    }

                    val chatType = getRecordChatType(record)
                    val peerUid = getRecordPeerUid(record)
                    var guildId = getRecordGuildId(record)
                    if (guildId == null) guildId = ""

                    val contact = ReflectUtils.newInstance(contactClz, chatType, peerUid, guildId)
                    val msgIdObj = ReflectUtils.callMethod(msgItem, "getMsgId")
                    if (msgIdObj !is Number) {
                        fail++
                        continue
                    }
                    val msgId = msgIdObj.toLong()

                    val recallArgs: Array<Any?> =
                        if (recallMethod.parameterCount >= 3) arrayOf(contact, msgId, null)
                        else arrayOf(contact, msgId)
                    recallMethod.invoke(imsgService, *recallArgs)
                    ok++
                } catch (t: Throwable) {
                    fail++
                    LogUtils.e(TAG, "单条撤回失败: $t")
                }
            }

            mainHandler.post { Toasts.qqToast(2, "撤回完成 成功$ok 失败$fail") }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "doRecallAll 异常: $t")
        }
    }

    private fun findRecallMethod(imsgService: Any): Method? {
        try {
            val methods = imsgService.javaClass.methods
            methods.firstOrNull { it.name == "recallMsg" }?.let { return it }

            for (m in methods) {
                val params = m.parameterTypes
                if (params.size >= 2 &&
                    params[0].name.contains("Contact") &&
                    params[1] == Long::class.javaPrimitiveType
                ) {
                    return m
                }
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "findRecallMethod 异常: $t")
        }
        return null
    }

    /** ShareActionSheet 里保存选中消息的 List 字段，通过首元素类型判定 */
    private fun findMsgList(sheet: Any): List<*>? {
        try {
            val aioMsgItemClz = ReflectUtils.findClassIfExists(CLS_AIO_MSG_ITEM)
            if (aioMsgItemClz == null) {
                LogUtils.e(TAG, "找不到 AIOMsgItem 类")
                return null
            }

            var clz: Class<*>? = sheet.javaClass
            while (clz != null && clz != Any::class.java) {
                for (f in clz.declaredFields) {
                    if (!List::class.java.isAssignableFrom(f.type)) continue
                    f.isAccessible = true
                    val value = f.get(sheet) ?: continue
                    val list = value as? List<*> ?: continue
                    if (list.isEmpty()) continue
                    val first = list[0] ?: continue
                    if (aioMsgItemClz.isInstance(first)) {
                        return list
                    }
                }
                clz = clz.superclass
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "findMsgList 异常: $t")
        }
        return null
    }

    private fun getRecordChatType(record: Any): Int {
        try {
            (ReflectUtils.callMethod(record, "getChatType") as? Number)?.let { return it.toInt() }
        } catch (_: Throwable) {
        }
        try {
            (ReflectUtils.getFieldValue(record, "chatType") as? Number)?.let { return it.toInt() }
        } catch (_: Throwable) {
        }
        return 0
    }

    private fun getRecordPeerUid(record: Any): String {
        try {
            (ReflectUtils.callMethod(record, "getPeerUid") as? String)?.let { return it }
        } catch (_: Throwable) {
        }
        try {
            (ReflectUtils.getFieldValue(record, "peerUid") as? String)?.let { return it }
        } catch (_: Throwable) {
        }
        return ""
    }

    private fun getRecordGuildId(record: Any): String? {
        try {
            (ReflectUtils.callMethod(record, "getGuildId") as? String)?.let { return it }
        } catch (_: Throwable) {
        }
        try {
            (ReflectUtils.getFieldValue(record, "guildId") as? String)?.let { return it }
        } catch (_: Throwable) {
        }
        return ""
    }
}
