package me.lengyu.qedge.ui.core.adaptive

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.widthIn
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * 平板 / 大屏适配的公共常量与小工具。
 *
 * 设计原则：
 * 1. 所有页面按「手机优先」编写，这里只做「宽屏收窄」和「弹窗限宽」，
 *    因此在手机（可用宽度 < 上限）上布局与改动前完全一致，不会回归。
 * 2. 主内容最大宽度限制在 [ContentMaxWidth] 并居中，避免手机上正常的设置行 / 卡片
 *    在平板上被拉成一条超宽横条（视觉上难扫读、也更费眼）。
 * 3. 弹窗宽度上限 [DialogMaxWidth]，避免 0.9f / 0.92f 这类比例宽度在平板上接近满屏。
 */

/** Material 3 宽度断点：<600 手机 / 600~840 折叠屏·小平板 / >=840 平板 */
enum class WindowWidthClass { Compact, Medium, Expanded }

/** 主内容最大宽度（仅约束页面主体，不影响全屏背景图） */
val ContentMaxWidth = 900.dp

/** 弹窗最大宽度（比例宽度会在这个上限内取值） */
val DialogMaxWidth = 720.dp

/** 按当前窗口宽度判断档位，供需要按屏幕宽度调整列数的页面使用 */
@Composable
fun rememberWindowWidthClass(): WindowWidthClass {
    val width = LocalConfiguration.current.screenWidthDp.dp
    return when {
        width < 600.dp -> WindowWidthClass.Compact
        width < 840.dp -> WindowWidthClass.Medium
        else -> WindowWidthClass.Expanded
    }
}

/**
 * 弹窗限宽修饰符：先限制最大宽度，再按比例取宽。
 *
 * 例：`Modifier.dialogWidth(0.9f)`
 * - 手机（宽度 < [DialogMaxWidth]）：等价 `fillMaxWidth(0.9f)`，与原来完全一致；
 * - 平板（宽度 > [DialogMaxWidth]）：宽度 = DialogMaxWidth * 0.9f，不再满屏。
 */
fun Modifier.dialogWidth(fraction: Float): Modifier =
    this.widthIn(max = DialogMaxWidth).fillMaxWidth(fraction)

/**
 * 内容限宽居中容器：宽度不足 [maxWidth] 时等价 fillMaxWidth，不影响手机布局。
 */
@Composable
fun AdaptiveContent(
    modifier: Modifier = Modifier,
    maxWidth: Dp = ContentMaxWidth,
    contentAlignment: Alignment = Alignment.TopCenter,
    content: @Composable BoxScope.() -> Unit
) {
    Box(modifier = modifier.fillMaxWidth(), contentAlignment = contentAlignment) {
        Box(
            modifier = Modifier.widthIn(max = maxWidth).fillMaxWidth(),
            content = content
        )
    }
}
