package com.mealloop.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;

import org.json.JSONArray;
import org.json.JSONObject;

/** 用餐月历：星期表头 + 每天一个圆角格子，日期在上，Q/E/R 三根小彩条在下。 */
public class MonthRingView extends View {
    public interface OnDayTap {
        void onDay(JSONObject day);
    }

    private JSONArray days = new JSONArray();
    private int rows = 5;
    private int offset = 0;
    private OnDayTap listener;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint text = new Paint(Paint.ANTI_ALIAS_FLAG);

    private static final int TILE = 0xFFECF1ED;
    private static final int TILE_TODAY = 0xFFE7F1EC;
    private static final int BRAND = 0xFF1E6B58;
    private static final int SAGE = 0xFF5C8A6A;
    private static final int INDIGO = 0xFF476A86;
    private static final int INK = 0xFF18211C;
    private static final int MUTED = 0xFF5F6B64;
    private static final String[] WEEKDAYS = {"一", "二", "三", "四", "五", "六", "日"};

    public MonthRingView(Context context) {
        super(context);
        text.setTypeface(android.graphics.Typeface.DEFAULT);
        text.setTextAlign(Paint.Align.CENTER);
    }

    public void setData(JSONArray data) {
        this.days = data == null ? new JSONArray() : data;
        JSONObject first = this.days.optJSONObject(0);
        this.offset = first == null ? 0 : Math.max(0, Math.min(6, first.optInt("weekday", 0)));
        this.rows = Math.max(1, (int) Math.ceil((days.length() + offset) / 7.0));
        requestLayout();
        invalidate();
    }

    public void setOnDayTap(OnDayTap l) {
        this.listener = l;
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private float headerH() {
        return dp(22);
    }

    private float cellH() {
        return dp(50);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int w = MeasureSpec.getSize(widthMeasureSpec);
        int h = (int) (headerH() + rows * cellH());
        setMeasuredDimension(w, resolveSize(h, heightMeasureSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = days.length();
        if (n == 0) return;
        float cellW = getWidth() / 7f;

        text.setTextSize(dp(10f));
        text.setFakeBoldText(false);
        text.setColor(MUTED);
        for (int i = 0; i < 7; i++) {
            canvas.drawText(WEEKDAYS[i], cellW * (i + 0.5f), dp(14), text);
        }

        float tileW = Math.min(cellW - dp(6), dp(40));
        float tileH = dp(38);
        float radius = dp(10);
        int[] colors = {BRAND, SAGE, INDIGO};
        float barW = dp(3.5f);
        float barGap = dp(3f);
        float maxBarH = dp(10);

        for (int i = 0; i < n; i++) {
            JSONObject d = days.optJSONObject(i);
            if (d == null) continue;
            int idx = offset + i;
            int row = idx / 7;
            int col = idx % 7;
            float cx = cellW * (col + 0.5f);
            float tileTop = headerH() + cellH() * row + (cellH() - tileH) / 2f;

            String state = d.optString("state", d.optBoolean("future") ? "future" : "demo");
            boolean today = d.optBoolean("today");

            if ("future".equals(state)) {
                text.setColor(0x3D807A6F);
                text.setTextSize(dp(10.5f));
                text.setFakeBoldText(false);
                canvas.drawText(String.valueOf(d.optInt("day")), cx, tileTop + tileH / 2f + dp(4), text);
                continue;
            }

            // 注册前：这天用户还不在，只留一个很淡的日期，不画格子、不画分。
            if ("before".equals(state)) {
                text.setColor(0x33807A6F);
                text.setTextSize(dp(10.5f));
                text.setFakeBoldText(false);
                canvas.drawText(String.valueOf(d.optInt("day")), cx, tileTop + tileH / 2f + dp(4), text);
                continue;
            }

            RectF tile = new RectF(cx - tileW / 2f, tileTop, cx + tileW / 2f, tileTop + tileH);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(today ? TILE_TODAY : TILE);
            canvas.drawRoundRect(tile, radius, radius, paint);

            // 注册后但没记录（未拍照 / 未记录）：空心格子，中间一个圈，点开提示补一餐。
            boolean empty = "empty".equals(state);
            if (empty) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1f));
                paint.setColor(0xFFD5DDD8);
                canvas.drawRoundRect(tile, radius, radius, paint);
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.4f));
                paint.setColor(0x55807A6F);
                canvas.drawCircle(cx, tileTop + tileH - dp(13), dp(3.2f), paint);
            }

            if (today) {
                paint.setStyle(Paint.Style.STROKE);
                paint.setStrokeWidth(dp(1.5f));
                paint.setColor(BRAND);
                canvas.drawRoundRect(tile, radius, radius, paint);
            }

            text.setColor(today ? INK : (empty ? 0x997A746A : 0xFF3A463F));
            text.setTextSize(dp(11f));
            text.setFakeBoldText(today);
            canvas.drawText(String.valueOf(d.optInt("day")), cx, tileTop + dp(15), text);

            if (empty) continue;

            int[] vals = {d.optInt("q"), d.optInt("e"), d.optInt("r")};
            float barsW = barW * 3 + barGap * 2;
            float x0 = cx - barsW / 2f;
            float baseY = tileTop + tileH - dp(6);
            paint.setStyle(Paint.Style.FILL);
            for (int j = 0; j < 3; j++) {
                if (vals[j] <= 0) continue;
                float h = Math.max(dp(2), maxBarH * Math.min(100, vals[j]) / 100f);
                float x = x0 + j * (barW + barGap);
                paint.setColor(colors[j]);
                canvas.drawRoundRect(new RectF(x, baseY - h, x + barW, baseY), barW / 2f, barW / 2f, paint);
            }
        }
    }

    @Override
    public boolean onTouchEvent(MotionEvent ev) {
        if (ev.getActionMasked() == MotionEvent.ACTION_UP) {
            float y = ev.getY() - headerH();
            if (y >= 0) {
                float cellW = getWidth() / 7f;
                int col = (int) (ev.getX() / cellW);
                int row = (int) (y / cellH());
                int idx = row * 7 + col - offset;
                if (idx >= 0 && idx < days.length() && listener != null) {
                    JSONObject d = days.optJSONObject(idx);
                    if (d != null && !d.optBoolean("future")) listener.onDay(d);
                }
            }
            return true;
        }
        return ev.getActionMasked() == MotionEvent.ACTION_DOWN || super.onTouchEvent(ev);
    }
}