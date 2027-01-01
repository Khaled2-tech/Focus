package com.focus.app;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.graphics.Typeface;
import android.view.MotionEvent;
import android.view.View;

/**
 * "اتجاه التركيز هذا الأسبوع": one bar per day, Saturday on the right, drawn by hand (no chart library).
 * Same colors as the website's Focus Trend bars. Tapping a bar shows its study time above it.
 */
public class FocusBarChart extends View {
    private float[] secs = new float[0];
    private String[] labels = new String[0];
    private boolean[] rest = new boolean[0];
    private boolean[] future = new boolean[0];
    private int today = -1;
    private int selected = -2;   // -2: not set yet → today is shown first

    private final Paint guide = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bar = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint restBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint stub = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipBg = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint tipText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint restText = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();
    private final Path arrow = new Path();
    private Typeface textFace, digitFace;

    public FocusBarChart(Context c) {
        super(c);
        guide.setColor(Color.argb(15, 255, 255, 255));
        stub.setColor(Color.argb(30, 255, 255, 255));
        guide.setStrokeWidth(dp(1));
        restBg.setColor(Color.argb(13, 255, 255, 255));
        label.setTextAlign(Paint.Align.CENTER);
        label.setTextSize(sp(11));
        tipBg.setColor(Color.WHITE);
        tipText.setColor(Color.parseColor("#3C2B77"));
        tipText.setTextAlign(Paint.Align.CENTER);
        tipText.setTextSize(sp(12));
        restText.setColor(Color.argb(115, 255, 255, 255));
        restText.setTextAlign(Paint.Align.CENTER);
        restText.setTextSize(sp(10));
        setClickable(true);
    }

    public void setFonts(Typeface text, Typeface digits) {
        textFace = text; digitFace = digits;
        label.setTypeface(text);
        restText.setTypeface(text);
        tipText.setTypeface(digits);
        invalidate();
    }

    public void setData(float[] secs, String[] labels, boolean[] rest, boolean[] future, int today) {
        this.secs = secs; this.labels = labels; this.rest = rest; this.future = future; this.today = today;
        if (selected == -2) selected = today;
        if (selected >= secs.length) selected = -1;
        invalidate();
    }

    private float dp(float v) { return v * getResources().getDisplayMetrics().density; }
    private float sp(float v) { return v * getResources().getDisplayMetrics().scaledDensity; }

    private float top() { return dp(36); }
    private float bottom() { return dp(26); }

    @Override protected void onDraw(Canvas c) {
        int n = secs.length;
        if (n == 0) return;
        float w = getWidth(), h = getHeight();
        float top = top(), chartH = h - top - bottom();
        float col = w / n;
        float barW = Math.max(dp(4), Math.min(dp(28), col * 0.56f));
        float max = 1800;
        for (float s : secs) max = Math.max(max, s);

        for (float p : new float[]{0f, 0.25f, 0.5f, 0.75f}) {
            float y = top + chartH * (1 - p);
            c.drawLine(0, y, w, y, guide);
        }

        for (int i = 0; i < n; i++) {
            // RTL: Saturday (index 0) on the right
            float cx = w - (i + 0.5f) * col;
            float x = cx - barW / 2;
            float bh = secs[i] > 0 ? Math.max(dp(3), secs[i] / max * chartH) : 0;
            float y = top + chartH - bh;
            boolean isRestOnly = rest[i] && secs[i] <= 0 && !future[i];
            if (isRestOnly) {
                r.set(x, top, x + barW, top + chartH);
                c.drawRoundRect(r, Math.min(dp(6), barW / 2), Math.min(dp(6), barW / 2), restBg);
                c.drawText("راحة", cx, top + chartH - dp(8), restText);
            }
            if (bh > 0) {
                boolean strong = selected >= 0 ? i == selected : i == today;
                if (strong) {
                    bar.setShader(new LinearGradient(0, y, 0, y + bh, Color.parseColor("#8B7CFF"), Color.parseColor("#5B4EE0"), Shader.TileMode.CLAMP));
                } else {
                    bar.setShader(null);
                    bar.setColor(Color.argb(115, 139, 124, 255));
                }
                r.set(x, y, x + barW, y + bh);
                float rad = Math.min(dp(8), barW / 2);
                c.drawRoundRect(r, rad, rad, bar);
            } else if (!isRestOnly) {
                r.set(x, top + chartH - dp(4), x + barW, top + chartH);
                c.drawRoundRect(r, dp(2), dp(2), stub);
            }
            label.setColor(i == today ? Color.WHITE : Color.argb(140, 255, 255, 255));
            label.setFakeBoldText(i == today);
            if (i < labels.length && labels[i] != null) c.drawText(labels[i], cx, h - dp(8), label);
        }

        if (selected >= 0 && selected < n) drawTip(c, selected, w, top, chartH, col, max);
    }

    private void drawTip(Canvas c, int i, float w, float top, float chartH, float col, float max) {
        float cx = w - (i + 0.5f) * col;
        float bh = secs[i] > 0 ? Math.max(dp(3), secs[i] / max * chartH) : 0;
        float barTop = top + chartH - bh;
        String text;
        if (future[i]) text = "لم يأتِ بعد";
        else if (rest[i] && secs[i] <= 0) text = "يوم راحة";
        else text = SettingsActivity.hm((long) secs[i]);
        tipText.setTypeface(future[i] || (rest[i] && secs[i] <= 0) ? textFace : digitFace);
        float tw = tipText.measureText(text) + dp(16);
        float th = dp(26);
        float bottomY = Math.max(th + dp(2), barTop - dp(8));
        float left = Math.max(dp(2), Math.min(getWidth() - tw - dp(2), cx - tw / 2));
        r.set(left, bottomY - th, left + tw, bottomY);
        c.drawRoundRect(r, th / 2, th / 2, tipBg);
        Paint.FontMetrics fm = tipText.getFontMetrics();
        c.drawText(text, left + tw / 2, r.centerY() - (fm.ascent + fm.descent) / 2, tipText);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (e.getAction() == MotionEvent.ACTION_UP && secs.length > 0) {
            float col = getWidth() / (float) secs.length;
            int i = (int) ((getWidth() - e.getX()) / col);
            i = Math.max(0, Math.min(secs.length - 1, i));
            selected = selected == i ? -1 : i;
            invalidate();
            performClick();
            return true;
        }
        return e.getAction() == MotionEvent.ACTION_DOWN || super.onTouchEvent(e);
    }

    @Override public boolean performClick() { return super.performClick(); }
}
