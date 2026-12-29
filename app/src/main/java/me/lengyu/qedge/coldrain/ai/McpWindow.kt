package me.lengyu.qedge.coldrain.ai

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.res.AssetManager
import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Shader
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import android.widget.ImageView
import me.lengyu.qedge.coldrain.ColdRainCore
import me.lengyu.qedge.hook.HeartbeatManager
import me.lengyu.qedge.hook.item.keepalive.KeepAliveHook
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.Toasts
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * 正向 MCP 的常驻通知与悬浮球。
 *
 * 通知：MCP 开启时一直挂着，定时补显（QQ 主界面会 cancelAll）。
 * 悬浮球：圆形图标，可拖动；松手 3 秒无操作自动吸附到最近的屏幕边缘，只露出小半圆。
 *        点一下从边缘弹出成完整圆形，并提示「QEdge MCP 运行中」。
 */
object McpWindow {

    /** 常驻通知开关 */
    const val CFG_NOTIFY = "ai_mcp_server_notify"
    /** 悬浮窗开关 */
    const val CFG_WINDOW = "ai_mcp_server_window"
    /** 悬浮球自定义图标（本地文件绝对路径，留空用模块默认图标） */
    const val CFG_ICON = "ai_mcp_server_icon"

    private const val TAG = "McpWindow"
    private const val CHANNEL_ID = "qedge_mcp_server"
    private const val NOTIF_ID = 0x6903
    private const val RESHOW_INTERVAL = 6000L
    private const val DOCK_DELAY = 3000L
    private const val DOCK_ANIM = 260L
    private const val TOUCH_SLOP = 12
    private const val BALL_SIZE_DP = 56f
    private const val MODULE_PACKAGE = "me.lengyu.qedge"
    private const val DEFAULT_ICON = "deepsleep"

    private const val SIDE_NONE = 0
    private const val SIDE_LEFT = -1
    private const val SIDE_RIGHT = 1

    private val mainHandler = Handler(Looper.getMainLooper())

    private var windowView: ImageView? = null
    private var windowManager: WindowManager? = null
    private var windowParams: WindowManager.LayoutParams? = null
    private var notificationManager: NotificationManager? = null
    private var channelReady = false
    private var reshowRunning = false

    private var ballSize = 0
    private var dockSide = SIDE_NONE

    private var dockRunnable: Runnable? = null
    private var dockAnimator: android.animation.ValueAnimator? = null
    private var lastPermissionToastAt = 0L

    fun isNotifyEnabled(): Boolean = configBoolean(CFG_NOTIFY, true)

    /**
     * 悬浮球总开关：MCP 页的「悬浮窗」和保活页的「悬浮球保活」是同一个开关。
     * 两侧任一处置位都算打开（兼容历史配置里只写了其中一个 key 的情况）。
     */
    fun isWindowEnabled(): Boolean =
        configBoolean(CFG_WINDOW, false) || KeepAliveHook.isBallEnabled()

