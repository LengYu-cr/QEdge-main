package me.lengyu.qedge.hook.item.level

import android.app.Activity
import android.media.AudioTrack
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.SurfaceView
import android.view.TextureView
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import me.lengyu.qedge.hook.annotation.HookItemAnnotation
import me.lengyu.qedge.hook.base.BaseSwitchHookItem
import me.lengyu.qedge.utils.HostInfo
import me.lengyu.qedge.utils.JsonConfigUtils
import me.lengyu.qedge.utils.LogUtils
import me.lengyu.qedge.utils.ModuleConfig
import me.lengyu.qedge.utils.hook.hookAfter
import me.lengyu.qedge.utils.hook.hookBefore
import java.lang.ref.WeakReference

/**
 * @Author 冷雨
 * @Description 每日登录经典农场·静默执行（只在小游戏所在的子进程生效）
 *
 * 农场是小游戏，必须真实跑起小游戏运行时（Activity + GL surface）才会向游戏服务端上报每日登录，
 * 所以主进程（[LevelBoost]）只用官方 MiniAppLauncher 把它拉起来，真正的「不打扰」在这里做：
 *  ① 窗口压成 1px 且全透明：画面看不到，但 surface 仍然有效，渲染与网络上报照常跑；
 *  ② 去掉焦点与触摸：用户的手势继续落在下层 QQ 页面上；
 *  ③ 拉起期间静音 AudioTrack，避免突然出声；
 *  ④ 跑够 [LevelBoost.FARM_PLAY_MS] 后自动 finish，回到用户原来的页面。
 *
 * 只有主进程刚写过 [LevelBoost.SP_FARM_PENDING_AT] 的那一次会被接管，
 * 用户自己打开的小程序、农场不受影响。
 *
 * 不写死进程名：小游戏可能跑在 :miniapp 或其它子进程，绑定错了就完全接不到，
 * 因此所有进程都装，但主进程直接排除，只在子进程里按标记生效。
 */
@HookItemAnnotation(
    value = "农场静默登录",
    category = "item",
    tag = "农场静默登录",
    desc = "主进程拉起经典农场后隐藏窗口并自动关闭，只在小游戏子进程生效",
    process = ""
)
object MiniAppFarmLogin : BaseSwitchHookItem() {

    private const val TAG = "MiniAppFarmLogin"

    /** 拉起标记的有效期，超过这个时间的标记视为历史残留 */
    private const val MARKER_WINDOW_MS = 90_000L

    /** 配置落盘有 300ms 去抖，onCreate 可能早于标记可见，按这几个时间点补查 */
    private val RETRY_DELAYS_MS = longArrayOf(800L, 1800L, 3200L)

    /** 小游戏会自己改窗口参数，隐藏后按这几个时间点再压一次 */
    private val HIDE_AGAIN_DELAYS_MS = longArrayOf(500L, 1500L)

    private val mainHandler = Handler(Looper.getMainLooper())
    private var current = WeakReference<Activity>(null)

    /** 已经处理过的拉起标记，保证一次拉起只挂一个关闭任务 */
    private var lastMarker = 0L

    /**
     * 本进程已经确认过的标记。
     * 主进程的 pendingAt 可能被后续写入覆盖掉，命中之后一律以这里的值为准。
     */
    private var activeMarker = 0L

    /** 已经关闭过的那一次拉起，避免同一标记把后续新起的 Activity 再藏一遍 */
    private var consumedMarker = 0L

    private val finishRunnable = Runnable {
        consumedMarker = activeMarker
        activeMarker = 0L
        runCatching { current.get()?.finish() }
            .onFailure { LogUtils.e(TAG, "finish error: ${it.message}") }
        // LogUtils.w(TAG, "farm window closed")
    }

    override fun onInit(): Boolean = HostInfo.isQQ

    override fun onHook() {
        val process = HostInfo.processName.orEmpty()
        // 主进程只负责拉起，不接管界面，避免误伤 QQ 自己的 Activity
        if (process == HostInfo.packageName) return
        //  LogUtils.w(TAG, "hook installed in $process")
        // onCreate 之前改窗口格式：默认是 OPAQUE，整块 surface 只输出黑，
        // 后面无论怎么调 alpha 都是黑的；必须先声明 TRANSLUCENT 才能在 activitiy 代码里变透明
        Activity::class.java.getDeclaredMethod("onCreate", Bundle::class.java).hookBefore {
            val activity = it.thisObject as? Activity ?: return@hookBefore
            if (!isFarmLaunch()) return@hookBefore
            runCatching {
                activity.window.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            }.onFailure { e -> LogUtils.e(TAG, "setFormat error: ${e.message}") }
        }
        // onCreate 先登记，onResume 再落地：onResume 时 window/decor 已经准备好了
        Activity::class.java.getDeclaredMethod("onCreate", Bundle::class.java).hookAfter {
            val activity = it.thisObject as? Activity ?: return@hookAfter
            if (isFarmLaunch()) {
                // 这里就压掉：等 onResume 再压会先黑 1~2 秒
                handleActivity(activity)
                return@hookAfter
            }
            // 主进程写标记有落盘去抖，这里补几次重试，避免首屏没被隐藏
            for (delay in RETRY_DELAYS_MS) {
                mainHandler.postDelayed({
                    if (!activity.isFinishing) handleActivity(activity)
                }, delay)
            }
        }
        Activity::class.java.getDeclaredMethod("onResume").hookAfter {
            val activity = it.thisObject as? Activity ?: return@hookAfter
            handleActivity(activity)
        }
        // 静默：拉起窗口期内直接吞掉小游戏音频播放
        runCatching {
            AudioTrack::class.java.getDeclaredMethod("play").hookBefore {
                if (isFarmLaunch()) it.setResult(null)
            }
        }.onFailure { LogUtils.e(TAG, "hook AudioTrack error: ${it.message}") }
    }

