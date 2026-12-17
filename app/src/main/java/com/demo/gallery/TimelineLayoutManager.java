package com.demo.gallery;

import android.os.Parcel;
import android.os.Parcelable;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.Interpolator;

import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/**
 * 时间线网格 LayoutManager（RecyclerView 1.3.2 真实 API）。
 *
 * 系统相册用自绘 View：item 只是数据 + Canvas 矩形，改列数=重算 Rect 做 lerp。
 * 这里用 RecyclerView 复刻同一思路：
 *  1. refreshGeometry() 按当前列数一次性算出每个 position 的精确矩形（int[] 缓存）；
 *  2. onLayoutChildren() 单趟扫描，按矩形直接 child.layout()，不走测量；
 *  3. scrollVerticallyBy() 由 RecyclerView 内置拖拽/惯性直接驱动；
 *  4. animateToColumns() 对现存 child 做 translation+scale 插值动画
 *     （final rect 先落位，再反向偏移后归位）——等价于自绘方案的 Rect lerp。
 */
public class TimelineLayoutManager extends RecyclerView.LayoutManager implements Parcelable {

    private final int[] headerH;   // [YEAR, MONTH, DAY] px
    private final int gap;         // 1px 紧网格

    private int columns = 3;
    private int cell = 0;
    private int pitch = 0;
    private int geomWidth = -1;
    private int totalH = 0;
    private float offsetY = 0f;
    private int[] itemTop;
    private int[] itemLeft;
    private boolean animating;
    private final long animDuration = 280;

    // 由 Activity 注入（1.3.2 的 LayoutManager 没有 getParent()/getContext()）
    private RecyclerView mRv;
    private TimelineAdapter mAdapter;

    private static final Interpolator SMOOTH = t -> t * t * (3 - 2 * t);

    public TimelineLayoutManager(int[] headerHeightsPx, int gapPx) {
        this.headerH = headerHeightsPx;
        this.gap = gapPx;
    }

    public void bind(RecyclerView rv, TimelineAdapter adapter) {
        this.mRv = rv;
        this.mAdapter = adapter;
    }

    // ---------- LayoutManager 必备 ----------

