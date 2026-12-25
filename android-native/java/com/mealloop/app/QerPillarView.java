package com.mealloop.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;

/** QER 三根圆柱：质量 / 能量 / 节律，柱高按分数，和日历格子里的三根一致。 */
public class QerPillarView extends View {
    private int q = 0;
    private int e = 0;
    private int r = 0;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private static final int[] COLORS = {0xFF1E6B58, 0xFF5C8A6A, 0xFF476A86};

    public QerPillarView(Context context) {
        super(context);
    }

    public void setData(int q, int e, int r) {
        this.q = q;
        this.e = e;
        this.r = r;
        setContentDescription("餐次评分：质量 " + q + "，能量 " + e + "，节律 " + r);
        invalidate();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int[] vals = {q, e, r};
        String[] tags = {"Q", "E", "R"};
        float barW = dp(11);
        float gap = dp(9);
        float total = barW * 3 + gap * 2;
        float x0 = (getWidth() - total) / 2f;
        float labelH = dp(11);
        float baseY = getHeight() - labelH;
        float maxH = baseY - dp(4);

        for (int i = 0; i < 3; i++) {
            float x = x0 + i * (barW + gap);
            if (vals[i] <= 0) continue;
            float h = Math.max(dp(8), maxH * Math.min(100, vals[i]) / 100f);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(COLORS[i]);
            canvas.drawRoundRect(new RectF(x, baseY - h, x + barW, baseY),
                    barW / 2f, barW / 2f, paint);
        }

        // 柱子下面写 Q / E / R，和日历里的三根条对得上。
        paint.setColor(0xFF6E7A73);
        paint.setTextSize(dp(9.5f));
        paint.setTextAlign(Paint.Align.CENTER);
        paint.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        paint.setFakeBoldText(true);
        for (int i = 0; i < 3; i++) {
            float x = x0 + i * (barW + gap) + barW / 2f;
            canvas.drawText(tags[i], x, getHeight() - dp(1f), paint);
        }
        paint.setFakeBoldText(false);
        paint.setTypeface(android.graphics.Typeface.DEFAULT);
    }
}
