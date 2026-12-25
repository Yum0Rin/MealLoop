package com.mealloop.app;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * 带下拉刷新的滚动容器：在顶部继续往下拖，提示条淡入；松手触发刷新。
 * 提示条由外部传入（挂在同一父容器顶部），这样页面滚动时它保持不动。
 */
public class PullRefreshScrollView extends ScrollView {
    public interface OnRefresh {
        void onRefresh();
    }

    private final TextView hint;
    private float downY = -1;
    private boolean armed = false;
    private OnRefresh onRefresh;

    public PullRefreshScrollView(Context context, TextView hintView) {
        super(context);
        this.hint = hintView;
    }

    public void setOnRefresh(OnRefresh r) {
        this.onRefresh = r;
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            downY = getScrollY() == 0 ? e.getY() : -1;
            armed = false;
        } else if (action == MotionEvent.ACTION_MOVE) {
            if (downY >= 0 && getScrollY() == 0) {
                float dy = e.getY() - downY;
                if (dy > 0) {
                    float f = Math.min(1f, dy / dp(90));
                    hint.setAlpha(f);
                    hint.setText(f >= 1f ? "松开刷新" : "下拉刷新");
                    armed = f >= 1f;
                } else if (armed) {
                    armed = false;
                    hint.setAlpha(0f);
                }
            } else if (getScrollY() > 0 && hint.getAlpha() > 0) {
                hint.setAlpha(0f);
                armed = false;
            }
        } else if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            if (armed && onRefresh != null) {
                hint.setText("正在刷新…");
                hint.setAlpha(1f);
                onRefresh.onRefresh();
                postDelayed(new Runnable() {
                    @Override public void run() {
                        hint.animate().alpha(0f).setDuration(220).start();
                    }
                }, 800);
            } else if (hint.getAlpha() > 0) {
                hint.animate().alpha(0f).setDuration(150).start();
            }
            downY = -1;
            armed = false;
        }
        return super.onTouchEvent(e);
    }
}
