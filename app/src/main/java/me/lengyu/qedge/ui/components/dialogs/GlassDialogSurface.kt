package me.lengyu.qedge.ui.components.dialogs

import android.graphics.drawable.ColorDrawable
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import me.lengyu.qedge.ui.core.adaptive.dialogWidth
import me.lengyu.qedge.ui.core.theme.QEdgeTheme
import me.lengyu.qedge.ui.core.theme.resolveDarkTheme

/**
 * 统一玻璃弹窗容器：项目里所有弹窗都应经这里构建。
 *
 * 配色必须用 [resolveDarkTheme] 显式指定：页面在自定义背景图模式下会被强制成暗色
 * （ForcedDarkColors），若弹窗直接继承页面配色，玻璃会变成深灰、文字变白，
 * 与主题本身的亮暗不一致。从页面内部弹窗，只有这里能保证配色统一。
 */
@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    properties: DialogProperties = DialogProperties(),
    dimAmount: Float = 0.32f,
    content: @Composable () -> Unit
) {
    // 调用方显式关了平台默认宽度（全屏播放器、媒体面板等），保持原来的全屏逻辑
    if (!properties.usePlatformDefaultWidth) {
        Dialog(onDismissRequest = onDismissRequest, properties = properties) {
            QEdgeTheme(darkTheme = resolveDarkTheme()) {
                GlassDialogWindow(dimAmount)
                content()
            }
        }
        return
    }

    // 默认路径：窗口固定成全屏，卡片在里面自己包内容。
    // 这样内容高度怎么变都只影响卡片本身，不会触发 Dialog 窗口改尺寸重排（表现为整块玻璃闪一下）。
    Dialog(
        onDismissRequest = onDismissRequest,
        properties = DialogProperties(
            dismissOnBackPress = properties.dismissOnBackPress,
            dismissOnClickOutside = properties.dismissOnClickOutside,
            usePlatformDefaultWidth = false
        )
    ) {
        QEdgeTheme(darkTheme = resolveDarkTheme()) {
            GlassDialogWindow(dimAmount)
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                // 窗口是全屏的，平台判定不了“点在外面”，这里自己铺一层点击关闭
                if (properties.dismissOnClickOutside) {
                    Box(
                        modifier = Modifier
                            .matchParentSize()
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = onDismissRequest
                            )
                    )
                }
                Box(
                    // 平板适配：宽度上限 DialogMaxWidth，手机仍是 0.92 屏宽
                    modifier = Modifier.dialogWidth(0.92f),
                    contentAlignment = Alignment.Center
                ) {
                    // 卡片区域吞掉点击，避免点卡片里的空白也把弹窗关了
                    Box(
                        modifier = Modifier.clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null,
                            onClick = {}
                        )
                    ) {
                        content()
                    }
                }
            }
        }
    }
}

/**
 * 弹窗窗口遮罩：默认 Dialog 会给背后整页压一层很重的暗色，页面自定义背景会看不出来。
 * 这里把遮罩降到 [dimAmount]（默认 0.26），保留一点聚焦感，同时让背景图透上来。
 */
@Composable
fun GlassDialogWindow(dimAmount: Float = 0.32f) {
    val view = LocalView.current
    LaunchedEffect(view, dimAmount) {
        var node: Any? = view
        var depth = 0
        while (node != null && depth < 8) {
            val provider = node as? DialogWindowProvider
            if (provider != null) {
                provider.window.apply {
                    setBackgroundDrawable(ColorDrawable(android.graphics.Color.TRANSPARENT))
                    if (dimAmount <= 0f) {
                        clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    } else {
                        addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
                    }
                    setDimAmount(dimAmount)
                }
                return@LaunchedEffect
            }
            node = (node as? android.view.View)?.parent
            depth++
        }
    }
}

/**
 * 半透明液态玻璃弹窗底：
 * - 霜面为半透明渐变，背后的自定义背景能透进来；
 * - 下沿棱边高光 + 底部 4dp 内辉光，模拟光从顶部穿过玻璃；
 * - 1dp 渐变描边 + 22dp 软投影把弹窗从背景里“抬”起来；
 * - 暗色额外叠一层黑色底衬，保证玻璃上的文字仍有足够对比度。
 */
@Composable
fun Modifier.glassDialogSurface(
    shape: Shape = RoundedCornerShape(24.dp)
): Modifier {
    val colors = QEdgeTheme.colors
    val dark = colors.isDark

    // 弹窗内部要放文字，玻璃必须足够“厚”：背后内容只能隐约透光，不能透出可读文字。
    val surface = if (dark) Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.22f), Color.White.copy(alpha = 0.34f))
    ) else Brush.verticalGradient(
        listOf(Color.White.copy(alpha = 0.84f), Color.White.copy(alpha = 0.95f))
    )

    val underScrim = Brush.verticalGradient(
        listOf(
            Color.Black.copy(alpha = if (dark) 0.70f else 0.10f),
            Color.Black.copy(alpha = if (dark) 0.82f else 0.16f)
        )
    )

    val rim = Brush.verticalGradient(
        listOf(
            Color.White.copy(alpha = if (dark) 0.14f else 0.38f),
            Color.White.copy(alpha = if (dark) 0.55f else 0.92f)
        )
    )

    val shadowColor = Color.Black.copy(alpha = if (dark) 0.45f else 0.16f)
    val innerGlow = Color.White.copy(alpha = if (dark) 0.28f else 0.60f)
    val glowStart = if (dark) 0.72f else 0.80f

    // 记住整条修饰符链：弹窗内部因输入内容重组时，不再重新构建阴影/裁剪/描边节点，
    // 避免整块玻璃底每敲一个字重建一次（表现为输入时闪一下）
    val surfaceModifier = remember(shape, dark) {
        Modifier
            .shadow(
                elevation = 22.dp,
                shape = shape,
                clip = false,
                ambientColor = shadowColor,
                spotColor = shadowColor
            )
            .clip(shape)
            .background(underScrim)
            .background(surface)
            .border(width = 1.dp, brush = rim, shape = shape)
            .drawBehind {
                drawRect(
                    brush = Brush.verticalGradient(
                        0f to Color.Transparent,
                        glowStart to Color.Transparent,
                        1f to innerGlow
                    )
                )
            }
    }

    return this.then(surfaceModifier)
}
