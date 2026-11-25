package me.lengyu.qedge.plugin.api;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.graphics.Canvas;
import android.graphics.ColorFilter;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;

import java.util.Timer;
import java.util.TimerTask;

import me.lengyu.qedge.utils.HostInfo;
import me.lengyu.qedge.utils.LogUtils;

/**
 * 脚本到 Android 抽象类/需继承类的适配层。
 *
 * 解释器的匿名类只能实现接口（底层是 java.lang.reflect.Proxy），无法匿名继承
 * Drawable、TimerTask、BroadcastReceiver 这类类；这里由宿主写真实子类，
 * 脚本只提供接口实现（lambda 或脚本对象）。
 */
public final class ScriptAdapters {

    private ScriptAdapters() {
    }

    /** 脚本定时任务共用的 daemon Timer，插件停止时逐个取消任务。 */
    private static final Timer TIMER = new Timer("qedge-script-timer", true);

    // ---------------- Drawable ----------------

    /** 脚本绘制回调：画布已经平移到 Drawable 的 bounds 原点，按 0..width/0..height 绘制。 */
    public interface DrawFunction {
        void draw(Canvas canvas);
    }

    public static Drawable createDrawable(DrawFunction function) {
        return new ScriptDrawable(function);
    }

    private static final class ScriptDrawable extends Drawable {

        private final DrawFunction function;
        private int alpha = 255;

        ScriptDrawable(DrawFunction function) {
            this.function = function;
        }

        @Override
        public void draw(Canvas canvas) {
            Rect bounds = getBounds();
            int width = bounds.width();
            int height = bounds.height();
            if (width <= 0 || height <= 0) return;
            int save = canvas.save();
            canvas.translate(bounds.left, bounds.top);
            canvas.clipRect(0, 0, width, height);
            if (alpha < 255) {
                canvas.saveLayerAlpha(0f, 0f, (float) width, (float) height, alpha);
            }
            try {
                function.draw(canvas);
            } finally {
                canvas.restoreToCount(save);
            }
        }

        @Override
        public void setAlpha(int alpha) {
            this.alpha = alpha;
            invalidateSelf();
        }

        @Override
        public void setColorFilter(ColorFilter colorFilter) {
            // 颜色过滤由脚本自己在 Paint 上处理
        }

        @Override
        public int getOpacity() {
            return PixelFormat.TRANSLUCENT;
        }
    }

    // ---------------- TimerTask ----------------

    /** 脚本定时回调。 */
    public interface TimerFunction {
        void run();
    }

    /**
     * 投递一个定时任务：[periodMillis] 大于 0 时按固定周期重复，否则只执行一次。
     * 返回真实的 TimerTask，脚本可调用 cancel() 提前停止。
     */
    public static TimerTask scheduleTimer(long delayMillis, long periodMillis, TimerFunction function) {
        TimerTask task = new TimerTask() {
            @Override
            public void run() {
                try {
                    function.run();
                } catch (Throwable e) {
                    // 异常不能让 Timer 线程终止（否则后续周期任务全部丢失）
                    LogUtils.e("ScriptAdapters", e);
                }
            }
        };
        if (periodMillis > 0L) {
            TIMER.scheduleAtFixedRate(task, Math.max(0L, delayMillis), periodMillis);
        } else {
            TIMER.schedule(task, Math.max(0L, delayMillis));
        }
        return task;
    }

    // ---------------- BroadcastReceiver ----------------

    /** 脚本广播回调。 */
    public interface ReceiverFunction {
        void onReceive(Context context, Intent intent);
    }

    /** 宿主进程的 Application Context（优先），拿不到时退回当前 Activity。 */
    public static Context appContext() {
        try {
            Context context = HostInfo.getHostContext();
            if (context != null) return context;
        } catch (Throwable ignored) {
        }
        try {
            return me.lengyu.qedge.utils.qq.QQCurrentEnv.getActivity();
        } catch (Throwable ignored) {
            return null;
        }
    }

    public static BroadcastReceiver registerReceiver(Context context,
                                                     ReceiverFunction function,
                                                     String... actions) {
        BroadcastReceiver receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context ctx, Intent intent) {
                function.onReceive(ctx, intent);
            }
        };
        IntentFilter filter = new IntentFilter();
        if (actions != null) {
            for (String action : actions) {
                if (action != null && !action.isEmpty()) filter.addAction(action);
            }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            // Android 13 起动态注册必须声明导出性；监听其它应用的广播只能用 EXPORTED
            context.registerReceiver(receiver, filter, Context.RECEIVER_EXPORTED);
        } else {
            context.registerReceiver(receiver, filter);
        }
        return receiver;
    }

    public static void unregisterReceiver(BroadcastReceiver receiver) {
        Context context = appContext();
        if (context == null) return;
        try {
            context.unregisterReceiver(receiver);
        } catch (Throwable e) {
            // 已经注销过或注册时用的别的 Context：忽略
            LogUtils.e("ScriptAdapters", e);
        }
    }
}
