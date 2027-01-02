package com.focus.app;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.ColorStateList;
import android.content.res.Configuration;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.Editable;
import android.text.TextWatcher;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.List;

import com.bumptech.glide.Glide;
import com.bumptech.glide.load.DecodeFormat;
import com.bumptech.glide.request.RequestOptions;

public class SettingsActivity extends Activity {
    /** Which page of the settings list this screen shows (none = the list itself). */
    public static final String EXTRA_PAGE = "page";
    public static final String PAGE_TIMER = "timer", PAGE_THEMES = "themes", PAGE_REMINDER = "reminder",
            PAGE_OVERVIEW = "overview", PAGE_TIMELINE = "timeline", PAGE_REST = "rest",
            PAGE_DATA = "data", PAGE_CONNECTION = "connection";
    private String pageKey;

    public static class AlertSoundItem {
        public final String key;
        public final String name;
        public final int iconRes;
        public final int rawRes;

        public AlertSoundItem(String key, String name, int iconRes, int rawRes) {
            this.key = key;
            this.name = name;
            this.iconRes = iconRes;
            this.rawRes = rawRes;
        }
    }

    public static final AlertSoundItem[] SOUND_ITEMS = new AlertSoundItem[] {
            new AlertSoundItem("sparkle", "Sparkle", R.drawable.sparkle, R.raw.sparkle),
            new AlertSoundItem("chime", "Chime", R.drawable.chime, R.raw.chime),
            new AlertSoundItem("piano", "Piano", R.drawable.piano, R.raw.piano),
            new AlertSoundItem("success", "Success", R.drawable.success, R.raw.success),
            new AlertSoundItem("game_show", "Game Show", R.drawable.game_show, R.raw.game_show),
            new AlertSoundItem("train_arrival", "Train Arrival", R.drawable.train_arrival, R.raw.train_arrival),
            new AlertSoundItem("commuter_jingle", "Commuter Jingle", R.drawable.commuter_jingle, R.raw.commuter_jingle)
    };

    public static int rawResForSoundKey(String key) {
        if (key == null) return R.raw.sparkle;
        for (AlertSoundItem item : SOUND_ITEMS) {
            if (item.key.equals(key)) return item.rawRes;
        }
        return R.raw.sparkle;
    }

    public static int iconResForSoundKey(String key) {
        if (key == null) return R.drawable.sparkle;
        for (AlertSoundItem item : SOUND_ITEMS) {
            if (item.key.equals(key)) return item.iconRes;
        }
        return R.drawable.sparkle;
    }

    public static String nameForSoundKey(String key) {
        if (key == null) return "Sparkle";
        for (AlertSoundItem item : SOUND_ITEMS) {
            if (item.key.equals(key)) return item.name;
        }
        return "Sparkle";
    }

    public static class AmbientSoundItem {
        public final String key;
        public final String name;
        public final int iconRes;
        public final int rawRes;

        public AmbientSoundItem(String key, String name, int iconRes, int rawRes) {
            this.key = key;
            this.name = name;
            this.iconRes = iconRes;
            this.rawRes = rawRes;
        }
    }

    public static final AmbientSoundItem[] AMBIENT_ITEMS = new AmbientSoundItem[] {
            new AmbientSoundItem("rain", "Rain", R.drawable.rain, R.raw.rain),
            new AmbientSoundItem("light_rain", "Light Rain", R.drawable.light_rain, R.raw.light_rain),
            new AmbientSoundItem("heavy_rain", "Heavy Rain", R.drawable.heavy_rain, R.raw.heavy_rain),
            new AmbientSoundItem("light_rain_on_tent", "Light Rain on Tent", R.drawable.light_rain_on_tent, R.raw.light_rain_on_tent),
            new AmbientSoundItem("thunderstorm", "Thunderstorm", R.drawable.thunderstorm, R.raw.thunderstorm),
            new AmbientSoundItem("ocean", "Ocean", R.drawable.ocean, R.raw.ocean),
            new AmbientSoundItem("waterfall", "Waterfall", R.drawable.waterfall, R.raw.waterfall),
            new AmbientSoundItem("campfire", "Campfire", R.drawable.campfire, R.raw.campfire),
            new AmbientSoundItem("fireplace", "Fireplace", R.drawable.fireplace, R.raw.fireplace),
            new AmbientSoundItem("wind", "Wind", R.drawable.wind, R.raw.wind),
            new AmbientSoundItem("birds_in_the_woods", "Birds in the Woods", R.drawable.birds_in_the_woods, R.raw.birds_in_the_woods),
            new AmbientSoundItem("summer_night", "Summer Night", R.drawable.summer_night, R.raw.summer_night),
            new AmbientSoundItem("exam_hall", "Exam Hall", R.drawable.exam_hall, R.raw.exam_hall)
    };

    private SharedPreferences prefs;
    private EditText study, shortBreak, longBreak, cycle;
    private TextView moreThemes;
    private LinearLayout themeGrid;
    private boolean expanded;
    private boolean compact;
    private MediaPlayer previewPlayer;
    // Preview players (settings screen, timer not running): one per selected sound
    private final java.util.Map<String, AmbientLoopPlayer> previewAmbient = new java.util.HashMap<>();
    private boolean ambientExpanded;
    private LinearLayout ambientGrid;
    private TextView moreAmbient;
    private FrameLayout ambientPlayButton;
    private LinearLayout ambientControls;
    private boolean draggingAmbient, suppressAmbientRender;
    /** One sound-source row in the alert card (app sounds / phone sounds). */
    private static class AlertChoice { LinearLayout row; TextView name, badge, change; View radio; }
    private AlertChoice alertAppChoice, alertDeviceChoice;
    private Runnable alertTilesRefresh;
    private SeekBar ambientVolumeBarRef, alertVolumeBarRef;
    private static final int REQ_ALERT_DEVICE = 205;
    /** Changes made on the website (ambience, alert sound) show up here right away. */
    private final SharedPreferences.OnSharedPreferenceChangeListener syncListener = (sp, key) -> {
        if ("ambient_changed_at".equals(key)) runOnUiThread(this::refreshAmbientFromPrefs);
        else if ("alert_changed_at".equals(key)) runOnUiThread(this::refreshAlertUi);
        else if ("rest_changed_at".equals(key)) runOnUiThread(this::refreshRestUi);
    };
    private ImageView ambientPlayIcon;

    private final String[] themeNames = {
            "Golden Glow", "Cozy Corner", "Night City",
            "Morning Sun", "Brise Lames", "BioGlow", "Deep Forst", "Mountain Village", "Twilight Fuji"
    };
    private final String[] themeFiles = {
            "Golden Glow.webp", "Cozy Corner.webp", "Night City.webp",
            "Morning Sun.webp", "Brise Lames.webp", "BioGlow.webp", "Deep Forst.webp", "Mountain Village.webp", "Twilight Fuji.webp"
    };

    private int dp(float n) { return Math.round(n * getResources().getDisplayMetrics().density); }
    private int c(String s) { return Color.parseColor(s); }

