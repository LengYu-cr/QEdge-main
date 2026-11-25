package me.lengyu.qedge.plugin.api;

import android.graphics.Canvas;
import android.graphics.Rect;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;

import androidx.recyclerview.widget.RecyclerView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.IntSupplier;

import me.lengyu.qedge.utils.LogUtils;

/**
 * RecyclerView.Adapter / ItemDecoration 的脚本适配层。
 *
 * 这两个都是类（不是接口），脚本不能匿名继承；这里用脚本提供的回调生成真实子类。
 * 宿主没有 androidx.recyclerview 时，本类加载失败只影响这两个 API，其余脚本功能不受影响。
 */
public final class ScriptRecyclerAdapters {

    private static final String TAG = "ScriptRecycler";

    /** 后台重新取脚本 itemCount 的最小间隔：getItemCount 会被布局高频调用，不能每次都穿透脚本 */
    private static final long COUNT_REFRESH_INTERVAL_MS = 200L;

    /** 取脚本 itemCount 的执行线程：lambdaCall 遇上闸门被占会同步等待，不能放在 UI 线程上 */
    private static final ExecutorService COUNT_EXECUTOR = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "ScriptAdapter-count");
        t.setDaemon(true);
        return t;
    });

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private ScriptRecyclerAdapters() {
    }

    /** 创建条目 View：parent 是 RecyclerView，通常只用来取 Context/布局参数。 */
    public interface ItemViewFactory {
        View create(ViewGroup parent);
    }

    /** 绑定条目数据。 */
    public interface ItemBinder {
        void bind(View itemView, int position);
    }

    /** 条目间距/偏移。 */
    public interface ItemOffsetFunction {
        void getOffsets(Rect outRect, View itemView, int position);
    }

    /** 条目装饰绘制，在每个条目下方调用。 */
    public interface ItemDrawFunction {
        void draw(Canvas canvas, View itemView, int position);
    }

    public static Object createAdapter(IntSupplier itemCount,
                                       ItemViewFactory factory,
                                       ItemBinder binder) {
        return new ScriptAdapter(itemCount, factory, binder);
    }

    public static Object createDecoration(ItemOffsetFunction offsets, ItemDrawFunction draw) {
        return new ScriptDecoration(offsets, draw);
    }

    private static final class ScriptAdapter extends RecyclerView.Adapter<ScriptAdapter.Holder> {

        private final IntSupplier itemCount;
        private final ItemViewFactory factory;
        private final ItemBinder binder;

        /** 宿主侧缓存的数量：UI 线程只读它，绝不在布局期间穿透脚本 */
        private volatile int itemCountCache;
        private final AtomicBoolean countRefreshing = new AtomicBoolean(false);
        private volatile long lastCountRefreshAt;

        ScriptAdapter(IntSupplier itemCount, ItemViewFactory factory, ItemBinder binder) {
            this.itemCount = itemCount;
            this.factory = factory;
            this.binder = binder;
            // 构造发生在脚本线程，这里同步取一次是安全的
            this.itemCountCache = safeItemCount();
        }

        @Override
        public int getItemCount() {
            refreshCountAsync();
            return itemCountCache;
        }

        /**
         * 刷新缓存的数量。
         *
         * `IntSupplier.getAsInt()` 走的是非 void 的 lambdaCall，闸门被占时会同步等待；
         * 布局期间被高频调用，所以只读缓存，另用后台线程节流取样，值变了再回主线程刷新列表。
         */
        private void refreshCountAsync() {
            long now = SystemClock.uptimeMillis();
            if (now - lastCountRefreshAt < COUNT_REFRESH_INTERVAL_MS) return;
            if (!countRefreshing.compareAndSet(false, true)) return;
            lastCountRefreshAt = now;
            COUNT_EXECUTOR.execute(() -> {
                try {
                    int value = safeItemCount();
                    if (value != itemCountCache) {
                        itemCountCache = value;
                        MAIN.post(this::notifyDataSetChanged);
                    }
                } finally {
                    countRefreshing.set(false);
                }
            });
        }

        private int safeItemCount() {
            try {
                return Math.max(0, itemCount.getAsInt());
            } catch (Throwable t) {
                LogUtils.e(TAG, "itemCount 取值失败: " + t);
                return 0;
            }
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            View view = factory.create(parent);
            if (view == null) {
                // ViewHolder 的 itemView 非空检查抛的是 IllegalArgumentException，直接把整个列表搞崩
                LogUtils.e(TAG, "onCreateViewHolder 返回 null view，已用空 FrameLayout 兜底");
                view = new FrameLayout(parent.getContext());
            }
            return new Holder(view);
        }

        @Override
        public void onBindViewHolder(Holder holder, int position) {
            // void 回调在闸门被占时会被推迟执行，届时条目可能已被复用/移动；
            // 位次还能查到且与传入 position 不一致，就放弃这次绑定，避免把数据写串。
            int current = holder.getBindingAdapterPosition();
            if (current != RecyclerView.NO_POSITION && current != position) return;
            binder.bind(holder.itemView, position);
        }

        static final class Holder extends RecyclerView.ViewHolder {
            Holder(View itemView) {
                super(itemView);
            }
        }
    }

    private static final class ScriptDecoration extends RecyclerView.ItemDecoration {

        private final ItemOffsetFunction offsets;
        private final ItemDrawFunction draw;

        ScriptDecoration(ItemOffsetFunction offsets, ItemDrawFunction draw) {
            this.offsets = offsets;
            this.draw = draw;
        }

        @Override
        public void getItemOffsets(Rect outRect, View view, RecyclerView parent,
                                   RecyclerView.State state) {
            if (offsets == null) return;
            offsets.getOffsets(outRect, view, parent.getChildAdapterPosition(view));
        }

        @Override
        public void onDraw(Canvas canvas, RecyclerView parent, RecyclerView.State state) {
            if (draw == null) return;
            for (int i = 0; i < parent.getChildCount(); i++) {
                View child = parent.getChildAt(i);
                draw.draw(canvas, child, parent.getChildAdapterPosition(child));
            }
        }
    }
}
