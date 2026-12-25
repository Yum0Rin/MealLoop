package com.mealloop.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.DashPathEffect;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** QER 趋势折线图：Q/E/R 三条线，纵轴按实际区间缩放；按住可看某一天的分数。 */
public class TrendLineView extends View {
    public static final int MODE_QER = 0;
    public static final int MODE_INTAKE = 1;
    public static final int MODE_TIME = 2;

    private List<DayScore> days = new ArrayList<>();
    private int min = 0;
    private int max = 100;
    private int sel = -1;
    private int mode = MODE_QER;
    private int[] hourHist = new int[24];

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF bubble = new RectF();
    private static final int[] COLORS = {0xFF1E6B58, 0xFF5C8A6A, 0xFF476A86};
    /** 摄入四条线：热量 / 蛋白 / 碳水 / 脂肪。 */
    private static final int[] INTAKE_COLORS = {0xFF18211C, 0xFF1E6B58, 0xFF5C8A6A, 0xFF476A86};
    private static final int INK = 0xFF18211C;
    private static final int MUTED = 0xFF5F6B64;
    private static final int CARD = 0xFFFBFCFA;

    public interface OnSelect {
        void onSelect(int index);
    }

    private OnSelect listener;

    public TrendLineView(Context context) {
        super(context);
        text.setTypeface(android.graphics.Typeface.DEFAULT);
    }

    public void setData(List<DayScore> days, int min, int max) {
        this.days = days == null ? new ArrayList<DayScore>() : days;
        this.min = min;
        this.max = Math.max(max, min + 1);
        this.sel = -1;
        invalidate();
    }

    public void setHourHist(int[] hist) {
        this.hourHist = hist == null || hist.length == 0 ? new int[24] : hist;
        invalidate();
    }

    public int[] getHourHist() {
        return hourHist;
    }

    public void setOnSelect(OnSelect l) {
        this.listener = l;
    }

    public void setMode(int m) {
        if (this.mode == m) return;
        this.mode = m;
        this.sel = -1;
        invalidate();
    }

    public int getMode() {
        return mode;
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float leftEdge() {
        return dp(30f);
    }

    private float rightEdge() {
        return getWidth() - dp(8f);
    }

    private float topEdge() {
        return dp(26f);
    }

    private float bottomEdge() {
        return getHeight() - dp(36f);
    }

    private float xAt(int i, int n, float left, float chartW) {
        return n <= 1 ? left + chartW / 2f : left + chartW * i / (n - 1f);
    }

    private float yAt(int v, float top, float chartH) {
        float ratio = (Math.max(min, Math.min(v, max)) - min) / (float) (max - min);
        return top + chartH * (1f - ratio);
    }

    private int indexAt(float x) {
        int n = days.size();
        if (n == 0) return -1;
        float l = leftEdge();
        float w = Math.max(rightEdge() - l, 1f);
        float ratio = (x - l) / w;
        int i = Math.round(ratio * (n - 1));
        return Math.max(0, Math.min(n - 1, i));
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (days.isEmpty()) return false;
        int action = ev.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) {
            int i;
            if (mode == MODE_TIME) {
                float slot = (rightEdge() - leftEdge()) / 24f;
                i = Math.max(0, Math.min(23, Math.round((ev.getX() - leftEdge()) / slot)));
            } else {
                i = indexAt(ev.getX());
            }
            if (i != sel) {
                sel = i;
                if (listener != null) listener.onSelect(i);
                invalidate();
            }
            return true;
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            sel = -1;
            if (listener != null) listener.onSelect(-1);
            invalidate();
            return true;
        }
        return super.onTouchEvent(ev);
    }

