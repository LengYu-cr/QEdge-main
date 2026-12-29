package me.lengyu.qedge.hook.item.chat

import android.app.Activity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.plugin.view.ChatSettingLoader
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.qq.MsgTool
import org.json.JSONObject
/**
 * @Author 冷雨
 * @Description 长按发送按钮发卡片
 */
@HookItemAnnotation(value = "长按发送按钮发卡片", category = "item", tag = "长按发送按钮发卡片", desc = "长按发送按钮将输入框内的JSON作为卡片消息发送")
class LongClickSendCard : BaseSwitchHookItem() {

    companion object {
        private const val TAG = "LongClickSendCard"
        private const val SP_KEY = "long_click_send_card"
        // 用固定常量而不是 String.hashCode() 当 tag key：hash 值一旦最高字节
        // 落到 0x00/0x01，View.setTag(int,Object) 就会抛 IllegalArgumentException
        private const val LONG_CLICK_TAG_KEY = 0x02293285

        fun isEnabled(): Boolean {
            return ModuleConfig.getBoolean(SP_KEY, false)
        }
    }

    private var hookDone = false
    /** 发送按钮 View 类：QQ 各布局下都是这个类的实例，按类找不用猜字段 */
    private var sendBtnCls: Class<*>? = null

    override fun onInit(): Boolean = true

    override fun onHook() {
        if (hookDone) return
        val hostCL = ReflectUtils.hostClassLoader ?: return
        sendBtnCls = try {
            XposedHelpers.findClass("com.tencent.mobileqq.aio.input.AIOInputSendBtn", hostCL)
        } catch (e: Exception) {
            LogUtils.e(TAG, "AIOInputSendBtn not found: ${e.message}")
            null
        }
        hookSendButton()
        hookDone = true
    }

    private fun hookSendButton() {
        val hostCL = ReflectUtils.hostClassLoader ?: return

        // 策略1: Hook AIODelegate.show 监听聊天页面打开
        hookAIOShow(hostCL)

        // 策略2: Hook 各种输入区 ViewBinder 的 bindViewAndData 方法
        hookInputBinders(hostCL)
    }

    private fun hookAIOShow(cl: ClassLoader) {
        try {
            val aioDelegateClass = XposedHelpers.findClass("com.tencent.qqnt.aio.activity.AIODelegate", cl)
            aioDelegateClass.hookClassMethod("show", null, null) { param ->
                if (!isEnabled()) return@hookClassMethod
                val activity = QQCurrentEnv.getActivity() ?: return@hookClassMethod
                scanAndSetup(activity)
            }
        } catch (e: Exception) {
            LogUtils.e(TAG, "hook AIODelegate.show failed: ${e.message}")
        }
    }

    private fun hookInputBinders(cl: ClassLoader) {
        val candidates = listOf(
            "com.tencent.mobileqq.aio.input.AIODefaultInputViewBinder",
            "com.tencent.mobileqq.aio.input.sendmsg.AIOSendMsgVBDelegate",
            "com.tencent.guild.aio.input.realinput.GuildAioDefaultInputViewBinder"
        )
        for (clsName in candidates) {
            try {
                val cls = XposedHelpers.findClassIfExists(clsName, cl) ?: continue
                for (m in cls.declaredMethods) {
                    if (m.name != "bindViewAndData") continue
                    m.hookAfter { param ->
                        if (!isEnabled()) return@hookAfter
                        try {
                            setupFromThisObject(param.thisObject)
                        } catch (e: Exception) {
                            LogUtils.e(TAG, "binder hook error: ${e.message}")
                        }
                    }
                }
            } catch (e: Exception) {
                LogUtils.e(TAG, "hook $clsName failed: ${e.message}")
            }
        }
    }

    private fun scanAndSetup(activity: Activity) {
        val decorView = activity.window.decorView as? ViewGroup ?: return
        // 多次重试，等待视图加载完成；挂成功后取消剩余重试，避免无谓的全树扫描
        val delays = longArrayOf(300, 800, 1500, 2500)
        val pending = ArrayList<Runnable>(delays.size)
        for ((index, delay) in delays.withIndex()) {
            val task = Runnable {
                try {
                    val root = activity.window?.decorView as? ViewGroup ?: return@Runnable
                    val pair = findInputAndSendButton(root) ?: return@Runnable
                    if (setupLongClick(pair.second, pair.first)) {
                        for (i in index + 1 until pending.size) {
                            decorView.removeCallbacks(pending[i])
                        }
                    }
                } catch (_: Exception) {}
            }
            pending.add(task)
            decorView.postDelayed(task, delay)
        }
    }

    private fun setupFromThisObject(obj: Any) {
        // 不再猜字段：拿容器后统一按 AIOInputSendBtn 类型找按钮
        val root = try {
            ReflectUtils.callMethod(obj, "getRoot") as? ViewGroup
                ?: ReflectUtils.callMethod(obj, "getView") as? ViewGroup
                ?: ReflectUtils.callMethod(obj, "getHostView") as? ViewGroup
        } catch (_: Exception) {
            null
        } ?: return

        val pair = findInputAndSendButton(root) ?: return
        setupLongClick(pair.second, pair.first)
    }

    private fun findInputAndSendButton(root: ViewGroup): Pair<EditText, View>? {
        val btnCls = sendBtnCls ?: return null
        // 单次 DFS 同时找发送按钮和输入框，找齐即停，不再整棵树扫两遍
        var sendBtn: View? = null
        var editText: EditText? = null
        fun walk(v: View) {
            if (sendBtn != null && editText != null) return
            if (sendBtn == null && btnCls.isInstance(v) && v.isShown) {
                sendBtn = v
                return
            }
            if (editText == null && v is EditText && v.isShown && v.isEnabled && v.height > 0) {
                editText = v
                return
            }
            if (v is ViewGroup) {
                for (i in 0 until v.childCount) walk(v.getChildAt(i))
            }
        }
        walk(root)
        val btn = sendBtn ?: return null
        val et = editText ?: return null
        return Pair(et, btn)
    }

    /** 返回 true 表示本次新挂上了 listener（已挂过返回 false） */
    private fun setupLongClick(sendBtn: View, editText: EditText): Boolean {
        if (sendBtn.getTag(LONG_CLICK_TAG_KEY) != null) return false
        sendBtn.setTag(LONG_CLICK_TAG_KEY, true)

        sendBtn.setOnLongClickListener { _ ->
            try {
                val text = editText.text?.toString()?.trim() ?: ""
                if (text.isEmpty()) return@setOnLongClickListener false
                if (!isJson(text)) {
                    Toasts.showToast("卡片格式错误，请输入有效JSON")
                    return@setOnLongClickListener false
                }
                val contact = ChatSettingLoader.currentContact
                if (contact.peerUin.isEmpty() || contact.chatType == 0) {
                    Toasts.showToast("无法获取当前会话信息")
                    return@setOnLongClickListener false
                }
                MsgTool.sendCard(contact.peerUin, text, contact.chatType)
                editText.setText("")
                Toasts.showToast("卡片已发送")
                return@setOnLongClickListener true
            } catch (e: Exception) {
                LogUtils.e(TAG, "send card error: ${e.message}")
                Toasts.showToast("发送失败")
            }
            false
        }
        return true
    }

    private fun isJson(text: String): Boolean {
        return try {
            JSONObject(text.trim())
            true
        } catch (_: Exception) {
            false
        }
    }
}
