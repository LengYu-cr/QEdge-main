package me.lengyu.qedge.utils.dexkit

import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.sp
import me.lengyu.qedge.ui.components.dialogs.CenterDialogContainerNoButton
import me.lengyu.qedge.ui.core.compatibility.XposedComposeDialog
import me.lengyu.qedge.ui.core.theme.QEdgeTheme

/**
 * 脚本调用 DexKit 查找时的进度弹窗，样式与模块自身的查找弹窗一致。
 * 弹窗全局只有一个，[show] / [dismiss] 必须在主线程调用；[update] 可在任意线程调用。
 */
object ScriptDexKitDialog {

    private var text by mutableStateOf("")
    private var dialogRef: XposedComposeDialog? = null

    @JvmStatic
    fun show(context: Context, text: String) {
        dismiss()
        this.text = text
        dialogRef = object : XposedComposeDialog(context) {
            @Composable
            override fun DialogContent() {
                QEdgeTheme {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center
                    ) {
                        CenterDialogContainerNoButton(title = "QEdge查找方法中") {
                            Text(
                                text = text,
                                fontSize = 15.sp,
                                color = QEdgeTheme.colors.textSecondary,
                                lineHeight = 22.sp,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                    }
                }
            }
        }.apply {
            setCanceledOnTouchOutside(false)
            setCancelable(false)
            show()
        }
    }

    @JvmStatic
    fun update(text: String) {
        this.text = text
    }

    @JvmStatic
    fun dismiss() {
        val dialog = dialogRef ?: return
        dialogRef = null
        dialog.dismiss()
    }
}