    /** 摄入模式：热量/蛋白/碳水/脂肪四条线，都换算成「占目标百分比」，同一把尺子。 */
    private void drawIntake(Canvas canvas, float left, float right, float top, float bottom,
                            float chartW, float chartH, int n) {
        float dataMax = 0f;
        for (DayScore d : days) {
            dataMax = Math.max(dataMax, d.calorieRatio());
            dataMax = Math.max(dataMax, d.proteinRatio());
            dataMax = Math.max(dataMax, d.carbRatio());
            dataMax = Math.max(dataMax, d.fatRatio());
        }
        float scaleMax = Math.max(1.25f, (float) (Math.ceil(dataMax * 4) / 4.0));

        float[] grid = {0f, 0.5f, 1f, scaleMax};
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        for (int i = 0; i < grid.length; i++) {
            float r = Math.min(grid[i], scaleMax);
            float y = bottom - chartH * (r / scaleMax);
            paint.setColor(0xFFDCE3DE);
            paint.setPathEffect(new DashPathEffect(new float[]{dp(4f), dp(4f)}, 0f));
            canvas.drawLine(left, y, right, y, paint);
        }
        paint.setPathEffect(null);

        // 100% 目标线：绿色虚线，和折线区分开。
        float targetY = bottom - chartH * (1f / scaleMax);
        paint.setColor(0x997C9A72);
        paint.setStrokeWidth(dp(1.2f));
        paint.setPathEffect(new DashPathEffect(new float[]{dp(5f), dp(4f)}, 0f));
        canvas.drawLine(left, targetY, right, targetY, paint);
        paint.setPathEffect(null);

        text.setColor(MUTED);
        text.setTextSize(dp(10f));
        text.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(Math.round(scaleMax * 100) + "%", left - dp(6f), top + dp(4f), text);
        canvas.drawText("100%", left - dp(6f), targetY + dp(4f), text);
        canvas.drawText("0", left - dp(6f), bottom, text);

        boolean dense = n > 10;
        float dotR = dense ? dp(1.8f) : dp(3f);
        for (int j = 0; j < 4; j++) {
            Path path = new Path();
            boolean started = false;
            for (int i = 0; i < n; i++) {
                if (days.get(i).q < 0) { started = false; continue; }
                float x = xAt(i, n, left, chartW);
                float ratio = Math.min(intakeRatio(days.get(i), j), scaleMax);
                float y = bottom - chartH * (ratio / scaleMax);
                if (!started) { path.moveTo(x, y); started = true; }
                else path.lineTo(x, y);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(j == 0 ? dp(2.2f) : dp(1.6f));
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(INTAKE_COLORS[j]);
            canvas.drawPath(path, paint);

            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < n; i++) {
                if (days.get(i).q < 0) continue;
                float x = xAt(i, n, left, chartW);
                float ratio = Math.min(intakeRatio(days.get(i), j), scaleMax);
                float y = bottom - chartH * (ratio / scaleMax);
                canvas.drawCircle(x, y, i == n - 1 ? dotR + dp(1f) : dotR, paint);
            }
        }

        if (sel >= 0 && sel < n) {
            float sx = xAt(sel, n, left, chartW);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1f));
            paint.setColor(0xFFB4C0B9);
            paint.setPathEffect(new DashPathEffect(new float[]{dp(3f), dp(3f)}, 0f));
            canvas.drawLine(sx, top - dp(4f), sx, bottom, paint);
            paint.setPathEffect(null);
            for (int j = 0; j < 4; j++) {
                float ratio = Math.min(intakeRatio(days.get(sel), j), scaleMax);
                float py = bottom - chartH * (ratio / scaleMax);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(INTAKE_COLORS[j]);
                canvas.drawCircle(sx, py, dp(4.2f), paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.6f));
                paint.setColor(CARD);
                canvas.drawCircle(sx, py, dp(4.2f), paint);
            }
            drawBubble(canvas, days.get(sel).label + " " + days.get(sel).weekday, sx, left, right);
        }

        drawBottomLabels(canvas, left, right, bottom, chartW, n, dense);
    }

    private float intakeRatio(DayScore d, int index) {
        if (index == 0) return d.calorieRatio();
        if (index == 1) return d.proteinRatio();
        if (index == 2) return d.carbRatio();
        return d.fatRatio();
    }

    /** 时间模式：0–23 点每小时一根柱，最活跃的时段高亮。 */
    private void drawTime(Canvas canvas, float left, float right, float top, float bottom,
                          float chartW, float chartH, int n) {
        int max = 1;
        int peak = 0;
        for (int i = 0; i < 24; i++) {
            int v = i < hourHist.length ? hourHist[i] : 0;
            if (v > max) max = v;
            if (v > hourHist[peak]) peak = i;
        }
        float niceMax = max * 1.15f;

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0xFFDCE3DE);
        paint.setPathEffect(new DashPathEffect(new float[]{dp(4f), dp(4f)}, 0f));
        for (int i = 0; i <= 2; i++) {
            float y = bottom - chartH * i / 2f;
            canvas.drawLine(left, y, right, y, paint);
        }
        paint.setPathEffect(null);

        text.setColor(MUTED);
        text.setTextSize(dp(10f));
        text.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(String.valueOf(max), left - dp(6f), top + dp(4f), text);
        canvas.drawText("0", left - dp(6f), bottom, text);

        float slot = chartW / 24f;
        float barW = slot * 0.8f;
        for (int i = 0; i < 24; i++) {
            float x = left + slot * i + (slot - barW) / 2f;
            int v = i < hourHist.length ? hourHist[i] : 0;
            float h = chartH * v / niceMax;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(i == peak ? 0xFF5C8A6A : 0xFF93A09A);
            if (h < dp(3)) h = dp(3);
            canvas.drawRoundRect(new RectF(x, bottom - h, x + barW, bottom),
                    barW / 2f, barW / 2f, paint);
            if (sel == i && sel < 24) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.4f));
                paint.setColor(INK);
                canvas.drawRoundRect(new RectF(x - dp(2), bottom - h - dp(2),
                        x + barW + dp(2), bottom + dp(2)), barW / 2f, barW / 2f, paint);
            }
        }

        text.setTextAlign(Paint.Align.CENTER);
        int[] marks = {0, 6, 12, 18, 23};
        for (int h : marks) {
            float x = left + slot * h + slot / 2f;
            text.setColor(0xFF8A9690);
            text.setTextSize(dp(10f));
            canvas.drawText(String.valueOf(h), x, bottom + dp(16f), text);
        }
        if (sel >= 0 && sel < 24) {
            drawBubble(canvas, String.format(java.util.Locale.US, "%02d:00", sel),
                    left + slot * sel + slot / 2f, left, right);
        }
    }

    private void drawBubble(Canvas canvas, String label, float sx, float left, float right) {
        text.setTextSize(dp(10f));
        text.setTextAlign(Paint.Align.LEFT);
        float tw = text.measureText(label) + dp(14f);
        float bx = Math.max(left, Math.min(sx - tw / 2f, right - tw));
        bubble.set(bx, dp(2f), bx + tw, dp(20f));
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(INK);
        canvas.drawRoundRect(bubble, dp(9f), dp(9f), paint);
        text.setColor(0xFFFFFFFF);
        canvas.drawText(label, bx + dp(7f), dp(14f), text);
    }

    private void drawBottomLabels(Canvas canvas, float left, float right, float bottom,
                                  float chartW, int n, boolean dense) {
        text.setTextAlign(Paint.Align.CENTER);
        java.util.List<Integer> pick = new java.util.ArrayList<Integer>();
        for (int i = 0; i < n; i++) {
            if (!dense || i % 5 == 0 || i == n - 1) pick.add(i);
        }
        float gap = dp(dense ? 30f : 44f);
        // 末点（今天）最该看见，把它左边挤在一起的标签去掉。
        if (pick.size() >= 2) {
            int last = pick.get(pick.size() - 1), prev = pick.get(pick.size() - 2);
            if (xAt(last, n, left, chartW) - xAt(prev, n, left, chartW) < gap) {
                pick.remove(pick.size() - 2);
            }
        }
        for (Integer box : pick) {
            int i = box.intValue();
            DayScore d = days.get(i);
            float labelX = xAt(i, n, left, chartW);
            if (i == n - 1) labelX = Math.min(labelX, right - dp(14f));
            if (i == 0) labelX = Math.max(labelX, left + dp(14f));
            if (!dense) {
                text.setColor(MUTED);
                text.setTextSize(dp(10f));
                canvas.drawText(d.weekday, labelX, bottom + dp(16f), text);
            }
            text.setColor(0xFF8A9690);
            text.setTextSize(dp(dense ? 8.5f : 9.5f));
            canvas.drawText(d.label, labelX, bottom + dp(dense ? 14f : 29f), text);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = days.size();
        if (n == 0) return;

        float left = leftEdge();
        float right = rightEdge();
        float top = topEdge();
        float bottom = bottomEdge();
        float chartW = Math.max(right - left, 1f);
        float chartH = Math.max(bottom - top, 1f);

        if (mode == MODE_INTAKE) {
            drawIntake(canvas, left, right, top, bottom, chartW, chartH, n);
            return;
        }
        if (mode == MODE_TIME) {
            drawTime(canvas, left, right, top, bottom, chartW, chartH, n);
            return;
        }

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(dp(1f));
        paint.setColor(0xFFDCE3DE);
        paint.setPathEffect(new DashPathEffect(new float[]{dp(4f), dp(4f)}, 0f));
        for (int i = 0; i <= 2; i++) {
            float y = top + chartH * i / 2f;
            canvas.drawLine(left, y, right, y, paint);
        }
        paint.setPathEffect(null);

        text.setColor(MUTED);
        text.setTextSize(dp(10f));
        text.setTextAlign(Paint.Align.RIGHT);
        canvas.drawText(String.valueOf(max), left - dp(6f), top + dp(4f), text);
        canvas.drawText(String.valueOf((min + max) / 2), left - dp(6f), top + chartH / 2f + dp(4f), text);
        canvas.drawText(String.valueOf(min), left - dp(6f), bottom, text);

        boolean dense = n > 10;
        float dotR = dense ? dp(1.8f) : dp(3f);
        for (int j = 0; j < 3; j++) {
            Path path = new Path();
            boolean started = false;
            for (int i = 0; i < n; i++) {
                int v = days.get(i).get(j);
                // 负数代表这天没记录：断线，不画成一个 0 分。
                if (v < 0) { started = false; continue; }
                float x = xAt(i, n, left, chartW);
                float y = yAt(v, top, chartH);
                if (!started) { path.moveTo(x, y); started = true; }
                else path.lineTo(x, y);
            }
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2f));
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setColor(COLORS[j]);
            canvas.drawPath(path, paint);

            paint.setStyle(Paint.Style.FILL);
            for (int i = 0; i < n; i++) {
                int v = days.get(i).get(j);
                if (v < 0) continue;
                float x = xAt(i, n, left, chartW);
                float y = yAt(v, top, chartH);
                canvas.drawCircle(x, y, i == n - 1 ? dotR + dp(1f) : dotR, paint);
            }
        }

        // 按住查看：竖线 + 三个点放大 + 顶部日期气泡。
        if (sel >= 0 && sel < n) {
            float sx = xAt(sel, n, left, chartW);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(1f));
            paint.setColor(0xFFB4C0B9);
            paint.setPathEffect(new DashPathEffect(new float[]{dp(3f), dp(3f)}, 0f));
            canvas.drawLine(sx, top - dp(4f), sx, bottom, paint);
            paint.setPathEffect(null);
            for (int j = 0; j < 3; j++) {
                float py = yAt(days.get(sel).get(j), top, chartH);
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(COLORS[j]);
                canvas.drawCircle(sx, py, dp(4.2f), paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.6f));
                paint.setColor(CARD);
                canvas.drawCircle(sx, py, dp(4.2f), paint);
            }

            DayScore d = days.get(sel);
            String label = d.label + " " + d.weekday;
            text.setTextSize(dp(10f));
            text.setTextAlign(Paint.Align.LEFT);
            float tw = text.measureText(label) + dp(14f);
            float bx = Math.max(left, Math.min(sx - tw / 2f, right - tw));
            bubble.set(bx, dp(2f), bx + tw, dp(20f));
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(INK);
            canvas.drawRoundRect(bubble, dp(9f), dp(9f), paint);
            text.setColor(0xFFFFFFFF);
            canvas.drawText(label, bx + dp(7f), dp(14f), text);
        }

        drawBottomLabels(canvas, left, right, bottom, chartW, n, dense);
    }
}
