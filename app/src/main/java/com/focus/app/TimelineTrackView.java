package com.focus.app;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.BlurMaskFilter;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.View;
import android.view.animation.LinearInterpolator;

import java.util.ArrayList;
import java.util.List;

/**
 * The track of "الخط الزمني", drawn like the website: rounded line filled from the right,
 * ticks with their labels, and the glowing "أنت هنا" marker that pulses.
 */
public class TimelineTrackView extends View {
    public static class Tick {
        final float p; final String label; final boolean past;
        public Tick(float p, String label, boolean past) { this.p = p; this.label = label; this.past = past; }
    }

    private float pct;
    private String nowLabel = "أنت هنا";
    private final List<Tick> ticks = new ArrayList<>();
    private float phase;           // 0..1 over 1.8 s
    private ValueAnimator pulse;

    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint trackBorder = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillGlow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tick = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tickText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glow = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint ring = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubble = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bubbleText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path arrow = new Path();

    public TimelineTrackView(Context c) {
        super(c);
        setLayerType(LAYER_TYPE_SOFTWARE, null);   // needed for the soft glow
        track.setColor(Color.argb(20, 255, 255, 255));
        trackBorder.setStyle(Paint.Style.STROKE);
        trackBorder.setStrokeWidth(dp(1));
        trackBorder.setColor(Color.argb(20, 255, 255, 255));
        fillGlow.setColor(Color.argb(140, 110, 99, 240));
        fillGlow.setMaskFilter(new BlurMaskFilter(dp(10), BlurMaskFilter.Blur.NORMAL));
        tick.setStrokeCap(Paint.Cap.ROUND);
        tick.setStrokeWidth(dp(2));
        tickText.setTextAlign(Paint.Align.CENTER);
        tickText.setTextSize(sp(10.5f));
        tickText.setColor(Color.argb(158, 255, 255, 255));
        ring.setStyle(Paint.Style.STROKE);
        bubble.setColor(Color.parseColor("#6D63F0"));
        bubbleText.setColor(Color.WHITE);
        bubbleText.setTextSize(sp(12));
        bubbleText.setFakeBoldText(true);
        bubbleText.setTextAlign(Paint.Align.CENTER);
    }

    public void setFont(Typeface t) { tickText.setTypeface(t); bubbleText.setTypeface(t); invalidate(); }

    public void setState(float pct, String nowLabel, List<Tick> ticks) {
        this.pct = Math.max(0f, Math.min(1f, pct));
        this.nowLabel = nowLabel;
        this.ticks.clear();
        this.ticks.addAll(ticks);
        invalidate();
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        pulse = ValueAnimator.ofFloat(0f, 1f);
        pulse.setDuration(1800);
        pulse.setRepeatCount(ValueAnimator.INFINITE);
        pulse.setInterpolator(new LinearInterpolator());
        pulse.addUpdateListener(a -> { phase = (float) a.getAnimatedValue(); invalidate(); });
        pulse.start();
    }

    @Override protected void onDetachedFromWindow() {
        if (pulse != null) { pulse.cancel(); pulse = null; }
        super.onDetachedFromWindow();
    }

    @Override protected void onMeasure(int w, int h) {
        setMeasuredDimension(MeasureSpec.getSize(w), Math.round(dp(104)));
    }

    @Override protected void onDraw(Canvas c) {
        float pad = dp(16);
        float left = pad, right = getWidth() - pad, width = right - left;
        float cy = dp(60);
        float th = dp(12);
        float top = cy - th / 2, bottom = cy + th / 2;

        // track
        r.set(left, top, right, bottom);
        c.drawRoundRect(r, th / 2, th / 2, track);
        c.drawRoundRect(r, th / 2, th / 2, trackBorder);

        // fill from the right (RTL), purple gradient with a soft glow
        float nowX = right - pct * width;
        if (pct > 0) {
            r.set(nowX, top, right, bottom);
            c.drawRoundRect(r, th / 2, th / 2, fillGlow);
            fill.setShader(new LinearGradient(right, 0, nowX, 0, Color.parseColor("#5146D8"), Color.parseColor("#6D63F0"), Shader.TileMode.CLAMP));
            c.drawRoundRect(r, th / 2, th / 2, fill);
        }

        // ticks
        Paint.FontMetrics fm = tickText.getFontMetrics();
        for (Tick k : ticks) {
            float x = right - k.p * width;
            tick.setColor(k.past ? Color.argb(140, 255, 255, 255) : Color.argb(56, 255, 255, 255));
            c.drawLine(x, top - dp(3) + dp(1), x, top + dp(15) - dp(1), tick);
            c.drawText(k.label, x, top + dp(22) - fm.ascent, tickText);
        }

        // now marker: halo, pulsing ring, white dot with purple border
        float wave = (float) (0.5 - 0.5 * Math.cos(phase * 2 * Math.PI));   // 0 → 1 → 0
        float rad = dp(12);
        glow.setColor(Color.argb(Math.round(150 + 60 * wave), 139, 125, 255));
        glow.setMaskFilter(new BlurMaskFilter(dp(16 + 8 * wave), BlurMaskFilter.Blur.NORMAL));
        c.drawCircle(nowX, cy, rad + dp(6), glow);
        ring.setStrokeWidth(dp(9 + 4 * wave));
        ring.setColor(Color.argb(Math.round(140 - 50 * wave), 139, 125, 255));
        c.drawCircle(nowX, cy, rad + dp(4) + ring.getStrokeWidth() / 2, ring);
        ring.setStrokeWidth(dp(4));
        ring.setColor(Color.argb(Math.round(230 + 25 * wave), 255, 255, 255));
        c.drawCircle(nowX, cy, rad + dp(2), ring);
        // expanding outer ring
        float sc = 0.7f + 1.2f * phase;
        ring.setStrokeWidth(dp(2));
        ring.setColor(Color.argb(Math.round(230 * (1 - phase)), 180, 170, 255));
        c.drawCircle(nowX, cy, (rad + dp(10)) * sc, ring);
        dot.setColor(Color.parseColor("#8B7DFF"));
        c.drawCircle(nowX, cy, rad, dot);
        dot.setColor(Color.WHITE);
        c.drawCircle(nowX, cy, rad - dp(5), dot);

        // "أنت هنا" bubble above the marker (kept inside the line near both ends)
        float tw = bubbleText.measureText(nowLabel) + dp(20);
        float bh = dp(24);
        float bBottom = cy - dp(22);
        float bl;
        if (pct < 0.08f) bl = nowX + dp(6) - tw;            // near the start (right edge)
        else if (pct > 0.92f) bl = nowX - dp(6);            // near the end (left edge)
        else bl = nowX - tw / 2;
        bl = Math.max(dp(2), Math.min(getWidth() - tw - dp(2), bl));
        r.set(bl, bBottom - bh, bl + tw, bBottom);
        c.drawRoundRect(r, dp(8), dp(8), bubble);
        arrow.reset();
        arrow.moveTo(nowX - dp(5), bBottom);
        arrow.lineTo(nowX + dp(5), bBottom);
        arrow.lineTo(nowX, bBottom + dp(5));
        arrow.close();
        c.drawPath(arrow, bubble);
        Paint.FontMetrics bf = bubbleText.getFontMetrics();
        c.drawText(nowLabel, r.centerX(), r.centerY() - (bf.ascent + bf.descent) / 2, bubbleText);
    }
}
