package com.mealloop.app;

import android.content.Context;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.widget.FrameLayout;

import java.util.ArrayList;
import java.util.List;

/**
 * 拖拽排序列表：手指在卡片上竖向一动就把它从列表里拿起来（原位置空掉），
 * 其余卡片按落点让位，松手才落进空出来的那一格。
 */
public class ReorderList extends FrameLayout {

    public interface RowBinder {
        View createRow(String key, int index);

        void renumber(View row, int index);
    }

    public interface OnChanged {
        void onChanged(List<String> keys);
    }

    private final List<String> keys = new ArrayList<String>();
    private final List<View> rows = new ArrayList<View>();
    private final int slotGap;
    private final int slop;
    private RowBinder binder;
    private OnChanged onChanged;
    private int rowH;

    private int dragAt = -1;
    private int gapAt;
    private float grabOffset;
    private float downX;
    private float downY;
    private boolean holding;

    /** 把当前按住的卡片拿起来。 */
    private void lift() {
        if (dragAt < 0 || holding) return;
        holding = true;
        View v = rows.get(dragAt);
        v.animate().scaleX(1.02f).scaleY(1.02f).setDuration(120).start();
        v.bringToFront();
        v.setElevation(dp(10));
    }

    public ReorderList(Context context) {
        super(context);
        setClipChildren(false);
        setClipToPadding(false);
        slotGap = dp(10);
        slop = ViewConfiguration.get(context).getScaledTouchSlop();
    }

    public void setBinder(RowBinder b) {
        this.binder = b;
    }

    public void setOnChanged(OnChanged cb) {
        this.onChanged = cb;
    }

    public void setKeys(List<String> next) {
        keys.clear();
        keys.addAll(next);
        rows.clear();
        removeAllViews();
        for (int i = 0; i < keys.size(); i++) {
            View v = binder.createRow(keys.get(i), i);
            rows.add(v);
            addView(v, new LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT));
        }
        release();
        requestLayout();
        post(new Runnable() {
            @Override public void run() {
                place(false);
            }
        });
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int w = MeasureSpec.getSize(widthSpec);
        int h = 0;
        for (View v : rows) {
            v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            h = Math.max(h, v.getMeasuredHeight());
        }
        rowH = h;
        int total = rows.isEmpty() ? 0 : rows.size() * rowH + (rows.size() - 1) * slotGap;
        setMeasuredDimension(w, total);
        for (View v : rows) v.layout(0, 0, w, rowH);
    }

    /** 页面刚打开、第一帧还没走完时 rowH 是 0，这里自己补一次测量，免得第一次按住没反应。 */
    private void ensureMeasured() {
        if (rowH > 0 || rows.isEmpty()) return;
        int w = getWidth();
        if (w <= 0) w = getResources().getDisplayMetrics().widthPixels - dp(60);
        int h = 0;
        for (View v : rows) {
            v.measure(MeasureSpec.makeMeasureSpec(w, MeasureSpec.EXACTLY),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            h = Math.max(h, v.getMeasuredHeight());
        }
        if (h <= 0) return;
        rowH = h;
        for (View v : rows) v.layout(0, 0, w, h);
    }

    /** 初始/复位：每张卡片回到自己编号那一格。 */
    private void place(boolean animate) {
        int step = rowH + slotGap;
        for (int i = 0; i < rows.size(); i++) {
            View v = rows.get(i);
            if (i == dragAt && holding) continue;
            if (animate) v.animate().translationY(i * step).setDuration(170)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
            else v.setTranslationY(i * step);
        }
    }

    private int indexAt(float y) {
        if (rowH <= 0 || keys.isEmpty()) return -1;
        int i = (int) Math.floor(y / (rowH + slotGap));
        return Math.max(0, Math.min(rows.size() - 1, i));
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            ensureMeasured();
            downX = e.getX();
            downY = e.getY();
            dragAt = indexAt(downY);
            if (dragAt < 0) return false;
            holding = false;
            grabOffset = downY - rows.get(dragAt).getTranslationY();
            gapAt = dragAt;
            rows.get(dragAt).bringToFront();
            // 外层 ScrollView 会在滑动一开始就抢走手势，那样卡片根本抬不起来；
            // 这一页只放排序，整页装得下，所以竖向手势直接留给列表。
            requestDisallowInterceptTouchEvent(true);
            return true;
        }
        if (action == MotionEvent.ACTION_MOVE) {
            if (!holding) {
                float dx = e.getX() - downX;
                float dy = e.getY() - downY;
                if (Math.abs(dy) <= slop && Math.abs(dx) <= slop) return true;
                if (Math.abs(dy) < Math.abs(dx)) {
                    release();
                    return false;
                }
                // 竖向一动就立刻拿起来，不用先按住等那一下。
                lift();
            }
            View v = rows.get(dragAt);
            float top = e.getY() - grabOffset;
            float minY = -slotGap;
            float maxY = (rows.size() - 1) * (rowH + slotGap) + slotGap;
            top = Math.max(minY, Math.min(maxY, top));
            v.setTranslationY(top);
            int next = Math.round(top / (float) (rowH + slotGap));
            next = Math.max(0, Math.min(rows.size() - 1, next));
            if (next != gapAt) {
                gapAt = next;
                shiftOthers();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (holding && action == MotionEvent.ACTION_UP) drop();
            else if (holding) cancel();
            else release();
            return true;
        }
        return super.onTouchEvent(e);
    }

    private void release() {
        dragAt = -1;
        holding = false;
        gapAt = 0;
        requestDisallowInterceptTouchEvent(false);
    }

    /** 其余卡片让开 gapAt 这一格。 */
    private void shiftOthers() {
        int step = rowH + slotGap;
        for (int i = 0; i < rows.size(); i++) {
            if (i == dragAt) continue;
            // 先去掉被拿起来那张占的号，再在落点处空出一格。
            int j = i < dragAt ? i : i - 1;
            int slot = j < gapAt ? j : j + 1;
            rows.get(i).animate().translationY(slot * step).setDuration(160)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
        }
    }

    private void drop() {
        String key = keys.remove(dragAt);
        View v = rows.remove(dragAt);
        keys.add(gapAt, key);
        rows.add(gapAt, v);
        release();
        v.setElevation(0);
        int step = rowH + slotGap;
        for (int i = 0; i < rows.size(); i++) {
            View row = rows.get(i);
            binder.renumber(row, i);
            row.animate().translationY(i * step).setDuration(180)
                    .setInterpolator(new DecelerateInterpolator(1.6f)).start();
            if (row == v) row.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
        }
        if (onChanged != null) onChanged.onChanged(new ArrayList<String>(keys));
    }

    private void cancel() {
        View v = rows.get(dragAt);
        v.setElevation(0);
        v.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
        release();
        shiftBack();
    }

    private void shiftBack() {
        int step = rowH + slotGap;
        for (int i = 0; i < rows.size(); i++) {
            rows.get(i).animate().translationY(i * step).setDuration(160).start();
        }
    }
}
