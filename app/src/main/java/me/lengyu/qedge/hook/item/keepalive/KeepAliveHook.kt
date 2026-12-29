package me.lengyu.qedge.hook.item.keepalive

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import me.lengyu.qedge.coldrain.ai.McpWindow
import me.lengyu.qedge.hook.annotation.HookCategory
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
/**
 * @Author 冷雨
 * @Description QQ进程保活：悬浮球/后台通知
 */
@HookItemAnnotation(
    value = "保活机制",
    desc = "QQ进程保活：悬浮球/后台通知",
    category = HookCategory.OTHER,
    // 只在宿主主进程生效：子进程各自会建一份悬浮球，导致屏幕上出现多个球
    process = "Main"
)
object KeepAliveHook : BaseSwitchHookItem() {

    private const val TAG = "KeepAliveHook"
    private const val CHANNEL_BG = "qedge_keepalive_bg"
    private const val NOTIF_ID_BG = 0x6902
    private const val NOTIF_RESHOW_INTERVAL = 3000L

    /** 悬浮球保活：复用 MCP 悬浮球，MCP 那边开启时不会重复创建 */
    const val SP_BALL = "keep_alive_pixel"
    const val SP_BACKGROUND = "keep_alive_background"

    private var notificationManager: NotificationManager? = null
    private var channelCreated = false

    private val mainHandler = Handler(Looper.getMainLooper())
    private var notifReshowRunning = false

    private val notifReshowRunnable = object : Runnable {
        override fun run() {
            try {
                val ctx = HostInfo.getHostContext() ?: return
                ensureChannel()
                if (ModuleConfig.getBoolean(SP_BACKGROUND, false)) {
                    notificationManager?.notify(NOTIF_ID_BG, buildNotification(ctx, "QEdge", "保活服务运行中", false))
                }
            } catch (e: Throwable) {
                LogUtils.e(TAG, "notif reshow: ${e.message}")
            }
            if (notifReshowRunning) {
                mainHandler.postDelayed(this, NOTIF_RESHOW_INTERVAL)
            }
        }
    }

    override fun onInit(): Boolean = HostInfo.isQQ || HostInfo.isTIM

    override fun onHook() {
        refresh()
    }

    fun isBallEnabled(): Boolean = ModuleConfig.getBoolean(SP_BALL, false)

    /** 悬浮球开关与 MCP 悬浮窗共用，统一由 McpWindow.setWindowEnabled 调用 */
    fun setBallEnabled(enabled: Boolean) {
        ModuleConfig.putBoolean(SP_BALL, enabled)
    }

    /** 账号被拉黑时立即停止保活通知与重显任务 */
    @JvmStatic
    fun stopAll() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { stopAll() }
            return
        }
        stopNotifReshow()
        try {
            notificationManager?.cancel(NOTIF_ID_BG)
        } catch (_: Throwable) {
        }
    }

    fun refresh() {
        if (Looper.myLooper() != Looper.getMainLooper()) {
            mainHandler.post { refresh() }
            return
        }
        try {
            val ctx = HostInfo.getHostContext() ?: return
            if (notificationManager == null) {
                notificationManager = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            }

            val bgEnabled = ModuleConfig.getBoolean(SP_BACKGROUND, false)
            if (bgEnabled) {
                ensureChannel()
                notificationManager?.notify(NOTIF_ID_BG, buildNotification(ctx, "QEdge", "保活服务运行中", false))
                startNotifReshow()
            } else {
                notificationManager?.cancel(NOTIF_ID_BG)
                stopNotifReshow()
            }

            // 悬浮球显隐统一由 McpWindow 管理：保活开关或 MCP 悬浮窗任一开启即显示
            McpWindow.sync()
        } catch (e: Throwable) {
            LogUtils.e(TAG, "refresh error: ${e.message}")
        }
    }

    private fun startNotifReshow() {
        if (notifReshowRunning) return
        notifReshowRunning = true
        mainHandler.postDelayed(notifReshowRunnable, NOTIF_RESHOW_INTERVAL)
    }

    private fun stopNotifReshow() {
        notifReshowRunning = false
        mainHandler.removeCallbacks(notifReshowRunnable)
    }

    private fun ensureChannel() {
        if (channelCreated) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            notificationManager?.createNotificationChannel(
                NotificationChannel(CHANNEL_BG, "QEdge保活(后台)", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "后台保活通知"
                    setShowBadge(false)
                }
            )
        }
        channelCreated = true
    }

    private fun buildNotification(ctx: Context, title: String, text: String, ongoing: Boolean): Notification {
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(ctx, CHANNEL_BG)
        else
            @Suppress("DEPRECATION") Notification.Builder(ctx)

        val iconRes = ctx.applicationInfo?.icon ?: android.R.drawable.ic_dialog_info
        builder.setSmallIcon(iconRes)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setShowWhen(false)
            .setContentIntent(android.app.PendingIntent.getActivity(
                ctx, 0,
                ctx.packageManager.getLaunchIntentForPackage(ctx.packageName) ?: android.content.Intent(),
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) android.app.PendingIntent.FLAG_IMMUTABLE else 0
            ))
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            @Suppress("DEPRECATION")
            builder.setPriority(if (ongoing) Notification.PRIORITY_HIGH else Notification.PRIORITY_MIN)
        }
        return builder.build()
    }
}