    private GradientDrawable rounded(int color, int radius, int stroke) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(dp(radius));
        if (stroke > 0) d.setStroke(dp(1), Color.argb(105, 205, 194, 255));
        return d;
    }

    private GradientDrawable roundedPart(int color, float r, boolean isLeft) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        if (isLeft) {
            d.setCornerRadii(new float[]{r, r, 0, 0, 0, 0, r, r});
        } else {
            d.setCornerRadii(new float[]{0, 0, r, r, r, r, 0, 0});
        }
        return d;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w < 0 ? w : dp(w), h < 0 ? h : dp(h));
    }

    private RequestOptions decoded(int w, int h) {
        return new RequestOptions().format(DecodeFormat.PREFER_RGB_565).centerCrop().override(Math.max(1, w), Math.max(1, h));
    }

    /** Small thumbnail sized to the tile (half the screen width), never the full image. */
    private RequestOptions thumb() {
        int tw = Math.max(1, getResources().getDisplayMetrics().widthPixels / 2);
        int th = dp(compact ? 110 : 124);
        return decoded(tw, th).diskCacheStrategy(com.bumptech.glide.load.engine.DiskCacheStrategy.NONE);
    }

    /** Theme tiles read the small preview in assets/theme_thumbs; the full image is only a fallback. */
    private void loadImage(String file, ImageView target) {
        Glide.with(this).load(Uri.parse("file:///android_asset/theme_thumbs/" + file))
                .apply(thumb())
                .error(Glide.with(this).load(Uri.parse("file:///android_asset/themes/" + file)).apply(thumb()))
                .into(target);
    }

    /** Selected ambient sounds (several can play together), saved comma separated in "ambient_sound_key". */
    static List<String> selectedAmbientKeys(SharedPreferences p) {
        List<String> out = new ArrayList<>();
        String raw = p != null ? p.getString("ambient_sound_key", "") : "";
        if (raw == null) return out;
        for (String k : raw.split(",")) {
            k = k.trim();
            if (!k.isEmpty() && !out.contains(k)) out.add(k);
        }
        return out;
    }

    private void saveAmbientKeys(List<String> keys) {
        prefs.edit().putString("ambient_sound_key", android.text.TextUtils.join(",", keys)).apply();
    }

    private static AmbientSoundItem ambientItem(String key) {
        for (AmbientSoundItem item : AMBIENT_ITEMS) if (item.key.equals(key)) return item;
        return null;
    }

    private void startPreview(AmbientSoundItem item) {
        if (item == null || previewAmbient.containsKey(item.key)) return;
        try {
            float vol = prefs.getFloat("ambient_vol_" + item.key, prefs.getFloat("ambient_volume", 0.70f));
            AmbientLoopPlayer mp = new AmbientLoopPlayer(this);
            mp.play(item.rawRes, vol);
            previewAmbient.put(item.key, mp);
        } catch (Exception ignored) {}
    }

    private void stopPreview(String key) {
        AmbientLoopPlayer mp = previewAmbient.remove(key);
        if (mp != null) mp.stop();
    }

    private void playSelectedAmbient() {
        for (String key : selectedAmbientKeys(prefs)) startPreview(ambientItem(key));
        updateAmbientPlayButton();
    }

    private void releaseAllPreviews() {
        for (AmbientLoopPlayer mp : previewAmbient.values()) mp.stop();
        previewAmbient.clear();
    }

    private void stopAmbient() {
        releaseAllPreviews();
        updateAmbientPlayButton();
    }

    private void toggleAmbientPlayback() {
        if (selectedAmbientKeys(prefs).isEmpty()) {
            Toast.makeText(this, "اختر صوتاً أولاً", Toast.LENGTH_SHORT).show();
            return;
        }

        boolean enabled = prefs.getBoolean("ambient_play_enabled", false);
        if (enabled) {
            prefs.edit().putBoolean("ambient_play_enabled", false).apply();
            stopAmbient();
        } else {
            prefs.edit().putBoolean("ambient_play_enabled", true).apply();
            boolean timerRunning = prefs.getBoolean("running", false);
            if (!timerRunning) {
                playSelectedAmbient();
            } else {
                // TimerService owns playback during a running session.
                stopAmbient();
            }
        }
        updateAmbientPlayButton();
    }

    private void updateAmbientPlayButton() {
        if (ambientPlayIcon == null || ambientPlayButton == null) return;
        boolean enabled = prefs != null && prefs.getBoolean("ambient_play_enabled", false);
        ambientPlayIcon.setImageResource(enabled ? R.drawable.ic_pause : R.drawable.ic_play);
        ambientPlayIcon.setColorFilter(Color.WHITE);
        ambientPlayButton.setContentDescription(enabled ? "إيقاف الأصوات المحيطة" : "تشغيل الأصوات المحيطة");
        boolean has = prefs != null && !selectedAmbientKeys(prefs).isEmpty();
        if (ambientControls != null) {
            ambientControls.setAlpha(has ? 1f : 0.45f);
            for (int i = 0; i < ambientControls.getChildCount(); i++) ambientControls.getChildAt(i).setEnabled(has);
        }
    }

    /** Same as the website's reset button: clears every chosen sound and stops them. */
    private void resetAmbient() {
        if (selectedAmbientKeys(prefs).isEmpty()) return;
        prefs.edit().putString("ambient_sound_key", "").putBoolean("ambient_play_enabled", false).apply();
        stopAmbient();
        renderAmbientGrid();
    }

    /** Per-sound level, the same value the website uses for that sound. */
    private float ambientVol(String key) {
        return prefs.getFloat("ambient_vol_" + key, prefs.getFloat("ambient_volume", 0.70f));
    }

    private final android.os.Handler previewHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable previewStopper = this::stopAlertPreview;

    /** Stops the alert preview and gives the phone its alarm volume back. */
    private void stopAlertPreview() {
        previewHandler.removeCallbacks(previewStopper);
        if (previewTone != null) { try { previewTone.stop(); } catch (Exception ignored) {} previewTone = null; }
        if (previewExo != null) { try { previewExo.stop(); } catch (Exception ignored) {} previewExo = null; }
        if (previewPlayer != null) {
            try { previewPlayer.stop(); } catch (Exception ignored) {}
            try { previewPlayer.release(); } catch (Exception ignored) {}
            previewPlayer = null;
        }
        AlertSound.restore(this);
    }

    /** Preview at the app slider's level (same as the real alert), at most 8 seconds. */
    private android.media.Ringtone previewTone;
    private AmbientLoopPlayer previewExo;

    private void startAlertPreview(Uri uri) {
        stopAlertPreview();
        float level = prefs.getFloat("alert_volume", 0.8f);
        previewPlayer = AlertSound.create(this, uri, level);
        if (previewPlayer == null) {
            // Backups: the phone's own tone player, or the app's ambient player for the app's sounds
            previewTone = AlertSound.systemTone(this, uri, level, false);
            if (previewTone == null && "android.resource".equals(uri.getScheme())) {
                try {
                    int res = Integer.parseInt(uri.getLastPathSegment());
                    previewExo = new AmbientLoopPlayer(this, true);
                    previewExo.setLoop(false);
                    previewExo.play(res, AlertSound.applyLevel(this, level));
                } catch (Exception e) { previewExo = null; }
            }
            if (previewTone == null && previewExo == null) { AlertSound.restore(this); return; }
            previewHandler.postDelayed(previewStopper, 15000);
            return;
        }
        previewPlayer.setOnCompletionListener(mp -> stopAlertPreview());
        previewPlayer.start();
        previewHandler.postDelayed(previewStopper, 15000);
    }

    private void playDevicePreview() {
        String u = prefs.getString("alert_device_uri", "");
        if (u.isEmpty()) return;
        try { startAlertPreview(Uri.parse(u)); } catch (Exception ignored) {}
    }

    private void playAlertPreview(int rawRes) {
        try { startAlertPreview(AlertSound.raw(this, rawRes)); } catch (Exception ignored) {}
    }

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setSoftInputMode(android.view.WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
        prefs = getSharedPreferences("focus_prefs", MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(syncListener);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        compact = dm.widthPixels <= 720 || Math.round(dm.heightPixels / dm.density) <= 700;

        int nightMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        boolean isDark = nightMode == Configuration.UI_MODE_NIGHT_YES;
        int bgColor = isDark ? Color.parseColor("#0C0E1A") : Color.parseColor("#ECEEF8");

        if (Build.VERSION.SDK_INT >= 21) {
            getWindow().setStatusBarColor(bgColor);
            getWindow().setNavigationBarColor(bgColor);
        }
        if (Build.VERSION.SDK_INT >= 23) {
            View decor = getWindow().getDecorView();
            int flags = decor.getSystemUiVisibility();
            if (!isDark) flags |= View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            else flags &= ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR;
            decor.setSystemUiVisibility(flags);
        }

        pageKey = getIntent() != null ? getIntent().getStringExtra(EXTRA_PAGE) : null;
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bgColor);
        boolean timelinePage = pageKey != null;   // every settings page uses the drawn violet gradient
        if (pageKey == null || timelinePage) {
            // Settings list / timeline: drawn gradient (no image kept in memory), light bar icons
            root.setBackground(timelinePage ? timelineBackdrop(this) : menuBackdrop(this));
            if (Build.VERSION.SDK_INT >= 21) {
                getWindow().setStatusBarColor(Color.parseColor(timelinePage ? "#36286B" : "#141A3A"));
                getWindow().setNavigationBarColor(Color.parseColor(timelinePage ? "#1B1839" : "#1B1D3D"));
            }
            if (Build.VERSION.SDK_INT >= 23) {
                View decor = getWindow().getDecorView();
                decor.setSystemUiVisibility(decor.getSystemUiVisibility() & ~View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR);
            }
        }

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page = vertical();
        page.setPadding(dp(compact ? 12 : 18), dp(10), dp(compact ? 12 : 18), dp(24));
        scroll.addView(page);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        if (pageKey != null) buildHeader(page, isDark);
        setContentView(root);

        if (pageKey == null) buildMenu(page);
        else switch (pageKey) {
            case PAGE_TIMER: buildTimerPage(page); break;
            case PAGE_THEMES: buildThemeCard(page); break;
            case PAGE_REMINDER: buildReminderCard(page); break;
            case PAGE_OVERVIEW: buildOverviewPage(page); break;
            case PAGE_TIMELINE: buildTimelinePage(page); break;
            case PAGE_REST: buildRestPage(page); break;
            case PAGE_DATA: buildDataCard(page); break;
            case PAGE_CONNECTION: buildSiteConnectionCard(page); updateSiteConnectionState(); break;
            default: pageKey = null; buildMenu(page);
        }
        page.setFocusableInTouchMode(true);
    }

    private String pageTitle() {
        if (pageKey == null) return "الإعدادات";
        switch (pageKey) {
            case PAGE_TIMER: return "المؤقت";
            case PAGE_THEMES: return "السمات";
            case PAGE_REMINDER: return "التذكير";
            case PAGE_OVERVIEW: return "نظرة عامة";
            case PAGE_TIMELINE: return "الخط الزمني";
            case PAGE_REST: return "أيام الراحة";
            case PAGE_DATA: return "تصدير البيانات";
            case PAGE_CONNECTION: return "الاتصال بالموقع";
            default: return "الإعدادات";
        }
    }

    /** Back arrow on the right, page name in the middle, «حفظ» on the left only on the timer page. */
    private void buildHeader(LinearLayout page, boolean isDark) {
        if (pageKey != null) { glassHeader(page); return; }
        FrameLayout header = new FrameLayout(this);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);

        TextView title = txt(pageTitle(), compact ? 22 : 26, isDark ? "#FFFFFF" : "#1B1E38", true);
        title.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(-2, -2);
        titleLp.gravity = Gravity.CENTER;
        header.addView(title, titleLp);

        if (PAGE_TIMER.equals(pageKey)) {
            TextView save = txt("حفظ", 16, "#FFFFFF", true);
            save.setGravity(Gravity.CENTER);
            save.setBackground(rounded(c("#5146D8"), 17, 0));
            FrameLayout.LayoutParams saveLp = new FrameLayout.LayoutParams(dp(64), dp(46));
            saveLp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
            header.addView(save, saveLp);
            save.setOnClickListener(v -> saveSettings());
        }

        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_chevron_left);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
        back.setContentDescription("رجوع");
        if (isDark) {
            back.setBackground(rounded(Color.argb(95, 255, 255, 255), 17, 1));
            back.setColorFilter(Color.WHITE);
        } else {
            back.setBackground(rounded(Color.argb(160, 255, 255, 255), 17, 1));
            back.setColorFilter(Color.parseColor("#1B1E38"));
        }
        FrameLayout.LayoutParams backLp = new FrameLayout.LayoutParams(dp(44), dp(46));
        backLp.gravity = Gravity.RIGHT | Gravity.CENTER_VERTICAL;
        header.addView(back, backLp);
        back.setOnClickListener(v -> onBackPressed());

        page.addView(header, new LinearLayout.LayoutParams(-1, dp(46)));
    }

    /** المؤقت: same glass look as the timeline page (drawn gradient + see-through cards, no images, no blur). */
    private TextView alertVolumeText;

    private GradientDrawable glassTileBg(boolean on) {
        GradientDrawable g = new GradientDrawable();
        int st = Math.max(1, dp(1) / 2 + 1);
        if (on) { g.setColor(Color.argb(120, 88, 72, 216)); g.setStroke(st, Color.argb(160, 139, 124, 255)); }
        else { g.setColor(white(8)); g.setStroke(st, white(17)); }
        g.setCornerRadius(dp(16));
        return g;
    }

    private LinearLayout timerCard(LinearLayout page) {
        LinearLayout box = vertical();
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        box.setBackground(webCard(false));
        LinearLayout.LayoutParams p = lp(-1, -2);
        p.topMargin = dp(14);
        page.addView(box, p);
        return box;
    }

    /** Card title: colored icon square on the right, name next to it. Returns the row (extra views go on its left). */
    private LinearLayout timerTitle(LinearLayout card, String title, int icon, String color) {
        LinearLayout st = horizontal();
        st.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        st.setGravity(Gravity.CENTER_VERTICAL);
        st.addView(tile(icon, color, 30, 9, 18), lp(30, 30));
        TextView t = mText(title, compact ? 16 : 17, Color.WHITE, notoBold);
        t.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.rightMargin = dp(10);
        st.addView(t, tl);
        card.addView(st, lp(-1, 40));
        return st;
    }

    private void buildTimerPage(LinearLayout page) {
        loadFonts();
        loadMenuFonts();
        int side = dp(compact ? 14 : 17);
        page.setPadding(side, dp(14), side, dp(28));
        TextView sub = mText("المدد، التنبيه، الأجواء", compact ? 12 : 13, white(62), notoRegular);
        sub.setGravity(Gravity.RIGHT);
        sub.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams sp = lp(-1, -2);
        sp.topMargin = dp(12);
        page.addView(sub, sp);

        // 1. مدة الجلسات
        LinearLayout durations = timerCard(page);
        timerTitle(durations, "مدة الجلسات", R.drawable.ic_clock, "#5B4FE0");
        LinearLayout r1 = horizontal();
        r1.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout.LayoutParams a1 = new LinearLayout.LayoutParams(0, -2, 1);
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, -2, 1);
        b1.rightMargin = dp(10);
        r1.addView(fieldColumn("مدة المذاكرة", "study_minutes", 25, R.drawable.ic_book_open, "دقائق"), a1);
        r1.addView(fieldColumn("مدة الاستراحة القصيرة", "short_minutes", 5, R.drawable.ic_coffee, "دقائق"), b1);
        LinearLayout.LayoutParams r1p = lp(-1, -2);
        r1p.topMargin = dp(12);
        durations.addView(r1, r1p);
        LinearLayout r2 = horizontal();
        r2.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout.LayoutParams a2 = new LinearLayout.LayoutParams(0, -2, 1);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, -2, 1);
        b2.rightMargin = dp(10);
        r2.addView(fieldColumn("عدد جلسات المذاكرة\nقبل الاستراحة الطويلة", "long_after", 4, R.drawable.ic_sessions_cycle, "جلسات"), a2);
        r2.addView(fieldColumn("مدة الاستراحة الطويلة", "long_minutes", 15, R.drawable.ic_bed, "دقائق"), b2);
        LinearLayout.LayoutParams r2p = lp(-1, -2);
        r2p.topMargin = dp(10);
        durations.addView(r2, r2p);

        // 2. وضع المؤقت
        LinearLayout timerModeCard = timerCard(page);
        timerTitle(timerModeCard, "وضع المؤقت", R.drawable.ic_timer_settings, "#2E8FD6");
        LinearLayout modeOptionsContainer = vertical();
        LinearLayout.LayoutParams mop = lp(-1, -2);
        mop.topMargin = dp(12);
        timerModeCard.addView(modeOptionsContainer, mop);
        renderModeOptions(modeOptionsContainer);

        // 3. الانتقال التلقائي
        LinearLayout auto = timerCard(page);
        timerTitle(auto, "الانتقال التلقائي", R.drawable.ic_zap, "#E0A030");
        addSwitch(auto, "من المذاكرة إلى الاستراحة القصيرة", "auto_short", true);
        addSwitch(auto, "من الاستراحة القصيرة إلى المذاكرة", "auto_study", false);
        addSwitch(auto, "من الاستراحة الطويلة إلى المذاكرة", "auto_long", false);

        // 4. صوت التنبيه
        LinearLayout alertCard = timerCard(page);
        timerTitle(alertCard, "صوت التنبيه", R.drawable.ic_bell_ring, "#E0703A");

        LinearLayout volRow = horizontal();
        volRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        volRow.setGravity(Gravity.CENTER_VERTICAL);
        int currentVol = prefs.getInt("alert_volume_percent", 80);
        alertVolumeText = txt(currentVol + "%", compact ? 13 : 14, "#FFFFFF", false);
        alertVolumeText.setTypeface(faceDigits);
        alertVolumeText.setMinWidth(dp(40));
        volRow.addView(alertVolumeText, lp(-2, -2));
        SeekBar volumeBar = new SeekBar(this);
        volumeBar.setMax(100);
        volumeBar.setProgress(currentVol);
        styleThinBar(volumeBar, c("#8B7CFF"), white(18), 16, true, 30);
        volRow.addView(volumeBar, new LinearLayout.LayoutParams(0, dp(30), 1));
        ImageView spk = new ImageView(this);
        spk.setImageResource(R.drawable.ic_volume_on);
        spk.setColorFilter(white(80), android.graphics.PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams spp = lp(20, 20);
        spp.leftMargin = dp(6);
        volRow.addView(spk, spp);
        LinearLayout.LayoutParams vrp = lp(-1, -2);
        vrp.topMargin = dp(10);
        alertCard.addView(volRow, vrp);
        alertVolumeBarRef = volumeBar;

        // صفان: أصوات التطبيق / أصوات الهاتف
        alertAppChoice = buildAlertChoice(alertCard, "من أصوات التطبيق", 0, 10);
        TextView changeBtn = alertAppChoice.change;
        // شبكة أصوات التطبيق (تفتح تحت صف أصوات التطبيق)
        LinearLayout soundGrid = vertical();
        soundGrid.setVisibility(View.GONE);
        LinearLayout.LayoutParams sgp = lp(-1, -2);
        sgp.topMargin = dp(10);
        alertCard.addView(soundGrid, sgp);
        alertDeviceChoice = buildAlertChoice(alertCard, "من أصوات الهاتف", 0, 10);

        List<LinearLayout> soundTiles = new ArrayList<>();
        Runnable refreshSoundTiles = () -> {
            String activeKey = prefs.getString("alert_sound_key", "sparkle");
            for (int idx = 0; idx < soundTiles.size(); idx++) {
                soundTiles.get(idx).setBackground(glassTileBg(SOUND_ITEMS[idx].key.equals(activeKey)));
            }
        };

        LinearLayout currentRow = null;
        for (int i = 0; i < SOUND_ITEMS.length; i++) {
            if (i % 3 == 0) {
                currentRow = horizontal();
                currentRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
                LinearLayout.LayoutParams crp = lp(-1, -2);
                crp.topMargin = dp(i == 0 ? 0 : 8);
                soundGrid.addView(currentRow, crp);
            }
            AlertSoundItem item = SOUND_ITEMS[i];
            LinearLayout tileV = vertical();
            tileV.setGravity(Gravity.CENTER);
            tileV.setPadding(dp(6), dp(10), dp(6), dp(10));
            ImageView itemIcon = new ImageView(this);
            itemIcon.setImageResource(item.iconRes);
            LinearLayout.LayoutParams iip = lp(30, 30);
            iip.bottomMargin = dp(6);
            tileV.addView(itemIcon, iip);
            TextView itemName = mText(item.name, 12, Color.WHITE, notoBold);
            itemName.setGravity(Gravity.CENTER);
            tileV.addView(itemName, lp(-1, -2));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(80), 1);
            tlp.setMargins(dp(3), 0, dp(3), 0);
            currentRow.addView(tileV, tlp);
            soundTiles.add(tileV);
            tileV.setOnClickListener(v -> {
                prefs.edit().putString("alert_sound_key", item.key)
                        .putString("alert_app_sound_key", item.key)
                        .putString("alert_sound_name", item.name).apply();
                refreshAlertUi();
                playAlertPreview(item.rawRes); // plays once, as a preview
            });
        }
        if (SOUND_ITEMS.length % 3 != 0 && currentRow != null) {
            int remaining = 3 - (SOUND_ITEMS.length % 3);
            for (int r = 0; r < remaining; r++) {
                View placeholder = new View(this);
                LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(0, 0, 1);
                plp.setMargins(dp(3), 0, dp(3), 0);
                currentRow.addView(placeholder, plp);
            }
        }
        refreshSoundTiles.run();
        alertTilesRefresh = refreshSoundTiles;

        changeBtn.setOnClickListener(v -> {
            boolean isVisible = soundGrid.getVisibility() == View.VISIBLE;
            soundGrid.setVisibility(isVisible ? View.GONE : View.VISIBLE);
            changeBtn.setText(isVisible ? "تغيير" : "إغلاق");
            if (isVisible) stopAlertPreview();
        });
        // Tapping the app-sounds row picks it and opens the list straight away
        alertAppChoice.row.setOnClickListener(v -> {
            stopAlertPreview();
            String k = prefs.getString("alert_app_sound_key", "sparkle");
            if ("device".equals(k) || k.isEmpty()) k = "sparkle";
            prefs.edit().putString("alert_sound_key", k).putString("alert_sound_name", nameForSoundKey(k)).apply();
            refreshAlertUi();
            soundGrid.setVisibility(View.VISIBLE);
            changeBtn.setText("إغلاق");
        });
        Runnable closeAppList = () -> {
            stopAlertPreview();
            soundGrid.setVisibility(View.GONE);
            changeBtn.setText("تغيير");
        };
        alertDeviceChoice.change.setOnClickListener(v -> { closeAppList.run(); pickDeviceAlertSound(); });
        alertDeviceChoice.row.setOnClickListener(v -> {
            closeAppList.run();
            String u = prefs.getString("alert_device_uri", "");
            if (u.isEmpty()) { pickDeviceAlertSound(); return; }
            String n = prettyName(prefs.getString("alert_device_name", "نغمة الهاتف"));
            prefs.edit().putString("alert_sound_key", "device").putString("alert_sound_name", n).apply();
            refreshAlertUi();
        });
        refreshAlertUi();

        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (alertVolumeText != null) alertVolumeText.setText(progress + "%");
                if (fromUser) {
                    prefs.edit().putInt("alert_volume_percent", progress)
                            .putFloat("alert_volume", progress / 100f).apply();
                }
            }
            @Override public void onStartTrackingTouch(SeekBar seekBar) {}
            @Override public void onStopTrackingTouch(SeekBar seekBar) {
                String key = prefs.getString("alert_sound_key", "sparkle");
                if ("device".equals(key)) { playDevicePreview(); return; }
                int raw = rawResForSoundKey(key);
                playAlertPreview(raw);
            }
        });

        // 5. أجواء
        LinearLayout ambientCard = timerCard(page);
        LinearLayout ambHeader = timerTitle(ambientCard, "أجواء", R.drawable.ic_music, "#1FA487");

        // Play / pause + reset on the left of the title
        ambientControls = horizontal();
        ambientControls.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        ambientControls.setGravity(Gravity.CENTER_VERTICAL);
        ambientPlayButton = new FrameLayout(this);
        ambientPlayButton.setContentDescription("تشغيل الأصوات المحيطة");
        ambientPlayButton.setFocusable(true);
        ambientPlayButton.setClickable(true);
        ambientPlayButton.setBackground(rounded(c("#5B4EE0"), 50, 0));
        ambientPlayIcon = new ImageView(this);
        ambientPlayIcon.setImageResource(R.drawable.ic_play);
        ambientPlayIcon.setColorFilter(Color.WHITE);
        ambientPlayIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ambientPlayButton.addView(ambientPlayIcon, new FrameLayout.LayoutParams(dp(14), dp(14), Gravity.CENTER));
        ambientControls.addView(ambientPlayButton, lp(38, 38));

        FrameLayout resetButton = new FrameLayout(this);
        resetButton.setContentDescription("إلغاء اختيار كل الأصوات");
        resetButton.setFocusable(true);
        resetButton.setClickable(true);
        GradientDrawable rb = new GradientDrawable();
        rb.setShape(GradientDrawable.OVAL);
        rb.setColor(white(10));
        rb.setStroke(Math.max(1, dp(1) / 2 + 1), white(22));
        resetButton.setBackground(rb);
        ImageView resetIcon = new ImageView(this);
        resetIcon.setImageResource(R.drawable.ic_reset);
        resetIcon.setColorFilter(Color.WHITE);
        resetIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        resetButton.addView(resetIcon, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        LinearLayout.LayoutParams rbp = lp(38, 38);
        rbp.leftMargin = dp(8);
        ambientControls.addView(resetButton, rbp);
        resetButton.setOnClickListener(v -> resetAmbient());
        ambHeader.addView(ambientControls, lp(-2, 38));

        ambientGrid = vertical();
        LinearLayout.LayoutParams agp = lp(-1, -2);
        agp.topMargin = dp(12);
        ambientCard.addView(ambientGrid, agp);

        moreAmbient = mText("عرض المزيد", compact ? 14 : 15, Color.WHITE, notoBold);
        moreAmbient.setGravity(Gravity.CENTER);
        GradientDrawable mb = new GradientDrawable();
        mb.setColor(white(9));
        mb.setStroke(Math.max(1, dp(1) / 2 + 1), white(20));
        mb.setCornerRadius(dp(16));
        moreAmbient.setBackground(mb);
        LinearLayout.LayoutParams amp = lp(-1, 48);
        amp.topMargin = dp(12);
        ambientCard.addView(moreAmbient, amp);
        moreAmbient.setOnClickListener(v -> {
            ambientExpanded = !ambientExpanded;
            renderAmbientGrid();
            moreAmbient.setText(ambientExpanded ? "عرض أقل" : "عرض المزيد");
        });

        ambientPlayButton.setOnClickListener(v -> toggleAmbientPlayback());
        updateAmbientPlayButton();
        renderAmbientGrid();

        study.clearFocus();
        shortBreak.clearFocus();
        longBreak.clearFocus();
        cycle.clearFocus();
    }

    /** Thin rounded bar (4dp) with a small white knob; drawn shapes only. */
    private void styleThinBar(SeekBar bar, int on, int off, int knobDp, boolean showKnob, int heightDp) {
        bar.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(off);
        bg.setCornerRadius(dp(3));
        GradientDrawable fg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c("#6A5CFF"), on});
        fg.setCornerRadius(dp(3));
        android.graphics.drawable.ClipDrawable clip = new android.graphics.drawable.ClipDrawable(fg, Gravity.LEFT, android.graphics.drawable.ClipDrawable.HORIZONTAL);
        android.graphics.drawable.LayerDrawable ld = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{bg, clip});
        ld.setId(0, android.R.id.background);
        ld.setId(1, android.R.id.progress);
        bar.setProgressDrawable(ld);
        GradientDrawable knob = new GradientDrawable();
        knob.setShape(GradientDrawable.OVAL);
        knob.setColor(showKnob ? Color.WHITE : Color.TRANSPARENT);
        if (showKnob) knob.setStroke(dp(3), Color.argb(150, 91, 78, 224));
        int k = showKnob ? dp(knobDp) : dp(2);
        knob.setSize(k, k);
        bar.setThumb(knob);
        bar.setThumbOffset(k / 2);
        bar.setPadding(k / 2 + dp(2), 0, k / 2 + dp(2), 0);
        bar.setSplitTrack(false);
        if (Build.VERSION.SDK_INT >= 21) {
            bar.setProgressTintList(null);
            bar.setProgressBackgroundTintList(null);
            bar.setThumbTintList(null);
        }
        int inset = Math.max(0, (dp(heightDp) - dp(4)) / 2);   // 4dp bar in the middle of the touch area
        ld.setLayerInset(0, 0, inset, 0, inset);
        ld.setLayerInset(1, 0, inset, 0, inset);
    }

    /** 4. السمة: built after the first frame so opening settings stays light. */
    private void buildThemeCard(LinearLayout page) {
        glassPagePadding(page);
        LinearLayout theme = timerCard(page);
        LinearLayout head = timerTitle(theme, "السمة", R.drawable.ic_palette, "#C04A8E");
        TextView addImage = mText("صورة من الجهاز", compact ? 12 : 13, Color.WHITE, notoBold);
        addImage.setGravity(Gravity.CENTER);
        addImage.setSingleLine(true);
        addImage.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        android.graphics.drawable.Drawable plus = tinted(R.drawable.ic_plus, Color.WHITE, 15);
        addImage.setCompoundDrawablesRelative(null, null, plus, null);
        addImage.setCompoundDrawablePadding(dp(8));
        addImage.setPadding(dp(14), 0, dp(14), 0);
        addImage.setBackground(glassBtnBg(13));
        head.addView(addImage, lp(-2, 38));
        addImage.setOnClickListener(v -> pickImage());

        themeGrid = vertical();
        LinearLayout.LayoutParams gp = lp(-1, -2);
        gp.topMargin = dp(14);
        theme.addView(themeGrid, gp);

        moreThemes = mText("إظهار المزيد", compact ? 14 : 15, Color.WHITE, notoBold);
        moreThemes.setGravity(Gravity.CENTER);
        moreThemes.setCompoundDrawablesWithIntrinsicBounds(tinted(R.drawable.ic_chevron_down, Color.WHITE, 16), null, null, null);
        moreThemes.setCompoundDrawablePadding(dp(8));
        moreThemes.setPadding(dp(16), 0, dp(16), 0);
        moreThemes.setBackground(glassBtnBg(16));
        LinearLayout.LayoutParams mp = lp(-1, 48);
        mp.topMargin = dp(14);
        theme.addView(moreThemes, mp);
        moreThemes.setOnClickListener(v -> {
            expanded = !expanded;
            renderThemes();
            moreThemes.setText(expanded ? "إظهار أقل" : "إظهار المزيد");
        });

        renderThemes();
    }

    /* ---------- shared bits of the glass pages ---------- */

    private void glassPagePadding(LinearLayout page) {
        loadFonts();
        loadMenuFonts();
        int side = dp(compact ? 14 : 17);
        page.setPadding(side, dp(10), side, dp(28));
    }

    private android.graphics.drawable.Drawable tinted(int res, int color, int sizeDp) {
        android.graphics.drawable.Drawable d = getResources().getDrawable(res, getTheme()).mutate();
        d.setTint(color);
        d.setBounds(0, 0, dp(sizeDp), dp(sizeDp));
        return d;
    }

    private GradientDrawable glassBtnBg(int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(white(9));
        g.setStroke(Math.max(1, dp(1) / 2 + 1), white(20));
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private GradientDrawable primaryBtnBg(int radiusDp) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.RIGHT_LEFT, new int[]{c("#5B4EE0"), c("#6A5CFF")});
        g.setCornerRadius(dp(radiusDp));
        return g;
    }

    private TextView glassSub(String s, float sp, int alphaPct) {
        TextView t = mText(s, sp, white(alphaPct), notoRegular);
        t.setSingleLine(false);
        t.setGravity(Gravity.RIGHT);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        return t;
    }

    private void addDots(LinearLayout parent, int topDp) {
        LinearLayout.LayoutParams dl = lp(-1, 2);
        dl.topMargin = dp(topDp);
        parent.addView(dottedLine(), dl);
    }

    /** Dotted line, then label + hint on the right and a value pill on the left. */
    private LinearLayout glassValueRow(LinearLayout parent, String label, String hint, TextView valueView) {
        addDots(parent, parent.getChildCount() == 0 ? 14 : 2);
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(14), 0, dp(14));
        LinearLayout col = vertical();
        TextView l = mText(label, compact ? 14 : 15, Color.WHITE, notoBold);
        l.setGravity(Gravity.RIGHT);
        l.setTextDirection(View.TEXT_DIRECTION_RTL);
        col.addView(l, lp(-1, -2));
        TextView h = glassSub(hint, compact ? 11 : 11.5f, 60);
        LinearLayout.LayoutParams hp = lp(-1, -2);
        hp.topMargin = dp(5);
        col.addView(h, hp);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        valueView.setTypeface(notoRegular);
        valueView.setTextColor(Color.WHITE);
        valueView.setTextSize(compact ? 13 : 14);
        valueView.setGravity(Gravity.CENTER);
        valueView.setSingleLine(true);
        valueView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        valueView.setMinWidth(dp(compact ? 120 : 140));
        valueView.setMaxWidth(dp(170));
        valueView.setPadding(dp(14), dp(12), dp(14), dp(12));
        valueView.setBackground(inputBg());
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-2, -2);
        vp.rightMargin = dp(12);
        row.addView(valueView, vp);
        parent.addView(row, lp(-1, -2));
        return row;
    }
    private TextView siteStateText;
    private LinearLayout siteStatePill;
    private View siteStateDot;
    private TextView siteIpText;
    private final android.os.Handler siteHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable siteRefresh = new Runnable() {
        @Override public void run() {
            updateSiteConnectionState();
            refreshMenuSite();
            siteHandler.postDelayed(this, 2000);
        }
    };

    /** Same card as "الاتصال بالهاتف" on the website, from the phone side. */
    private void buildSiteConnectionCard(LinearLayout page) {
        glassPagePadding(page);
        LinearLayout box = timerCard(page);
        LinearLayout head = timerTitle(box, "الاتصال بالموقع", R.drawable.ic_wifi, "#2E9B57");
        // On / off for the whole link with the website (off = the server stops completely)
        final Switch siteSwitch = focusSwitch(FocusWebServer.isEnabled(this));
        head.addView(siteSwitch);

        siteStatePill = horizontal();
        siteStatePill.setGravity(Gravity.CENTER_VERTICAL);
        siteStatePill.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        siteStatePill.setPadding(dp(12), dp(6), dp(12), dp(6));
        siteStateDot = new View(this);
        siteStatePill.addView(siteStateDot, lp(8, 8));
        siteStateText = mText("غير متصل", compact ? 11 : 12, Color.WHITE, notoRegular);
        siteStateText.setSingleLine(true);
        LinearLayout.LayoutParams stp = new LinearLayout.LayoutParams(-2, -2);
        stp.rightMargin = dp(7);
        siteStatePill.addView(siteStateText, stp);
        LinearLayout pillRow = horizontal();
        pillRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        pillRow.setGravity(Gravity.CENTER_VERTICAL);
        pillRow.addView(siteStatePill, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams prp = lp(-1, -2);
        prp.topMargin = dp(10);
        box.addView(pillRow, prp);

        // Everything below the status is hidden while the link is off
        final LinearLayout outerBox = box;
        box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        outerBox.addView(box, lp(-1, -2));
        siteBody = box;

        addDots(box, 16);
        TextView label = mText("عنوان الموقع", compact ? 14 : 15, Color.WHITE, notoBold);
        label.setGravity(Gravity.RIGHT);
        label.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams lbp = lp(-1, -2);
        lbp.topMargin = dp(14);
        box.addView(label, lbp);
        siteIpText = glassSub("افتحه في متصفح التاب على نفس الشبكة", compact ? 11 : 11.5f, 60);
        siteIpText.setLineSpacing(dp(3), 1f);
        LinearLayout.LayoutParams sp = lp(-1, -2);
        sp.topMargin = dp(6);
        box.addView(siteIpText, sp);

        final String siteUrl = "http://Focus.Local:" + FocusWebServer.PORT;
        TextView url = mText(siteUrl, compact ? 15 : 16, Color.WHITE, faceDigits);
        url.setTextDirection(View.TEXT_DIRECTION_LTR);
        url.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        url.setGravity(Gravity.CENTER);
        url.setSingleLine(true);
        url.setCompoundDrawables(null, null, tinted(R.drawable.ic_copy, white(70), 16), null);
        url.setCompoundDrawablePadding(dp(10));
        url.setPadding(dp(14), 0, dp(14), 0);
        url.setBackground(glassTileBg(false));
        url.setOnClickListener(v -> copyText(siteUrl));
        LinearLayout.LayoutParams up = lp(-1, compact ? 48 : 52);
        up.topMargin = dp(14);
        box.addView(url, up);

        TextView hint = glassSub("اضغط على العنوان لنسخه", compact ? 11 : 11.5f, 55);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = lp(-1, -2);
        hlp.topMargin = dp(8);
        box.addView(hint, hlp);

        TextView restart = mText("إعادة تشغيل الاتصال بالموقع", compact ? 14 : 15, Color.WHITE, notoBold);
        restart.setGravity(Gravity.CENTER);
        restart.setSingleLine(true);
        restart.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        restart.setCompoundDrawablesRelative(null, null, tinted(R.drawable.ic_refresh_cw, Color.WHITE, 17), null);
        restart.setCompoundDrawablePadding(dp(8));
        restart.setPadding(dp(14), 0, dp(14), 0);
        restart.setBackground(primaryBtnBg(16));
        LinearLayout.LayoutParams bp = lp(-1, 48);
        bp.topMargin = dp(16);
        box.addView(restart, bp);
        restart.setOnClickListener(v -> {
            try {
                Intent i = new Intent(this, TimerService.class);
                i.setAction(TimerService.ACTION_RESTART_WEB_SERVER);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
                Toast.makeText(this, "جارٍ إعادة تشغيل الاتصال بالموقع", Toast.LENGTH_SHORT).show();
            } catch (Exception ignored) {}
            siteHandler.postDelayed(this::updateSiteConnectionState, 1500);
        });

        siteSwitch.setOnCheckedChangeListener((v, checked) -> {
            prefs.edit().putBoolean(FocusWebServer.PREF_ENABLED, checked).apply();
            FocusWebServer.setDisabled(!checked);
            // Off: stop the server only if it is running. On: start it (same as the restart button).
            if (checked || FocusWebServer.isServerUp()) {
                try {
                    Intent i = new Intent(this, TimerService.class);
                    i.setAction(TimerService.ACTION_RESTART_WEB_SERVER);
                    if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
                } catch (Exception ignored) {}
            }
            updateSiteConnectionState();
            refreshMenuSite();
            siteHandler.postDelayed(this::updateSiteConnectionState, 1500);
        });

        updateSiteConnectionState();
    }
    private LinearLayout siteBody;

    private static final int REQ_REMINDER_SOUND = 204;
    private TextView reminderRestNote;
    private TextView reminderTimeText;
    private TextView reminderSoundText;

    /** "التذكير": daily study reminder at a chosen time with a device alarm sound. */
    private void buildReminderCard(LinearLayout page) {
        glassPagePadding(page);
        LinearLayout box = timerCard(page);
        LinearLayout head = timerTitle(box, "التذكير", R.drawable.ic_alarm, "#E0703A");
        Switch sw = focusSwitch(ReminderScheduler.isEnabled(this));
        head.addView(sw);

        TextView sub = glassSub("اختر وقتًا لتنبيهك ببدء المذاكرة.", compact ? 12 : 13, 62);
        LinearLayout.LayoutParams sbp = lp(-1, -2);
        sbp.topMargin = dp(12);
        box.addView(sub, sbp);

        // Rest days get no reminder
        reminderRestNote = glassSub("", compact ? 11 : 12, 62);
        reminderRestNote.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        reminderRestNote.setCompoundDrawables(null, null, tinted(R.drawable.ic_rest_day, c("#A88BFF"), 14), null);
        reminderRestNote.setCompoundDrawablePadding(dp(6));
        LinearLayout.LayoutParams rnp = lp(-1, -2);
        rnp.topMargin = dp(8);
        box.addView(reminderRestNote, rnp);
        refreshReminderRestNote();

        LinearLayout rows = vertical();
        box.addView(rows, lp(-1, -2));

        // Time
        reminderTimeText = new TextView(this);
        reminderTimeText.setText(ReminderScheduler.label(ReminderScheduler.hour(this), ReminderScheduler.minute(this)));
        LinearLayout timeRow = glassValueRow(rows, "وقت التذكير", "صباحًا أو مساءً", reminderTimeText);
        View.OnClickListener pickTime = v -> {
            android.app.TimePickerDialog d = new android.app.TimePickerDialog(this,
                    android.R.style.Theme_Material_Dialog,
                    (tp, h, m) -> {
                        prefs.edit().putInt("reminder_hour", h).putInt("reminder_minute", m).apply();
                        reminderTimeText.setText(ReminderScheduler.label(h, m));
                        ReminderScheduler.schedule(this);
                        if (ReminderScheduler.isEnabled(this))
                            Toast.makeText(this, "سيذكّرك Focus يوميًا في " + ReminderScheduler.label(h, m), Toast.LENGTH_SHORT).show();
                    }, ReminderScheduler.hour(this), ReminderScheduler.minute(this), false);
            d.show();
        };
        timeRow.setOnClickListener(pickTime);
        reminderTimeText.setOnClickListener(pickTime);

        // Sound (device alarm sounds)
        reminderSoundText = new TextView(this);
        reminderSoundText.setText(reminderSoundTitle());
        LinearLayout soundRow = glassValueRow(rows, "صوت التنبيه", "اختر نغمة رنين من جهازك.", reminderSoundText);
        View.OnClickListener pickSound = v -> showRingtonePicker("صوت التذكير", prefs.getString("reminder_sound_uri", ""),
                prefs.getString("reminder_sound_name", ""), REQ_REMINDER_FILE, this::saveReminderSound);
        soundRow.setOnClickListener(pickSound);
        reminderSoundText.setOnClickListener(pickSound);

        rows.setAlpha(ReminderScheduler.isEnabled(this) ? 1f : 0.5f);
        sw.setOnCheckedChangeListener((v, checked) -> {
            prefs.edit().putBoolean("reminder_enabled", checked).apply();
            rows.setAlpha(checked ? 1f : 0.5f);
            ReminderScheduler.schedule(this);
            Toast.makeText(this, checked
                    ? "سيذكّرك Focus يوميًا في " + ReminderScheduler.label(ReminderScheduler.hour(this), ReminderScheduler.minute(this))
                    : "تم إيقاف التذكير", Toast.LENGTH_SHORT).show();
        });
    }

    private static final int REQ_EXPORT_DATA = 206;
    private static final int REQ_IMPORT_DATA = 207;
    private TextView dataSummaryText;

    /** "تصدير البيانات": saves / loads every study session and break in a readable Focus file. */
    private void buildDataCard(LinearLayout page) {
        glassPagePadding(page);
        LinearLayout box = timerCard(page);
        timerTitle(box, "تصدير البيانات", R.drawable.ic_database_import_export, "#64748B");

        dataSummaryText = glassSub("", compact ? 12 : 13, 85);
        dataSummaryText.setLineSpacing(dp(6), 1f);
        dataSummaryText.setPadding(dp(14), dp(14), dp(14), dp(14));
        dataSummaryText.setBackground(glassTileBg(false));
        LinearLayout.LayoutParams dsp = lp(-1, -2);
        dsp.topMargin = dp(16);
        box.addView(dataSummaryText, dsp);
        refreshDataSummary();

        LinearLayout btns = horizontal();
        btns.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView exp = dataButton("تصدير البيانات", R.drawable.ic_download, true);
        TextView imp = dataButton("استيراد البيانات", R.drawable.ic_upload, false);
        LinearLayout.LayoutParams e1 = new LinearLayout.LayoutParams(0, dp(48), 1);
        LinearLayout.LayoutParams e2 = new LinearLayout.LayoutParams(0, dp(48), 1);
        e2.rightMargin = dp(10);
        btns.addView(exp, e1);
        btns.addView(imp, e2);
        LinearLayout.LayoutParams bp = lp(-1, -2);
        bp.topMargin = dp(14);
        box.addView(btns, bp);


        exp.setOnClickListener(v -> {
            if (SessionLog.all(this).length() == 0) {
                Toast.makeText(this, "لا توجد جلسات محفوظة لتصديرها بعد", Toast.LENGTH_SHORT).show();
                return;
            }
            Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("application/json");
            i.putExtra(Intent.EXTRA_TITLE, "focus-data-" + new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(new java.util.Date()) + ".json");
            try { startActivityForResult(i, REQ_EXPORT_DATA); }
            catch (Exception e) { Toast.makeText(this, "تعذر فتح مكان الحفظ", Toast.LENGTH_SHORT).show(); }
        });
        imp.setOnClickListener(v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/json", "application/octet-stream", "text/plain"});
            try { startActivityForResult(i, REQ_IMPORT_DATA); }
            catch (Exception e) { Toast.makeText(this, "تعذر فتح الملفات", Toast.LENGTH_SHORT).show(); }
        });
    }

    private TextView dataButton(String label, int iconRes, boolean primary) {
        TextView b = txt(label, compact ? 13 : 14, "#FFFFFF", true);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        android.graphics.drawable.Drawable d = getResources().getDrawable(iconRes, getTheme()).mutate();
        d.setTint(Color.WHITE);
        int s = dp(18);
        d.setBounds(0, 0, s, s);
        // In RTL the start side is the right: the icon sits right before the word
        b.setCompoundDrawablesRelative(d, null, null, null);
        b.setCompoundDrawablePadding(dp(8));
        b.setPadding(dp(12), 0, dp(12), 0);
        b.setTextDirection(View.TEXT_DIRECTION_RTL);
        b.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        loadMenuFonts();
        b.setTypeface(notoBold);
        b.setBackground(primary ? primaryBtnBg(16) : glassBtnBg(16));
        return b;
    }

    private static int[] dataCounts(org.json.JSONArray list) {
        int[] c = new int[5]; // focus, free, short, long, study minutes
        long secs = 0;
        for (int i = 0; i < list.length(); i++) {
            org.json.JSONObject o = list.optJSONObject(i);
            if (o == null) continue;
            String t = o.optString("type");
            boolean partial = o.optBoolean("partial", false);
            if (t.equals("focus") || t.equals("free")) secs += o.optLong("seconds", 0);
            if (partial) continue;
            if (t.equals("focus")) c[0]++;
            else if (t.equals("free")) c[1]++;
            else if (t.equals("short_break")) c[2]++;
            else if (t.equals("long_break")) c[3]++;
        }
        c[4] = (int) Math.round(secs / 60.0);
        return c;
    }

    private static String arNum(long n) {
        return java.text.NumberFormat.getInstance(new java.util.Locale("ar", "EG")).format(n);
    }

    private void refreshDataSummary() {
        if (dataSummaryText == null) return;
        int[] c = dataCounts(SessionLog.all(this));
        dataSummaryText.setText("السجل المحفوظ: " + arNum(c[0]) + " جلسة مذاكرة • " + arNum(c[1]) + " تركيز حر\n"
                + arNum(c[2]) + " استراحة قصيرة • " + arNum(c[3]) + " استراحة طويلة");
    }

    private static String typeName(String t) {
        switch (t) {
            case "focus": return "جلسة مذاكرة";
            case "free": return "تركيز حر";
            case "short_break": return "استراحة قصيرة";
            default: return "استراحة طويلة";
        }
    }

    /** Same readable file as the website's "تصدير البيانات". */
    private String buildDataFile() throws org.json.JSONException {
        org.json.JSONArray all = SessionLog.all(this);
        java.util.List<org.json.JSONObject> list = new java.util.ArrayList<>();
        for (int i = 0; i < all.length(); i++) { org.json.JSONObject o = all.optJSONObject(i); if (o != null) list.add(o); }
        java.util.Collections.sort(list, (a, b) -> Long.compare(a.optLong("end"), b.optLong("end")));
        java.text.SimpleDateFormat df = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
        java.text.SimpleDateFormat tf = new java.text.SimpleDateFormat("HH:mm", java.util.Locale.US);
        int[] c = dataCounts(all);
        org.json.JSONObject root = new org.json.JSONObject();
        root.put("app", "Focus");
        root.put("format", "focus-sessions");
        root.put("version", 1);
        root.put("exported_from", "app");
        root.put("exported_at", df.format(new java.util.Date()) + " " + tf.format(new java.util.Date()));
        org.json.JSONObject sum = new org.json.JSONObject();
        sum.put("study_sessions", c[0]);
        sum.put("free_focus", c[1]);
        sum.put("short_breaks", c[2]);
        sum.put("long_breaks", c[3]);
        sum.put("study_minutes", c[4]);
        sum.put("total_entries", list.size());
        root.put("summary", sum);
        org.json.JSONArray out = new org.json.JSONArray();
        for (org.json.JSONObject s : list) {
            long end = s.optLong("end");
            long secs = s.optLong("seconds");
            org.json.JSONObject o = new org.json.JSONObject();
            o.put("type", s.optString("type"));
            o.put("name", typeName(s.optString("type")));
            o.put("date", df.format(new java.util.Date(end)));
            o.put("start", tf.format(new java.util.Date(end - secs * 1000)));
            o.put("end", tf.format(new java.util.Date(end)));
            o.put("minutes", Math.round(secs / 60.0));
            o.put("seconds", secs);
            o.put("end_ms", end);
            o.put("id", s.optString("id"));
            o.put("source", "web".equals(s.optString("src")) ? "web" : "app");
            if (s.optBoolean("partial", false)) o.put("partial", true);
            out.put(o);
        }
        root.put("sessions", out);
        return root.toString(2).replace("\\/", "/");
    }

    private void exportDataTo(Uri uri) {
        try (java.io.OutputStream os = getContentResolver().openOutputStream(uri, "wt")) {
            if (os == null) throw new java.io.IOException();
            os.write(buildDataFile().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            Toast.makeText(this, "تم تصدير " + arNum(SessionLog.all(this).length()) + " عنصرًا إلى الملف", Toast.LENGTH_LONG).show();
        } catch (Exception e) {
            Toast.makeText(this, "تعذر حفظ الملف", Toast.LENGTH_SHORT).show();
        }
    }

    private void importDataFrom(Uri uri) {
        String text;
        try (java.io.InputStream is = getContentResolver().openInputStream(uri)) {
            if (is == null) throw new java.io.IOException();
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = is.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > 50 * 1024 * 1024) throw new java.io.IOException("too big");
            }
            text = new String(bo.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (Exception e) {
            Toast.makeText(this, "تعذرت قراءة الملف", Toast.LENGTH_SHORT).show();
            return;
        }
        org.json.JSONArray sessions;
        try {
            org.json.JSONObject root = new org.json.JSONObject(text.trim());
            if (!"Focus".equals(root.optString("app")) || !"focus-sessions".equals(root.optString("format"))
                    || root.optJSONArray("sessions") == null) throw new org.json.JSONException("not focus");
            sessions = root.getJSONArray("sessions");
        } catch (Exception e) {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("ملف غير صالح")
                    .setMessage("هذا الملف ليس ملف بيانات صدّره تطبيق Focus أو موقع Focus.")
                    .setPositiveButton("حسنًا", null)
                    .show();
            return;
        }
        org.json.JSONArray incoming = new org.json.JSONArray();
        try {
            for (int i = 0; i < sessions.length(); i++) {
                org.json.JSONObject s = sessions.optJSONObject(i);
                if (s == null) continue;
                org.json.JSONObject o = new org.json.JSONObject();
                o.put("id", s.optString("id", ""));
                o.put("type", s.optString("type", ""));
                o.put("seconds", s.optLong("seconds", 0));
                o.put("end", s.optLong("end_ms", 0));
                o.put("src", "app".equals(s.optString("source")) ? "app" : "web");
                if (s.optBoolean("partial", false)) o.put("partial", true);
                incoming.put(o);
            }
        } catch (Exception ignored) {}
        org.json.JSONArray added = SessionLog.merge(this, incoming);
        refreshDataSummary();
        int[] a = dataCounts(added);
        int[] t = dataCounts(SessionLog.all(this));
        String msg;
        if (added.length() == 0) {
            msg = "كل الجلسات في هذا الملف موجودة بالفعل في التطبيق.";
        } else {
            msg = "تمت إضافة " + arNum(added.length()) + " عنصرًا جديدًا:\n"
                    + "• جلسات مذاكرة: " + arNum(a[0]) + "\n"
                    + "• تركيز حر: " + arNum(a[1]) + "\n"
                    + "• استراحات قصيرة: " + arNum(a[2]) + "\n"
                    + "• استراحات طويلة: " + arNum(a[3]) + "\n"
                    + "• وقت المذاكرة: " + arNum(a[4]) + " دقيقة";
        }
        msg += "\n\nنظرة عامة على السجل كله:\n"
                + "• جلسات مذاكرة: " + arNum(t[0]) + "\n"
                + "• تركيز حر: " + arNum(t[1]) + "\n"
                + "• استراحات قصيرة: " + arNum(t[2]) + "\n"
                + "• استراحات طويلة: " + arNum(t[3]) + "\n"
                + "• إجمالي وقت المذاكرة: " + arNum(t[4]) + " دقيقة";
        new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                .setTitle("تم استيراد البيانات")
                .setMessage(msg)
                .setPositiveButton("حسنًا", null)
                .show();
    }

    private LinearLayout reminderRow(LinearLayout parent, String label, String hint, TextView valueView) {
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(10), dp(14), dp(10));
        row.setBackground(rounded(Color.argb(85, 81, 70, 216), 16, 1));

        LinearLayout col = vertical();
        TextView l = txt(label, compact ? 13 : 14, "#FFFFFF", true);
        l.setGravity(Gravity.RIGHT);
        col.addView(l, lp(-1, -2));
        TextView h = txt(hint, compact ? 11 : 12, "#C4B8FF", false);
        h.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams hp = lp(-1, -2);
        hp.topMargin = dp(3);
        col.addView(h, hp);
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));

        valueView.setGravity(Gravity.CENTER);
        valueView.setSingleLine(true);
        valueView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        valueView.setMaxWidth(dp(150));
        valueView.setPadding(dp(14), dp(7), dp(14), dp(7));
        valueView.setBackground(rounded(Color.argb(70, 255, 255, 255), 14, 1));
        LinearLayout.LayoutParams vp = new LinearLayout.LayoutParams(-2, -2);
        vp.rightMargin = dp(10);
        row.addView(valueView, vp);

        LinearLayout.LayoutParams rp = lp(-1, -2);
        rp.topMargin = dp(10);
        parent.addView(row, rp);
        return row;
    }

    private String reminderSoundTitle() {
        try {
            String s = prefs.getString("reminder_sound_uri", "");
            if (s == null || s.isEmpty()) return "الافتراضي";
            String saved = prefs.getString("reminder_sound_name", "");
            if (!saved.isEmpty()) return prettyName(saved);
            android.media.Ringtone r = android.media.RingtoneManager.getRingtone(this, Uri.parse(s));
            String t = r != null ? r.getTitle(this) : null;
            return t != null && !t.isEmpty() ? prettyName(t) : "صوت مختار";
        } catch (Exception e) { return "صوت مختار"; }
    }

    /** "متصل" / "متصل · جهاز واحد، 3 علامات تبويب" / "متصل · جهازان": tabs of one device are one device. */
    static String connectedLabel() {
        int tabs = FocusWebServer.getConnectedCount();
        int dev = Math.max(1, FocusWebServer.getDeviceCount());
        if (tabs <= 1) return "متصل";
        String d = dev == 1 ? "جهاز واحد" : dev == 2 ? "جهازان" : dev <= 10 ? dev + " أجهزة" : dev + " جهازًا";
        if (tabs <= dev) return "متصل · " + d;
        String t = tabs == 2 ? "علامتا تبويب" : tabs <= 10 ? tabs + " علامات تبويب" : tabs + " علامة تبويب";
        return "متصل · " + d + "، " + t;
    }

    private void updateSiteConnectionState() {
        if (siteStateText == null) return;
        int n = FocusWebServer.getConnectedCount();
        boolean up = FocusWebServer.isServerUp();
        boolean enabled = FocusWebServer.isEnabled(this);
        if (siteBody != null) siteBody.setVisibility(enabled ? View.VISIBLE : View.GONE);
        int dot;
        if (!enabled) {
            siteStateText.setText("الاتصال بالموقع متوقف");
            dot = Color.parseColor("#9CA3AF");
        } else if (n > 0) {
            siteStateText.setText(connectedLabel());
            dot = Color.parseColor("#4ADE80");
        } else if (up) {
            siteStateText.setText("غير متصل");
            dot = Color.parseColor("#F87171");
        } else if (FocusWebServer.isWifiOff()) {
            siteStateText.setText("الواي فاي مغلق");
            dot = Color.parseColor("#9CA3AF");
        } else {
            siteStateText.setText("الخادم متوقف");
            dot = Color.parseColor("#9CA3AF");
        }
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(dot);
        siteStateDot.setBackground(d);
        if (siteStatePill != null) {
            GradientDrawable pg = new GradientDrawable();
            pg.setCornerRadius(dp(12));
            pg.setColor(Color.argb(30, Color.red(dot), Color.green(dot), Color.blue(dot)));
            pg.setStroke(Math.max(1, dp(1) / 2 + 1), Color.argb(90, Color.red(dot), Color.green(dot), Color.blue(dot)));
            siteStatePill.setBackground(pg);
        }
        String ip = FocusMdnsHelper.getLocalIpAddress();
        if (siteIpText != null) {
            siteIpText.setText(ip != null && !ip.isEmpty()
                    ? "افتحه في متصفح التاب على نفس الشبكة، أو بالعنوان http://" + ip + ":" + FocusWebServer.PORT
                    : "افتحه في متصفح التاب على نفس الشبكة");
        }
    }

    private void copyText(String value) {
        try {
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("Focus", value));
            Toast.makeText(this, "تم نسخ العنوان", Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {}
    }

    @Override protected void onResume() {
        super.onResume();
        siteHandler.removeCallbacks(siteRefresh);
        siteHandler.post(siteRefresh);
        if (PAGE_OVERVIEW.equals(pageKey)) renderOverview();
        if (PAGE_TIMELINE.equals(pageKey)) renderTimeline();
        if (pageKey == null && menuTodayValue != null) refreshMenu();
    }

    @Override protected void onPause() {
        siteHandler.removeCallbacks(siteRefresh);
        stopAlertPreview(); // leaving the page or the app stops any preview
        super.onPause();
    }

    private LinearLayout card(LinearLayout parent) {
        LinearLayout box = vertical();
        box.setPadding(dp(12), dp(8), dp(12), dp(12));
        int nightMode = getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK;
        boolean isDark = nightMode == Configuration.UI_MODE_NIGHT_YES;
        if (isDark) {
            box.setBackground(rounded(Color.argb(56, 255, 255, 255), 20, 1));
        } else {
            box.setBackground(rounded(Color.parseColor("#202542"), 20, 0));
        }
        LinearLayout.LayoutParams p = lp(-1, -2);
        p.topMargin = dp(12);
        parent.addView(box, p);
        return box;
    }

    private void renderModeOptions(LinearLayout container) {
        container.removeAllViews();
        String currentMode = prefs != null ? prefs.getString("timer_mode", "pomodoro") : "pomodoro";
        LinearLayout seg = horizontal();
        seg.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        seg.setPadding(dp(4), dp(4), dp(4), dp(4));
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(white(8));
        sg.setStroke(Math.max(1, dp(1) / 2 + 1), white(20));
        sg.setCornerRadius(dp(16));
        seg.setBackground(sg);

        LinearLayout pomodoroOpt = buildModeOption("بومودورو", R.drawable.ic_pomodoro, "pomodoro", currentMode.equals("pomodoro"), () -> {
            if (prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"))) {
                SessionLog.recordFreeIfAny(this, prefs);
                prefs.edit().putBoolean("running", false).putLong("free_elapsed_ms", 0L).putLong("free_start_at", 0L).apply();
            }
            if (prefs != null) prefs.edit().putString("timer_mode", "pomodoro").apply();
            renderModeOptions(container);
        });
        seg.addView(pomodoroOpt, new LinearLayout.LayoutParams(0, dp(compact ? 44 : 48), 1));

        LinearLayout freeOpt = buildModeOption("التركيز الحر", R.drawable.ic_countup, "free", currentMode.equals("free"), () -> {
            if (prefs != null) prefs.edit().putString("timer_mode", "free").apply();
            renderModeOptions(container);
        });
        seg.addView(freeOpt, new LinearLayout.LayoutParams(0, dp(compact ? 44 : 48), 1));
        container.addView(seg, lp(-1, -2));
    }

    /** One half of the mode switch: filled violet when chosen. */
    private LinearLayout buildModeOption(String title, int iconRes, String modeKey, boolean selected, Runnable onSelect) {
        LinearLayout b = horizontal();
        b.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        b.setGravity(Gravity.CENTER);
        if (selected) {
            GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT, new int[]{c("#6A5CFF"), c("#5B4EE0")});
            g.setCornerRadius(dp(13));
            b.setBackground(g);
        }
        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(selected ? Color.WHITE : white(65), android.graphics.PorterDuff.Mode.SRC_IN);
        LinearLayout.LayoutParams ip = lp(18, 18);
        ip.leftMargin = dp(8);
        b.addView(icon, ip);
        TextView label = mText(title, compact ? 14 : 15, selected ? Color.WHITE : white(70), selected ? notoBold : notoRegular);
        b.addView(label, lp(-2, -2));
        b.setClickable(true);
        b.setOnClickListener(v -> { if (!selected) onSelect.run(); });
        return b;
    }

    private void sectionTitle(LinearLayout parent, String title, int icon) {
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        TextView t = txt(title, compact ? 16 : 18, "#FFFFFF", true);
        t.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        row.addView(t);
        ImageView im = new ImageView(this);
        im.setImageResource(icon);
        im.setColorFilter(c("#A88BFF"));
        LinearLayout.LayoutParams ip = lp(24, 24);
        ip.leftMargin = dp(8);
        row.addView(im, ip);
        LinearLayout.LayoutParams rp = lp(-1, 38);
        rp.bottomMargin = dp(6);
        parent.addView(row, rp);
    }

    /** Glass tile: small icon + name on top, big number with its unit under it (number in the middle of its space). */
    private LinearLayout fieldColumn(String title, String key, int def, int icon, String unitLabel) {
        LinearLayout col = vertical();
        col.setPadding(dp(12), dp(12), dp(12), dp(10));
        col.setBackground(glassTileBg(false));
        LinearLayout titleRow = horizontal();
        titleRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        if (icon != 0) {
            ImageView ic = new ImageView(this);
            ic.setImageResource(icon);
            ic.setColorFilter(c("#A88BFF"));
            LinearLayout.LayoutParams icLp = lp(16, 16);
            icLp.leftMargin = dp(6);
            titleRow.addView(ic, icLp);
        }
        TextView t = mText(title, compact ? 11 : 12, white(72), notoRegular);
        t.setSingleLine(false);
        t.setMaxLines(2);
        t.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        titleRow.addView(t, new LinearLayout.LayoutParams(0, -2, 1));
        col.addView(titleRow, lp(-1, 34));

        int initial = prefs.getInt(key, def);
        EditText e = new EditText(this);
        e.setText(String.valueOf(initial));
        e.setTextSize(compact ? 24 : 27);
        e.setTypeface(faceDigits != null ? faceDigits : Typeface.DEFAULT_BOLD);
        e.setTextColor(Color.WHITE);
        e.setGravity(Gravity.CENTER);
        e.setBackground(null);
        e.setPadding(0, 0, 0, 0);
        e.setIncludeFontPadding(false);
        e.setSingleLine(true);
        e.setMinWidth(dp(34));
        e.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(3)});
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        e.setSelectAllOnFocus(true);

        if (key.equals("study_minutes")) study = e;
        else if (key.equals("short_minutes")) shortBreak = e;
        else if (key.equals("long_minutes")) longBreak = e;
        else cycle = e;

        LinearLayout valueRow = horizontal();
        valueRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        valueRow.setGravity(Gravity.CENTER_VERTICAL | Gravity.RIGHT);
        valueRow.addView(e, new LinearLayout.LayoutParams(-2, dp(compact ? 36 : 40)));
        TextView unitView = mText(unitLabel != null ? unitLabel : "دقائق", compact ? 11 : 12, white(62), notoRegular);
        LinearLayout.LayoutParams up = lp(-2, -2);
        up.rightMargin = dp(8);
        valueRow.addView(unitView, up);
        LinearLayout.LayoutParams vp = lp(-1, -2);
        vp.topMargin = dp(8);
        col.addView(valueRow, vp);
        col.setOnClickListener(v -> {
            e.requestFocus();
            android.view.inputmethod.InputMethodManager im = (android.view.inputmethod.InputMethodManager) getSystemService(INPUT_METHOD_SERVICE);
            if (im != null) im.showSoftInput(e, 0);
        });
        return col;
    }

    private void addSwitch(LinearLayout parent, String label, String key, boolean first) {
        if (!first) {
            LinearLayout.LayoutParams dl = lp(-1, 2);
            dl.topMargin = dp(2);
            dl.bottomMargin = dp(2);
            parent.addView(dottedLine(), dl);
        }
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.setGravity(Gravity.CENTER_VERTICAL);
        Switch sw = focusSwitch(prefs.getBoolean(key, true));
        row.addView(sw);
        View spacer = new View(this);
        row.addView(spacer, new LinearLayout.LayoutParams(0, 0, 1));
        TextView t = mText(label, compact ? 13 : 14, Color.WHITE, notoRegular);
        t.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        row.addView(t);
        sw.setOnCheckedChangeListener((v, checked) -> prefs.edit().putBoolean(key, checked).apply());
        LinearLayout.LayoutParams rp = lp(-1, 52);
        if (first) rp.topMargin = dp(4);
        parent.addView(row, rp);
    }

    private Switch focusSwitch(boolean checked) {
        Switch sw = new Switch(this);
        sw.setChecked(checked);

        // Same switch as the Focus website: 46x26 track, 20px white knob with 3px gap, #5146D8 when on
        int trackW = dp(46);
        int trackH = dp(26);
        int knob = dp(20);
        int gap = dp(3);

        StateListDrawable trackList = new StateListDrawable();

        GradientDrawable trackOn = new GradientDrawable();
        trackOn.setShape(GradientDrawable.RECTANGLE);
        trackOn.setCornerRadius(trackH / 2f);
        trackOn.setColor(Color.parseColor("#5146D8"));
        trackOn.setSize(trackW, trackH);

        GradientDrawable trackOff = new GradientDrawable();
        trackOff.setShape(GradientDrawable.RECTANGLE);
        trackOff.setCornerRadius(trackH / 2f);
        trackOff.setColor(Color.argb(46, 255, 255, 255)); // rgba(255,255,255,0.18)
        trackOff.setSize(trackW, trackH);

        trackList.addState(new int[]{android.R.attr.state_checked}, trackOn);
        trackList.addState(new int[]{}, trackOff);

        GradientDrawable knobShape = new GradientDrawable();
        knobShape.setShape(GradientDrawable.OVAL);
        knobShape.setColor(Color.WHITE);
        knobShape.setSize(knob, knob);
        android.graphics.drawable.InsetDrawable thumb = new android.graphics.drawable.InsetDrawable(knobShape, gap);

        sw.setTrackDrawable(trackList);
        sw.setThumbDrawable(thumb);
        sw.setSwitchMinWidth(trackW);
        sw.setShowText(false);

        if (Build.VERSION.SDK_INT >= 23) {
            sw.setThumbTintList(null);
            sw.setTrackTintList(null);
        }

        return sw;
    }

    private void renderThemes() {
        if (themeGrid == null) return;
        themeGrid.removeAllViews();
        int tileH = compact ? 110 : 124;
        List<FrameLayout> tiles = new ArrayList<>();
        String deviceImage = prefs.getString("device_image_uri", prefs.getString("custom_background_uri", null));
        int total = themeNames.length + (deviceImage != null ? 1 : 0);
        int max = expanded ? total : Math.min(4, total);
        // Only tiles that are actually shown get a thumbnail loaded.
        if (deviceImage != null && tiles.size() < max) {
            tiles.add(deviceImageTile(deviceImage, tileH));
        }
        for (int i = 0; i < themeNames.length && tiles.size() < max; i++) {
            tiles.add(themeTile(i, tileH));
        }
        for (int i = 0; i < max; i += 2) {
            LinearLayout row = horizontal();
            LinearLayout.LayoutParams rp = lp(-1, -2);
            rp.topMargin = dp(i == 0 ? 0 : 10);
            row.addView(tiles.get(i), new LinearLayout.LayoutParams(0, dp(tileH), 1));
            View spacer = new View(this);
            row.addView(spacer, lp(10, tileH));
            if (i + 1 < max) {
                row.addView(tiles.get(i + 1), new LinearLayout.LayoutParams(0, dp(tileH), 1));
            } else {
                View empty = new View(this);
                row.addView(empty, new LinearLayout.LayoutParams(0, dp(tileH), 1));
            }
            themeGrid.addView(row, rp);
        }
    }

    private FrameLayout deviceImageTile(String uriString, int tileH) {
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Glide.with(this).load(Uri.parse(uriString)).apply(thumb()).into(iv);
        boolean isSelected = prefs.getString("custom_background_uri", null) != null;
        FrameLayout tile = glassThemeTile(iv, "صورة الجهاز", isSelected);
        tile.setOnClickListener(v -> {
            prefs.edit().putString("custom_background_uri", uriString).apply();
            renderThemes();
            sendBroadcast(new Intent("com.focus.app.THEME_CHANGED"));
            Toast.makeText(this, "تم تطبيق صورة الجهاز", Toast.LENGTH_SHORT).show();
        });
        return tile;
    }

    /** Theme picture with rounded corners, name at the bottom right, violet ring + check when chosen. */
    private FrameLayout glassThemeTile(ImageView iv, String name, boolean isSelected) {
        FrameLayout tile = new FrameLayout(this);
        tile.setClipToOutline(true);
        tile.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.argb(90, 20, 14, 50));
        bg.setCornerRadius(dp(18));
        tile.setBackground(bg);
        tile.addView(iv, new FrameLayout.LayoutParams(-1, -1));

        View scrim = new View(this);
        scrim.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.TRANSPARENT, Color.argb(190, 20, 14, 50)}));
        tile.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        TextView tv = mText(name, compact ? 12 : 13, Color.WHITE, notoBold);
        tv.setSingleLine(true);
        tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
        FrameLayout.LayoutParams tvLp = new FrameLayout.LayoutParams(-2, -2);
        tvLp.gravity = Gravity.BOTTOM | Gravity.RIGHT;
        tvLp.bottomMargin = dp(10);
        tvLp.rightMargin = dp(12);
        tvLp.leftMargin = dp(8);
        tile.addView(tv, tvLp);

        if (isSelected) {
            View ring = new View(this);
            GradientDrawable stroke = new GradientDrawable();
            stroke.setColor(Color.TRANSPARENT);
            stroke.setCornerRadius(dp(18));
            stroke.setStroke(dp(3), c("#8B7CFF"));
            ring.setBackground(stroke);
            tile.addView(ring, new FrameLayout.LayoutParams(-1, -1));
            ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_check_white);
            check.setPadding(dp(5), dp(5), dp(5), dp(5));
            GradientDrawable cb = new GradientDrawable();
            cb.setShape(GradientDrawable.OVAL);
            cb.setColor(c("#5B4EE0"));
            cb.setStroke(dp(2), Color.WHITE);
            check.setBackground(cb);
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(26), dp(26));
            clp.gravity = Gravity.TOP | Gravity.LEFT;
            clp.topMargin = dp(10);
            clp.leftMargin = dp(10);
            tile.addView(check, clp);
        }
        return tile;
    }

    private FrameLayout themeTile(int index, int tileH) {
        String name = themeNames[index];
        String file = themeFiles[index];
        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        loadImage(file, iv);
        boolean isSelected = prefs.getString("custom_background_uri", null) == null
                && name.equals(prefs.getString("selected_theme", "Morning Sun"));
        FrameLayout tile = glassThemeTile(iv, name, isSelected);
        tile.setOnClickListener(v -> {
            prefs.edit().putString("selected_theme", name).remove("custom_background_uri").apply();
            renderThemes();
            sendBroadcast(new Intent("com.focus.app.THEME_CHANGED"));
            Toast.makeText(this, "تم تطبيق " + name, Toast.LENGTH_SHORT).show();
        });
        return tile;
    }

    private void pickImage() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.setType("image/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try { startActivityForResult(i, 203); }
        catch (Exception e) { Toast.makeText(this, "تعذر فتح الصور", Toast.LENGTH_SHORT).show(); }
    }

    @Override protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (resultCode != RESULT_OK || data == null) return;
        if (requestCode == REQ_EXPORT_DATA) { if (data.getData() != null) exportDataTo(data.getData()); return; }
        if (requestCode == REQ_IMPORT_DATA) { if (data.getData() != null) importDataFrom(data.getData()); return; }
        if (requestCode == REQ_ALERT_FILE) { onSoundFilePicked(data, false); return; }
        if (requestCode == REQ_REMINDER_FILE) { onSoundFilePicked(data, true); return; }
        if (requestCode == REQ_ALERT_DEVICE) {
            Uri picked = data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            if (picked == null) return;
            String name = "نغمة الهاتف";
            try {
                android.media.Ringtone r = android.media.RingtoneManager.getRingtone(this, picked);
                if (r != null) name = r.getTitle(this);
            } catch (Exception ignored) {}
            prefs.edit().putString("alert_device_uri", picked.toString()).putString("alert_device_name", name)
                    .putString("alert_sound_key", "device").putString("alert_sound_name", name).apply();
            refreshAlertUi();
            return;
        }
        if (requestCode == REQ_REMINDER_SOUND) {
            Uri picked = data.getParcelableExtra(android.media.RingtoneManager.EXTRA_RINGTONE_PICKED_URI);
            Uri def = android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM);
            prefs.edit().putString("reminder_sound_uri", picked == null || picked.equals(def) ? "" : picked.toString()).apply();
            if (reminderSoundText != null) reminderSoundText.setText(reminderSoundTitle());
            return;
        }
        if (requestCode == 203) {
            Uri uri = data.getData();
            if (uri == null) return;
            try {
                getContentResolver().takePersistableUriPermission(uri, data.getFlags() & (Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION));
            } catch (Exception ignored) {}
            prefs.edit()
                    .putString("device_image_uri", uri.toString())
                    .putString("custom_background_uri", uri.toString())
                    .apply();
            renderThemes();
            sendBroadcast(new Intent("com.focus.app.THEME_CHANGED"));
            Toast.makeText(this, "تم تطبيق صورة الجهاز", Toast.LENGTH_SHORT).show();
        }
    }

    private void saveSettings() {
        try {
            int a = valid(study), b = valid(shortBreak), d = valid(longBreak), e = valid(cycle);
            int currentPhase = prefs.getInt("phase", 0);
            boolean isRunning = prefs.getBoolean("running", false);
            long now = System.currentTimeMillis();
            long oldTotal = prefs.getLong("session_duration_ms", Math.max(1, prefs.getInt(currentPhase == 0 ? "study_minutes" : currentPhase == 1 ? "short_minutes" : "long_minutes", currentPhase == 0 ? 25 : currentPhase == 1 ? 5 : 15)) * 60000L);
            long oldLeft = isRunning ? Math.max(0, prefs.getLong("end_at", now) - now) : prefs.getLong("remaining_ms", oldTotal);
            long elapsed = Math.max(0, oldTotal - oldLeft);
            long newTotal = (currentPhase == 0 ? a : currentPhase == 1 ? b : d) * 60000L;
            long newLeft = Math.max(0, newTotal - elapsed);
            SharedPreferences.Editor editor = prefs.edit()
                    .putInt("study_minutes", a).putInt("short_minutes", b).putInt("long_minutes", d).putInt("long_after", e)
                    .putLong("session_duration_ms", newTotal).putLong("remaining_ms", newLeft);
            if (isRunning) editor.putLong("end_at", now + newLeft);
            editor.apply();
            if (isRunning) {
                Intent refresh = new Intent(this, TimerService.class);
                refresh.setAction(TimerService.ACTION_REFRESH);
                if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(refresh); else startService(refresh);
            }
            Toast.makeText(this, "تم حفظ الإعدادات وتحديث الفترة الحالية", Toast.LENGTH_SHORT).show();
            finish();
        } catch (Exception ex) {
            Toast.makeText(this, "أدخل أرقامًا صحيحة من 1 إلى 600", Toast.LENGTH_SHORT).show();
        }
    }

    private int valid(EditText e) {
        int v = Integer.parseInt(e.getText().toString().trim());
        if (v < 1 || v > 600) throw new IllegalArgumentException();
        return v;
    }

    private void renderAmbientGrid() {
        if (ambientGrid == null) return;
        ambientGrid.removeAllViews();
        List<String> activeKeys = selectedAmbientKeys(prefs);
        int max = ambientExpanded ? AMBIENT_ITEMS.length : Math.min(6, AMBIENT_ITEMS.length);
        int tileH = dp(compact ? 104 : 112);
        for (int i = 0; i < max; i += 3) {
            LinearLayout row = horizontal();
            row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            LinearLayout.LayoutParams rp = lp(-1, -2);
            rp.topMargin = dp(i == 0 ? 0 : 9);
            for (int j = 0; j < 3; j++) {
                LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, tileH, 1);
                if (j > 0) cp.rightMargin = dp(9);
                if (i + j < max) {
                    AmbientSoundItem it = AMBIENT_ITEMS[i + j];
                    row.addView(createAmbientTile(it, activeKeys.contains(it.key)), cp);
                } else {
                    row.addView(new View(this), cp);
                }
            }
            ambientGrid.addView(row, rp);
        }
    }

    private View createAmbientTile(AmbientSoundItem item, boolean isSelected) {
        LinearLayout tile = vertical();
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(6), dp(10), dp(6), dp(6));
        tile.setBackground(glassTileBg(isSelected));

        ImageView iconView = new ImageView(this);
        iconView.setImageResource(item.iconRes);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iip = lp(34, 34);
        iip.bottomMargin = dp(6);
        tile.addView(iconView, iip);

        TextView nameView = mText(item.name, compact ? 11 : 12, Color.WHITE, notoBold);
        nameView.setGravity(Gravity.CENTER);
        nameView.setSingleLine(false);
        nameView.setMaxLines(2);
        tile.addView(nameView, lp(-1, -2));

        // Level of this sound only (like the website), active while the sound is chosen
        SeekBar vol = new SeekBar(this);
        vol.setMax(100);
        vol.setProgress(isSelected ? Math.round(ambientVol(item.key) * 100) : 100);
        styleThinBar(vol, isSelected ? c("#8B7CFF") : white(22), white(14), 12, isSelected, 20);
        vol.setEnabled(isSelected);
        LinearLayout.LayoutParams vlp = lp(-1, 20);
        vlp.topMargin = dp(4);
        tile.addView(vol, vlp);
        vol.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar sb, int progress, boolean fromUser) {
                if (!fromUser) return;
                float v = Math.max(0f, Math.min(1f, progress / 100f));
                AmbientLoopPlayer mp = previewAmbient.get(item.key);
                if (mp != null) mp.setVolume(v);
                suppressAmbientRender = true;
                prefs.edit().putFloat("ambient_vol_" + item.key, v).apply();
                suppressAmbientRender = false;
            }
            @Override public void onStartTrackingTouch(SeekBar sb) { draggingAmbient = true; }
            @Override public void onStopTrackingTouch(SeekBar sb) { draggingAmbient = false; }
        });

        tile.setOnClickListener(v -> {
            // Tap adds the sound to the mix, tap again removes it (several sounds can play together)
            List<String> keys = selectedAmbientKeys(prefs);
            boolean enabled = prefs.getBoolean("ambient_play_enabled", false);
            boolean timerRunning = prefs.getBoolean("running", false);
            if (keys.contains(item.key)) {
                keys.remove(item.key);
                saveAmbientKeys(keys);
                stopPreview(item.key);
                if (keys.isEmpty()) {
                    prefs.edit().putBoolean("ambient_play_enabled", false).apply();
                    stopAmbient();
                }
                Toast.makeText(this, "تم إلغاء اختيار " + item.name, Toast.LENGTH_SHORT).show();
            } else {
                keys.add(item.key);
                saveAmbientKeys(keys);
                if (enabled && !timerRunning) startPreview(item);
                Toast.makeText(this, "تمت إضافة " + item.name, Toast.LENGTH_SHORT).show();
            }
            updateAmbientPlayButton();
            renderAmbientGrid();
        });
        return tile;
    }

    private LinearLayout horizontal() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.HORIZONTAL);
        return l;
    }

    private LinearLayout vertical() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView txt(String value, int size, String color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(value);
        t.setTextSize(size);
        t.setTextColor(c(color));
        t.setIncludeFontPadding(false);
        if (bold) t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        return t;
    }

    private void refreshAmbientFromPrefs() {
        if (isFinishing()) return;
        if (!prefs.getBoolean("ambient_play_enabled", false)) releaseAllPreviews();
        java.util.List<String> keys = selectedAmbientKeys(prefs);
        for (String k : new ArrayList<>(previewAmbient.keySet())) if (!keys.contains(k)) stopPreview(k);
        for (java.util.Map.Entry<String, AmbientLoopPlayer> e : previewAmbient.entrySet()) {
            float v = prefs.getFloat("ambient_vol_" + e.getKey(), prefs.getFloat("ambient_volume", 0.70f));
            e.getValue().setVolume(v);
        }
        updateAmbientPlayButton();
        if (!draggingAmbient && !suppressAmbientRender) renderAmbientGrid();
    }

    /** Name of the chosen alert sound, from the app list or the phone's own sounds. */
    private String alertDisplayName() {
        String key = prefs.getString("alert_sound_key", "sparkle");
        if ("device".equals(key)) {
            String n = prefs.getString("alert_device_name", "");
            return n.isEmpty() ? "نغمة الهاتف" : n;
        }
        return nameForSoundKey(key);
    }

    /** Glass row: radio on the right, source + sound name, «تغيير» on the left. */
    private AlertChoice buildAlertChoice(LinearLayout parent, String label, int iconRes, int topMargin) {
        AlertChoice ch = new AlertChoice();
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(14), dp(14), dp(14));
        row.setClickable(true);

        View radio = new View(this);
        LinearLayout.LayoutParams rp = lp(20, 20);
        rp.leftMargin = dp(12);
        row.addView(radio, rp);

        LinearLayout texts = vertical();
        TextView l = mText(label, compact ? 13 : 14, Color.WHITE, notoBold);
        l.setGravity(Gravity.RIGHT);
        l.setTextDirection(View.TEXT_DIRECTION_RTL);
        texts.addView(l, lp(-1, -2));
        TextView name = mText("", compact ? 11 : 12, white(62), notoRegular);
        name.setGravity(Gravity.RIGHT);
        name.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams nlp = lp(-1, -2);
        nlp.topMargin = dp(6);
        texts.addView(name, nlp);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

        TextView change = mText("تغيير", 13, Color.WHITE, notoBold);
        change.setGravity(Gravity.CENTER);
        change.setPadding(dp(16), dp(9), dp(16), dp(9));
        GradientDrawable cb = new GradientDrawable();
        cb.setColor(white(12));
        cb.setStroke(Math.max(1, dp(1) / 2 + 1), white(24));
        cb.setCornerRadius(dp(12));
        change.setBackground(cb);
        row.addView(change);

        TextView badge = new TextView(this);   // kept for older code paths, not shown in this design
        badge.setVisibility(View.GONE);

        LinearLayout.LayoutParams rlp = lp(-1, -2);
        rlp.topMargin = dp(topMargin);
        parent.addView(row, rlp);
        ch.row = row; ch.name = name; ch.badge = badge; ch.change = change; ch.radio = radio;
        return ch;
    }

    private void styleAlertChoice(AlertChoice ch, boolean selected) {
        if (ch == null) return;
        GradientDrawable gd = glassTileBg(selected);
        gd.setCornerRadius(dp(18));
        ch.row.setBackground(gd);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        if (selected) { dot.setColor(c("#5B4EE0")); dot.setStroke(dp(5), Color.WHITE); }
        else { dot.setColor(Color.TRANSPARENT); dot.setStroke(dp(2), white(55)); }
        ch.radio.setBackground(dot);
        ch.badge.setVisibility(View.GONE);
    }

    private void refreshAlertUi() {
        if (isFinishing()) return;
        String key = prefs.getString("alert_sound_key", "sparkle");
        boolean device = "device".equals(key);
        String appKey = device ? prefs.getString("alert_app_sound_key", "sparkle") : key;
        if (appKey.isEmpty() || "device".equals(appKey)) appKey = "sparkle";
        if (alertAppChoice != null) alertAppChoice.name.setText(prettyName(nameForSoundKey(appKey)));
        if (alertDeviceChoice != null) {
            String n = prefs.getString("alert_device_name", "");
            alertDeviceChoice.name.setText(n.isEmpty() ? "لم تُختر نغمة بعد" : prettyName(n));
        }
        styleAlertChoice(alertAppChoice, !device);
        styleAlertChoice(alertDeviceChoice, device);
        if (alertTilesRefresh != null) alertTilesRefresh.run();
        if (alertVolumeBarRef != null) alertVolumeBarRef.setProgress(prefs.getInt("alert_volume_percent", 80));
        if (alertVolumeText != null) alertVolumeText.setText(prefs.getInt("alert_volume_percent", 80) + "%");
    }

    private static final int REQ_ALERT_FILE = 208;
    private static final int REQ_REMINDER_FILE = 209;

    private void pickDeviceAlertSound() {
        showRingtonePicker("صوت التنبيه من الهاتف", prefs.getString("alert_device_uri", ""),
                prefs.getString("alert_device_name", ""), REQ_ALERT_FILE, (uri, name) -> saveAlertDevice(uri, name));
    }

    private void saveAlertDevice(Uri uri, String name) {
        name = prettyName(name);
        prefs.edit().putString("alert_device_uri", uri.toString()).putString("alert_device_name", name)
                .putString("alert_sound_key", "device").putString("alert_sound_name", name).apply();
        refreshAlertUi();
    }

    private void saveReminderSound(Uri uri, String name) {
        name = prettyName(name);
        prefs.edit().putString("reminder_sound_uri", uri.toString()).putString("reminder_sound_name", name).apply();
        if (reminderSoundText != null) reminderSoundText.setText(reminderSoundTitle());
    }

    /** "Ring Tone_name" / "ringtoneName" -> "Ring Tone Name": capital first letter, small rest, spaces between words. */
    static String prettyName(String s) {
        if (s == null) return "";
        s = s.trim();
        int dot = s.lastIndexOf('.');
        if (dot > 0 && s.length() - dot <= 5 && s.substring(dot + 1).matches("[A-Za-z0-9]{2,4}")) s = s.substring(0, dot);
        s = s.replaceAll("([a-z])([A-Z])", "$1 $2").replaceAll("[_\\-]+", " ").replaceAll("\\s+", " ").trim();
        StringBuilder out = new StringBuilder();
        for (String w : s.split(" ")) {
            if (w.isEmpty()) continue;
            if (out.length() > 0) out.append(' ');
            int cp = w.codePointAt(0);
            if (Character.isLetter(cp) && Character.isUpperCase(Character.toUpperCase(cp)) && cp < 0x0250) {
                out.append(w.substring(0, 1).toUpperCase(java.util.Locale.US)).append(w.substring(1).toLowerCase(java.util.Locale.US));
            } else out.append(w);
        }
        return out.toString();
    }

    private interface SoundPick { void picked(Uri uri, String name); }

    /**
     * The phone's ringtones (not notification sounds) in a light list in the app's colours.
     * Tapping a tone plays it once as a preview; the last row adds a sound from the phone's storage.
     * The list is built only while it is open and freed when it closes.
     */
    private void showRingtonePicker(String title, String currentUri, String currentName, int fileReq, SoundPick onPick) {
        final List<Uri> uris = new ArrayList<>();
        final List<String> names = new ArrayList<>();
        try {
            android.media.RingtoneManager rm = new android.media.RingtoneManager(this);
            rm.setType(android.media.RingtoneManager.TYPE_RINGTONE);
            android.database.Cursor cur = rm.getCursor();
            while (cur != null && cur.moveToNext()) {
                Uri u = rm.getRingtoneUri(cur.getPosition());
                if (u == null) continue;
                uris.add(u);
                names.add(prettyName(cur.getString(android.media.RingtoneManager.TITLE_COLUMN_INDEX)));
            }
        } catch (Exception ignored) {}
        // A sound added earlier from storage stays at the top of the list
        if (currentUri != null && !currentUri.isEmpty()) {
            boolean found = false;
            for (Uri u : uris) if (u.toString().equals(currentUri)) { found = true; break; }
            if (!found) { uris.add(0, Uri.parse(currentUri)); names.add(0, prettyName(currentName == null || currentName.isEmpty() ? "صوت مختار" : currentName)); }
        }
        final int[] sel = { -1 };
        for (int i = 0; i < uris.size(); i++) if (uris.get(i).toString().equals(currentUri)) sel[0] = i;

        final android.app.Dialog dlg = new android.app.Dialog(this);
        dlg.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout box = vertical();
        box.setPadding(dp(16), dp(16), dp(16), dp(12));
        box.setBackground(rounded(c("#202542"), 22, 0));

        TextView head = txt(title, 17, "#FFFFFF", true);
        head.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        if (faceBold != null) head.setTypeface(faceBold);
        box.addView(head, lp(-1, 34));

        ScrollView sv = new ScrollView(this);
        LinearLayout list = vertical();
        sv.addView(list);
        final List<View> dots = new ArrayList<>();
        final List<LinearLayout> rows = new ArrayList<>();
        Runnable restyle = () -> {
            for (int i = 0; i < rows.size(); i++) {
                boolean on = i == sel[0];
                rows.get(i).setBackground(on ? rounded(Color.argb(135, 81, 70, 216), 14, 0) : null);
                GradientDrawable dot = new GradientDrawable();
                dot.setShape(GradientDrawable.OVAL);
                if (on) { dot.setColor(Color.WHITE); dot.setStroke(dp(5), c("#7432FF")); }
                else { dot.setColor(Color.TRANSPARENT); dot.setStroke(dp(2), Color.argb(150, 255, 255, 255)); }
                dots.get(i).setBackground(dot);
            }
        };
        for (int i = 0; i < uris.size(); i++) {
            final int idx = i;
            LinearLayout r = horizontal();
            r.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setPadding(dp(12), dp(10), dp(12), dp(10));
            View dot = new View(this);
            LinearLayout.LayoutParams dp1 = lp(18, 18);
            dp1.leftMargin = dp(10);
            r.addView(dot, dp1);
            TextView n = txt(names.get(i), 15, "#FFFFFF", false);
            n.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
            n.setSingleLine(true);
            n.setEllipsize(android.text.TextUtils.TruncateAt.END);
            if (faceText != null) n.setTypeface(faceText);
            r.addView(n, new LinearLayout.LayoutParams(0, -2, 1));
            r.setOnClickListener(v -> { sel[0] = idx; restyle.run(); startAlertPreview(uris.get(idx)); });
            LinearLayout.LayoutParams rlp = lp(-1, -2);
            rlp.topMargin = dp(2);
            list.addView(r, rlp);
            rows.add(r); dots.add(dot);
        }
        if (uris.isEmpty()) {
            TextView none = txt("لا توجد نغمات رنين في الهاتف", 14, "#C4B8FF", false);
            none.setGravity(Gravity.CENTER);
            list.addView(none, lp(-1, 48));
        }
        restyle.run();
        int maxH = (int) (getResources().getDisplayMetrics().heightPixels * 0.55f);
        LinearLayout.LayoutParams svp = lp(-1, -2);
        svp.topMargin = dp(6);
        box.addView(sv, svp);
        sv.post(() -> {
            if (sv.getHeight() > maxH) { sv.getLayoutParams().height = maxH; sv.requestLayout(); }
            if (sel[0] >= 0 && sel[0] < rows.size()) sv.scrollTo(0, Math.max(0, rows.get(sel[0]).getTop() - dp(40)));
        });

        // Last row: add from the phone's storage
        LinearLayout add = horizontal();
        add.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        add.setGravity(Gravity.CENTER);
        add.setPadding(dp(12), dp(11), dp(12), dp(11));
        add.setBackground(rounded(Color.argb(70, 255, 255, 255), 14, 1));
        ImageView plus = new ImageView(this);
        plus.setImageResource(R.drawable.ic_plus);
        plus.setColorFilter(Color.WHITE);
        LinearLayout.LayoutParams pp = lp(16, 16);
        pp.leftMargin = dp(8);
        add.addView(plus, pp);
        TextView addT = txt("إضافة من وحدة تخزين الجهاز", 14, "#FFFFFF", true);
        add.addView(addT);
        LinearLayout.LayoutParams ap = lp(-1, -2);
        ap.topMargin = dp(10);
        box.addView(add, ap);
        add.setOnClickListener(v -> {
            dlg.dismiss();
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("audio/*");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION);
            try { startActivityForResult(i, fileReq); }
            catch (Exception e) { Toast.makeText(this, "تعذر فتح وحدة التخزين", Toast.LENGTH_SHORT).show(); }
        });

        LinearLayout btns = horizontal();
        btns.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView ok = txt("تم", 15, "#FFFFFF", true);
        ok.setGravity(Gravity.CENTER);
        ok.setBackground(rounded(c("#6252D0"), 22, 0));
        TextView cancel = txt("إلغاء", 15, "#FFFFFF", true);
        cancel.setGravity(Gravity.CENTER);
        cancel.setBackground(rounded(Color.argb(40, 255, 255, 255), 22, 1));
        LinearLayout.LayoutParams b1 = new LinearLayout.LayoutParams(0, dp(44), 1);
        b1.leftMargin = dp(5);
        LinearLayout.LayoutParams b2 = new LinearLayout.LayoutParams(0, dp(44), 1);
        b2.rightMargin = dp(5);
        btns.addView(ok, b1);
        btns.addView(cancel, b2);
        LinearLayout.LayoutParams bp = lp(-1, -2);
        bp.topMargin = dp(12);
        box.addView(btns, bp);
        ok.setOnClickListener(v -> {
            if (sel[0] >= 0) onPick.picked(uris.get(sel[0]), names.get(sel[0]));
            dlg.dismiss();
        });
        cancel.setOnClickListener(v -> dlg.dismiss());

        dlg.setContentView(box);
        dlg.setOnDismissListener(d -> stopAlertPreview());
        if (dlg.getWindow() != null) {
            dlg.getWindow().setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            dlg.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f), -2);
        }
        dlg.show();
        if (dlg.getWindow() != null)
            dlg.getWindow().setLayout((int) (getResources().getDisplayMetrics().widthPixels * 0.9f), -2);
    }

    /** File picked from storage: keep permission to play it later, name it from the file. */
    private void onSoundFilePicked(Intent data, boolean reminder) {
        Uri uri = data.getData();
        if (uri == null) return;
        try { getContentResolver().takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION); } catch (Exception ignored) {}
        String name = "صوت مختار";
        try (android.database.Cursor q = getContentResolver().query(uri, new String[]{android.provider.OpenableColumns.DISPLAY_NAME}, null, null, null)) {
            if (q != null && q.moveToFirst() && q.getString(0) != null) name = q.getString(0);
        } catch (Exception ignored) {}
        if (reminder) saveReminderSound(uri, name); else saveAlertDevice(uri, name);
    }

    @Override protected void onDestroy() {
        try { prefs.unregisterOnSharedPreferenceChangeListener(syncListener); } catch (Exception ignored) {}
        rmHandler.removeCallbacks(rmTick);
        stopAlertPreview();
        if (previewPlayer != null) {
            try { previewPlayer.stop(); previewPlayer.release(); } catch (Exception ignored) {}
            previewPlayer = null;
        }
        releaseAllPreviews();
        // Leaving settings: thumbnails are released, only the selected theme stays in RAM.
        try { Glide.get(this).clearMemory(); } catch (Exception ignored) {}
        super.onDestroy();
    }

    /* =====================================================================
       Settings list (Inset Grouped, One UI style) and the new pages
       ===================================================================== */

    private Typeface faceText, faceBold, faceDigits;

    private Typeface asset(String name, Typeface fallback) {
        try { return Typeface.createFromAsset(getAssets(), name); } catch (Exception e) { return fallback; }
    }

    /** Same fonts as the website: Tajawal for Arabic text, Archivo for numbers. Loaded only by the pages that use them. */
    private void loadFonts() {
        if (faceText != null) return;
        faceText = asset("Tajawal-Medium.ttf", Typeface.DEFAULT);
        faceBold = asset("Tajawal-Bold.ttf", Typeface.DEFAULT_BOLD);
        faceDigits = asset("Archivo-ExtraBold.ttf", Typeface.DEFAULT_BOLD);
    }

    /** "4H 30M", "4H", "45M", "0M" */
    public static String hm(long seconds) {
        long m = Math.round(Math.max(0, seconds) / 60.0);
        long h = m / 60, r = m % 60;
        if (h > 0 && r > 0) return h + "H " + r + "M";
        if (h > 0) return h + "H";
        return r + "M";
    }

    private void open(String key) {
        Intent i = new Intent(this, SettingsActivity.class);
        i.putExtra(EXTRA_PAGE, key);
        startActivity(i);
    }

    /* ---------- main settings list (design: gradient, hero card, colored icon tiles) ---------- */

    // Noto Sans Arabic (with Latin), cut down to the letters the app uses: about 75KB each, loaded once per app run
    private static Typeface notoRegular, notoBold, notoExtra;

    private void loadMenuFonts() {
        if (notoRegular != null) return;
        notoRegular = asset("NotoSansArabic-Regular.ttf", Typeface.DEFAULT);
        notoBold = asset("NotoSansArabic-Bold.ttf", Typeface.DEFAULT_BOLD);
        notoExtra = asset("NotoSansArabic-ExtraBold.ttf", Typeface.DEFAULT_BOLD);
    }

    private TextView mText(String s, float sp, int color, Typeface face) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(sp);
        t.setTextColor(color);
        t.setTypeface(face);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        return t;
    }

    private static int white(int alphaPercent) { return Color.argb(Math.round(alphaPercent * 2.55f), 255, 255, 255); }

    private GradientDrawable glass(int radiusDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(white(10));
        g.setCornerRadius(dp(radiusDp));
        g.setStroke(Math.max(1, dp(1) / 2 + 1), white(16));
        return g;
    }

    /** Gradient of the settings list: deep navy to violet with a soft glow at the top. Drawn, no image in memory. */
    static android.graphics.drawable.Drawable menuBackdrop(android.content.Context c) {
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#141A3A"), Color.parseColor("#2A2160"), Color.parseColor("#3A2A7A"), Color.parseColor("#1B1D3D")});
        GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setColors(new int[]{Color.argb(56, 124, 108, 255), Color.argb(0, 124, 108, 255)});
        glow.setGradientRadius(c.getResources().getDisplayMetrics().widthPixels * 0.75f);
        glow.setGradientCenter(0.7f, 0.08f);
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{base, glow});
    }

    private TextView menuTodayValue, menuStreak, menuTimerValue, menuThemeSub, menuReminderSub, menuReminderValue,
            menuOverviewSub, menuTimelineSub, menuRestSub, menuSiteSub;

    private void buildMenu(LinearLayout page) {
        loadMenuFonts();
        int side = dp(compact ? 14 : 18);
        page.setPadding(side, dp(14), side, dp(28));

        // Header: back on the right, title and subtitle next to it
        LinearLayout head = horizontal();
        head.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_chevron_left);
        back.setColorFilter(Color.WHITE);
        back.setPadding(dp(12), dp(12), dp(12), dp(12));
        back.setContentDescription("رجوع");
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(white(12)); bb.setCornerRadius(dp(15)); bb.setStroke(Math.max(1, dp(1) / 2 + 1), white(18));
        back.setBackground(bb);
        back.setOnClickListener(v -> onBackPressed());
        head.addView(back, lp(46, 46));
        TextView title = mText("الإعدادات", compact ? 26 : 30, Color.WHITE, notoExtra);
        title.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.rightMargin = dp(14);
        head.addView(title, tl);
        LinearLayout.LayoutParams hl = lp(-1, 46);
        hl.topMargin = dp(4);
        page.addView(head, hl);

        TextView sub = mText("خصّص Focus على طريقتك", 13, white(60), notoRegular);
        sub.setGravity(Gravity.RIGHT);
        sub.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams sl = lp(-1, -2);
        sl.rightMargin = dp(60);
        sl.topMargin = dp(4);
        sl.bottomMargin = dp(18);
        page.addView(sub, sl);

        // Hero: today's focus time and the streak
        LinearLayout hero = horizontal();
        hero.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        hero.setGravity(Gravity.CENTER_VERTICAL);
        hero.setPadding(dp(16), dp(14), dp(16), dp(14));
        hero.setBackground(glass(26));
        hero.setClickable(true);
        hero.setOnClickListener(v -> open(PAGE_OVERVIEW));
        hero.addView(tile(R.drawable.ic_zap, "#5B4FE0", 48, 16, 26), lp(48, 48));
        LinearLayout ht = vertical();
        ht.setGravity(Gravity.RIGHT);
        TextView small = mText("وقت التركيز (اليوم)", 13, white(65), notoRegular);
        small.setTextDirection(View.TEXT_DIRECTION_RTL);
        ht.addView(small);
        menuTodayValue = mText("0M", compact ? 24 : 26, Color.WHITE, notoExtra);
        menuTodayValue.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout.LayoutParams vl = lp(-2, -2);
        vl.topMargin = dp(6);
        ht.addView(menuTodayValue, vl);
        LinearLayout.LayoutParams htl = new LinearLayout.LayoutParams(0, -2, 1);
        htl.rightMargin = dp(14);
        hero.addView(ht, htl);
        menuStreak = mText("", 13, Color.WHITE, notoBold);
        menuStreak.setTextDirection(View.TEXT_DIRECTION_RTL);
        menuStreak.setPadding(dp(12), dp(7), dp(12), dp(7));
        menuStreak.setBackground(rounded(c("#5B4FE0"), 14, 0));
        menuStreak.setVisibility(View.GONE);
        hero.addView(menuStreak, lp(-2, -2));
        LinearLayout.LayoutParams hrl = lp(-1, -2);
        hrl.bottomMargin = dp(16);
        page.addView(hero, hrl);

        sectionLabel(page, "الجلسات");
        LinearLayout g1 = menuGroup(page);
        menuTimerValue = menuRow(g1, "المؤقت", "المدد، التنبيه، الأجواء", R.drawable.ic_timer_settings, "#5B4FE0", PAGE_TIMER, true)[1];
        TextView[] th = menuRow(g1, "السمات", "", R.drawable.ic_palette, "#C04A8E", PAGE_THEMES, false);
        menuThemeSub = th[0];
        TextView[] rm = menuRow(g1, "التذكير", "", R.drawable.ic_alarm, "#E0703A", PAGE_REMINDER, false);
        menuReminderSub = rm[0]; menuReminderValue = rm[1];

        sectionLabel(page, "الإحصائيات");
        LinearLayout g2 = menuGroup(page);
        menuOverviewSub = menuRow(g2, "نظرة عامة", "", R.drawable.ic_overview, "#2E8FD6", PAGE_OVERVIEW, true)[0];
        menuTimelineSub = menuRow(g2, "الخط الزمني", "", R.drawable.ic_timeline, "#1FA487", PAGE_TIMELINE, false)[0];
        menuRestSub = menuRow(g2, "الراحة", "", R.drawable.ic_rest_day, "#7A5CD6", PAGE_REST, false)[0];

        sectionLabel(page, "البيانات والاتصال");
        LinearLayout g3 = menuGroup(page);
        menuRow(g3, "تصدير البيانات", "تصدير واستيراد الجلسات", R.drawable.ic_database_import_export, "#64748B", PAGE_DATA, true);
        menuSiteSub = menuRow(g3, "الاتصال بالموقع", "", R.drawable.ic_wifi, "#2E9B57", PAGE_CONNECTION, false)[0];

        refreshMenu();
    }

    /** Colored square with a white icon. */
    private View tile(int icon, String color, int sizeDp, int radiusDp, int iconDp) {
        FrameLayout f = new FrameLayout(this);
        f.setBackground(rounded(c(color), radiusDp, 0));
        ImageView ic = new ImageView(this);
        ic.setImageResource(icon);
        ic.setColorFilter(Color.WHITE, android.graphics.PorterDuff.Mode.SRC_IN);
        FrameLayout.LayoutParams p = new FrameLayout.LayoutParams(dp(iconDp), dp(iconDp));
        p.gravity = Gravity.CENTER;
        f.addView(ic, p);
        return f;
    }

    private void sectionLabel(LinearLayout page, String s) {
        TextView t = mText(s, 12, white(55), notoBold);
        t.setGravity(Gravity.RIGHT);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams p = lp(-1, -2);
        p.rightMargin = dp(16);
        p.bottomMargin = dp(7);
        page.addView(t, p);
    }

    private LinearLayout menuGroup(LinearLayout page) {
        LinearLayout g = vertical();
        g.setPadding(0, dp(4), 0, dp(4));
        g.setBackground(glass(26));
        g.setClipToOutline(true);
        g.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        LinearLayout.LayoutParams p = lp(-1, -2);
        p.bottomMargin = dp(16);
        page.addView(g, p);
        return g;
    }

    /** Row: icon tile, title, subtitle, value, chevron. Returns {subtitle, value}. */
    private TextView[] menuRow(LinearLayout group, String title, String subText, int icon, String color, String key, boolean first) {
        if (!first) {
            LinearLayout.LayoutParams dl = lp(-1, 2);
            dl.leftMargin = dp(18);
            dl.rightMargin = dp(70);
            group.addView(dottedLine(), dl);
        }
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(16), dp(compact ? 10 : 12), dp(16), dp(compact ? 10 : 12));
        row.setClickable(true);
        row.setFocusable(true);
        android.util.TypedValue tv = new android.util.TypedValue();
        if (getTheme().resolveAttribute(android.R.attr.selectableItemBackground, tv, true)) row.setBackgroundResource(tv.resourceId);

        row.addView(tile(icon, color, 40, 13, 22), lp(40, 40));

        LinearLayout texts = vertical();
        texts.setGravity(Gravity.RIGHT);
        TextView t = mText(title, compact ? 15 : 16, Color.WHITE, notoBold);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        texts.addView(t);
        TextView sub = mText(subText, 12, white(58), notoRegular);
        sub.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams sp = lp(-2, -2);
        sp.topMargin = dp(4);
        texts.addView(sub, sp);
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(0, -2, 1);
        tp.rightMargin = dp(12);
        tp.leftMargin = dp(8);
        row.addView(texts, tp);

        TextView val = mText("", 13, white(60), notoRegular);
        val.setTextDirection(View.TEXT_DIRECTION_LTR);
        val.setVisibility(View.GONE);
        LinearLayout.LayoutParams vp = lp(-2, -2);
        vp.leftMargin = dp(6);
        row.addView(val, vp);

        ImageView ch = new ImageView(this);
        ch.setImageResource(R.drawable.ic_chevron_left);   // points left in this list: opens the page
        ch.setRotation(180);
        ch.setColorFilter(white(50));
        row.addView(ch, lp(16, 16));

        row.setOnClickListener(v -> open(key));
        group.addView(row, lp(-1, -2));
        return new TextView[]{sub, val};
    }

    private static void setOrHide(TextView t, String s) {
        if (t == null) return;
        t.setText(s == null ? "" : s);
        t.setVisibility(s == null || s.isEmpty() ? View.GONE : View.VISIBLE);
    }

    /** Values on the list: quick ones now, the session numbers from a background read so the screen opens at once. */
    private void refreshMenu() {
        if (menuTodayValue == null) return;
        boolean free = "free".equals(prefs.getString("timer_mode", "pomodoro"));
        setOrHide(menuTimerValue, free ? "حر" : prefs.getInt("study_minutes", 25) + " / " + prefs.getInt("short_minutes", 5) + " / " + prefs.getInt("long_minutes", 15));

        String theme = prefs.getString("custom_background_uri", null) != null ? "صورة من الجهاز" : prefs.getString("selected_theme", "Morning Sun");
        setOrHide(menuThemeSub, theme);

        boolean rOn = prefs.getBoolean("reminder_enabled", false);
        setOrHide(menuReminderSub, rOn ? "كل يوم" : "متوقف");
        if (rOn) {
            java.util.Calendar cal = java.util.Calendar.getInstance();
            cal.set(java.util.Calendar.HOUR_OF_DAY, prefs.getInt("reminder_hour", 20));
            cal.set(java.util.Calendar.MINUTE, prefs.getInt("reminder_minute", 0));
            setOrHide(menuReminderValue, new java.text.SimpleDateFormat("h:mm a", java.util.Locale.US).format(cal.getTime()));
        } else setOrHide(menuReminderValue, null);

        // Timeline progress
        long st = parseDay(rmStart()).getTimeInMillis(), en = parseDay(rmEnd()).getTimeInMillis();
        long now = System.currentTimeMillis();
        String tl;
        if (en <= st) tl = "حدّد بداية ونهاية الخطة";
        else if (now < st) tl = "لم تبدأ بعد";
        else if (now >= en) tl = "انتهت الخطة";
        else tl = "مضى " + Math.round((now - st) * 100.0 / (en - st)) + "% من الخطة";
        setOrHide(menuTimelineSub, tl);

        // Rest days
        String rest;
        List<Integer> days = RestDays.days(this);
        if (!RestDays.isEnabled(this) || days.isEmpty()) rest = "متوقفة";
        else if (days.size() >= 7) rest = "كل الأيام";
        else {
            StringBuilder sb = new StringBuilder();
            for (int d : RestDays.ORDER) if (days.contains(d)) {
                if (sb.length() > 0) sb.append("، ");
                sb.append(RestDays.NAMES[java.util.Arrays.asList(6, 0, 1, 2, 3, 4, 5).indexOf(d)]);
            }
            rest = sb.toString();
        }
        setOrHide(menuRestSub, rest);

        refreshMenuSite();

        final android.content.Context app = getApplicationContext();
        new Thread(() -> {
            final long[] r = menuStats(app);
            runOnUiThread(() -> {
                if (isFinishing() || menuTodayValue == null) return;
                menuTodayValue.setText(hm(r[0]));
                setOrHide(menuOverviewSub, "هذا الأسبوع " + hm(r[1]));
                int n = (int) r[2];
                if (n <= 0) menuStreak.setVisibility(View.GONE);
                else {
                    String d = n == 1 ? "يوم واحد" : n == 2 ? "يومان" : n <= 10 ? n + " أيام" : n + " يومًا";
                    menuStreak.setText(d + " 🔥");
                    menuStreak.setVisibility(View.VISIBLE);
                }
            });
        }, "focus-menu-stats").start();
    }

    private void refreshMenuSite() {
        if (menuSiteSub == null) return;
        String s;
        if (!FocusWebServer.isEnabled(this)) s = "متوقف";
        else if (FocusWebServer.getConnectedCount() > 0) s = "● " + connectedLabel();
        else if (FocusWebServer.isServerUp()) s = "Focus.Local · بانتظار الموقع";
        else s = "متوقف · يحتاج Wi‑Fi أو نقطة اتصال";
        menuSiteSub.setText(s);
        menuSiteSub.setVisibility(View.VISIBLE);
        if (s.startsWith("●")) {
            android.text.SpannableString sp = new android.text.SpannableString(s);
            sp.setSpan(new android.text.style.ForegroundColorSpan(c("#4ADE80")), 0, 1, 0);
            menuSiteSub.setText(sp);
        }
    }

    /** {today seconds, this week seconds, streak days}. Rest days without sessions don't break the streak. */
    private static long[] menuStats(android.content.Context c) {
        long now = System.currentTimeMillis();
        long today = dayStart(now), tomorrow = addDays(today, 1), ws = weekStart(now), we = addDays(ws, 7);
        long todaySecs = 0, weekSecs = 0;
        java.util.HashSet<Long> studied = new java.util.HashSet<>();
        org.json.JSONArray all = SessionLog.all(c);
        for (int i = 0; i < all.length(); i++) {
            org.json.JSONObject o = all.optJSONObject(i);
            if (o == null) continue;
            String t = o.optString("type");
            if (!t.equals("focus") && !t.equals("free")) continue;
            long end = o.optLong("end"), secs = o.optLong("seconds");
            if (end <= 0 || secs <= 0) continue;
            if (end >= today && end < tomorrow) todaySecs += secs;
            if (end >= ws && end < we) weekSecs += secs;
            studied.add(dayStart(end));
        }
        int streak = 0;
        long day = studied.contains(today) ? today : addDays(today, -1);
        for (int guard = 0; guard < 3660; guard++) {
            if (studied.contains(day)) streak++;
            else if (!RestDays.isRestDay(c, day)) break;
            day = addDays(day, -1);
        }
        return new long[]{todaySecs, weekSecs, streak};
    }

    /** "........" between two items, like the One UI 8 settings list. */
    private View dottedLine() {
        return new View(this) {
            final android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
            { pt.setColor(white(22)); }
            @Override protected void onDraw(android.graphics.Canvas cv) {
                float r = getHeight() / 2f, step = r * 4f, y = getHeight() / 2f;
                for (float x = getWidth() - r; x >= r; x -= step) cv.drawCircle(x, y, r, pt);
            }
        };
    }

    /* ---------- leaving the timer page without saving ---------- */

    private boolean hasUnsavedDurations() {
        if (study == null) return false;
        return changed(study, "study_minutes", 25) || changed(shortBreak, "short_minutes", 5)
                || changed(longBreak, "long_minutes", 15) || changed(cycle, "long_after", 4);
    }

    private boolean changed(EditText e, String key, int def) {
        try { return Integer.parseInt(e.getText().toString().trim()) != prefs.getInt(key, def); }
        catch (Exception ex) { return true; }
    }

    @Override public void onBackPressed() {
        if (PAGE_TIMER.equals(pageKey) && hasUnsavedDurations()) {
            new android.app.AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("تجاهل التغييرات؟")
                    .setMessage("لم تحفظ التغييرات التي أجريتها على مدد الجلسات.")
                    .setPositiveButton("حفظ", (d, w) -> saveSettings())
                    .setNegativeButton("تجاهل", (d, w) -> finish())
                    .setNeutralButton("إلغاء", null)
                    .show();
            return;
        }
        super.onBackPressed();
    }

    /* ---------- نظرة عامة ---------- */

    private TextView ovTodayValue, ovTodayDelta, ovWeekValue, ovWeekRange;
    private FocusBarChart ovChart;
    private static final String[] WEEK_SHORT = {"سبت", "أحد", "اثنين", "ثلاثاء", "أربعاء", "خميس", "جمعة"};

    private static long dayStart(long ms) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(ms);
        c.set(java.util.Calendar.HOUR_OF_DAY, 0); c.set(java.util.Calendar.MINUTE, 0);
        c.set(java.util.Calendar.SECOND, 0); c.set(java.util.Calendar.MILLISECOND, 0);
        return c.getTimeInMillis();
    }

    private static long addDays(long ms, int n) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(ms);
        c.add(java.util.Calendar.DAY_OF_YEAR, n);
        return c.getTimeInMillis();
    }

    /** Saturday 00:00 of this week (weeks run Saturday → Friday, like the weekly report). */
    private static long weekStart(long ms) {
        long d = dayStart(ms);
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.setTimeInMillis(d);
        int js = c.get(java.util.Calendar.DAY_OF_WEEK) - 1;
        return addDays(d, -((js + 1) % 7));
    }

    private LinearLayout ovBox(LinearLayout parent, String title, int[] colors, boolean first) {
        LinearLayout box = vertical();
        box.setPadding(dp(16), dp(16), dp(16), dp(16));
        GradientDrawable g = first
                ? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{Color.argb(80, 128, 104, 240), Color.argb(56, 140, 110, 230), Color.argb(40, 128, 104, 240)})
                : new GradientDrawable();
        if (!first) g.setColor(white(8));
        g.setCornerRadius(dp(20));
        g.setStroke(Math.max(1, dp(1) / 2 + 1), white(16));
        box.setBackground(g);
        TextView t = glassSub(title, compact ? 11 : 12, 70);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        box.addView(t, lp(-1, -2));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -1, 1);
        if (!first) p.rightMargin = dp(10);
        parent.addView(box, p);
        return box;
    }

    private void buildOverviewPage(LinearLayout page) {
        glassPagePadding(page);
        LinearLayout boxes = horizontal();
        boxes.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        boxes.setBaselineAligned(false);
        LinearLayout.LayoutParams bp = lp(-1, -2);
        bp.topMargin = dp(18);
        page.addView(boxes, bp);

        LinearLayout today = ovBox(boxes, "وقت التركيز (اليوم)", null, true);
        ovTodayValue = mText("0M", compact ? 25 : 28, Color.WHITE, faceDigits);
        ovTodayValue.setSingleLine(true);
        ovTodayValue.setGravity(Gravity.RIGHT);
        ovTodayValue.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout.LayoutParams vp = lp(-1, -2);
        vp.topMargin = dp(12);
        today.addView(ovTodayValue, vp);
        ovTodayDelta = glassSub("", compact ? 11 : 11.5f, 62);
        LinearLayout.LayoutParams dlp = lp(-1, -2);
        dlp.topMargin = dp(8);
        today.addView(ovTodayDelta, dlp);

        LinearLayout week = ovBox(boxes, "وقت التركيز (هذا الأسبوع)", null, false);
        ovWeekValue = mText("0M", compact ? 25 : 28, Color.WHITE, faceDigits);
        ovWeekValue.setSingleLine(true);
        ovWeekValue.setGravity(Gravity.RIGHT);
        ovWeekValue.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout.LayoutParams wp = lp(-1, -2);
        wp.topMargin = dp(12);
        week.addView(ovWeekValue, wp);
        ovWeekRange = glassSub("", compact ? 11 : 11.5f, 60);
        LinearLayout.LayoutParams wrp = lp(-1, -2);
        wrp.topMargin = dp(8);
        week.addView(ovWeekRange, wrp);

        LinearLayout chartCard = timerCard(page);
        timerTitle(chartCard, "اتجاه التركيز هذا الأسبوع", R.drawable.ic_overview, "#2E8FD6");
        ovChart = new FocusBarChart(this);
        ovChart.setFonts(notoRegular, faceDigits);
        LinearLayout.LayoutParams chp = lp(-1, compact ? 220 : 240);
        chp.topMargin = dp(14);
        chartCard.addView(ovChart, chp);
        addDots(chartCard, 10);
        TextView hint = glassSub("اضغط على أي عمود لترى وقت مذاكرتك في ذلك اليوم.", compact ? 11 : 12, 60);
        LinearLayout.LayoutParams hp = lp(-1, -2);
        hp.topMargin = dp(12);
        chartCard.addView(hint, hp);

        renderOverview();
    }

    private void renderOverview() {
        if (ovChart == null) return;
        long now = System.currentTimeMillis();
        long today = dayStart(now), tomorrow = addDays(today, 1), yesterday = addDays(today, -1);
        long ws = weekStart(now);
        long[] dayStarts = new long[8];
        for (int i = 0; i <= 7; i++) dayStarts[i] = addDays(ws, i);
        float[] week = new float[7];
        long todaySecs = 0, yestSecs = 0, weekSecs = 0;
        org.json.JSONArray all = SessionLog.all(this);
        for (int i = 0; i < all.length(); i++) {
            org.json.JSONObject o = all.optJSONObject(i);
            if (o == null) continue;
            String t = o.optString("type");
            if (!t.equals("focus") && !t.equals("free")) continue;
            long end = o.optLong("end"), secs = o.optLong("seconds");
            if (end <= 0 || secs <= 0) continue;
            if (end >= today && end < tomorrow) todaySecs += secs;
            else if (end >= yesterday && end < today) yestSecs += secs;
            if (end >= dayStarts[0] && end < dayStarts[7]) {
                for (int d = 0; d < 7; d++) if (end >= dayStarts[d] && end < dayStarts[d + 1]) { week[d] += secs; break; }
                weekSecs += secs;
            }
        }
        ovTodayValue.setText(hm(todaySecs));
        ovWeekValue.setText(hm(weekSecs));

        String delta;
        if (yestSecs <= 0 && RestDays.isRestDay(this, yesterday)) delta = "أمس كان يوم راحة";
        else {
            long diff = Math.round(todaySecs / 60.0) - Math.round(yestSecs / 60.0);
            if (diff > 0) delta = "أكثر من الأمس بـ " + hm(diff * 60);
            else if (diff < 0) delta = "أقل من الأمس بـ " + hm(-diff * 60);
            else delta = "مثل الأمس";
        }
        ovTodayDelta.setText(delta);
        ovTodayDelta.setTextColor(delta.startsWith("أكثر") ? c("#86EFAC") : white(62));

        java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("d MMMM", new java.util.Locale("ar", "EG"));
        ovWeekRange.setText(f.format(new java.util.Date(dayStarts[0])) + " – " + f.format(new java.util.Date(addDays(ws, 6))));

        boolean[] rest = new boolean[7], future = new boolean[7];
        int todayIdx = -1;
        for (int d = 0; d < 7; d++) {
            rest[d] = RestDays.isRestDay(this, dayStarts[d]);
            future[d] = dayStarts[d] >= tomorrow;
            if (dayStarts[d] == today) todayIdx = d;
        }
        ovChart.setData(week, WEEK_SHORT, rest, future, todayIdx);
    }

    /* ---------- الخط الزمني (same page as the website) ---------- */

    private static final String[] AR_MONTHS = {"يناير", "فبراير", "مارس", "أبريل", "مايو", "يونيو", "يوليو", "أغسطس", "سبتمبر", "أكتوبر", "نوفمبر", "ديسمبر"};
    private TextView rmName, rmStatus, rmPercent, rmStartLabel, rmEndLabel, rmElapsed, rmRemaining, rmTotal, rmStartInput, rmEndInput;
    private TimelineTrackView rmTrack;
    private final java.util.List<TextView> rmUnitButtons = new ArrayList<>();
    private final android.os.Handler rmHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable rmTick = new Runnable() {
        @Override public void run() { renderTimeline(); rmHandler.postDelayed(this, 60000); }
    };

    private String rmDefault(String which) {
        int y = java.util.Calendar.getInstance().get(java.util.Calendar.YEAR);
        return "start".equals(which) ? y + "-01-01" : y + "-12-31";
    }

    private String rmStart() { return prefs.getString("roadmap_start", rmDefault("start")); }
    private String rmEnd() { return prefs.getString("roadmap_end", rmDefault("end")); }
    private String rmUnit() { return prefs.getString("roadmap_unit", "months"); }

    private static java.util.Calendar parseDay(String s) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        try {
            String[] p = s.split("-");
            c.set(Integer.parseInt(p[0]), Integer.parseInt(p[1]) - 1, Integer.parseInt(p[2]), 0, 0, 0);
        } catch (Exception e) {
            c.set(java.util.Calendar.HOUR_OF_DAY, 0); c.set(java.util.Calendar.MINUTE, 0); c.set(java.util.Calendar.SECOND, 0);
        }
        c.set(java.util.Calendar.MILLISECOND, 0);
        return c;
    }

    private static java.util.Calendar ymd(int y, int m, int d) {
        java.util.Calendar c = java.util.Calendar.getInstance();
        c.clear();
        c.set(y, 0, 1, 0, 0, 0);
        c.add(java.util.Calendar.MONTH, m);
        c.add(java.util.Calendar.DAY_OF_MONTH, d - 1);
        return c;
    }

    /** Fractional months between two moments (same as the website). */
    private static double monthsBetween(java.util.Calendar a, long b) {
        java.util.Calendar bc = java.util.Calendar.getInstance();
        bc.setTimeInMillis(b);
        int m = (bc.get(java.util.Calendar.YEAR) - a.get(java.util.Calendar.YEAR)) * 12 + (bc.get(java.util.Calendar.MONTH) - a.get(java.util.Calendar.MONTH));
        java.util.Calendar anchor = ymd(a.get(java.util.Calendar.YEAR), a.get(java.util.Calendar.MONTH) + m, a.get(java.util.Calendar.DAY_OF_MONTH));
        if (anchor.getTimeInMillis() > b) { m -= 1; anchor = ymd(a.get(java.util.Calendar.YEAR), a.get(java.util.Calendar.MONTH) + m, a.get(java.util.Calendar.DAY_OF_MONTH)); }
        java.util.Calendar next = ymd(a.get(java.util.Calendar.YEAR), a.get(java.util.Calendar.MONTH) + m + 1, a.get(java.util.Calendar.DAY_OF_MONTH));
        return m + (b - anchor.getTimeInMillis()) / (double) (next.getTimeInMillis() - anchor.getTimeInMillis());
    }

    private static String fmtNum(double n) {
        double r = Math.round(n * 10) / 10.0;
        if (r == Math.rint(r)) return String.format(java.util.Locale.US, "%,d", (long) r);
        return String.format(java.util.Locale.US, "%,.1f", r);
    }

    private static String amount(long a, long b, String unit) {
        if (b <= a) return "days".equals(unit) ? "0 يوم" : "months".equals(unit) ? "0 شهر" : "0 سنة";
        if ("days".equals(unit)) {
            long d = Math.round((b - a) / 86400000.0);
            return d + " " + (d == 1 ? "يوم" : d == 2 ? "يومين" : (d >= 3 && d <= 10 ? "أيام" : "يوم"));
        }
        java.util.Calendar ac = java.util.Calendar.getInstance();
        ac.setTimeInMillis(a);
        double m = monthsBetween(ac, b);
        if ("months".equals(unit)) return fmtNum(m) + " شهر";
        return fmtNum(m / 12) + " سنة";
    }

    private static String fmtDate(java.util.Calendar d) {
        return d.get(java.util.Calendar.DAY_OF_MONTH) + " " + AR_MONTHS[d.get(java.util.Calendar.MONTH)] + " " + d.get(java.util.Calendar.YEAR);
    }

    private java.util.List<TimelineTrackView.Tick> rmTicks(java.util.Calendar start, long end, String unit, int maxTicks, long now) {
        java.util.List<long[]> pts = new ArrayList<>();
        java.util.List<String> labels = new ArrayList<>();
        long s0 = start.getTimeInMillis();
        double span = end - s0;
        int sy = start.get(java.util.Calendar.YEAR), sm = start.get(java.util.Calendar.MONTH), sd = start.get(java.util.Calendar.DAY_OF_MONTH);
        if ("days".equals(unit)) {
            int days = (int) Math.round(span / 86400000.0);
            int step = Math.max(1, (int) Math.ceil(days / (double) maxTicks));
            for (int i = 0; i <= days; i += step) {
                java.util.Calendar d = ymd(sy, sm, sd + i);
                pts.add(new long[]{d.getTimeInMillis()});
                labels.add(d.get(java.util.Calendar.DAY_OF_MONTH) + " " + AR_MONTHS[d.get(java.util.Calendar.MONTH)].substring(0, 3));
            }
        } else if ("months".equals(unit)) {
            int total = (int) Math.ceil(monthsBetween(start, end));
            int step = Math.max(1, (int) Math.ceil(total / (double) maxTicks));
            for (int i = 1; i <= total; i++) {
                java.util.Calendar d = ymd(sy, sm + i, 1);
                if (d.getTimeInMillis() >= end) break;
                if (i % step == 0) {
                    pts.add(new long[]{d.getTimeInMillis()});
                    labels.add(d.get(java.util.Calendar.MONTH) == 0 ? String.valueOf(d.get(java.util.Calendar.YEAR)) : AR_MONTHS[d.get(java.util.Calendar.MONTH)]);
                }
            }
        } else {
            java.util.Calendar ec = java.util.Calendar.getInstance();
            ec.setTimeInMillis(end);
            int ys = ec.get(java.util.Calendar.YEAR) - sy;
            int step = Math.max(1, (int) Math.ceil(ys / (double) maxTicks));
            for (int y = sy + 1; y <= ec.get(java.util.Calendar.YEAR); y += step) {
                long t = ymd(y, 0, 1).getTimeInMillis();
                if (t > s0 && t < end) { pts.add(new long[]{t}); labels.add(String.valueOf(y)); }
            }
            if (pts.isEmpty()) {
                long mid = s0 + (long) (span / 2);
                java.util.Calendar mc = java.util.Calendar.getInstance();
                mc.setTimeInMillis(mid);
                pts.add(new long[]{mid});
                labels.add(AR_MONTHS[mc.get(java.util.Calendar.MONTH)]);
            }
        }
        java.util.List<TimelineTrackView.Tick> out = new ArrayList<>();
        for (int i = 0; i < pts.size(); i++) {
            float p = (float) ((pts.get(i)[0] - s0) / span);
            if (p > 0.02f && p < 0.98f) out.add(new TimelineTrackView.Tick(p, labels.get(i), pts.get(i)[0] <= now));
        }
        return out;
    }

    /** Timeline page gradient: violet at the top fading to deep navy, soft glow in the middle. Drawn, no image. */
    static android.graphics.drawable.Drawable timelineBackdrop(android.content.Context c) {
        GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.parseColor("#36286B"), Color.parseColor("#442F81"), Color.parseColor("#3C2B77"), Color.parseColor("#292055"), Color.parseColor("#1B1839")});
        GradientDrawable glow = new GradientDrawable();
        glow.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glow.setColors(new int[]{Color.argb(70, 132, 96, 230), Color.argb(0, 132, 96, 230)});
        glow.setGradientRadius(c.getResources().getDisplayMetrics().widthPixels * 0.85f);
        glow.setGradientCenter(0.5f, 0.32f);
        return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{base, glow});
    }

    /** Header of the glass pages: back button on the right, big title next to it. */
    private void glassHeader(LinearLayout page) {
        loadMenuFonts();
        LinearLayout head = horizontal();
        head.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_chevrons_back);
        back.setColorFilter(Color.WHITE);
        back.setPadding(dp(11), dp(11), dp(11), dp(11));
        back.setContentDescription("رجوع");
        GradientDrawable bb = new GradientDrawable();
        bb.setColor(white(12)); bb.setCornerRadius(dp(13)); bb.setStroke(Math.max(1, dp(1) / 2 + 1), white(18));
        back.setBackground(bb);
        back.setOnClickListener(v -> onBackPressed());
        head.addView(back, lp(42, 42));
        TextView title = mText(pageTitle(), compact ? 25 : 28, Color.WHITE, notoExtra);
        title.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.rightMargin = dp(14);
        head.addView(title, tl);
        if (PAGE_TIMER.equals(pageKey)) {
            TextView save = mText("حفظ", 16, Color.WHITE, notoBold);
            save.setGravity(Gravity.CENTER);
            GradientDrawable sg = new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{c("#6F61FF"), c("#5B4EE0")});
            sg.setCornerRadius(dp(14));
            save.setBackground(sg);
            save.setOnClickListener(v -> saveSettings());
            head.addView(save, lp(compact ? 70 : 78, 48));
        }
        LinearLayout.LayoutParams hl = lp(-1, 48);
        hl.topMargin = dp(8);
        page.addView(head, hl);
    }

    /** Glass card; the hero one carries a violet tint. */
    private GradientDrawable webCard(boolean hero) {
        GradientDrawable g = hero
                ? new GradientDrawable(GradientDrawable.Orientation.TL_BR, new int[]{Color.argb(78, 128, 104, 240), Color.argb(56, 140, 110, 230), Color.argb(40, 128, 104, 240)})
                : new GradientDrawable();
        if (!hero) g.setColor(white(8));
        g.setCornerRadius(dp(24));
        g.setStroke(Math.max(1, dp(1) / 2 + 1), white(16));
        return g;
    }

    private TextView rmChip(LinearLayout row, String label, boolean first) {
        LinearLayout chip = vertical();
        chip.setPadding(dp(12), dp(10), dp(12), dp(10));
        GradientDrawable g = new GradientDrawable();
        if (first) { g.setColor(Color.argb(120, 88, 72, 216)); g.setStroke(Math.max(1, dp(1) / 2 + 1), Color.argb(150, 139, 124, 255)); }
        else { g.setColor(white(9)); g.setStroke(Math.max(1, dp(1) / 2 + 1), white(18)); }
        g.setCornerRadius(dp(16));
        chip.setBackground(g);
        TextView v = mText("0", compact ? 15 : 16, Color.WHITE, notoBold);
        v.setGravity(Gravity.RIGHT);
        v.setTextDirection(View.TEXT_DIRECTION_RTL);
        chip.addView(v, lp(-1, -2));
        TextView l = mText(label, compact ? 11 : 12, white(62), notoRegular);
        l.setGravity(Gravity.RIGHT);
        l.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams llp = lp(-1, -2);
        llp.topMargin = dp(5);
        chip.addView(l, llp);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        if (!first) p.rightMargin = dp(8);
        row.addView(chip, p);
        return v;
    }

    private LinearLayout rmRow(LinearLayout parent, String label, String sub) {
        if (parent.getChildCount() > 1) {   // dotted line between the rows (not under the card title)
            LinearLayout.LayoutParams dl = lp(-1, 2);
            dl.topMargin = dp(12);
            parent.addView(dottedLine(), dl);
        }
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout col = vertical();
        TextView t = mText(label, compact ? 14 : 15, Color.WHITE, notoBold);
        t.setGravity(Gravity.RIGHT);
        t.setTextDirection(View.TEXT_DIRECTION_RTL);
        col.addView(t, lp(-1, -2));
        if (sub != null) {
            TextView s = mText(sub, compact ? 10 : 11, white(60), notoRegular);
            s.setSingleLine(false);
            s.setGravity(Gravity.RIGHT);
            s.setTextDirection(View.TEXT_DIRECTION_RTL);
            LinearLayout.LayoutParams sp = lp(-1, -2);
            sp.topMargin = dp(5);
            col.addView(s, sp);
        }
        row.addView(col, new LinearLayout.LayoutParams(0, -2, 1));
        LinearLayout.LayoutParams rp = lp(-1, -2);
        rp.topMargin = dp(12);
        parent.addView(row, rp);
        return row;
    }

    private GradientDrawable inputBg() {
        GradientDrawable g = new GradientDrawable();
        g.setColor(white(11));
        g.setStroke(Math.max(1, dp(1) / 2 + 1), white(20));
        g.setCornerRadius(dp(13));
        return g;
    }

    private void buildTimelinePage(LinearLayout page) {
        loadFonts();
        loadMenuFonts();
        int side = dp(compact ? 14 : 17);
        page.setPadding(side, dp(14), side, dp(28));
        TextView sub = mText("ضع بداية هدفك ونهايته، وانظر كم قطعت من الطريق.", compact ? 12 : 13, white(62), notoRegular);
        sub.setSingleLine(false);
        sub.setGravity(Gravity.RIGHT);
        sub.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams sp = lp(-1, -2);
        sp.topMargin = dp(12);
        page.addView(sub, sp);

        // The line itself
        LinearLayout view = vertical();
        view.setPadding(dp(16), dp(18), dp(16), dp(18));
        view.setBackground(webCard(true));
        LinearLayout.LayoutParams vp = lp(-1, -2);
        vp.topMargin = dp(18);
        page.addView(view, vp);

        LinearLayout head = horizontal();
        head.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        LinearLayout names = vertical();
        rmName = mText("", compact ? 19 : 21, Color.WHITE, notoExtra);
        rmName.setGravity(Gravity.RIGHT);
        rmName.setTextDirection(View.TEXT_DIRECTION_RTL);
        names.addView(rmName, lp(-1, -2));
        rmStatus = mText("", compact ? 12 : 13, white(68), notoRegular);
        rmStatus.setGravity(Gravity.RIGHT);
        rmStatus.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams stp = lp(-1, -2);
        stp.topMargin = dp(8);
        names.addView(rmStatus, stp);
        head.addView(names, new LinearLayout.LayoutParams(0, -2, 1));
        rmPercent = txt("0%", compact ? 26 : 29, "#FFFFFF", false);
        rmPercent.setTypeface(faceDigits);
        rmPercent.setIncludeFontPadding(false);
        rmPercent.setTextDirection(View.TEXT_DIRECTION_LTR);
        head.addView(rmPercent, new LinearLayout.LayoutParams(-2, -2));
        view.addView(head, lp(-1, -2));

        rmTrack = new TimelineTrackView(this);
        rmTrack.setFont(notoBold, notoRegular);
        LinearLayout.LayoutParams tp = lp(-1, -2);
        tp.topMargin = dp(8);
        view.addView(rmTrack, tp);

        LinearLayout ends = horizontal();
        ends.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rmStartLabel = mText("", compact ? 11 : 12, white(88), notoBold);
        rmStartLabel.setTextDirection(View.TEXT_DIRECTION_RTL);
        ends.addView(rmStartLabel, new LinearLayout.LayoutParams(0, -2, 1));
        rmEndLabel = mText("", compact ? 11 : 12, white(88), notoBold);
        rmEndLabel.setTextDirection(View.TEXT_DIRECTION_RTL);
        rmEndLabel.setGravity(Gravity.LEFT);
        ends.addView(rmEndLabel, new LinearLayout.LayoutParams(-2, -2));
        view.addView(ends, lp(-1, -2));

        LinearLayout chips = horizontal();
        chips.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        rmElapsed = rmChip(chips, "مضى", true);
        rmRemaining = rmChip(chips, "متبقي", false);
        rmTotal = rmChip(chips, "المدة كلها", false);
        LinearLayout.LayoutParams cp = lp(-1, -2);
        cp.topMargin = dp(22);
        view.addView(chips, cp);

        // إعداد الخط الزمني
        LinearLayout set = vertical();
        set.setPadding(dp(16), dp(14), dp(16), dp(16));
        set.setBackground(webCard(false));
        LinearLayout.LayoutParams setp = lp(-1, -2);
        setp.topMargin = dp(14);
        page.addView(set, setp);
        LinearLayout st = horizontal();
        st.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        st.setGravity(Gravity.CENTER_VERTICAL);
        st.addView(tile(R.drawable.ic_timeline, "#1FA487", 30, 9, 18), lp(30, 30));
        TextView stt = mText("إعداد الخط الزمني", compact ? 16 : 17, Color.WHITE, notoBold);
        stt.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        stt.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams sttl = new LinearLayout.LayoutParams(0, -2, 1);
        sttl.rightMargin = dp(10);
        st.addView(stt, sttl);
        set.addView(st, lp(-1, -2));

        LinearLayout nameRow = rmRow(set, "الاسم", null);
        EditText name = new EditText(this);
        name.setSingleLine(true);
        name.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        name.setHint("مثلًا: العام الدراسي");
        name.setHintTextColor(white(40));
        name.setTextColor(Color.WHITE);
        name.setTextSize(compact ? 13 : 14);
        name.setTypeface(notoRegular);
        name.setGravity(Gravity.CENTER);
        name.setPadding(dp(12), 0, dp(12), 0);
        name.setBackground(inputBg());
        name.setText(prefs.getString("roadmap_name", "العام الدراسي"));
        nameRow.addView(name, new LinearLayout.LayoutParams(dp(compact ? 160 : 180), dp(38)));
        name.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int a, int b, int c2) {}
            @Override public void onTextChanged(CharSequence s, int a, int b, int c2) {}
            @Override public void afterTextChanged(Editable s) {
                prefs.edit().putString("roadmap_name", s.toString().trim()).apply();
                renderTimeline();
            }
        });

        rmStartInput = rmDateRow(set, "البداية", true);
        rmEndInput = rmDateRow(set, "النهاية", false);

        LinearLayout unitRow = rmRow(set, "عرض بـ", "وحدة التقسيم والعد على الخط الزمني.");
        LinearLayout seg = horizontal();
        seg.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        seg.setPadding(dp(3), dp(3), dp(3), dp(3));
        GradientDrawable sg = new GradientDrawable();
        sg.setColor(white(8));
        sg.setStroke(Math.max(1, dp(1) / 2 + 1), white(20));
        sg.setCornerRadius(dp(13));
        seg.setBackground(sg);
        String[][] units = {{"days", "أيام"}, {"months", "شهور"}, {"years", "سنين"}};
        rmUnitButtons.clear();
        for (String[] u : units) {
            TextView b = mText(u[1], compact ? 13 : 14, Color.WHITE, notoRegular);
            b.setGravity(Gravity.CENTER);
            b.setPadding(dp(compact ? 11 : 13), dp(6), dp(compact ? 11 : 13), dp(6));
            b.setTag(u[0]);
            b.setOnClickListener(v -> { prefs.edit().putString("roadmap_unit", (String) v.getTag()).apply(); renderTimeline(); });
            seg.addView(b, new LinearLayout.LayoutParams(-2, -2));
            rmUnitButtons.add(b);
        }
        LinearLayout.LayoutParams segl = new LinearLayout.LayoutParams(-2, -2);
        segl.rightMargin = dp(10);
        unitRow.addView(seg, segl);

        renderTimeline();
        rmHandler.removeCallbacks(rmTick);
        rmHandler.postDelayed(rmTick, 60000);
    }

    private TextView rmDateRow(LinearLayout parent, String label, boolean isStart) {
        LinearLayout row = rmRow(parent, label, null);
        TextView v = mText("", compact ? 13 : 14, Color.WHITE, notoRegular);
        v.setGravity(Gravity.CENTER);
        v.setTextDirection(View.TEXT_DIRECTION_RTL);
        v.setBackground(inputBg());
        row.addView(v, new LinearLayout.LayoutParams(dp(compact ? 160 : 180), dp(38)));
        v.setOnClickListener(x -> {
            java.util.Calendar cur = parseDay(isStart ? rmStart() : rmEnd());
            android.app.DatePickerDialog d = new android.app.DatePickerDialog(this, android.R.style.Theme_Material_Dialog,
                    (dp0, y, m, day) -> {
                        String val = y + "-" + (m + 1 < 10 ? "0" : "") + (m + 1) + "-" + (day < 10 ? "0" : "") + day;
                        String s = isStart ? val : rmStart(), e = isStart ? rmEnd() : val;
                        if (parseDay(e).getTimeInMillis() <= parseDay(s).getTimeInMillis()) {
                            Toast.makeText(this, "يجب أن تكون النهاية بعد البداية", Toast.LENGTH_SHORT).show();
                            return;
                        }
                        prefs.edit().putString("roadmap_start", s).putString("roadmap_end", e).apply();
                        renderTimeline();
                    }, cur.get(java.util.Calendar.YEAR), cur.get(java.util.Calendar.MONTH), cur.get(java.util.Calendar.DAY_OF_MONTH));
            d.show();
        });
        return v;
    }

    private void renderTimeline() {
        if (rmTrack == null || isFinishing()) return;
        java.util.Calendar start = parseDay(rmStart());
        java.util.Calendar endDay = parseDay(rmEnd());
        long s0 = start.getTimeInMillis();
        long end = endDay.getTimeInMillis() + 86400000L - 1;   // the end day counts in full
        if (end <= s0) end = s0 + 86400000L;
        long now = System.currentTimeMillis();
        String unit = rmUnit();
        double span = end - s0;
        float p = (float) Math.min(1, Math.max(0, (now - s0) / span));
        double pct = p * 100;

        String nm = prefs.getString("roadmap_name", "العام الدراسي");
        rmName.setText(nm == null || nm.isEmpty() ? "الخط الزمني" : nm);
        double shown = Math.floor(pct * 10) / 10;
        rmPercent.setText((shown == Math.rint(shown) ? String.valueOf((long) shown) : String.valueOf(shown)) + "%");

        String status, label;
        if (now < s0) { status = "يبدأ بعد " + amount(now, s0, unit); label = "لم يبدأ بعد"; }
        else if (now > end) { status = "انتهى الخط الزمني 🎉"; label = "انتهى"; }
        else {
            java.util.Calendar n = java.util.Calendar.getInstance();
            status = "اليوم " + fmtDate(n); label = "أنت هنا";
        }
        rmStatus.setText(status);
        rmStartLabel.setText(fmtDate(start));
        rmEndLabel.setText(fmtDate(endDay));
        long clamped = now < s0 ? s0 : (now > end ? end : now);
        rmElapsed.setText(amount(s0, clamped, unit));
        rmRemaining.setText(amount(clamped, end, unit));
        rmTotal.setText(amount(s0, end, unit));
        if (rmStartInput != null) rmStartInput.setText(fmtDate(start));
        if (rmEndInput != null) rmEndInput.setText(fmtDate(endDay));

        for (TextView b : rmUnitButtons) {
            boolean on = unit.equals(b.getTag());
            if (on) { GradientDrawable g = new GradientDrawable(); g.setColor(c("#5B4EE0")); g.setCornerRadius(dp(10)); b.setBackground(g); }
            else b.setBackground(null);
            b.setTypeface(on ? notoBold : notoRegular);
            b.setTextColor(on ? Color.WHITE : white(62));
        }

        int wDp = Math.round(getResources().getDisplayMetrics().widthPixels / getResources().getDisplayMetrics().density) - 80;
        int maxTicks = Math.max(3, Math.min(12, wDp / 62));
        rmTrack.setState(p, label, rmTicks(start, end, unit, maxTicks, now));
    }

    /* ---------- أيام الراحة ---------- */

    private final java.util.List<TextView> restCircles = new ArrayList<>();
    private Switch restSwitch;
    private LinearLayout restDaysRow;
    private TextView restSummary;

    private void buildRestPage(LinearLayout page) {
        glassPagePadding(page);
        LinearLayout box = timerCard(page);
        LinearLayout head = timerTitle(box, "أيام الراحة", R.drawable.ic_rest_day, "#7A5CD6");
        restSwitch = focusSwitch(RestDays.isEnabled(this));
        head.addView(restSwitch);

        TextView sub = glassSub("اختر أيام إجازتك من المذاكرة. لن يصلك فيها تذكير المذاكرة، ولن تظهر في الإحصائيات إلا إذا كان فيها جلسة.", compact ? 12 : 13, 62);
        sub.setLineSpacing(dp(5), 1f);
        LinearLayout.LayoutParams sbp = lp(-1, -2);
        sbp.topMargin = dp(12);
        box.addView(sub, sbp);

        restDaysRow = horizontal();
        restDaysRow.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        restDaysRow.setGravity(Gravity.CENTER);
        restCircles.clear();
        int size = compact ? 38 : 42;
        for (int i = 0; i < 7; i++) {
            final int js = RestDays.ORDER[i];
            final String name = RestDays.NAMES[i];
            TextView cDay = mText(RestDays.LETTERS[i], compact ? 15 : 16, Color.WHITE, notoBold);
            cDay.setGravity(Gravity.CENTER);
            cDay.setIncludeFontPadding(false);
            cDay.setContentDescription(name);
            cDay.setTag(js);
            cDay.setOnClickListener(v -> {
                java.util.List<Integer> days = RestDays.days(this);
                if (days.contains(js)) days.remove(Integer.valueOf(js)); else days.add(js);
                saveRest(RestDays.isEnabled(this), days);
            });
            cDay.setOnLongClickListener(v -> {
                boolean on = RestDays.days(this).contains(js);
                Toast.makeText(this, name + (on ? " — يوم راحة" : ""), Toast.LENGTH_SHORT).show();
                return true;
            });
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(0, dp(size), 1);
            FrameLayout cell = new FrameLayout(this);
            cell.addView(cDay, new FrameLayout.LayoutParams(dp(size), dp(size), Gravity.CENTER));
            restDaysRow.addView(cell, cp);
            restCircles.add(cDay);
        }
        LinearLayout.LayoutParams rp = lp(-1, -2);
        rp.topMargin = dp(18);
        box.addView(restDaysRow, rp);

        addDots(box, 20);
        restSummary = mText("", compact ? 12 : 13, Color.WHITE, notoBold);
        restSummary.setGravity(Gravity.RIGHT);
        restSummary.setTextDirection(View.TEXT_DIRECTION_RTL);
        LinearLayout.LayoutParams sp = lp(-1, -2);
        sp.topMargin = dp(14);
        box.addView(restSummary, sp);

        TextView hint = glassSub("اضغط مطولًا على أي حرف لترى اسم اليوم كاملًا.", compact ? 11 : 11.5f, 55);
        LinearLayout.LayoutParams hlp = lp(-1, -2);
        hlp.topMargin = dp(8);
        box.addView(hint, hlp);

        restSwitch.setOnCheckedChangeListener((v, checked) -> saveRest(checked, RestDays.days(this)));
        refreshRestUi();
    }

    private void saveRest(boolean enabled, java.util.List<Integer> days) {
        // Keep the Saturday → Friday order
        java.util.List<Integer> ordered = new ArrayList<>();
        for (int d : RestDays.ORDER) if (days.contains(d)) ordered.add(d);
        prefs.edit().putBoolean("rest_enabled", enabled)
                .putString("rest_days", RestDays.join(ordered))
                .putLong("rest_changed_at", System.currentTimeMillis()).apply();
        ReminderScheduler.schedule(this);
        refreshRestUi();
    }

    private void refreshRestUi() {
        if (isFinishing()) return;
        refreshReminderRestNote();
        if (PAGE_OVERVIEW.equals(pageKey)) renderOverview();
        if (restDaysRow == null) return;
        boolean on = RestDays.isEnabled(this);
        java.util.List<Integer> days = RestDays.days(this);
        if (restSwitch != null && restSwitch.isChecked() != on) {
            restSwitch.setOnCheckedChangeListener(null);
            restSwitch.setChecked(on);
            restSwitch.setOnCheckedChangeListener((v, checked) -> saveRest(checked, RestDays.days(this)));
        }
        restDaysRow.setAlpha(on ? 1f : 0.5f);
        for (TextView cDay : restCircles) {
            boolean sel = days.contains((Integer) cDay.getTag());
            GradientDrawable g = new GradientDrawable();
            g.setShape(GradientDrawable.OVAL);
            if (sel) { g.setColors(new int[]{c("#6A5CFF"), c("#5B4EE0")}); g.setOrientation(GradientDrawable.Orientation.TL_BR); g.setStroke(dp(2), Color.WHITE); }
            else { g.setColor(white(8)); g.setStroke(Math.max(1, dp(1) / 2 + 1), white(20)); }
            cDay.setBackground(g);
            cDay.setTextColor(Color.WHITE);
        }
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < 7; i++) if (days.contains(RestDays.ORDER[i])) { if (names.length() > 0) names.append("، "); names.append(RestDays.NAMES[i]); }
        if (restSummary != null) {
            if (names.length() == 0) restSummary.setText("لم تختر أي يوم بعد");
            else restSummary.setText((on ? "أيام الراحة: " : "أيام الراحة (متوقفة): ") + names);
        }
    }

    private void refreshReminderRestNote() {
        if (reminderRestNote == null) return;
        java.util.List<Integer> days = RestDays.days(this);
        if (!RestDays.isEnabled(this) || days.isEmpty()) { reminderRestNote.setVisibility(View.GONE); return; }
        StringBuilder names = new StringBuilder();
        for (int i = 0; i < 7; i++) if (days.contains(RestDays.ORDER[i])) { if (names.length() > 0) names.append("، "); names.append(RestDays.NAMES[i]); }
        reminderRestNote.setText("لن يعمل في أيام الراحة: " + names);
        reminderRestNote.setVisibility(View.VISIBLE);
    }
}
