package me.lengyu.qedge.hook.item.friend

import android.content.Intent
import android.view.View
import de.robv.android.xposed.XposedHelpers
import me.lengyu.qedge.R
import me.lengyu.qedge.activity.SettingActivity
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.lifecycle.Parasitics
import me.lengyu.qedge.utils.hook.*
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.ReflectUtils
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.qq.QQCurrentEnv
import java.lang.reflect.Field
import java.lang.reflect.Method

/**
 * @Author 冷雨
 * @Description 好友多选删除：长按联系人页面右上角「添加」按钮，打开好友管理页面（列表、多选、删除、打开资料卡）
 */
@HookItemAnnotation(
    value = "好友多选删除",
    category = "item",
    tag = "快捷功能",
    desc = "长按联系人页右上角「添加」按钮，打开好友管理页面，支持多选删除"
)
class ContactsFriendManage : BaseSwitchHookItem() {

    companion object {
        private const val TAG = "ContactsFriendManage"
        private const val KEY_ENABLE = "contacts_friend_manage"
        private const val CLS_CONTACTS = "com.tencent.mobileqq.activity.contacts.base.Contacts"

        private fun isEnabled(): Boolean = ModuleConfig.getBoolean(KEY_ENABLE, false)
    }

    override fun onHook() {
        val classLoader = ReflectUtils.hostClassLoader ?: ContactsFriendManage::class.java.classLoader
        try {
            val contactsClass = XposedHelpers.findClass(CLS_CONTACTS, classLoader)
            val notifyResume = findNotifyResume(contactsClass)
            if (notifyResume == null) {
                LogUtils.e(TAG, "notifyResume(boolean) not found")
                return
            }
            notifyResume.isAccessible = true
            notifyResume.hookAfter { param ->
                if (!isEnabled()) return@hookAfter
                runCatching { attachLongPress(param.thisObject) }
                    .onFailure { LogUtils.e(TAG, "attachLongPress failed: ${it.message}") }
            }
        } catch (t: Throwable) {
            LogUtils.e(TAG, "onHook failed: $t")
        }
    }

    /** notifyResume(boolean)：可能在父类里，沿继承链找 */
    private fun findNotifyResume(clazz: Class<*>): Method? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            current.declaredMethods.firstOrNull {
                it.name == "notifyResume" &&
                    it.parameterCount == 1 &&
                    it.parameterTypes[0] == Boolean::class.javaPrimitiveType
            }?.let { return it }
            current = current.superclass
        }
        return null
    }

    private fun attachLongPress(contacts: Any?) {
        if (contacts == null) return
        val btn = findField(contacts.javaClass, "mIvBtnRight")?.get(contacts) as? View ?: return

        val desc = btn.contentDescription?.toString().orEmpty()
        // 中文「添加」/英文 Add 都认，避免只对中文系统生效
        if (!desc.contains("添加") && !desc.contains("Add", ignoreCase = true)) return

        // 已经挂过就跳过，避免 notifyResume 多次回调重复设置
        if (btn.getTag(R.id.repeat_icon_tag) == true) return
        btn.setTag(R.id.repeat_icon_tag, true)
        btn.isLongClickable = true
        btn.setOnLongClickListener {
            runCatching { openFriendManager() }
                .onFailure { Toasts.showCustomToast("打开好友管理失败：${it.message}") }
            true
        }
    }

    private fun findField(clazz: Class<*>, name: String): Field? {
        var current: Class<*>? = clazz
        while (current != null && current != Any::class.java) {
            current.declaredFields.firstOrNull { it.name == name }?.let {
                it.isAccessible = true
                return it
            }
            current = current.superclass
        }
        return null
    }

    private fun openFriendManager() {
        val activity = QQCurrentEnv.getActivity() ?: return
        if (activity.isFinishing || activity.isDestroyed) return
        Parasitics.ensureInitialized(activity)
        runCatching { Parasitics.injectModuleResources(activity.resources) }
        val intent = Intent(activity, SettingActivity::class.java).apply {
            putExtra("page", "friend_manager")
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
            addFlags(Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
        }
        activity.startActivity(intent)
    }
}
