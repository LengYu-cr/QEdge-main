package androidx.recyclerview.widget;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Rect;
import android.view.View;
import android.view.ViewGroup;

/**
 * 编译期桩：真实实现在 QQ 宿主里（qqinterface 是 compileOnly，不会打进模块）。
 *
 * 只声明 QEdge 脚本适配器用到的成员，签名与 androidx.recyclerview 保持一致；
 * 宿主没有该类时，只有调用 RecyclerView 相关脚本 API 才会报错。
 */
public abstract class RecyclerView extends ViewGroup {

    public static final int NO_POSITION = -1;

    public RecyclerView(Context context) {
        super(context);
    }

    public int getChildAdapterPosition(View child) {
        return NO_POSITION;
    }

    public static abstract class ViewHolder {
        public final View itemView;

        public ViewHolder(View itemView) {
            this.itemView = itemView;
        }

        public final int getBindingAdapterPosition() {
            return NO_POSITION;
        }
    }

    public static abstract class Adapter<VH extends ViewHolder> {

        public abstract int getItemCount();

        public abstract VH onCreateViewHolder(ViewGroup parent, int viewType);

        public abstract void onBindViewHolder(VH holder, int position);

        public final void notifyDataSetChanged() {
        }

        public final void notifyItemChanged(int position) {
        }

        public final void notifyItemRangeChanged(int positionStart, int itemCount) {
        }

        public final void notifyItemInserted(int position) {
        }

        public final void notifyItemRemoved(int position) {
        }
    }

    public static abstract class ItemDecoration {

        public void getItemOffsets(Rect outRect, View view, RecyclerView parent, State state) {
        }

        public void onDraw(Canvas c, RecyclerView parent, State state) {
        }
    }

    public static class State {
    }
}
