package com.focus.app;

import android.app.Activity;
import android.app.NotificationManager;

import android.app.Dialog;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;
import android.view.WindowManager;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Outline;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.RectF;
import android.graphics.SweepGradient;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.animation.TimeInterpolator;
import android.animation.ValueAnimator;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.animation.DecelerateInterpolator;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.request.RequestOptions;
import com.bumptech.glide.request.target.CustomTarget;
import com.bumptech.glide.request.transition.Transition;
import java.util.Locale;

public class MainActivity extends Activity {
    private SharedPreferences prefs;
    private TextView phaseText, timerText, totalText, sessionsText, cyclesText;
    private View topSpacer, bottomSpacer;
    private ImageView phaseIcon;
    private Button startButton;
    private TimerRing timerRing;
    private FrameLayout ringFrame;
    private int ringSizePx;
    private LinearLayout controls;
    private FrameLayout ambientBtn;
    private ImageView ambientIcon;
    private ImageView wallpaper;
    private final Runnable tickerRunnable = new Runnable() {
        @Override public void run() {
            if (!running || isFinishing() || (Build.VERSION.SDK_INT >= 17 && isDestroyed())) return;
            boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
            if (isFree) {
                long now = System.currentTimeMillis();
                long startAt = prefs.getLong("free_start_at", now);
                long elapsed = Math.max(0, now - startAt);
                if (timerText != null) timerText.setText(formatFreeTime(elapsed));
                if (timerPanel != null) {
                    timerPanel.postOnAnimation(this);
                } else if (timerRing != null) {
                    timerRing.postOnAnimation(this);
                }
                return;
            }
            long now = System.currentTimeMillis();
            long end = prefs.getLong("end_at", now);
            long left = Math.max(0, end - now);
            render(left);
            updateRing(left);
            if (left <= 0) {
                sync();
            } else if (timerRing != null) {
                timerRing.postOnAnimation(this);
            }
        }
    };
    private LinearLayout progressDots;
    private LinearLayout timerPanel;
    private TextView brandText;
    private ImageView settingsBtn;
    private LinearLayout sessionsCard;
    private Bitmap blurredWallpaper;
    /** Only the selected theme stays in RAM: the target currently shown and the key it was loaded from. */
    private CustomTarget<Bitmap> wallpaperTarget;
    private String wallpaperKey;
    private int blurGeneration;
    private int phase;
    private boolean running;
    private boolean compact;
    private Typeface jakartaBold = Typeface.DEFAULT_BOLD;
    private Typeface jakartaSemi = Typeface.DEFAULT;
    private Typeface cairoMedium = Typeface.DEFAULT;
    private Typeface cairoSemi = Typeface.DEFAULT_BOLD;
    private final SharedPreferences.OnSharedPreferenceChangeListener listener = (shared, key) -> {
        if (key == null) return;
        if (key.equals("selected_theme") || key.equals("custom_background_uri")) runOnUiThread(this::loadWallpaper);
        if (key.equals("phase") || key.equals("running") || key.equals("completed_sessions") || key.equals("completed_cycles")
                || key.equals("remaining_ms") || key.equals("session_duration_ms") || key.equals("end_at")
                || key.equals("long_after") || key.equals("timer_mode") || key.equals("free_start_at")
                || key.equals("free_elapsed_ms")) {
            runOnUiThread(this::sync);
        }
        if (key.equals("ambient_play_enabled") || key.equals("ambient_sound_key")) {
            runOnUiThread(this::sync);
        }
    };

