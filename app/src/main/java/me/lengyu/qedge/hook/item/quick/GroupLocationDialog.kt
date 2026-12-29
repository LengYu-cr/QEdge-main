package me.lengyu.qedge.hook.item.quick

import android.app.Activity
import me.lengyu.qedge.ui.components.dialogs.TextInputDialog
import me.lengyu.qedge.utils.Toasts
import me.lengyu.qedge.utils.qq.ExtraTool

/**
 * @Author 冷雨
 * @Description 自定义群地点弹窗：替换原生"清除地点"按钮的 ActionSheet，
 * 输入内容直接保存，留空保存则清除群地点。
 */
object GroupLocationDialog {

    /** 由 GroupLocationEdit 在拦截到右侧按钮点击时调用，主线程执行 */
    @JvmStatic
    fun show(activity: Activity, troopUin: String, current: String?) {
        TextInputDialog(
            activity,
            "自定义群地点",
            "输入新地点直接保存；留空保存则清除群地点",
            current ?: ""
        ) { text ->
            val location = text.trim()
            ExtraTool.setGroupLocation(troopUin, location)
            Toasts.toast(if (location.isEmpty()) "已发送清除地点请求" else "已发送保存请求")
        }.show()
    }
}
