package me.lengyu.qedge.hook.item.chat

import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.hook.hookAfter
import me.lengyu.qedge.utils.hook.hookClassMethod
import me.lengyu.qedge.utils.qq.QQCurrentEnv

/**
 * @Author 冷雨
 * @Description 自定义输入提示：把聊天输入框的灰字 hint 替换为用户自定义文本。
 * 挂 AIO 输入区绑定时机（AIODelegate.show / bindViewAndData），原 hint 存 tag，关闭开关时恢复。
 */
@HookItemAnnotation(value = "自定义输入提示", category = "item", tag = "聊天", desc = "自定义聊天输入框的灰字提示语")
class CustomInputHint : BaseSwitchHookItem() {

    companion object {
        private const val TAG = "CustomInputHint"
        private const val KEY_ENABLE = "input_hint_enable"
        private const val KEY_TEXT = "input_hint_text"
        const val DEFAULT_HINT = "Type in words......"
        private const val HINT_TAG_KEY = 0x02293286

        fun isEnabled(): Boolean = ModuleConfig.getBoolean(KEY_ENABLE, false)
    }

    private var hookDone = false

    override fun onInit(): Boolean = true

    override fun onHook() {
        if (hookDone) return
        val cl = ReflectUtils.hostClassLoader ?: return
        hookDone = true
        hookAIOShow(cl)
        hookInputBinders(cl)
    }

    private fun hookAIOShow(cl: ClassLoader) {
        try {
            val cls = XposedHelpers.findClass("com.tencent.qqnt.aio.activity.AIODelegate", cl)
            cls.hookClassMethod("show", null, null) { _ ->
                val activity = QQCurrentEnv.getActivity() ?: return@hookClassMethod
                // 输入栏晚于 show 绑定，多次延迟重试
                for (delay in longArrayOf(300L, 800L, 1500L)) {
                    activity.window?.decorView?.postDelayed({
                        try {
                            val root = activity.window?.decorView as? ViewGroup ?: return@postDelayed
                            val et = findInputEditText(root) ?: return@postDelayed
                            applyHint(et)
                        } catch (_: Exception) {}
                    }, delay)
                }
            }
        } catch (e: Exception) {
            LogUtils.e(TAG, "hook AIODelegate.show failed: ${e.message}")
        }
    }

    private fun hookInputBinders(cl: ClassLoader) {
        val candidates = listOf(
            "com.tencent.mobileqq.aio.input.AIODefaultInputViewBinder",
            "com.tencent.mobileqq.aio.input.sendmsg.AIOSendMsgVBDelegate",
            "com.tencent.mobileqq.aio.input.realinput.GuildAioDefaultInputViewBinder"
        )
        for (clsName in candidates) {
            try {
                val cls = XposedHelpers.findClassIfExists(clsName, cl) ?: continue
                for (m in cls.declaredMethods) {
                    if (m.name != "bindViewAndData") continue
                    m.hookAfter { param ->
                        try {
                            val root = callRoot(param.thisObject) ?: return@hookAfter
                            val et = findInputEditText(root) ?: return@hookAfter
                            applyHint(et)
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

    private fun callRoot(obj: Any): ViewGroup? = try {
        ReflectUtils.callMethod(obj, "getRoot") as? ViewGroup
            ?: ReflectUtils.callMethod(obj, "getView") as? ViewGroup
            ?: ReflectUtils.callMethod(obj, "getHostView") as? ViewGroup
    } catch (_: Exception) {
        null
    }

    /** DFS 找第一个可见输入框 */
    private fun findInputEditText(root: View): EditText? {
        if (root is EditText && root.isShown) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findInputEditText(root.getChildAt(i))?.let { return it }
            }
        }
        return null
    }

    private fun applyHint(editText: EditText) {
        if (isEnabled()) {
            // 首次改前把原 hint 存 tag，关闭开关时恢复
            if (editText.getTag(HINT_TAG_KEY) == null) {
                editText.setTag(HINT_TAG_KEY, editText.hint?.toString() ?: "")
            }
            val text = ModuleConfig.getString(KEY_TEXT, DEFAULT_HINT)
            if (editText.hint?.toString() != text) {
                editText.hint = text
            }
        } else {
            val original = editText.getTag(HINT_TAG_KEY) as? String ?: return
            editText.hint = original
            editText.setTag(HINT_TAG_KEY, null)
        }
    }
}
