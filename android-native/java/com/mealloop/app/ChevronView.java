package com.mealloop.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/** 自绘返回箭头，避免字体里的 ‹ 字形偏位。 */
public class ChevronView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();

    public ChevronView(Context context) {
        super(context);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        paint.setColor(0xFF18211C);
        paint.setStrokeWidth(dp(2.1f));
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float w = dp(4.2f);
        float h = dp(6.4f);
        path.reset();
        path.moveTo(cx + w * 0.55f, cy - h);
        path.lineTo(cx - w * 0.55f, cy);
        path.lineTo(cx + w * 0.55f, cy + h);
        canvas.drawPath(path, paint);
    }
}
