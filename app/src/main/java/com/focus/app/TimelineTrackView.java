package com.focus.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/**
 * The track of "الخط الزمني": rounded line filled from the right, ticks with their labels,
 * and the "أنت هنا" marker. Static drawing on the GPU: no animation, no blur, redrawn only when the state changes.
 */
public class TimelineTrackView extends View {
    public static class Tick {
        final float p; final String label; final boolean past;
        public Tick(float p, String label, boolean past) { this.p = p; this.label = label; this.past = past; }
    }

    private float pct;
    private String nowLabel = "أنت هنا";
    private final List<Tick> ticks = new ArrayList<>();

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private LinearGradient shader;
    private float shaderFrom = -1, shaderTo = -1;

    public TimelineTrackView(Context c) {
        super(c);
        track.setColor(Color.argb(28, 255, 255, 255));
        tick.setStrokeCap(Paint.Cap.ROUND);
        tick.setStrokeWidth(dp(1.6f));
        tickText.setTextAlign(Paint.Align.CENTER);
        tickText.setTextSize(sp(10.5f));
        tickText.setColor(Color.argb(170, 255, 255, 255));
        bubble.setColor(Color.parseColor("#6D63F0"));
        bubbleText.setColor(Color.WHITE);
        bubbleText.setTextSize(sp(12));
        bubbleText.setTextAlign(Paint.Align.CENTER);
    }

    public void setFont(Typeface bold, Typeface regular) { tickText.setTypeface(regular); bubbleText.setTypeface(bold); invalidate(); }

    public void setState(float pct, String nowLabel, List<Tick> ticks) {
        this.pct = Math.max(0f, Math.min(1f, pct));
        this.nowLabel = nowLabel;
        this.ticks.clear();
        this.ticks.addAll(ticks);
        invalidate();
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round(dp(96)));
    }

    @Override protected void onDraw(Canvas c) {
        float pad = dp(14);
        float left = pad, right = getWidth() - pad, width = right - left;
        float cy = dp(52);
        float th = dp(8);
        float top = cy - th / 2, bottom = cy + th / 2;

        // track
        r.set(left, top, right, bottom);
        c.drawRoundRect(r, th / 2, th / 2, track);

        // fill from the right (RTL): indigo to light violet
        float nowX = right - pct * width;
        if (pct > 0) {
            if (shader == null || shaderFrom != right || shaderTo != left) {
                shader = new LinearGradient(right, 0, left, 0, Color.parseColor("#5B4EE0"), Color.parseColor("#8B7CFF"), Shader.TileMode.CLAMP);
                shaderFrom = right; shaderTo = left;
            }
            fill.setShader(shader);
            r.set(nowX, top, right, bottom);
            c.drawRoundRect(r, th / 2, th / 2, fill);
        }

        // ticks
        Paint.FontMetrics fm = tickText.getFontMetrics();
        for (Tick k : ticks) {
            float x = right - k.p * width;
            tick.setColor(k.past ? Color.argb(150, 255, 255, 255) : Color.argb(70, 255, 255, 255));
            c.drawLine(x, bottom + dp(5), x, bottom + dp(10), tick);
            c.drawText(k.label, x, bottom + dp(14) - fm.ascent, tickText);
        }

        // "now" marker: soft halo, violet ring, white center
        dot.setColor(Color.argb(60, 139, 124, 255));
        c.drawCircle(nowX, cy, dp(14), dot);
        dot.setColor(Color.parseColor("#8B7CFF"));
        c.drawCircle(nowX, cy, dp(9.5f), dot);
        dot.setColor(Color.WHITE);
        c.drawCircle(nowX, cy, dp(5.5f), dot);

        // "أنت هنا" pill above the marker (kept inside the line near both ends)
        float tw = bubbleText.measureText(nowLabel) + dp(22);
        float bh = dp(20);
        float bBottom = cy - dp(22);
        float bl;
        if (pct < 0.08f) bl = nowX + dp(20) - tw;          // near the start (right edge)
        else if (pct > 0.92f) bl = nowX - dp(20);          // near the end (left edge)
        else bl = nowX - tw / 2;
        bl = Math.max(dp(2), Math.min(getWidth() - tw - dp(2), bl));
        r.set(bl, bBottom - bh, bl + tw, bBottom);
        c.drawRoundRect(r, bh / 2, bh / 2, bubble);
        Paint.FontMetrics bf = bubbleText.getFontMetrics();
        c.drawText(nowLabel, r.centerX(), r.centerY() - (bf.ascent + bf.descent) / 2, bubbleText);
    }
}