    private Typeface loadFont(String name, Typeface fallback) {
        try { return Typeface.createFromAsset(getAssets(), name); }
        catch (Exception e) { return fallback; }
    }
    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private int c(String s) { return Color.parseColor(s); }
    private GradientDrawable shape(int color, int radius) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        return d;
    }
    /** Same glass recipe as SettingsActivity.card(): sheer white, lavender hairline, photo showing through. */
    private Drawable glassCard(View host, int radius) {
        return new GlassCardDrawable(host, radius);
    }

    private void prepareBlur(Bitmap bitmap) {
        final int gen = ++blurGeneration;
        final Bitmap src;
        try {
            // Small 1/5 copy only (a few KB); the full-size wallpaper is never duplicated.
            int tw = Math.max(12, bitmap.getWidth() / 5);
            int th = Math.max(12, bitmap.getHeight() / 5);
            Bitmap scaled = Bitmap.createScaledBitmap(bitmap, tw, th, true);
            src = scaled.copy(Bitmap.Config.ARGB_8888, true);
            if (scaled != src && scaled != bitmap) scaled.recycle();
        } catch (Exception e) {
            return;
        }
        if (src == null) return;
        new Thread(() -> {
            Bitmap blurred = frost(src);
            if (src != blurred && !src.isRecycled()) src.recycle();
            runOnUiThread(() -> {
                if (gen != blurGeneration) {
                    if (blurred != null && !blurred.isRecycled()) blurred.recycle();
                    return;
                }
                Bitmap previous = blurredWallpaper;
                blurredWallpaper = blurred;
                if (previous != null && previous != blurred && !previous.isRecycled()) previous.recycle();
                if (timerPanel != null) timerPanel.invalidate();
                if (sessionsCard != null) sessionsCard.invalidate();
            });
        }, "focus-glass").start();
    }

    private static Bitmap frost(Bitmap small) {
        boxBlur(small, Math.max(2, Math.min(small.getWidth(), small.getHeight()) / 12), 3);
        return small;
    }

    private static void boxBlur(Bitmap bmp, int radius, int passes) {
        int w = bmp.getWidth(), h = bmp.getHeight();
        int[] pix = new int[w * h];
        int[] tmp = new int[pix.length];
        bmp.getPixels(pix, 0, w, 0, 0, w, h);
        for (int i = 0; i < passes; i++) {
            blurAxis(pix, tmp, w, h, radius, true);
            blurAxis(tmp, pix, w, h, radius, false);
        }
        bmp.setPixels(pix, 0, w, 0, 0, w, h);
    }

    private static void blurAxis(int[] in, int[] out, int w, int h, int r, boolean horizontal) {
        int window = r * 2 + 1;
        int outer = horizontal ? h : w;
        int inner = horizontal ? w : h;
        for (int o = 0; o < outer; o++) {
            int rs = 0, gs = 0, bs = 0;
            for (int i = -r; i <= r; i++) {
                int p = in[index(w, o, clamp(i, 0, inner - 1), horizontal)];
                rs += (p >> 16) & 255;
                gs += (p >> 8) & 255;
                bs += p & 255;
            }
            for (int i = 0; i < inner; i++) {
                int v = 0xff000000 | ((rs / window) << 16) | ((gs / window) << 8) | (bs / window);
                out[index(w, o, i, horizontal)] = v;
                int remove = in[index(w, o, clamp(i - r, 0, inner - 1), horizontal)];
                int add = in[index(w, o, clamp(i + r + 1, 0, inner - 1), horizontal)];
                rs += ((add >> 16) & 255) - ((remove >> 16) & 255);
                gs += ((add >> 8) & 255) - ((remove >> 8) & 255);
                bs += (add & 255) - (remove & 255);
            }
        }
    }

    private static int index(int w, int outer, int inner, boolean horizontal) {
        return horizontal ? outer * w + inner : inner * w + outer;
    }

    private static int clamp(int v, int min, int max) {
        return v < min ? min : (v > max ? max : v);
    }
    private TextView label(String s, int size, String color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(c(color));
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        return t;
    }
    private Button pill(String s, boolean primary) {
        Button b = new Button(this);
        b.setText(s);
        b.setAllCaps(false);
        b.setTextSize(compact ? 13 : 14);
        b.setTypeface(cairoSemi);
        b.setIncludeFontPadding(false);
        b.setTextColor(c(primary ? "#FFFFFF" : "#2C2E7A"));
        if (primary) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c("#8645C2"), c("#DE51A4")});
            g.setCornerRadius(dp(26));
            b.setBackground(g);
        } else {
            GradientDrawable glass = new GradientDrawable(
                    GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Color.argb(compact ? 210 : 190, 255, 255, 255), Color.argb(compact ? 150 : 130, 255, 255, 255)}
            );
            glass.setCornerRadius(dp(24));
            glass.setStroke(dp(1), Color.argb(180, 255, 255, 255));
            b.setBackground(glass);
        }
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(6), 0, dp(6), 0);
        if (Build.VERSION.SDK_INT >= 21) b.setElevation(dp(1));
        return b;
    }

    private void applyTopBarContrast(int topColor) {
        if (brandText == null && settingsBtn == null) return;
        boolean light = brightness(topColor) > 0.55;
        int color = light ? Color.parseColor("#15102A") : Color.WHITE;
        if (brandText != null) {
            brandText.setTextColor(color);
            if (light) {
                brandText.setShadowLayer(dp(1.5f), 0, dp(1), Color.argb(35, 255, 255, 255));
            } else {
                brandText.setShadowLayer(dp(2.5f), 0, dp(1), Color.argb(130, 0, 0, 0));
            }
        }
        if (settingsBtn != null) {
            settingsBtn.setColorFilter(color);
        }
    }

    private void loadWallpaper() {
        if (wallpaper == null || prefs == null) return;
        String custom = prefs.getString("custom_background_uri", null);
        Object source;
        if (custom != null) source = Uri.parse(custom);
        else source = Uri.parse("file:///android_asset/themes/" + fileFor(prefs.getString("selected_theme", "Morning Sun")));
        // Decode at exactly the size the wallpaper fills on this phone's screen
        int w = wallpaper.getWidth(), h = wallpaper.getHeight();
        if (w <= 0 || h <= 0) {
            android.util.DisplayMetrics real = new android.util.DisplayMetrics();
            try { getWindowManager().getDefaultDisplay().getRealMetrics(real); } catch (Exception e) { real = getResources().getDisplayMetrics(); }
            w = real.widthPixels; h = real.heightPixels;
        }
        w = Math.max(1, w); h = Math.max(1, h);
        String key = source.toString() + "@" + w + "x" + h;
        // Same theme already on screen: keep it, don't decode it again.
        if (key.equals(wallpaperKey) && wallpaperTarget != null) return;
        wallpaperKey = key;
        final CustomTarget<Bitmap> previous = wallpaperTarget;
        wallpaperTarget = Glide.with(this).asBitmap()
                .apply(new RequestOptions().format(DecodeFormat.PREFER_RGB_565).centerCrop().override(w, h)
                        .skipMemoryCache(true)
                        .diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.NONE))
                .load(source)
                .into(new CustomTarget<Bitmap>(w, h) {
                    @Override public void onResourceReady(Bitmap bitmap, Transition<? super Bitmap> transition) {
                        if (this != wallpaperTarget) return;
                        wallpaper.setImageBitmap(bitmap);
                        // New theme applied: drop the old one from RAM.
                        if (previous != null) {
                            try { Glide.with(MainActivity.this).clear(previous); } catch (Exception ignored) {}
                        }
                        try { Glide.get(MainActivity.this).clearMemory(); } catch (Exception ignored) {}
                        prepareBlur(bitmap);
                        int color = topAverage(bitmap);
                        applyTopBarContrast(color);
                        if (Build.VERSION.SDK_INT >= 21) {
                            getWindow().setStatusBarColor(color);
                            getWindow().setNavigationBarColor(darken(color, .78f));
                        }
                        if (Build.VERSION.SDK_INT >= 23) {
                            boolean light = brightness(color) > .62;
                            int flags = 0;
                            if (light) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
                            if (light && Build.VERSION.SDK_INT >= 26) flags |= View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR;
                            getWindow().getDecorView().setSystemUiVisibility(flags);
                        }
                    }
                    @Override public void onLoadCleared(android.graphics.drawable.Drawable placeholder) {
                        if (this == wallpaperTarget && wallpaper != null) wallpaper.setImageDrawable(null);
                    }
                    @Override public void onLoadFailed(android.graphics.drawable.Drawable errorDrawable) {
                        if (this == wallpaperTarget) wallpaperKey = null;
                    }
                });
    }

    static String fileFor(String selected) {
        String[] names = {"Golden Glow", "Cozy Corner", "Night City", "Morning Sun", "Brise Lames", "BioGlow", "Deep Forst", "Mountain Village", "Twilight Fuji"};
        String[] files = {"Golden Glow.webp", "Cozy Corner.webp", "Night City.webp", "Morning Sun.webp", "Brise Lames.webp", "BioGlow.webp", "Deep Forst.webp", "Mountain Village.webp", "Twilight Fuji.webp"};
        for (int i = 0; i < names.length; i++) if (names[i].equals(selected)) return files[i];
        return "Morning Sun.webp";
    }

    private int topAverage(Bitmap b) {
        int h = Math.max(1, b.getHeight() / 18), w = b.getWidth(), step = Math.max(1, w / 48);
        long r = 0, g = 0, bl = 0, n = 0;
        for (int y = 0; y < h; y += Math.max(1, h / 6)) {
            for (int x = 0; x < w; x += step) {
                int px = b.getPixel(x, y);
                r += Color.red(px); g += Color.green(px); bl += Color.blue(px); n++;
            }
        }
        if (n == 0) return Color.WHITE;
        return Color.rgb((int) (r / n), (int) (g / n), (int) (bl / n));
    }
    private int darken(int color, float factor) {
        return Color.rgb((int) (Color.red(color) * factor), (int) (Color.green(color) * factor), (int) (Color.blue(color) * factor));
    }
    private double brightness(int color) {
        return (0.299 * Color.red(color) + 0.587 * Color.green(color) + 0.114 * Color.blue(color)) / 255.0;
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("focus_prefs", MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(listener);
        android.util.DisplayMetrics dm = getResources().getDisplayMetrics();
        int heightDp = Math.round(dm.heightPixels / dm.density);
        compact = dm.widthPixels <= 720 || heightDp <= 700;
        // Same fonts as the website: Archivo (wide, heavy) for digits and the name, Tajawal for Arabic text
        jakartaBold = loadFont("Archivo-ExtraBold.ttf", Typeface.DEFAULT_BOLD);
        jakartaSemi = loadFont("Archivo-SemiBold.ttf", Typeface.DEFAULT);
        cairoMedium = loadFont("Tajawal-Medium.ttf", Typeface.DEFAULT);
        cairoSemi = loadFont("Tajawal-Bold.ttf", Typeface.DEFAULT_BOLD);

        FrameLayout root = new FrameLayout(this);
        wallpaper = new ImageView(this);
        wallpaper.setScaleType(ImageView.ScaleType.CENTER_CROP);
        root.addView(wallpaper, new FrameLayout.LayoutParams(-1, -1));
        // When the real on-screen size is known (or changes, e.g. rotation), reload at that size only
        wallpaper.addOnLayoutChangeListener((v, l, t, r, bt, ol, ot, or, ob) -> {
            if ((r - l) != (or - ol) || (bt - t) != (ob - ot)) loadWallpaper();
        });
        loadWallpaper();
        View tint = new View(this);
        tint.setBackgroundColor(Color.argb(28, 255, 255, 255));
        root.addView(tint, new FrameLayout.LayoutParams(-1, -1));

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(compact ? 12 : 18), dp(compact ? 4 : 8), dp(compact ? 12 : 18), dp(compact ? 8 : 12));
        scroll.addView(page, new FrameLayout.LayoutParams(-1, -1));
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        View edge = new View(this);
        header.addView(edge, new LinearLayout.LayoutParams(dp(48), dp(48)));
        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER);
        brand.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.ic_focus_logo);
        logo.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams logop = new LinearLayout.LayoutParams(dp(compact ? 28 : 34), dp(compact ? 28 : 34));
        logop.rightMargin = dp(8);
        brand.addView(logo, logop);
        brandText = label("Focus", compact ? 22 : 25, "#FFFFFF");
        brandText.setTypeface(jakartaBold);
        brand.addView(brandText);
        header.addView(brand, new LinearLayout.LayoutParams(0, dp(44), 1));
        settingsBtn = new ImageView(this);
        settingsBtn.setImageResource(R.drawable.ic_settings);
        settingsBtn.setPadding(dp(8), dp(8), dp(8), dp(8));
        settingsBtn.setOnClickListener(v -> startActivity(new Intent(this, SettingsActivity.class)));
        header.addView(settingsBtn, new LinearLayout.LayoutParams(dp(48), dp(48)));
        page.addView(header);
        // Free focus: these two spacers grow so the timer card sits in the middle of the screen
        topSpacer = new View(this);
        page.addView(topSpacer, new LinearLayout.LayoutParams(-1, 0, 0));
        applyTopBarContrast(Color.parseColor("#140F27"));

        timerPanel = new LinearLayout(this);
        LinearLayout panel = timerPanel;
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        panel.setPadding(dp(16), dp(compact ? 12 : 16), dp(16), dp(compact ? 14 : 18));
        panel.setBackground(glassCard(panel, 26));
        if (Build.VERSION.SDK_INT >= 21) {
            panel.setElevation(0);
            panel.setClipToOutline(true);
        }
        LinearLayout.LayoutParams pp = new LinearLayout.LayoutParams(-1, -2);
        pp.topMargin = dp(compact ? 16 : 22);
        pp.bottomMargin = dp(compact ? 8 : 12);
        page.addView(panel, pp);

        LinearLayout phaseBadge = new LinearLayout(this);
        phaseBadge.setOrientation(LinearLayout.HORIZONTAL);
        phaseBadge.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        phaseBadge.setGravity(Gravity.CENTER);
        GradientDrawable badge = shape(Color.argb(160, 245, 240, 255), 20);
        badge.setStroke(dp(1), Color.argb(170, 255, 255, 255));
        phaseBadge.setBackground(badge);
        phaseBadge.setPadding(dp(16), 0, dp(16), 0);

        phaseText = label("جلسة مذاكرة", compact ? 14 : 15, "#2C2E7A");
        phaseText.setTypeface(cairoSemi);
        phaseBadge.addView(phaseText);

        phaseIcon = new ImageView(this);
        phaseIcon.setImageResource(R.drawable.ic_book_open);
        phaseIcon.setColorFilter(Color.parseColor("#2C2E7A"));
        LinearLayout.LayoutParams pip = new LinearLayout.LayoutParams(dp(18), dp(18));
        pip.rightMargin = dp(6);
        phaseBadge.addView(phaseIcon, pip);

        panel.addView(phaseBadge, new LinearLayout.LayoutParams(-2, dp(36)));

        int reserved = dp(compact ? 240 : 270);
        int status = 0;
        int statusId = getResources().getIdentifier("status_bar_height", "dimen", "android");
        if (statusId > 0) status = getResources().getDimensionPixelSize(statusId);
        int avail = dm.heightPixels - status - reserved;
        int ringSize = Math.min(dp(compact ? 165 : 190), Math.min((int) (dm.widthPixels * 0.58f), Math.max(dp(130), avail)));
        ringFrame = new FrameLayout(this);
        ringSizePx = ringSize;
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(ringSize, ringSize);
        rp.topMargin = dp(compact ? 6 : 12);
        rp.bottomMargin = dp(compact ? 6 : 8);
        panel.addView(ringFrame, rp);
        timerRing = new TimerRing(this);
        ringFrame.addView(timerRing, new FrameLayout.LayoutParams(-1, -1));
        LinearLayout center = new LinearLayout(this);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER);
        timerText = label("25:00", compact ? 36 : 42, "#FFFFFF");
        timerText.setTypeface(jakartaBold);
        timerText.setSingleLine(true);
        timerText.setMaxLines(1);
        if (Build.VERSION.SDK_INT >= 21) timerText.setLetterSpacing(-0.03f);
        center.addView(timerText);
        totalText = label("من 25:00", compact ? 13 : 14, "#F5F2FF");
        totalText.setTypeface(cairoMedium);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(-2, -2);
        tp.topMargin = dp(4);
        center.addView(totalText, tp);
        ringFrame.addView(center, new FrameLayout.LayoutParams(-1, -1));

        startButton = pill("ابدأ", true);
        startButton.setTextSize(compact ? 16 : 18);
        // Row: start/pause button + ambient sound mute toggle (shown only while ambient plays in a study session)
        LinearLayout startRow = new LinearLayout(this);
        startRow.setOrientation(LinearLayout.HORIZONTAL);
        startRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        startRow.setGravity(Gravity.CENTER_VERTICAL);
        int startH = dp(compact ? 46 : 50);
        startRow.addView(startButton, new LinearLayout.LayoutParams(0, startH, 1));
        startButton.setOnClickListener(v -> toggleTimer());

        ambientBtn = new FrameLayout(this);
        GradientDrawable ambBg = new GradientDrawable();
        ambBg.setShape(GradientDrawable.OVAL);
        ambBg.setColor(Color.argb(compact ? 210 : 190, 255, 255, 255));
        ambBg.setStroke(dp(1), Color.argb(180, 255, 255, 255));
        ambientBtn.setBackground(ambBg);
        if (Build.VERSION.SDK_INT >= 21) ambientBtn.setElevation(dp(1));
        ambientIcon = new ImageView(this);
        ambientIcon.setImageResource(R.drawable.ic_volume_on);
        FrameLayout.LayoutParams ail = new FrameLayout.LayoutParams(dp(compact ? 22 : 24), dp(compact ? 22 : 24));
        ail.gravity = Gravity.CENTER;
        ambientBtn.addView(ambientIcon, ail);
        LinearLayout.LayoutParams abp = new LinearLayout.LayoutParams(startH, startH);
        abp.setMarginStart(dp(10));
        startRow.addView(ambientBtn, abp);
        ambientBtn.setVisibility(View.GONE);
        ambientBtn.setOnClickListener(v -> {
            boolean on = prefs.getBoolean("ambient_play_enabled", false);
            prefs.edit().putBoolean("ambient_play_enabled", !on).apply();
            updateAmbientButton();
        });

        LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-1, startH);
        sp.topMargin = dp(compact ? 10 : 14);
        sp.leftMargin = dp(14);
        sp.rightMargin = dp(14);
        panel.addView(startRow, sp);

        controls = new LinearLayout(this);
        controls.setGravity(Gravity.CENTER);
        controls.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        String[] names = {"وقت إضافي", "تخطّي", "إنهاء"};
        for (String n : names) {
            Button x = pill(n, false);
            x.setTypeface(cairoMedium);
            x.setTextSize(compact ? 12 : 13);
            x.setSingleLine(true);
            LinearLayout.LayoutParams xp = new LinearLayout.LayoutParams(0, dp(compact ? 42 : 46), 1);
            xp.setMargins(dp(3), 0, dp(3), 0);
            controls.addView(x, xp);
            x.setOnClickListener(v -> {
                if (n.contains("وقت")) addFiveMinutes();
                else if (n.equals("تخطّي")) nextPhase();
                else finishPeriod();
            });
        }
        LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(-1, -2);
        cp.topMargin = dp(compact ? 10 : 14);
        cp.bottomMargin = dp(compact ? 8 : 10);
        panel.addView(controls, cp);

        // Footer row containing the rotate_cw reset button at bottom right (RTL start)
        LinearLayout footerRow = new LinearLayout(this);
        footerRow.setOrientation(LinearLayout.HORIZONTAL);
        footerRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        footerRow.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams fp = new LinearLayout.LayoutParams(-1, -2);
        fp.topMargin = dp(compact ? 2 : 4);
        fp.bottomMargin = dp(compact ? 2 : 4);
        fp.rightMargin = dp(6);
        fp.leftMargin = dp(6);

        FrameLayout resetBtn = new FrameLayout(this);
        GradientDrawable resetBg = new GradientDrawable();
        resetBg.setShape(GradientDrawable.OVAL);
        resetBg.setColor(Color.argb(compact ? 210 : 190, 255, 255, 255));
        resetBg.setStroke(dp(1), Color.argb(180, 255, 255, 255));
        resetBtn.setBackground(resetBg);
        if (Build.VERSION.SDK_INT >= 21) resetBtn.setElevation(dp(1));

        ImageView resetIcon = new ImageView(this);
        resetIcon.setImageResource(R.drawable.rotate_cw);
        resetIcon.setColorFilter(Color.parseColor("#5146D8"));
        FrameLayout.LayoutParams rlp = new FrameLayout.LayoutParams(dp(18), dp(18));
        rlp.gravity = Gravity.CENTER;
        resetBtn.addView(resetIcon, rlp);

        LinearLayout.LayoutParams rbp = new LinearLayout.LayoutParams(dp(36), dp(36));
        footerRow.addView(resetBtn, rbp);
        panel.addView(footerRow, fp);

        resetBtn.setOnClickListener(v -> showResetConfirmationDialog());

        sessionsCard = new LinearLayout(this);
        LinearLayout bottom = sessionsCard;
        bottom.setOrientation(LinearLayout.VERTICAL);
        bottom.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        bottom.setPadding(dp(18), dp(12), dp(18), dp(14));
        bottom.setBackground(glassCard(bottom, 24));
        if (Build.VERSION.SDK_INT >= 21) {
            bottom.setElevation(0);
            bottom.setClipToOutline(true);
        }
        LinearLayout.LayoutParams botp = new LinearLayout.LayoutParams(-1, -2);
        botp.topMargin = dp(compact ? 14 : 18);
        botp.bottomMargin = dp(compact ? 14 : 20);
        page.addView(bottom, botp);
        bottomSpacer = new View(this);
        page.addView(bottomSpacer, new LinearLayout.LayoutParams(-1, 0, 0));
        LinearLayout sessionsHeader = new LinearLayout(this);
        sessionsHeader.setOrientation(LinearLayout.HORIZONTAL);
        sessionsHeader.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        sessionsHeader.setGravity(Gravity.CENTER_VERTICAL);
        sessionsText = label("جلسات المذاكرة", compact ? 15 : 17, "#FFFFFF");
        sessionsText.setTypeface(cairoSemi);
        sessionsText.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        sessionsHeader.addView(sessionsText, new LinearLayout.LayoutParams(0, -2, 1));
        // Opposite "جلسات المذاكرة": how many full cycles (study sessions before the long break) are done
        cyclesText = label("", compact ? 12 : 13, "#E9E3FF");
        cyclesText.setTypeface(cairoMedium);
        cyclesText.setGravity(Gravity.LEFT | Gravity.CENTER_VERTICAL);
        cyclesText.setVisibility(View.GONE);
        sessionsHeader.addView(cyclesText, new LinearLayout.LayoutParams(-2, -2));
        bottom.addView(sessionsHeader, new LinearLayout.LayoutParams(-1, -2));
        progressDots = new LinearLayout(this);
        progressDots.setGravity(Gravity.CENTER);
        progressDots.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        LinearLayout.LayoutParams dots = new LinearLayout.LayoutParams(-1, dp(20));
        dots.topMargin = dp(8);
        bottom.addView(progressDots, dots);
        setContentView(root);
        root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
            if (timerPanel != null) timerPanel.invalidate();
            if (sessionsCard != null) sessionsCard.invalidate();
        });
        sync();
    }

    private int minutesFor(int p) {
        return prefs.getInt(p == 0 ? "study_minutes" : p == 1 ? "short_minutes" : "long_minutes", p == 0 ? 25 : p == 1 ? 5 : 15);
    }
    private long durationFor(int p) { return minutesFor(p) * 60000L; }
    private long sessionDuration() {
        long stored = prefs.getLong("session_duration_ms", 0L);
        return stored > 0 ? stored : durationFor(phase);
    }
    private void updatePhaseBadge() {
        boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
        if (isFree) {
            phaseText.setText("التركيز الحر");
            if (phaseIcon != null) {
                phaseIcon.setImageResource(R.drawable.ic_countup);
                phaseIcon.setVisibility(View.VISIBLE);
            }
        } else {
            if (phase == 0) {
                phaseText.setText("جلسة مذاكرة");
                if (phaseIcon != null) phaseIcon.setImageResource(R.drawable.ic_book_open);
            } else if (phase == 1) {
                phaseText.setText("استراحة قصيرة");
                if (phaseIcon != null) phaseIcon.setImageResource(R.drawable.ic_coffee);
            } else {
                phaseText.setText("استراحة طويلة");
                if (phaseIcon != null) phaseIcon.setImageResource(R.drawable.ic_bed);
            }
            if (phaseIcon != null) phaseIcon.setVisibility(View.VISIBLE);
        }
    }
    private void toggleTimer() {
        boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
        if (isFree) {
            if (running) {
                long now = System.currentTimeMillis();
                long startAt = prefs.getLong("free_start_at", now);
                long elapsed = Math.max(0, now - startAt);
                prefs.edit().putBoolean("running", false).putLong("free_elapsed_ms", elapsed).apply();
                Intent pauseIntent = new Intent(this, TimerService.class);
                pauseIntent.setAction(TimerService.ACTION_PAUSE);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(pauseIntent); else startService(pauseIntent);
                running = false;
                stopTicker();
                startButton.setText("استئناف");
                return;
            }
            long now = System.currentTimeMillis();
            long elapsed = prefs.getLong("free_elapsed_ms", 0L);
            long startAt = now - elapsed;
            prefs.edit().putBoolean("running", true).putLong("free_start_at", startAt).apply();
            running = true;
            Intent i = new Intent(this, TimerService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            try {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel(11);
            } catch (Exception ignored) {}
            startButton.setText("إيقاف مؤقت");
            startTicker();
            return;
        }

        if (running) {
            long left = Math.max(0, prefs.getLong("end_at", System.currentTimeMillis()) - System.currentTimeMillis());
            prefs.edit().putBoolean("running", false).putLong("remaining_ms", left).apply();
            Intent pauseIntent = new Intent(this, TimerService.class);
            pauseIntent.setAction(TimerService.ACTION_PAUSE);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(pauseIntent); else startService(pauseIntent);
            running = false;
            stopTicker();
            startButton.setText("استئناف");
            if (timerRing != null) {
                float f = sessionDuration() <= 0 ? 1f : Math.max(0f, Math.min(1f, (float) left / sessionDuration()));
                timerRing.forceFraction(f);
            }
            return;
        }
        long total = sessionDuration();
        long left = prefs.getLong("remaining_ms", total);
        if (left <= 0 || left > total) {
            total = durationFor(phase);
            left = total;
            prefs.edit().putLong("session_duration_ms", total).apply();
        }
        long end = System.currentTimeMillis() + left;
        prefs.edit().putLong("end_at", end).putLong("remaining_ms", left).putBoolean("running", true).putInt("phase", phase).apply();
        running = true;
        Intent i = new Intent(this, TimerService.class);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(11);
        } catch (Exception ignored) {}
        startButton.setText("إيقاف مؤقت");
        startTicker();
    }
    private void addFiveMinutes() {
        long now = System.currentTimeMillis();
        long left = running ? Math.max(0, prefs.getLong("end_at", now) - now) : prefs.getLong("remaining_ms", durationFor(phase));
        long total = sessionDuration() + 300000L;
        long newLeft = left + 300000L;
        prefs.edit().putLong("session_duration_ms", total).putLong("end_at", now + newLeft).putLong("remaining_ms", newLeft).apply();
        float newFraction = total <= 0 ? 1f : Math.max(0f, Math.min(1f, (float) newLeft / total));
        if (timerRing != null) {
            timerRing.animateToFraction(newFraction, 450, new DecelerateInterpolator());
        }
        if (running) {
            Intent i = new Intent(this, TimerService.class);
            i.setAction(TimerService.ACTION_REFRESH);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            startTicker();
        } else {
            render(newLeft);
            totalText.setText("من " + clock(total));
        }
    }
    private void nextPhase() {
        // Skipping a study session keeps the minutes already studied (focus time, not a completed session)
        if (phase == 0 && prefs != null) {
            long now = System.currentTimeMillis();
            long total = sessionDuration();
            long left = running ? Math.max(0, prefs.getLong("end_at", now) - now) : prefs.getLong("remaining_ms", total);
            long studied = Math.max(0, Math.min(total, total - left));
            SessionLog.record(this, "focus", studied / 1000, true);
        }
        stopCurrent();
        phase = (phase + 1) % 3;
        long d = durationFor(phase);
        prefs.edit().putInt("phase", phase).putLong("remaining_ms", d).putLong("session_duration_ms", d).putBoolean("running", false).apply();
        if (timerRing != null) {
            timerRing.animateToFraction(1.0f, 400, new DecelerateInterpolator());
        }
        sync();
    }
    private void finishPeriod() {
        stopCurrent();
        phase = 0;
        long d = durationFor(0);
        prefs.edit().putInt("phase", 0).putLong("remaining_ms", d).putLong("session_duration_ms", d).putBoolean("running", false).apply();
        if (timerRing != null) {
            timerRing.animateToFraction(1.0f, 400, new DecelerateInterpolator());
        }
        sync();
    }
    private void showResetConfirmationDialog() {
        Dialog dialog = new Dialog(this);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        }

        FrameLayout frame = new FrameLayout(this);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(Color.argb(245, 24, 18, 48));
        bg.setCornerRadius(dp(24));
        bg.setStroke(dp(1.5f), Color.argb(120, 142, 117, 232));
        frame.setBackground(bg);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(20), dp(26), dp(20), dp(20));
        frame.addView(root, new FrameLayout.LayoutParams(-1, -2));

        // × top right: closes the dialog
        ImageView close = new ImageView(this);
        close.setImageResource(R.drawable.ic_close_white);
        close.setColorFilter(Color.argb(210, 255, 255, 255));
        close.setPadding(dp(7), dp(7), dp(7), dp(7));
        GradientDrawable closeBg = new GradientDrawable();
        closeBg.setShape(GradientDrawable.OVAL);
        closeBg.setColor(Color.argb(30, 255, 255, 255));
        close.setBackground(closeBg);
        close.setContentDescription("إغلاق");
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(32), dp(32));
        clp.gravity = Gravity.TOP | Gravity.RIGHT;
        clp.topMargin = dp(10);
        clp.rightMargin = dp(10);
        frame.addView(close, clp);

        TextView title = new TextView(this);
        title.setText("إعادة ضبط المؤقت؟");
        title.setTextColor(Color.WHITE);
        title.setTextSize(19);
        title.setTypeface(cairoSemi);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-2, -2));

        TextView note = new TextView(this);
        note.setText("هل تود إعادة ضبط الدورة بأكملها أم هذه الجلسة فقط؟");
        note.setTextColor(Color.parseColor("#C9C2EE"));
        note.setTextSize(13);
        note.setTypeface(cairoMedium);
        note.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-2, -2);
        nlp.topMargin = dp(6);
        nlp.bottomMargin = dp(18);
        root.addView(note, nlp);

        // Two squares: هذه الجلسة (right) / الدورة بالكامل (left)
        LinearLayout choices = new LinearLayout(this);
        choices.setOrientation(LinearLayout.HORIZONTAL);
        choices.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        int dialogWidth = Math.min(dp(320), (int) (getResources().getDisplayMetrics().widthPixels * 0.88f));
        int square = Math.max(dp(96), (dialogWidth - dp(40) - dp(12)) / 2);
        View sessionTile = resetChoiceTile("هذه الجلسة", R.drawable.rotate_cw, false);
        View cycleTile = resetChoiceTile("الدورة بالكامل", R.drawable.ic_sessions_cycle, true);
        LinearLayout.LayoutParams s1 = new LinearLayout.LayoutParams(0, square, 1);
        s1.leftMargin = dp(6);
        choices.addView(sessionTile, s1);
        LinearLayout.LayoutParams s2 = new LinearLayout.LayoutParams(0, square, 1);
        s2.rightMargin = dp(6);
        choices.addView(cycleTile, s2);
        root.addView(choices, new LinearLayout.LayoutParams(-1, -2));

        close.setOnClickListener(v -> dialog.dismiss());
        sessionTile.setOnClickListener(v -> { performTimerReset(false); dialog.dismiss(); });
        cycleTile.setOnClickListener(v -> { performTimerReset(true); dialog.dismiss(); });

        dialog.setContentView(frame);
        if (dialog.getWindow() != null) {
            dialog.getWindow().setLayout(dialogWidth, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        dialog.show();
    }

    /** One square choice in the reset dialog, in Focus colours. */
    private View resetChoiceTile(String text, int icon, boolean primary) {
        LinearLayout tile = new LinearLayout(this);
        tile.setOrientation(LinearLayout.VERTICAL);
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(8), dp(10), dp(8), dp(10));
        GradientDrawable tb;
        if (primary) {
            tb = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[]{Color.parseColor("#6A45F8"), Color.parseColor("#4D36D6")});
        } else {
            tb = new GradientDrawable();
            tb.setColor(Color.argb(60, 255, 255, 255));
            tb.setStroke(dp(1), Color.argb(110, 255, 255, 255));
        }
        tb.setCornerRadius(dp(18));
        tile.setBackground(tb);
        tile.setClickable(true);
        tile.setFocusable(true);

        FrameLayout badge = new FrameLayout(this);
        GradientDrawable bb = new GradientDrawable();
        bb.setShape(GradientDrawable.OVAL);
        bb.setColor(primary ? Color.argb(60, 255, 255, 255) : Color.parseColor("#4B34A2"));
        badge.setBackground(bb);
        ImageView iv = new ImageView(this);
        iv.setImageResource(icon);
        iv.setColorFilter(Color.WHITE);
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(20), dp(20));
        ilp.gravity = Gravity.CENTER;
        badge.addView(iv, ilp);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(42), dp(42));
        blp.bottomMargin = dp(10);
        tile.addView(badge, blp);

        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(Color.WHITE);
        tv.setTextSize(15);
        tv.setTypeface(cairoSemi);
        tv.setGravity(Gravity.CENTER);
        tv.setIncludeFontPadding(false);
        tile.addView(tv, new LinearLayout.LayoutParams(-2, -2));
        return tile;
    }

    /** wholeCycle: back to the first study session and the dots cleared; otherwise only this session restarts. */
    private void performTimerReset(boolean wholeCycle) {
        if (prefs == null) return;
        boolean wasRunning = running;
        try { TimerService.stopAlarmNow(this); } catch (Exception ignored) {}
        TimerService.applyReset(this, prefs, wholeCycle);
        running = false;
        stopTicker();
        // Refresh the service so the notification and the website show the reset
        if (wasRunning || FocusWebServer.isServerUp()) {
            try {
                Intent refresh = new Intent(this, TimerService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(refresh); else startService(refresh);
            } catch (Exception ignored) {}
        }
        if (timerRing != null && timerRing.getVisibility() == View.VISIBLE) {
            timerRing.animateToFraction(1.0f, 400, new DecelerateInterpolator());
        }
        sync();
    }

    private void stopCurrent() {
        if (running) {
            prefs.edit().putBoolean("running", false).apply();
            // Refresh the service instead of stopping it, so the local server keeps the website in sync
            try {
                Intent refresh = new Intent(this, TimerService.class);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(refresh); else startService(refresh);
            } catch (Exception ignored) {}
            running = false;
        }
        stopTicker();
    }
    private void setFreeCentered(boolean center) {
        float w = center ? 1f : 0f;
        for (View v : new View[]{topSpacer, bottomSpacer}) {
            if (v == null) continue;
            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) v.getLayoutParams();
            if (lp.weight != w) { lp.weight = w; v.setLayoutParams(lp); }
        }
        // Free focus has no ring: give the time the full width so hours fit on one line
        if (ringFrame != null && ringSizePx > 0) {
            LinearLayout.LayoutParams rl = (LinearLayout.LayoutParams) ringFrame.getLayoutParams();
            int fw = center ? LinearLayout.LayoutParams.MATCH_PARENT : ringSizePx;
            if (rl.width != fw) { rl.width = fw; ringFrame.setLayoutParams(rl); }
        }
        if (timerPanel != null) {
            LinearLayout.LayoutParams tp = (LinearLayout.LayoutParams) timerPanel.getLayoutParams();
            int top = center ? 0 : dp(compact ? 16 : 22);
            if (tp.topMargin != top) { tp.topMargin = top; timerPanel.setLayoutParams(tp); }
        }
    }
    private boolean inSync;
    private void sync() {
        if (inSync || phaseText == null || prefs == null) return;
        inSync = true;
        try {
            phase = prefs.getInt("phase", 0);
            running = prefs.getBoolean("running", false);
            updatePhaseBadge();
            updateAmbientButton();

            boolean isFree = "free".equals(prefs.getString("timer_mode", "pomodoro"));
            if (isFree) {
                if (timerRing != null) timerRing.setVisibility(View.GONE);
                if (totalText != null) totalText.setVisibility(View.GONE);
                if (controls != null) controls.setVisibility(View.GONE);
                if (sessionsCard != null) sessionsCard.setVisibility(View.GONE);
                setFreeCentered(true);

                long now = System.currentTimeMillis();
                long elapsed = running ? Math.max(0, now - prefs.getLong("free_start_at", now)) : prefs.getLong("free_elapsed_ms", 0L);
                if (timerText != null) timerText.setText(formatFreeTime(elapsed));
                if (startButton != null) {
                    startButton.setText(running ? "إيقاف مؤقت" : (elapsed > 0 ? "استئناف" : "ابدأ"));
                }
                if (running) startTicker();
                else stopTicker();
                return;
            }

            // Pomodoro Mode restored
            if (timerRing != null) timerRing.setVisibility(View.VISIBLE);
            if (totalText != null) totalText.setVisibility(View.VISIBLE);
            if (controls != null) controls.setVisibility(View.VISIBLE);
            if (sessionsCard != null) sessionsCard.setVisibility(View.VISIBLE);
            setFreeCentered(false);

            long d = sessionDuration();
            long left = running ? Math.max(0, prefs.getLong("end_at", System.currentTimeMillis()) - System.currentTimeMillis()) : prefs.getLong("remaining_ms", d);
            if (!running && left <= 0) {
                d = durationFor(phase);
                left = d;
                prefs.edit().putLong("session_duration_ms", d).putLong("remaining_ms", d).apply();
            }
            render(left);
            totalText.setText("من " + clock(d));
            renderProgressDots();
            boolean paused = !running && left + 800 < d;
            startButton.setText(running ? "إيقاف مؤقت" : paused ? "استئناف" : "ابدأ");
            updateRing(left);
            if (running && left > 0) startTicker();
            else stopTicker();
        } finally {
            inSync = false;
        }
    }
    /** Shows the ambient mute toggle only while a study (or free focus) session runs with an ambient sound selected. */
    private void updateAmbientButton() {
        if (ambientBtn == null || prefs == null) return;
        boolean isFree = "free".equals(prefs.getString("timer_mode", "pomodoro"));
        boolean isStudy = isFree || prefs.getInt("phase", 0) == 0;
        boolean hasSound = !prefs.getString("ambient_sound_key", "").isEmpty();
        // The sound button next to "ابدأ" is not shown (ambience is controlled from settings / the notification)
        boolean show = false;
        ambientBtn.setVisibility(show ? View.VISIBLE : View.GONE);
        boolean on = prefs.getBoolean("ambient_play_enabled", false);
        ambientIcon.setImageResource(on ? R.drawable.ic_volume_on : R.drawable.ic_volume_off);
        ambientBtn.setContentDescription(on ? "إيقاف صوت الأجواء" : "تشغيل صوت الأجواء");
    }
    /** Arabic number agreement: 1 دورة واحدة مكتملة, 2 دورتان مكتملتان, 3-10 دورات مكتملة, 11+ دورة مكتملة. */
    static String cyclesLabel(int n) {
        if (n <= 0) return "";
        if (n == 1) return "دورة واحدة مكتملة";
        if (n == 2) return "دورتان مكتملتان";
        int r = n % 100;
        if (r >= 3 && r <= 10) return n + " دورات مكتملة";
        return n + " دورة مكتملة";
    }
    private void render(long ms) { timerText.setText(clock(ms)); }
    private String clock(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }
    private String formatFreeTime(long ms) {
        long totalSec = Math.max(0, ms / 1000);
        long hours = totalSec / 3600;
        long minutes = (totalSec % 3600) / 60;
        long seconds = totalSec % 60;
        if (hours > 0) {
            return String.format(Locale.US, "%02d:%02d:%02d", hours, minutes, seconds);
        } else {
            return String.format(Locale.US, "%02d:%02d", minutes, seconds);
        }
    }
    private void updateRing(long left) {
        if (timerRing == null) return;
        float f = sessionDuration() <= 0 ? 1f : Math.max(0f, Math.min(1f, (float) left / sessionDuration()));
        timerRing.setFraction(f);
    }
    private void startTicker() {
        stopTicker();
        if (running) {
            boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
            if (isFree && timerPanel != null) {
                timerPanel.postOnAnimation(tickerRunnable);
            } else if (timerRing != null) {
                timerRing.postOnAnimation(tickerRunnable);
            }
        }
    }
    private void stopTicker() {
        if (timerRing != null) {
            timerRing.removeCallbacks(tickerRunnable);
        }
        if (timerPanel != null) {
            timerPanel.removeCallbacks(tickerRunnable);
        }
    }
    private void renderProgressDots() {
        if (progressDots == null || sessionsText == null) return;
        progressDots.removeAllViews();
        int total = Math.max(1, Math.min(12, prefs.getInt("long_after", 4)));
        int done = prefs.getInt("completed_sessions", 0) % total;
        sessionsText.setText("جلسات المذاكرة");
        if (cyclesText != null) {
            int cycles = prefs.getInt("completed_cycles", 0);
            cyclesText.setText(cyclesLabel(cycles));
            cyclesText.setVisibility(cycles > 0 ? View.VISIBLE : View.GONE);
        }
        for (int i = 0; i < total; i++) {
            View dot = new View(this);
            dot.setBackground(shape(i < done ? Color.parseColor("#9B57C2") : Color.argb(120, 204, 182, 228), 6));
            LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(dp(12), dp(12));
            p.setMargins(dp(5), 0, dp(5), 0);
            progressDots.addView(dot, p);
        }
    }
    @Override protected void onResume() {
        super.onResume();
        // Opening the app brings back a notification the user hid from the shade
        if (prefs != null) prefs.edit().putBoolean("notif_hidden", false).apply();
        else getSharedPreferences("focus_prefs", MODE_PRIVATE).edit().putBoolean("notif_hidden", false).apply();
        try {
            Intent serviceIntent = new Intent(this, TimerService.class);
            if (Build.VERSION.SDK_INT >= 26) {
                startForegroundService(serviceIntent);
            } else {
                startService(serviceIntent);
            }
        } catch (Exception ignored) {}
        if (prefs != null && phaseText != null) { loadWallpaper(); sync(); }
        if (running) startTicker();
    }
    @Override protected void onPause() {
        stopTicker();
        super.onPause();
    }
    @Override protected void onDestroy() {
        blurGeneration++;
        stopTicker();
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(listener);
        if (blurredWallpaper != null && !blurredWallpaper.isRecycled()) {
            blurredWallpaper.recycle();
            blurredWallpaper = null;
        }
        if (wallpaperTarget != null) {
            try { Glide.with(this).clear(wallpaperTarget); } catch (Exception ignored) {}
            wallpaperTarget = null;
        }
        wallpaperKey = null;
        super.onDestroy();
    }

    private class TimerRing extends View {
        private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint progressPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF arcBounds = new RectF();
        private float fraction = 1f;
        private ValueAnimator ringAnimator;

        TimerRing(android.content.Context c) {
            super(c);
            trackPaint.setStyle(Paint.Style.STROKE);
            trackPaint.setStrokeCap(Paint.Cap.ROUND);

            progressPaint.setStyle(Paint.Style.STROKE);
            progressPaint.setStrokeCap(Paint.Cap.ROUND);

            glowPaint.setStyle(Paint.Style.FILL);
        }

        void setFraction(float f) {
            if (ringAnimator != null && ringAnimator.isRunning()) return;
            this.fraction = Math.max(0f, Math.min(1f, f));
            invalidate();
        }

        void forceFraction(float f) {
            if (ringAnimator != null && ringAnimator.isRunning()) {
                ringAnimator.cancel();
            }
            this.fraction = Math.max(0f, Math.min(1f, f));
            invalidate();
        }

        float getFraction() {
            return fraction;
        }

        void animateToFraction(float target, long durationMs, TimeInterpolator interpolator) {
            if (ringAnimator != null && ringAnimator.isRunning()) {
                ringAnimator.cancel();
            }
            final float start = this.fraction;
            final float end = Math.max(0f, Math.min(1f, target));
            if (Math.abs(start - end) < 0.002f) {
                this.fraction = end;
                invalidate();
                return;
            }
            ringAnimator = ValueAnimator.ofFloat(start, end);
            ringAnimator.setDuration(durationMs);
            if (interpolator != null) ringAnimator.setInterpolator(interpolator);
            ringAnimator.addUpdateListener(anim -> {
                fraction = (float) anim.getAnimatedValue();
                invalidate();
            });
            ringAnimator.start();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;

            float strokeW = dp(compact ? 7 : 8);
            float r = (Math.min(w, h) - strokeW) * 0.47f;
            float cx = w / 2f, cy = h / 2f;

            // 1. Soft inner ambient glow reflecting warm pink, purple and indigo
            glowPaint.setShader(new RadialGradient(cx, cy, r * 0.88f,
                    new int[]{Color.argb(28, 216, 102, 140), Color.argb(16, 139, 84, 180), Color.argb(8, 91, 100, 214), Color.TRANSPARENT},
                    new float[]{0f, 0.45f, 0.80f, 1f}, Shader.TileMode.CLAMP));
            canvas.drawCircle(cx, cy, r * 0.88f, glowPaint);

            // 2. Inactive track: pale translucent lavender / pinkish-gray (#E6D6E8)
            trackPaint.setStrokeWidth(strokeW);
            trackPaint.setColor(Color.argb(45, 230, 214, 232));
            canvas.drawCircle(cx, cy, r, trackPaint);

            // 3. Active progress: smooth sweep gradient starting from top (12 o'clock / -90°)
            // Warm reddish-pink (#D8668C) at top, purple (#8B54B4) mid, calm indigo (#5B64D6) at bottom
            if (fraction > 0.001f) {
                progressPaint.setStrokeWidth(strokeW);
                progressPaint.setShader(new SweepGradient(cx, cy,
                        new int[]{Color.parseColor("#D8668C"), Color.parseColor("#8B54B4"), Color.parseColor("#5B64D6"), Color.parseColor("#8B54B4"), Color.parseColor("#D8668C")},
                        new float[]{0f, 0.25f, 0.5f, 0.75f, 1f}));

                canvas.save();
                canvas.rotate(-90, cx, cy);
                arcBounds.set(cx - r, cy - r, cx + r, cy + r);
                if (fraction >= 0.999f) {
                    canvas.drawCircle(cx, cy, r, progressPaint);
                } else {
                    canvas.drawArc(arcBounds, 0, Math.max(0.5f, 360f * fraction), false, progressPaint);
                }
                canvas.restore();
            }
        }
    }

    /** Frosted card: blurred wallpaper, the same navy veil and sheer white fill as settings, lavender stroke. */
    private final class GlassCardDrawable extends Drawable {
        private final View host;
        private final float radius;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final RectF rect = new RectF();

        GlassCardDrawable(View host, int radiusDp) {
            this.host = host;
            this.radius = dp(radiusDp);
        }

        @Override public void draw(Canvas canvas) {
            rect.set(getBounds());
            drawBackdrop(canvas);
            paint.setShader(null);
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(Color.argb(150, 8, 17, 43));
            canvas.drawRoundRect(rect, radius, radius, paint);
            paint.setColor(Color.argb(56, 255, 255, 255));
            canvas.drawRoundRect(rect, radius, radius, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(Math.max(1, dp(1)));
            paint.setColor(Color.argb(105, 205, 194, 255));
            canvas.drawRoundRect(rect, radius, radius, paint);
        }

        private void drawBackdrop(Canvas canvas) {
            Bitmap bmp = blurredWallpaper;
            if (bmp == null || bmp.isRecycled() || wallpaper == null || !host.isAttachedToWindow()
                    || wallpaper.getWidth() == 0 || wallpaper.getHeight() == 0) {
                return;
            }
            int[] hostLoc = new int[2];
            int[] wallLoc = new int[2];
            host.getLocationOnScreen(hostLoc);
            wallpaper.getLocationOnScreen(wallLoc);
            float cx = hostLoc[0] - wallLoc[0];
            float cy = hostLoc[1] - wallLoc[1];
            float scale = Math.max(wallpaper.getWidth() / (float) bmp.getWidth(), wallpaper.getHeight() / (float) bmp.getHeight());
            float dx = (wallpaper.getWidth() - bmp.getWidth() * scale) / 2f;
            float dy = (wallpaper.getHeight() - bmp.getHeight() * scale) / 2f;
            android.graphics.BitmapShader shader = new android.graphics.BitmapShader(
                    bmp, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
            android.graphics.Matrix matrix = new android.graphics.Matrix();
            matrix.setScale(scale, scale);
            matrix.postTranslate(dx - cx, dy - cy);
            shader.setLocalMatrix(matrix);
            paint.setShader(shader);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRoundRect(rect, radius, radius, paint);
            paint.setShader(null);
        }

        @Override public void setAlpha(int alpha) {}
        @Override public void setColorFilter(android.graphics.ColorFilter colorFilter) { paint.setColorFilter(colorFilter); }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
        @Override public void getOutline(Outline outline) {
            outline.setRoundRect(getBounds(), radius);
        }
    }
}