    /** 切换悬浮球开关：两个 key 一起写，保证两处界面同步，然后立即刷新悬浮球 */
    fun setWindowEnabled(enabled: Boolean) {
        try {
            ColdRainCore.getInstance().setConfigBoolean(CFG_WINDOW, enabled)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "setWindowEnabled: ${e.message}")
        }
        KeepAliveHook.setBallEnabled(enabled)
        sync()
    }

    /** 自定义悬浮球图标路径，空串表示用默认图标 */
    fun configuredIconPath(): String = configString(CFG_ICON, "")

    fun hasOverlayPermission(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(context)

    /** 账号被拉黑时立即移除悬浮球、通知与重显任务 */
    @JvmStatic
    fun shutdown() {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            applyShutdown()
        } else {
            mainHandler.post { applyShutdown() }
        }
    }

    private fun applyShutdown() {
        stopReshow()
        cancelNotification()
        removeWindow()
    }

    /** 配置或运行状态变化后调用：启停通知与悬浮球 */
    @JvmStatic
    fun sync() {
        val context = HostInfo.getHostContext() ?: return
        if (Looper.myLooper() == Looper.getMainLooper()) {
            apply(context)
        } else {
            mainHandler.post { apply(context) }
        }
    }

    private fun apply(context: Context) {
        // 只在宿主主进程建球/发通知：子进程（:MSF / :tool / :qzone 等）各自一份 McpWindow 状态，
        // 每个进程都会 addView 一个自己的悬浮窗，表现为屏幕上出现多个悬浮球
        if (!HostInfo.isInHostProcess || !HeartbeatManager.isMainProcess()) {
            removeWindow()
            return
        }
        try {
            val running = McpServer.isEnabled() && McpServer.getInstance().isRunning
            if (running) {
                val port = McpServer.getInstance().currentPort()
                if (isNotifyEnabled()) {
                    ensureNotification(context)
                    postNotification(context, port)
                    startReshow()
                } else {
                    stopReshow()
                    cancelNotification()
                }
            } else {
                stopReshow()
                cancelNotification()
            }
            // 悬浮球由 MCP 悬浮窗与保活开关共用：任一开启即显示，避免重复创建。
            // 只看开关不看本进程 running：MCP 服务只在主进程监听，端口被占等情况下 running 为 false，
            // 但球是保活/入口用的，仍然要在
            val ballWanted = (McpServer.isEnabled() && isWindowEnabled()) || KeepAliveHook.isBallEnabled()
            if (ballWanted) {
                if (hasOverlayPermission(context)) {
                    showWindow(context)
                } else {
                    removeWindow()
                    warnMissingPermission(context)
                }
            } else {
                removeWindow()
            }
        } catch (e: Throwable) {
            LogUtils.e(TAG, "sync: ${e.message}")
        }
    }

    /** 悬浮球缺少权限时提醒（10 秒内只提示一次，避免反复刷屏） */
    private fun warnMissingPermission(context: Context) {
        val now = SystemClock.uptimeMillis()
        if (now - lastPermissionToastAt < 10000L) return
        lastPermissionToastAt = now
        try {
            Toasts.toast("悬浮球需要「显示在其他应用上层」权限，去系统设置里给 QQ 开启")
        } catch (e: Throwable) {
            LogUtils.e(TAG, "permission toast: ${e.message}")
        }
    }

    private fun configBoolean(key: String, def: Boolean): Boolean = try {
        ColdRainCore.getInstance().getConfigBoolean(key, def)
    } catch (_: Throwable) {
        def
    }

    private fun configString(key: String, def: String): String = try {
        ColdRainCore.getInstance().getConfigString(key, def)
    } catch (_: Throwable) {
        def
    }

    // ------------------------------------------------------------ 通知

    private fun ensureNotification(context: Context) {
        if (notificationManager == null) {
            notificationManager = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        }
        if (!channelReady && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager?.createNotificationChannel(
                NotificationChannel(CHANNEL_ID, "大肥鱼 MCP", NotificationManager.IMPORTANCE_LOW).apply {
                    description = "反向连接外部 AI 的原生 MCP 服务"
                    setShowBadge(false)
                }
            )
            channelReady = true
        }
    }

    private fun postNotification(context: Context, port: Int) {
        try {
            val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                Notification.Builder(context, CHANNEL_ID)
            else
                @Suppress("DEPRECATION") Notification.Builder(context)
            val icon = context.applicationInfo?.icon ?: android.R.drawable.ic_dialog_info
            val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
                ?: android.content.Intent()
            builder.setSmallIcon(icon)
                .setContentTitle("大肥鱼 MCP 运行中")
                .setContentText("端口 $port · 外部应用可连接")
                .setOngoing(true)
                .setShowWhen(false)
                .setContentIntent(
                    PendingIntent.getActivity(
                        context, 0, launch,
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M)
                            PendingIntent.FLAG_IMMUTABLE else 0
                    )
                )
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                @Suppress("DEPRECATION")
                builder.setPriority(Notification.PRIORITY_LOW)
            }
            notificationManager?.notify(NOTIF_ID, builder.build())
        } catch (e: Throwable) {
            LogUtils.e(TAG, "postNotification: ${e.message}")
        }
    }

    private fun cancelNotification() {
        try {
            notificationManager?.cancel(NOTIF_ID)
        } catch (_: Throwable) {
        }
    }

    private val reshowRunnable = object : Runnable {
        override fun run() {
            if (!reshowRunning) return
            try {
                val context = HostInfo.getHostContext()
                if (context != null && McpServer.getInstance().isRunning) {
                    ensureNotification(context)
                    postNotification(context, McpServer.getInstance().currentPort())
                }
            } catch (e: Throwable) {
                LogUtils.e(TAG, "reshow: ${e.message}")
            }
            if (reshowRunning) mainHandler.postDelayed(this, RESHOW_INTERVAL)
        }
    }

    private fun startReshow() {
        if (reshowRunning) return
        reshowRunning = true
        mainHandler.postDelayed(reshowRunnable, RESHOW_INTERVAL)
    }

    private fun stopReshow() {
        reshowRunning = false
        mainHandler.removeCallbacks(reshowRunnable)
    }

    // ------------------------------------------------------------ 悬浮球

    @SuppressLint("ClickableViewAccessibility")
    private fun showWindow(context: Context) {
        val existing = windowView
        if (existing != null) {
            applyBallIcon(existing, context)
            return
        }
        if (windowManager == null) {
            windowManager = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
        }
        val metrics = context.resources.displayMetrics
        val dict = metrics.density
        val size = (BALL_SIZE_DP * dict).roundToInt()
        ballSize = size
        val view = ImageView(context).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setOnTouchListener(DragTouch(context))
            setOnClickListener { onBallClick(context) }
        }
        applyBallIcon(view, context)
        val lp = WindowManager.LayoutParams(
            size,
            size,
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else
                @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_SYSTEM_ALERT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS or
                WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = metrics.widthPixels
            y = (metrics.heightPixels * 0.32f).toInt()
        }
        try {
            windowManager?.addView(view, lp)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "addView: ${e.message}")
            return
        }
        windowView = view
        windowParams = lp
        dockSide = SIDE_NONE
        view.post {
            dockToNearestEdge(false)
            scheduleDock()
        }
    }

    private fun removeWindow() {
        cancelDock()
        windowView?.let { view ->
            // windowManager 是首次 showWindow 时缓存的，context 换掉后可能打不到真正持有窗口的那个实例，
            // 因此失败时回退用 view 自己的 context 再删一次
            val removed = try {
                val wm = windowManager ?: (view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager)
                wm.removeView(view)
                true
            } catch (_: Throwable) {
                false
            }
            if (!removed) {
                try {
                    (view.context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).removeView(view)
                } catch (_: Throwable) {
                }
            }
            // 仍然挂在屏幕上（remove 全失败）：保留引用，等下一次 sync 复用，避免再建一个球造成重复
            if (view.isAttachedToWindow) {
                return
            }
        }
        windowView = null
        windowParams = null
        dockSide = SIDE_NONE
    }

    private fun onBallClick(context: Context) {
        expandBall(true)
        val text = if (McpServer.getInstance().isRunning) "QEdge MCP 运行中" else "QEdge 保活中"
        try {
            Toasts.toast(text)
        } catch (e: Throwable) {
            LogUtils.e(TAG, "toast: ${e.message}")
        }
        scheduleDock()
    }

    /** 贴边状态下弹出成完整圆形 */
    private fun expandBall(animated: Boolean) {
        if (dockSide == SIDE_NONE) return
        val view = windowView ?: return
        val lp = windowParams ?: return
        val metrics = view.context.resources.displayMetrics
        val size = currentSize(view)
        val targetX = if (dockSide == SIDE_LEFT) 0 else (metrics.widthPixels - size).coerceAtLeast(0)
        dockSide = SIDE_NONE
        if (animated) {
            animateTo(targetX, lp.y)
        } else {
            lp.x = targetX
            updateLayout(view, lp)
        }
    }

    private fun scheduleDock() {
        cancelDock()
        val runnable = Runnable { dockToNearestEdge(true) }
        dockRunnable = runnable
        mainHandler.postDelayed(runnable, DOCK_DELAY)
    }

    private fun cancelDock() {
        dockRunnable?.let { mainHandler.removeCallbacks(it) }
        dockRunnable = null
    }

    /** 吸附到最近的屏幕边缘，只留半圆在屏幕内 */
    private fun dockToNearestEdge(animated: Boolean) {
        val view = windowView ?: return
        val lp = windowParams ?: return
        val metrics = view.context.resources.displayMetrics
        val size = currentSize(view)
        val maxY = (metrics.heightPixels - size).coerceAtLeast(0)
        val targetY = lp.y.coerceIn(0, maxY)
        val left = lp.x + size / 2 < metrics.widthPixels / 2
        dockSide = if (left) SIDE_LEFT else SIDE_RIGHT
        val targetX = if (left) -size / 2 else metrics.widthPixels - size / 2
        if (animated) {
            animateTo(targetX, targetY)
        } else {
            lp.x = targetX
            lp.y = targetY
            updateLayout(view, lp)
        }
    }

    private fun animateTo(targetX: Int, targetY: Int) {
        val view = windowView ?: return
        val lp = windowParams ?: return
        val fromX = lp.x
        val fromY = lp.y
        if (fromX == targetX && fromY == targetY) return
        dockAnimator?.cancel()
        val anim = android.animation.ValueAnimator.ofFloat(0f, 1f).apply {
            duration = DOCK_ANIM
            interpolator = DecelerateInterpolator()
            addUpdateListener {
                val f = it.animatedFraction
                lp.x = (fromX + (targetX - fromX) * f).roundToInt()
                lp.y = (fromY + (targetY - fromY) * f).roundToInt()
                updateLayout(view, lp)
            }
        }
        dockAnimator = anim
        anim.start()
    }

    private fun updateLayout(view: View, lp: WindowManager.LayoutParams) {
        try {
            windowManager?.updateViewLayout(view, lp)
        } catch (_: Throwable) {
        }
    }

    private fun currentSize(view: View): Int =
        if (ballSize > 0) ballSize else view.width.coerceAtLeast(1)

    private class DragTouch(private val context: Context) : View.OnTouchListener {
        private var downRawX = 0f
        private var downRawY = 0f
        private var startX = 0
        private var startY = 0
        private var moved = false
        private var downAt = 0L

        override fun onTouch(view: View, event: MotionEvent): Boolean {
            val lp = windowParams ?: return false
            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    cancelDock()
                    expandBall(false)
                    downRawX = event.rawX
                    downRawY = event.rawY
                    startX = lp.x
                    startY = lp.y
                    moved = false
                    downAt = SystemClock.uptimeMillis()
                    return true
                }

                MotionEvent.ACTION_MOVE -> {
                    val dx = event.rawX - downRawX
                    val dy = event.rawY - downRawY
                    if (!moved && (kotlin.math.abs(dx) > TOUCH_SLOP || kotlin.math.abs(dy) > TOUCH_SLOP)) {
                        moved = true
                    }
                    if (moved) {
                        val metrics = context.resources.displayMetrics
                        val size = currentSize(view)
                        lp.x = (startX + dx).roundToInt()
                            .coerceIn(0, (metrics.widthPixels - size).coerceAtLeast(0))
                        lp.y = (startY + dy).roundToInt()
                            .coerceIn(0, (metrics.heightPixels - size).coerceAtLeast(0))
                        updateLayout(view, lp)
                    }
                    return true
                }

                MotionEvent.ACTION_UP -> {
                    if (!moved && SystemClock.uptimeMillis() - downAt < 400) {
                        view.performClick()
                    }
                    scheduleDock()
                    return true
                }

                MotionEvent.ACTION_CANCEL -> {
                    scheduleDock()
                    return true
                }
            }
            return false
        }
    }

    // ------------------------------------------------------------ 图标

    private fun applyBallIcon(view: ImageView, context: Context) {
        val size = if (ballSize > 0) ballSize
        else (BALL_SIZE_DP * context.resources.displayMetrics.density).roundToInt()
        val bitmap = loadBallBitmap(context, size)
        if (bitmap != null) {
            view.setImageBitmap(bitmap)
        } else {
            view.setImageDrawable(null)
        }
    }

    /** 自定义图标优先，其次模块内置 deepsleep.png，最后退回宿主图标 */
    private fun loadBallBitmap(context: Context, size: Int): Bitmap? {
        val custom = configuredIconPath()
        if (custom.isNotEmpty()) {
            val decoded = runCatching { decodeFile(custom, size) }.getOrNull()
            if (decoded != null) return circular(decoded, size)
        }
        val drawable = runCatching { moduleDrawable(context, DEFAULT_ICON) }.getOrNull()
            ?: runCatching { context.applicationInfo?.loadIcon(context.packageManager) }.getOrNull()
            ?: return null
        return circular(drawableToBitmap(drawable, size), size)
    }

    private fun decodeFile(path: String, size: Int): Bitmap? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        var sample = 1
        while (bounds.outWidth / (sample * 2) >= size * 2 && bounds.outHeight / (sample * 2) >= size * 2) {
            sample *= 2
        }
        return BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
    }

    private fun drawableToBitmap(drawable: Drawable, size: Int): Bitmap {
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        drawable.setBounds(0, 0, size, size)
        drawable.draw(canvas)
        return bitmap
    }

    /** 居中裁成正方形后按圆形遮罩输出 */
    private fun circular(src: Bitmap, size: Int): Bitmap {
        val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(out)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        val scale = size / min(src.width, src.height).toFloat()
        val matrix = Matrix().apply {
            postScale(scale, scale)
            postTranslate((size - src.width * scale) / 2f, (size - src.height * scale) / 2f)
        }
        paint.shader = BitmapShader(src, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP).apply {
            setLocalMatrix(matrix)
        }
        canvas.drawCircle(size / 2f, size / 2f, size / 2f, paint)
        return out
    }

    /** 宿主进程读模块资源：先试 createPackageContext，再退回模块 APK 资源表 */
    @Suppress("DEPRECATION")
    private fun moduleDrawable(context: Context, name: String): Drawable? {
        runCatching {
            val pkg = context.createPackageContext(MODULE_PACKAGE, Context.CONTEXT_IGNORE_SECURITY)
            val id = pkg.resources.getIdentifier(name, "drawable", MODULE_PACKAGE)
            if (id != 0) return pkg.resources.getDrawable(id, null)
        }
        runCatching {
            val apk = me.lengyu.qedge.lifecycle.Parasitics.moduleApkPath() ?: return null
            val assets = AssetManager::class.java.getDeclaredConstructor()
                .apply { isAccessible = true }.newInstance()
            AssetManager::class.java.getDeclaredMethod("addAssetPath", String::class.java)
                .apply { isAccessible = true }.invoke(assets, apk)
            val res = Resources(assets, context.resources.displayMetrics, context.resources.configuration)
            val id = res.getIdentifier(name, "drawable", MODULE_PACKAGE)
            if (id != 0) return res.getDrawable(id, null)
        }
        return null
    }
}
