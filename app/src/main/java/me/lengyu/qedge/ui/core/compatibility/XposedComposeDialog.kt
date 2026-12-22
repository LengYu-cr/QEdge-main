package me.lengyu.qedge.ui.core.compatibility

import android.app.Dialog
import android.content.Context
import android.graphics.Color
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.ViewGroup
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.ComposeView
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toDrawable
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import me.lengyu.qedge.ui.components.dialogs.glassDialogSurface
import me.lengyu.qedge.ui.core.adaptive.ContentMaxWidth
import me.lengyu.qedge.ui.core.theme.QEdgeTheme

@Suppress("DEPRECATION")
abstract class XposedComposeDialog(
    context: Context
) : Dialog(context, android.R.style.Theme_Material_Light_NoActionBar) {

    private val dialogLifecycleOwner = XposedDialogLifecycleOwner()
    private val mainHandler = Handler(context.mainLooper)
    protected var isVisible by mutableStateOf(true)
    private var composeView: ComposeView? = null
    @Volatile private var isDismissed = false
    @Volatile private var dismissRunnable: Runnable? = null

    init {
        requestWindowFeature(Window.FEATURE_NO_TITLE)
        setCanceledOnTouchOutside(true)
        setOnDismissListener { safeDismissNow() }
        setOnCancelListener { safeDismissNow() }
        configureWindow()
    }

    protected open fun configureWindow() {
        window?.apply {
            setBackgroundDrawable(Color.TRANSPARENT.toDrawable())
            setLayout(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setGravity(Gravity.CENTER)
            addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
            setDimAmount(0.5f)
            setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
            clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM)
            // 状态栏/导航栏透明，避免窗口默认系统栏底色在状态栏处出现暗线
            statusBarColor = Color.TRANSPARENT
            navigationBarColor = Color.TRANSPARENT
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        dialogLifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_CREATE)

        composeView = ComposeView(context).apply {
            setViewTreeLifecycleOwner(dialogLifecycleOwner)
            setViewTreeSavedStateRegistryOwner(dialogLifecycleOwner)
            setViewTreeViewModelStoreOwner(dialogLifecycleOwner)
        }

        try {
            setContentView(composeView!!)
        } catch (e: Throwable) {
            me.lengyu.qedge.utils.LogUtils.e("XposedComposeDialog", "setContentView failed: ${e.message}")
            return
        }

        window?.decorView?.let { decorView ->
            decorView.setViewTreeLifecycleOwner(dialogLifecycleOwner)
            decorView.setViewTreeSavedStateRegistryOwner(dialogLifecycleOwner)
            decorView.setViewTreeViewModelStoreOwner(dialogLifecycleOwner)
        }

        composeView?.setContent(
            @Composable {
                QEdgeTheme {
                    // 平板适配：内容默认居中，避免窄内容（如更新弹窗）在宽屏上黏在左上角。
                    // 自身 fillMaxSize 的全屏内容不受影响。
                    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        DialogContent()
                    }
                }
            }
        )
    }

    @Composable
    protected abstract fun DialogContent()

    protected fun dismissWithAnimation() {
        if (isDismissed || dismissRunnable != null) return
        isVisible = false
        val decor = window?.decorView
        val runnable = Runnable { safeDismissNow() }
        dismissRunnable = runnable
        if (decor != null) {
            decor.postDelayed(runnable, 200)
        } else {
            runnable.run()
        }
    }

    override fun onStart() {
        super.onStart()
        // ON_RESUME 单独调度到下一个消息循环，避免 SavedStateRegistry performRestore
        // 还未完成就在同一消息里 consumeRestoredStateForKey 导致崩溃
        dialogLifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_START)
        (window?.decorView ?: composeView)?.post {
            if (!isDismissed) {
                runCatching { dialogLifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_RESUME) }
            }
        }
    }

    override fun onStop() {
        if (dialogLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            runCatching {
                dialogLifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_PAUSE)
            }
        }

        if (isDismissed) {
            if (dialogLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
                runCatching {
                    dialogLifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                }
            }
        } else {
            // ON_STOP 单独调度，避免同一消息内连续转移状态时 LifecycleRegistry 抛非法转移
            (window?.decorView ?: composeView)?.post {
                if (!isDismissed &&
                    dialogLifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                ) {
                    runCatching {
                        dialogLifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_STOP)
                    }
                }
            }
        }
        super.onStop()
    }

    private fun safeDismissNow() {
        if (Looper.myLooper() != context.mainLooper) {
            mainHandler.post { safeDismissNow() }
            return
        }
        if (isDismissed) return
        synchronized(this) {
            if (isDismissed) return
            isDismissed = true
        }
        // 取消未执行的 dismiss postDelayed，避免双重 dismiss 导致 Window 已分离后再次操作
        dismissRunnable?.let { r ->
            window?.decorView?.removeCallbacks(r)
        }
        dismissRunnable = null
        runCatching { super@XposedComposeDialog.dismiss() }

        val lifecycleState = dialogLifecycleOwner.lifecycle.currentState
        if (lifecycleState != Lifecycle.State.INITIALIZED &&
            lifecycleState != Lifecycle.State.DESTROYED
        ) {
            runCatching {
                dialogLifecycleOwner.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
            }
        }
        runCatching { composeView = null }
    }

    override fun dismiss() {
        safeDismissNow()
    }

    override fun show() {
        if (isDismissed) return
        runCatching {
            // show 前校验 window token：如果 host Activity 已经 finish / window 分离，就不要强弹
            val ctx = context
            if (ctx is android.app.Activity && (ctx.isFinishing || ctx.isDestroyed)) {
                me.lengyu.qedge.utils.LogUtils.e(
                    "XposedComposeDialog",
                    "skip show: host activity already finished/destroyed"
                )
                return
            }
            super.show()
        }.onFailure { e ->
            me.lengyu.qedge.utils.LogUtils.e(
                "XposedComposeDialog",
                "show failed: ${e.message}"
            )
            isDismissed = true
        }
    }
}

