package me.lengyu.qedge.ui.components.molecules

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.core.snap
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.flow.first

/**
 * 列表项入场动画：从下方淡入，带交错延迟
 *
 * @param animate 为 false 时直接以最终状态显示、不播动画。
 * LazyColumn 会回收滑出屏幕的项，项重新滑入视口时会重新组合；
 * 若每次组合都从 alpha=0 延迟淡入，快速滑动就会看到「先空白、随后才出现」。
 */
@Composable
fun AnimatedListItem(index: Int, animate: Boolean = true, content: @Composable () -> Unit) {
    var visible by remember { mutableStateOf(false) }
    // 不做动画时直接把目标值设为终态，并用 snap() 立即到位
    val shown = visible || !animate
    val delayMillis = minOf(index * 30, 180)
    val alpha by animateFloatAsState(
        targetValue = if (shown) 1f else 0f,
        animationSpec = if (animate) tween(
            durationMillis = 300,
            delayMillis = delayMillis,
            easing = FastOutSlowInEasing
        ) else snap(),
        label = "itemAlpha"
    )
    val translationY by animateFloatAsState(
        targetValue = if (shown) 0f else 24f,
        animationSpec = if (animate) spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessLow,
            visibilityThreshold = 0.01f
        ) else snap(),
        label = "itemTranslation"
    )

    LaunchedEffect(Unit) { visible = true }

    Box(modifier = Modifier.graphicsLayer {
        this.alpha = alpha; this.translationY = translationY
    }) {
        content()
    }
}

/**
 * 列表入场动画开关：页面刚打开时为 true，用户第一次滑动后永久变 false。
 * 配合 [AnimatedListItem] 的 animate 参数使用，让滚动中新进入视口的项直接显示，
 * 只有首屏那批项才播淡入动画。
 */
@Composable
fun rememberListEntryAnimation(state: LazyListState): Boolean {
    var enabled by remember(state) { mutableStateOf(true) }
    LaunchedEffect(state) {
        snapshotFlow { state.isScrollInProgress }.first { it }
        enabled = false
    }
    return enabled
}

/**
 * 页面入场：从下方 40dp 弹簧弹入 + 淡入
 */
@Composable
fun PageEnterAnimation(content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = true,
        enter = fadeIn(tween(200)) + slideInVertically(
            initialOffsetY = { it / 10 },
            animationSpec = spring(
                dampingRatio = Spring.DampingRatioMediumBouncy,
                stiffness = Spring.StiffnessMediumLow
            )
        )
    ) {
        content()
    }
}

/**
 * 弹簧缩放按压反馈动画，包裹可点击元素
 */
@Composable
fun SpringPressAnimation(
    pressed: Boolean = false,
    content: @Composable () -> Unit
) {
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.96f else 1f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMedium
        ),
        label = "pressScale"
    )
    Box(modifier = Modifier.graphicsLayer { scaleX = scale; scaleY = scale }) {
        content()
    }
}