    private fun handleActivity(activity: Activity) {
        val marker = farmMarker()
        if (marker <= 0L) return
        val now = System.currentTimeMillis()
        if (now - marker !in 0..MARKER_WINDOW_MS) return

        activeMarker = marker
        hide(activity)
        current = WeakReference(activity)
        // LogUtils.w(TAG, "hide farm activity: ${activity.javaClass.name}")
        // 小游戏在 onResume 后会自行改窗口（全屏、重布局），这里补两次把尺寸与透明度压回去
        for (delay in HIDE_AGAIN_DELAYS_MS) {
            mainHandler.postDelayed({ if (!activity.isFinishing) hide(activity) }, delay)
        }

        // 回报主进程：窗口已经被接管，可以算今天完成
        if (marker != lastMarker) {
            lastMarker = marker
            runCatching {
                JsonConfigUtils.putLong(
                    farmConfirmDir(), LevelBoost.FARM_CONFIRM_FILE,
                    LevelBoost.FARM_CONFIRM_KEY, marker
                )
            }.onFailure { LogUtils.e(TAG, "confirm error: ${it.message}") }
        }

        // 到点自动关闭；如果已经超时（比如游戏内又起了新 Activity）就立刻关
        mainHandler.removeCallbacks(finishRunnable)
        val left = marker + LevelBoost.FARM_PLAY_MS - now
        if (left <= 0L) {
            mainHandler.post(finishRunnable)
        } else {
            mainHandler.postDelayed(finishRunnable, left)
        }
    }

    /**
     * 把窗口压成全透明、不可触摸。
     *
     * 黑屏的根因是窗口格式：默认 PixelFormat.OPAQUE 的窗口表面永远不透明，
     * alpha 设成 0 也只是「不画」，底座仍是黑，所以必须先把窗口改成 TRANSLUCENT
     * （在 onCreate 之前改，见 onHook；这里再兜一次）。
     * 不能设 GONE/INVISIBLE：窗口不可见后 SurfaceView 停止出帧，小游戏逻辑跟着停，
     * 登录上报就完不成；也不能改尺寸，GL surface 会重建失败。
     */
    private fun hide(activity: Activity) {
        runCatching {
            val window = activity.window
            window.setFormat(android.graphics.PixelFormat.TRANSLUCENT)
            window.setBackgroundDrawable(android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT))
            window.addFlags(
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
            )
            val lp = window.attributes
            lp.alpha = 0f
            lp.dimAmount = 0f
            window.attributes = lp
            val decor = window.decorView
            decor.setBackgroundColor(android.graphics.Color.TRANSPARENT)
            decor.alpha = 0f
            dimSurfaces(decor)
        }.onFailure { LogUtils.e(TAG, "hide error: ${it.message}") }
    }

    /** SurfaceView/TextureView 的图层不吃父布局的透明度，单独压掉 */
    private fun dimSurfaces(view: View) {
        when (view) {
            is SurfaceView -> view.alpha = 0f
            is TextureView -> view.alpha = 0f
        }
        if (view is ViewGroup) {
            for (i in 0 until view.childCount) dimSurfaces(view.getChildAt(i))
        }
    }

    private fun isFarmLaunch(): Boolean {
        val marker = farmMarker()
        if (marker <= 0L) return false
        return System.currentTimeMillis() - marker in 0..MARKER_WINDOW_MS
    }

    private fun farmConfirmDir(): String = "${HostInfo.getModuleDataPath()}data/"

    /**
     * 本次拉起标记：取「本进程确认过的」和「主进程刚写的」里更新的那个。
     * 只认 activeMarker 会导致用户连续触发两次时，第二次沿用上一次的旧时间戳，
     * 剩余时长算成负数，窗口刚出现就被关掉（表现为 Toast 后几秒就退出）。
     */
    private fun farmMarker(): Long {
        val now = System.currentTimeMillis()
        val pending = runCatching { ModuleConfig.getLong(LevelBoost.SP_FARM_PENDING_AT, 0L) }
            .getOrDefault(0L)
        val fromConfig = if (
            pending > 0L && pending != consumedMarker && now - pending in 0..MARKER_WINDOW_MS
        ) pending else 0L
        val fromProcess = if (
            activeMarker > 0L && now - activeMarker in 0..MARKER_WINDOW_MS
        ) activeMarker else 0L
        return maxOf(fromConfig, fromProcess)
    }
}
