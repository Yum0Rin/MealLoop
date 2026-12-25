package com.mealloop.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/** 自绘同心圆环，用于 QER 分项与营养目标。 */
public class RingView extends View {
    private float[] values = new float[0];
    private int[] colors = new int[0];
    private float[] strokes = new float[0];
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float progress = 0f;
    private ValueAnimator animator;
    private boolean pending = false;

    public RingView(Context context) {
        super(context);
    }

    public void setData(float[] values, int[] colors, float[] strokes) {
        this.values = values == null ? new float[0] : values;
        this.colors = colors == null ? new int[0] : colors;
        this.strokes = strokes == null ? new float[0] : strokes;
        pending = true;
        if (getWindowToken() != null) {
            startAnim();
        } else {
            invalidate();
        }
    }

    private void startAnim() {
        pending = false;
        if (animator != null) animator.cancel();
        progress = 0f;
        animator = ValueAnimator.ofFloat(0f, 1f);
        animator.setDuration(820);
        animator.setInterpolator(new DecelerateInterpolator(1.6f));
        animator.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override public void onAnimationUpdate(ValueAnimator a) {
                progress = (float) a.getAnimatedValue();
                invalidate();
            }
        });
        animator.start();
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        if (pending) startAnim();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (animator != null) animator.cancel();
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int count = Math.min(values.length, Math.min(colors.length, strokes.length));
        if (count == 0) return;

        float cx = getWidth() / 2f;
        float cy = getHeight() / 2f;
        float maxStroke = 0f;
        for (int i = 0; i < count; i++) maxStroke = Math.max(maxStroke, strokes[i]);
        float outer = Math.min(cx, cy) - maxStroke / 2f - dp(1);
        float step = maxStroke + dp(5);

        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeCap(Paint.Cap.ROUND);

        for (int i = 0; i < count; i++) {
            float radius = outer - i * step;
            if (radius <= 0) break;
            RectF rect = new RectF(cx - radius, cy - radius, cx + radius, cy + radius);

            paint.setStrokeWidth(strokes[i]);
            paint.setColor(0xFFE3E9E5);
            canvas.drawArc(rect, -90f, 360f, false, paint);

            float value = Math.max(0f, values[i]);
            float pct = Math.min(value, 100f) * progress;
            if (pct > 0f) {
                paint.setColor(colors[i]);
                canvas.drawArc(rect, -90f, 360f * pct / 100f, false, paint);
            }

            // 超过 100% 时，再画一段更深的圈；末端加一团柔和阴影，
            // 表示“已经超出目标”，和 Apple 健康的超额画法一致。
            if (value > 100f && progress > 0f) {
                float over = Math.min(value - 100f, 100f) * progress;
                float sweep = 360f * over / 100f;
                if (sweep > 0.5f) {
                    int dark = darken(colors[i], 0.72f);
                    float end = (float) Math.toRadians(-90f + sweep);
                    float ex = cx + radius * (float) Math.cos(end);
                    float ey = cy + radius * (float) Math.sin(end);

                    RadialGradient glow = new RadialGradient(
                            ex, ey, strokes[i] * 0.9f,
                            new int[]{withAlpha(dark, 150), withAlpha(dark, 0)},
                            new float[]{0f, 1f}, Shader.TileMode.CLAMP);
                    paint.setShader(glow);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(ex, ey, strokes[i] * 0.9f, paint);
                    paint.setShader(null);

                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(strokes[i]);
                    paint.setColor(dark);
                    canvas.drawArc(rect, -90f, sweep, false, paint);
                }
            }
        }
    }

    private static int darken(int color, float factor) {
        int r = Math.round(((color >> 16) & 0xFF) * factor);
        int g = Math.round(((color >> 8) & 0xFF) * factor);
        int b = Math.round((color & 0xFF) * factor);
        return 0xFF000000 | (r << 16) | (g << 8) | b;
    }

    private static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }
}