class XposedDialogLifecycleOwner : LifecycleOwner, SavedStateRegistryOwner, ViewModelStoreOwner {

    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateRegistryController = SavedStateRegistryController.create(this)
    private val _viewModelStore = ViewModelStore()

    init {
        savedStateRegistryController.performRestore(null)
    }

    override val lifecycle: Lifecycle
        get() = lifecycleRegistry

    override val savedStateRegistry: SavedStateRegistry
        get() = savedStateRegistryController.savedStateRegistry

    override val viewModelStore: ViewModelStore
        get() = _viewModelStore

    fun handleLifecycleEvent(event: Lifecycle.Event) {
        if (lifecycleRegistry.currentState == Lifecycle.State.DESTROYED) return
        lifecycleRegistry.handleLifecycleEvent(event)
    }
}

class QEdgeCenterDialog(
    context: Context,
    private val content: @Composable (onDismiss: () -> Unit) -> Unit
) : XposedComposeDialog(context) {

    override fun configureWindow() {
        super.configureWindow()
        // wrapper 自带一层淡遮罩，窗口遮罩再压低，确保页面背景能透出来
        window?.setDimAmount(0.2f)
    }

    @Composable
    override fun DialogContent() {
        QEdgeCenterDialogWrapper(
            visible = isVisible,
            onDismiss = ::dismissWithAnimation,
            content = { content(::dismissWithAnimation) }
        )
    }
}

@Composable
private fun QEdgeCenterDialogWrapper(
    visible: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(200))
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .imePadding()
                .background(androidx.compose.ui.graphics.Color.Black.copy(alpha = 0.18f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.Center
        ) {
            AnimatedVisibility(
                visible = visible,
                enter = scaleIn(tween(200), initialScale = 0.9f) + fadeIn(tween(200)),
                exit = scaleOut(tween(150), targetScale = 0.9f) + fadeOut(tween(150))
            ) {
                Box(
                    modifier = Modifier.clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null
                    ) {}
                ) {
                    content()
                }
            }
        }
    }
}

class QEdgeBottomDialog(
    context: Context,
    private val wrapContent: Boolean = false,
    private val content: @Composable (onDismiss: () -> Unit) -> Unit
) : XposedComposeDialog(context) {

    override fun configureWindow() {
        super.configureWindow()
        window?.apply {
            setGravity(Gravity.BOTTOM)
            // 底部玻璃面板需要透出背后的页面内容
            setDimAmount(0.2f)
        }
    }

    @Composable
    override fun DialogContent() {
        QEdgeBottomDialogWrapper(
            visible = isVisible,
            wrapContent = wrapContent,
            onDismiss = ::dismissWithAnimation,
            content = { content(::dismissWithAnimation) }
        )
    }
}

@Composable
private fun QEdgeBottomDialogWrapper(
    visible: Boolean,
    wrapContent: Boolean,
    onDismiss: () -> Unit,
    content: @Composable () -> Unit
) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(200)),
        exit = fadeOut(tween(200))
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            val maxPanelHeight = maxHeight * 0.88f
            AnimatedVisibility(
                visible = visible,
                enter = slideInVertically(tween(300)) { it } + fadeIn(tween(200)),
                exit = slideOutVertically(tween(200)) { it } + fadeOut(tween(150))
            ) {
                Box(
                    modifier = Modifier
                        // 平板适配：底部面板最宽 ContentMaxWidth，居中显示，避免整屏一条
                        .widthIn(max = ContentMaxWidth)
                        .fillMaxWidth()
                        .then(
                            if (wrapContent) Modifier.heightIn(max = maxPanelHeight)
                            else Modifier.fillMaxHeight(0.6f)
                        )
                        .glassDialogSurface(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {}
                ) {
                    content()
                }
            }
        }
    }
}