    @Override
    public RecyclerView.LayoutParams generateDefaultLayoutParams() {
        return new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT);
    }

    @Override
    public RecyclerView.LayoutParams generateLayoutParams(ViewGroup.LayoutParams lp) {
        return new RecyclerView.LayoutParams(lp);
    }

    @Override
    public boolean checkLayoutParams(RecyclerView.LayoutParams lp) {
        return true;
    }

    // ---------- 几何 ----------

    private int headerHeightOf(int type) {
        switch (type) {
            case TLItem.TYPE_YEAR: return headerH[0];
            case TLItem.TYPE_MONTH: return headerH[1];
            case TLItem.TYPE_DAY: return headerH[2];
            default: return cell;
        }
    }

    private static boolean isHeader(int type) {
        return type != TLItem.TYPE_PHOTO;
    }

    /** 按当前列数重算所有 item 矩形。O(n)。 */
    private void refreshGeometry() {
        int w = getWidth();
        if (w <= 0) return;
        geomWidth = w;
        cell = (w - (columns - 1) * gap) / columns;
        pitch = cell + gap;

        TimelineAdapter adapter = mAdapter;
        int n = adapter == null ? 0 : adapter.getItemCount();
        int[] tops = new int[Math.max(n, 1)];
        int[] lefts = new int[Math.max(n, 1)];
        int y = 0, slot = 0;
        for (int i = 0; i < n; i++) {
            int type = adapter.getTypeOf(i);
            if (isHeader(type)) {
                if (slot > 0) { y += pitch; slot = 0; }
                tops[i] = y;
                lefts[i] = 0;
                y += headerHeightOf(type);
            } else {
                lefts[i] = slot * pitch;
                tops[i] = y;
                slot++;
                if (slot == columns) { y += pitch; slot = 0; }
            }
        }
        if (slot > 0) y += cell; else y -= gap;
        totalH = Math.max(y, 0);
        offsetY = Math.min(Math.max(offsetY, 0f), Math.max(totalH - getHeight(), 0));
        itemTop = tops;
        itemLeft = lefts;
        android.util.Log.i("GalleryLM", "geom cols=" + columns + " totalH=" + totalH);
    }

    @Override
    public void onLayoutChildren(RecyclerView.Recycler recycler, RecyclerView.State state) {
        TimelineAdapter adapter = mAdapter;
        if (state.getItemCount() == 0 || adapter == null) {
            detachAndScrapAttachedViews(recycler);
            return;
        }
        int w = getWidth();
        if (w <= 0) return;
        if (w != geomWidth || itemTop == null) refreshGeometry();
        if (animating) return; // 动画期间保持 animateToColumns 摆放的矩形

        layoutPass(recycler, adapter, state.getItemCount(), state);
    }

    /** 滚动/布局后回调首尾可见 position，用于顶部日期范围副标题 */
    public interface VisibleRangeListener {
        void onVisibleRange(int firstPos, int lastPos);
    }

    private VisibleRangeListener rangeListener;
    private int lastFirst = -1, lastLast = -1;

    public void setVisibleRangeListener(VisibleRangeListener l) {
        this.rangeListener = l;
    }

    private void notifyRange(int first, int last) {
        if (rangeListener == null || first == lastFirst && last == lastLast) return;
        lastFirst = first;
        lastLast = last;
        rangeListener.onVisibleRange(first, last);
    }

    /** 单趟扫描布局（滚动时高频调用）。注意：itemTop 是内容坐标，屏幕坐标要减 offsetY */
    private void layoutPass(RecyclerView.Recycler recycler, TimelineAdapter adapter, int n,
                           RecyclerView.State state) {
        detachAndScrapAttachedViews(recycler);
        int vh = getHeight();
        int w = getWidth();
        int topPx = (int) offsetY;
        int first = -1, last = -1;
        for (int i = 0; i < n; i++) {
            int type = adapter.getTypeOf(i);
            int t = itemTop[i];
            int h = isHeader(type) ? headerHeightOf(type) : cell;
            int b = t + h;
            if (b < topPx) continue;
            if (t >= topPx + vh) break;
            View child = recycler.getViewForPosition(i);
            addView(child);
            int rw = isHeader(type) ? w : cell;
            int l = itemLeft[i];
            int st = t - topPx;
            child.measure(View.MeasureSpec.makeMeasureSpec(rw, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(h, View.MeasureSpec.EXACTLY));
            child.layout(l, st, l + rw, st + h);
            if (t < topPx) {
                removeAndRecycleView(child, recycler);
            }
            if (first < 0) first = i;
            last = i;
        }
        notifyRange(first, last);
    }

    // ---------- 滚动 ----------

    @Override
    public int scrollVerticallyBy(int dy, RecyclerView.Recycler recycler, RecyclerView.State state) {
        if (animating || totalH <= 0 || state == null) return 0;
        int max = Math.max(totalH - getHeight(), 0);
        float old = offsetY;
        float next = Math.min(Math.max(offsetY + dy, 0f), max);
        int consumed = Math.round(next - old);
        if (consumed == 0) return 0;
        offsetY = next;
        if (mAdapter != null) layoutPass(recycler, mAdapter, state.getItemCount(), state);
        return consumed;
    }

    @Override
    public int computeVerticalScrollOffset(RecyclerView.State state) { return (int) offsetY; }

    @Override
    public int computeVerticalScrollRange(RecyclerView.State state) { return totalH; }

    @Override
    public int computeVerticalScrollExtent(RecyclerView.State state) { return getHeight(); }

    @Override
    public boolean canScrollVertically() {
        if (totalH <= 0) return false;
        return offsetY > 0 || offsetY < totalH - getHeight();
    }

    // ---------- 数据 ----------

    /** 数据整表替换后调用：丢弃缓存几何，下次布局重算 */
    public void dataChanged() {
        itemTop = null;
        geomWidth = -1;
        totalH = 0;
    }

    /** 启动时设置初始列数（无动画） */
    public void setColumns(int cols) {
        this.columns = cols;
        this.itemTop = null;
        this.geomWidth = -1;
    }

    // ---------- 列数切换动画（等价于自绘方案的 Rect lerp） ----------

    public void animateToColumns(final RecyclerView rv, int newCols) {
        if (newCols <= 1 || newCols == columns || animating) return;
        int w = getWidth();
        if (w <= 0) { columns = newCols; itemTop = null; return; }

        // 1. 记录现存 child 的旧矩形
        int count = getChildCount();
        final List<View> views = new ArrayList<>(count);
        final List<Rect> olds = new ArrayList<>(count);
        final List<Integer> positions = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            View c = getChildAt(i);
            int pos = getPosition(c);
            if (pos == RecyclerView.NO_POSITION) continue;
            views.add(c);
            olds.add(new Rect(c.getLeft(), c.getTop(), c.getRight(), c.getBottom()));
            positions.add(pos);
        }

        // 2. 切换列数，重算矩形，先把 child 摆到最终位置
        columns = newCols;
        android.util.Log.i("GalleryLM", "animateToColumns -> " + newCols);
        refreshGeometry();
        TimelineAdapter adapter = mAdapter;
        for (int i = 0; i < views.size(); i++) {
            int p = positions.get(i);
            if (p >= itemTop.length || adapter == null) continue;
            View c = views.get(i);
            int type = adapter.getTypeOf(p);
            boolean header = isHeader(type);
            int rw = header ? w : cell;
            int rh = header ? headerHeightOf(type) : cell;
            int l = itemLeft[p];
            int t = itemTop[p] - (int) offsetY;
            c.measure(View.MeasureSpec.makeMeasureSpec(rw, View.MeasureSpec.EXACTLY),
                    View.MeasureSpec.makeMeasureSpec(rh, View.MeasureSpec.EXACTLY));
            c.layout(l, t, l + rw, t + rh);
            Rect o = olds.get(i);
            // 3. 反向偏移 + 缩放（以 final rect 左上角为 pivot），随后动画归位
            c.setPivotX(l);
            c.setPivotY(t);
            c.setTranslationX(o.left - l);
            c.setTranslationY(o.top - t);
            c.setScaleX(o.width() / (float) Math.max(rw, 1));
            c.setScaleY(o.height() / (float) Math.max(rh, 1));
        }

        animating = true;
        for (View c : views) {
            c.animate().cancel();
            c.animate()
                    .translationX(0).translationY(0)
                    .scaleX(1f).scaleY(1f)
                    .setDuration(animDuration)
                    .setInterpolator(SMOOTH)
                    .start();
        }
        rv.postDelayed(() -> animating = false, animDuration + 40);
    }

    // ---------- Parcelable ----------

    @Override
    public int describeContents() { return 0; }

    @Override
    public void writeToParcel(Parcel dest, int flags) {
        dest.writeFloat(offsetY);
        dest.writeInt(columns);
    }

    public static final Creator<TimelineLayoutManager> CREATOR = new Creator<TimelineLayoutManager>() {
        @Override
        public TimelineLayoutManager createFromParcel(Parcel in) {
            TimelineLayoutManager lm = new TimelineLayoutManager(new int[]{0, 0, 0}, 1);
            lm.offsetY = in.readFloat();
            lm.columns = in.readInt();
            return lm;
        }

        @Override
        public TimelineLayoutManager[] newArray(int size) { return new TimelineLayoutManager[size]; }
    };

    static final class Rect {
        final int left, top, right, bottom;
        Rect(int l, int t, int r, int b) { left = l; top = t; right = r; bottom = b; }
        int width() { return right - left; }
        int height() { return bottom - top; }
    }
}
