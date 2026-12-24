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
        if (previewPlayer != null) {
            try { previewPlayer.stop(); } catch (Exception ignored) {}
            try { previewPlayer.release(); } catch (Exception ignored) {}
            previewPlayer = null;
        }
        AlertSound.restore(this);
    }

    /** Preview at the app slider's level (same as the real alert), at most 8 seconds. */
    private void startAlertPreview(Uri uri) {
        stopAlertPreview();
        previewPlayer = AlertSound.create(this, uri, prefs.getFloat("alert_volume", 0.8f));
        if (previewPlayer == null) { AlertSound.restore(this); return; }
        previewPlayer.setOnCompletionListener(mp -> stopAlertPreview());
        previewPlayer.start();
        previewHandler.postDelayed(previewStopper, 8000);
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

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(bgColor);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout page = vertical();
        page.setPadding(dp(compact ? 12 : 18), dp(10), dp(compact ? 12 : 18), dp(24));
        scroll.addView(page);
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));

        FrameLayout header = new FrameLayout(this);
        header.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);

        TextView title = txt("الإعدادات", compact ? 22 : 26, isDark ? "#FFFFFF" : "#1B1E38", true);
        title.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams titleLp = new FrameLayout.LayoutParams(-2, -2);
        titleLp.gravity = Gravity.CENTER;
        header.addView(title, titleLp);

        TextView save = txt("حفظ", 16, "#FFFFFF", true);
        save.setGravity(Gravity.CENTER);
        save.setBackground(rounded(c("#5146D8"), 17, 0));
        FrameLayout.LayoutParams saveLp = new FrameLayout.LayoutParams(dp(64), dp(46));
        saveLp.gravity = Gravity.LEFT | Gravity.CENTER_VERTICAL;
        header.addView(save, saveLp);

        ImageView back = new ImageView(this);
        back.setImageResource(R.drawable.ic_chevron_left);
        back.setPadding(dp(10), dp(10), dp(10), dp(10));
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

        page.addView(header, new LinearLayout.LayoutParams(-1, dp(46)));
        save.setOnClickListener(v -> saveSettings());
        back.setOnClickListener(v -> finish());

        // 1. مدة الجلسات
        LinearLayout durations = card(page);
        sectionTitle(durations, "مدة الجلسات", R.drawable.ic_clock);
        LinearLayout r1 = horizontal();
        r1.addView(fieldColumn("مدة المذاكرة", "study_minutes", 25, R.drawable.ic_book_open, "دقائق"), new LinearLayout.LayoutParams(0, -2, 1));
        r1.addView(fieldColumn("مدة الاستراحة القصيرة", "short_minutes", 5, R.drawable.ic_coffee, "دقائق"), new LinearLayout.LayoutParams(0, -2, 1));
        durations.addView(r1);
        LinearLayout r2 = horizontal();
        LinearLayout.LayoutParams r2Lp = lp(-1, -2);
        r2Lp.topMargin = dp(8);
        r2.addView(fieldColumn("عدد جلسات المذاكرة\nقبل الاستراحة الطويلة", "long_after", 4, R.drawable.ic_sessions_cycle, "جلسات"), new LinearLayout.LayoutParams(0, -2, 1));
        r2.addView(fieldColumn("مدة الاستراحة الطويلة", "long_minutes", 15, R.drawable.ic_bed, "دقائق"), new LinearLayout.LayoutParams(0, -2, 1));
        durations.addView(r2, r2Lp);

        // 1.5 وضع المؤقت
        LinearLayout timerModeCard = card(page);
        sectionTitle(timerModeCard, "وضع المؤقت", R.drawable.ic_timer_settings);
        LinearLayout modeOptionsContainer = vertical();
        LinearLayout.LayoutParams mop = lp(-1, -2);
        mop.topMargin = dp(4);
        timerModeCard.addView(modeOptionsContainer, mop);
        renderModeOptions(modeOptionsContainer);

        // 2. الانتقال التلقائي
        LinearLayout auto = card(page);
        sectionTitle(auto, "الانتقال التلقائي", R.drawable.ic_zap);
        addSwitch(auto, "من المذاكرة إلى الاستراحة القصيرة", "auto_short");
        addSwitch(auto, "من الاستراحة القصيرة إلى المذاكرة", "auto_study");
        addSwitch(auto, "من الاستراحة الطويلة إلى المذاكرة", "auto_long");

        // 2.5 بطاقة أجواء (قبل بطاقة صوت التنبيه)
        LinearLayout ambientCard = card(page);

        LinearLayout ambHeader = horizontal();
        ambHeader.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        ambHeader.setGravity(Gravity.CENTER_VERTICAL);

        // Play / pause + reset: purple circles on the left, exactly like the website
        ambientControls = horizontal();
        ambientControls.setGravity(Gravity.CENTER_VERTICAL);
        ambientPlayButton = new FrameLayout(this);
        ambientPlayButton.setContentDescription("تشغيل الأصوات المحيطة");
        ambientPlayButton.setFocusable(true);
        ambientPlayButton.setClickable(true);
        ambientPlayButton.setBackground(rounded(c("#7432FF"), 50, 0));
        ambientPlayIcon = new ImageView(this);
        ambientPlayIcon.setImageResource(R.drawable.ic_play);
        ambientPlayIcon.setColorFilter(Color.WHITE);
        ambientPlayIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ambientPlayButton.addView(ambientPlayIcon, new FrameLayout.LayoutParams(dp(12), dp(12), Gravity.CENTER));
        ambientControls.addView(ambientPlayButton, lp(24, 24));

        FrameLayout resetButton = new FrameLayout(this);
        resetButton.setContentDescription("إلغاء اختيار كل الأصوات");
        resetButton.setFocusable(true);
        resetButton.setClickable(true);
        resetButton.setBackground(rounded(c("#7432FF"), 50, 0));
        ImageView resetIcon = new ImageView(this);
        resetIcon.setImageResource(R.drawable.ic_reset);
        resetIcon.setColorFilter(Color.WHITE);
        resetIcon.setScaleType(ImageView.ScaleType.FIT_CENTER);
        resetButton.addView(resetIcon, new FrameLayout.LayoutParams(dp(15), dp(15), Gravity.CENTER));
        LinearLayout.LayoutParams rbp = lp(24, 24);
        rbp.leftMargin = dp(6);
        ambientControls.addView(resetButton, rbp);
        resetButton.setOnClickListener(v -> resetAmbient());
        ambHeader.addView(ambientControls, lp(-2, 24));

        View ambSpacer = new View(this);
        ambHeader.addView(ambSpacer, new LinearLayout.LayoutParams(0, 0, 1));

        TextView ambTitle = txt("أجواء", compact ? 16 : 18, "#FFFFFF", true);
        ambTitle.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        ambHeader.addView(ambTitle);

        ImageView ambIcon = new ImageView(this);
        ambIcon.setImageResource(R.drawable.ic_music);
        LinearLayout.LayoutParams aip = lp(24, 24);
        aip.leftMargin = dp(8);
        ambHeader.addView(ambIcon, aip);

        ambientCard.addView(ambHeader, lp(-1, 38));
        ambientPlayButton.setOnClickListener(v -> toggleAmbientPlayback());
        updateAmbientPlayButton();

        ambientGrid = vertical();
        LinearLayout.LayoutParams agp = lp(-1, -2);
        agp.topMargin = dp(8);
        ambientCard.addView(ambientGrid, agp);

        moreAmbient = txt("عرض المزيد", 16, "#FFFFFF", true);
        moreAmbient.setGravity(Gravity.CENTER);
        moreAmbient.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_chevron_down, 0, 0, 0);
        moreAmbient.setCompoundDrawablePadding(dp(8));
        moreAmbient.setBackground(rounded(c("#6252D0"), 26, 0));
        LinearLayout.LayoutParams amp = lp(-1, 46);
        amp.topMargin = dp(10);
        ambientCard.addView(moreAmbient, amp);

        moreAmbient.setOnClickListener(v -> {
            ambientExpanded = !ambientExpanded;
            renderAmbientGrid();
            moreAmbient.setText(ambientExpanded ? "عرض أقل" : "عرض المزيد");
        });

        ambientPlayButton.setOnClickListener(v -> toggleAmbientPlayback());
        updateAmbientPlayButton();
        renderAmbientGrid();

        // 3. صوت التنبيه ومستوى التنبيه (مماثل لـ Flocus تماماً وقبل السمة)
        LinearLayout alertCard = card(page);
        sectionTitle(alertCard, "صوت التنبيه", R.drawable.ic_bell_ring);


        String currentSoundKey = prefs.getString("alert_sound_key", "sparkle");
        String currentSoundName = nameForSoundKey(currentSoundKey);
        int currentSoundIcon = iconResForSoundKey(currentSoundKey);

        // صفان بنفس الشكل: أصوات التطبيق / أصوات الهاتف، والمحدد عليه علامة «محدد»
        alertAppChoice = buildAlertChoice(alertCard, "من أصوات التطبيق", R.drawable.ic_music, 10);
        alertDeviceChoice = buildAlertChoice(alertCard, "من أصوات الهاتف", R.drawable.ic_bell, 8);
        TextView changeBtn = alertAppChoice.change;
        alertAppChoice.row.setOnClickListener(v -> {
            String k = prefs.getString("alert_app_sound_key", "sparkle");
            if ("device".equals(k) || k.isEmpty()) k = "sparkle";
            prefs.edit().putString("alert_sound_key", k).putString("alert_sound_name", nameForSoundKey(k)).apply();
            refreshAlertUi();
            playAlertPreview(rawResForSoundKey(k));
        });
        alertDeviceChoice.change.setOnClickListener(v -> pickDeviceAlertSound());
        alertDeviceChoice.row.setOnClickListener(v -> {
            String u = prefs.getString("alert_device_uri", "");
            if (u.isEmpty()) { pickDeviceAlertSound(); return; }
            String n = prefs.getString("alert_device_name", "نغمة الهاتف");
            prefs.edit().putString("alert_sound_key", "device").putString("alert_sound_name", n).apply();
            refreshAlertUi();
            playDevicePreview();
        });

        // شبكة الأصوات المنسدلة (Expandable Grid)
        LinearLayout soundGrid = vertical();
        soundGrid.setVisibility(View.GONE);
        LinearLayout.LayoutParams sgp = lp(-1, -2);
        sgp.topMargin = dp(12);
        alertCard.addView(soundGrid, sgp);

        List<LinearLayout> soundTiles = new ArrayList<>();
        Runnable refreshSoundTiles = () -> {
            String activeKey = prefs.getString("alert_sound_key", "sparkle");
            for (int idx = 0; idx < soundTiles.size(); idx++) {
                LinearLayout tile = soundTiles.get(idx);
                AlertSoundItem item = SOUND_ITEMS[idx];
                boolean isSel = item.key.equals(activeKey);
                GradientDrawable gd = new GradientDrawable();
                if (isSel) {
                    gd.setColor(Color.argb(135, 81, 70, 216));
                    gd.setCornerRadius(dp(14));
                    gd.setStroke(dp(2), Color.WHITE);
                } else {
                    gd.setColor(Color.argb(85, 20, 20, 38));
                    gd.setCornerRadius(dp(14));
                    gd.setStroke(dp(1), Color.argb(45, 255, 255, 255));
                }
                tile.setBackground(gd);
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
            LinearLayout tile = vertical();
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(6), dp(10), dp(6), dp(10));

            ImageView itemIcon = new ImageView(this);
            itemIcon.setImageResource(item.iconRes);
            LinearLayout.LayoutParams iip = lp(32, 32);
            iip.bottomMargin = dp(6);
            tile.addView(itemIcon, iip);

            TextView itemName = txt(item.name, 12, "#FFFFFF", true);
            itemName.setGravity(Gravity.CENTER);
            itemName.setSingleLine(true);
            tile.addView(itemName);

            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(82), 1);
            tlp.setMargins(dp(3), 0, dp(3), 0);
            currentRow.addView(tile, tlp);
            soundTiles.add(tile);

            tile.setOnClickListener(v -> {
                prefs.edit().putString("alert_sound_key", item.key)
                        .putString("alert_app_sound_key", item.key)
                        .putString("alert_sound_name", item.name).apply();
                refreshAlertUi();
                playAlertPreview(item.rawRes);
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
        });

        // سلايدر مستوى التنبيه
        LinearLayout volumeSection = vertical();
        LinearLayout.LayoutParams vsp = lp(-1, -2);
        vsp.topMargin = dp(16);
        alertCard.addView(volumeSection, vsp);

        LinearLayout volHeader = horizontal();
        volHeader.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        volHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView volTitle = txt("مستوى التنبيه", 14, "#FFFFFF", true);
        volHeader.addView(volTitle);
        int currentVol = prefs.getInt("alert_volume_percent", 80);
        volumeSection.addView(volHeader, lp(-1, -2));

        SeekBar volumeBar = new SeekBar(this);
        volumeBar.setMax(100);
        volumeBar.setProgress(currentVol);
        if (Build.VERSION.SDK_INT >= 21) {
            volumeBar.setProgressTintList(ColorStateList.valueOf(c("#7432FF")));
            volumeBar.setProgressBackgroundTintList(ColorStateList.valueOf(Color.argb(90, 110, 110, 150)));
            volumeBar.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        }
        LinearLayout.LayoutParams vbp = lp(-1, -2);
        vbp.topMargin = dp(8);
        volumeSection.addView(volumeBar, vbp);
        alertVolumeBarRef = volumeBar;
        refreshAlertUi();

        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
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

        setContentView(root);
        // Light first frame: the top cards show at once, the heavier cards are added one step at a time after.
        final View decorView = getWindow().getDecorView();
        decorView.post(() -> {
            if (isFinishing()) return;
            buildThemeCard(page);
            decorView.post(() -> {
                if (isFinishing()) return;
                // 4.5 التذكير (قبل بطاقة الاتصال بالموقع)
                buildReminderCard(page);
                // 4.6 تصدير البيانات (بعد بطاقة التذكير)
                buildDataCard(page);
                // 5. الاتصال بالموقع (آخر بطاقة)
                buildSiteConnectionCard(page);
                updateSiteConnectionState();
            });
        });
        study.clearFocus();
        shortBreak.clearFocus();
        longBreak.clearFocus();
        cycle.clearFocus();
        page.setFocusableInTouchMode(true);
    }

    /** 4. السمة: built after the first frame so opening settings stays light. */
    private void buildThemeCard(LinearLayout page) {
        // 4. السمة
        LinearLayout theme = card(page);
        LinearLayout themeHeader = horizontal();
        themeHeader.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        themeHeader.setGravity(Gravity.CENTER_VERTICAL);
        TextView addImage = txt("＋  صورة من الجهاز", 14, "#FFFFFF", true);
        addImage.setGravity(Gravity.CENTER);
        addImage.setBackground(rounded(c("#6252D0"), 20, 0));
        themeHeader.addView(addImage, lp(145, 38));
        addImage.setOnClickListener(v -> pickImage());
        View themeSpacer = new View(this);
        themeHeader.addView(themeSpacer, new LinearLayout.LayoutParams(0, 0, 1));
        TextView themeTitle = txt("السمة", compact ? 16 : 18, "#FFFFFF", true);
        themeTitle.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        themeHeader.addView(themeTitle);
        ImageView themeIcon = new ImageView(this);
        themeIcon.setImageResource(R.drawable.ic_palette);
        themeIcon.setColorFilter(c("#A88BFF"));
        LinearLayout.LayoutParams tip = lp(24, 24);
        tip.leftMargin = dp(8);
        themeHeader.addView(themeIcon, tip);
        theme.addView(themeHeader, lp(-1, 40));

        themeGrid = vertical();
        LinearLayout.LayoutParams gp = lp(-1, -2);
        gp.topMargin = dp(8);
        theme.addView(themeGrid, gp);

        moreThemes = txt("إظهار المزيد", 16, "#FFFFFF", true);
        moreThemes.setGravity(Gravity.CENTER);
        moreThemes.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_chevron_down, 0, 0, 0);
        moreThemes.setCompoundDrawablePadding(dp(8));
        moreThemes.setBackground(rounded(c("#6252D0"), 26, 0));
        LinearLayout.LayoutParams mp = lp(-1, 46);
        mp.topMargin = dp(10);
        theme.addView(moreThemes, mp);
        moreThemes.setOnClickListener(v -> {
            expanded = !expanded;
            renderThemes();
            moreThemes.setText(expanded ? "إظهار أقل" : "إظهار المزيد");
        });

        renderThemes();
    }

    private TextView siteStateText;
    private View siteStateDot;
    private TextView siteIpText;
    private final android.os.Handler siteHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable siteRefresh = new Runnable() {
        @Override public void run() {
            updateSiteConnectionState();
            siteHandler.postDelayed(this, 2000);
        }
    };

    /** Same card as "الاتصال بالهاتف" on the website, from the phone side. */
    private void buildSiteConnectionCard(LinearLayout page) {
        LinearLayout box = card(page);

        // Header: title + icon on the right, connection state on the left
        LinearLayout head = horizontal();
        head.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        head.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout state = horizontal();
        state.setGravity(Gravity.CENTER_VERTICAL);
        state.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        state.setPadding(dp(10), dp(4), dp(10), dp(4));
        state.setBackground(rounded(Color.argb(30, 255, 255, 255), 14, 1));
        siteStateDot = new View(this);
        LinearLayout.LayoutParams dlp = lp(8, 8);
        dlp.leftMargin = dp(6);
        state.addView(siteStateDot, dlp);
        siteStateText = txt("غير متصل", compact ? 12 : 13, "#D0C9EC", false);
        state.addView(siteStateText);
        head.addView(state);

        head.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        TextView title = txt("الاتصال بالموقع", compact ? 16 : 18, "#FFFFFF", true);
        title.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        head.addView(title);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_wifi);
        icon.setColorFilter(c("#A88BFF"));
        LinearLayout.LayoutParams ip = lp(24, 24);
        ip.leftMargin = dp(8);
        head.addView(icon, ip);
        LinearLayout.LayoutParams hp = lp(-1, 38);
        hp.bottomMargin = dp(6);
        box.addView(head, hp);

        // Site address row
        LinearLayout labelCol = vertical();
        TextView label = txt("عنوان الموقع", compact ? 13 : 14, "#FFFFFF", true);
        label.setGravity(Gravity.RIGHT);
        labelCol.addView(label, lp(-1, -2));
        siteIpText = txt("افتحه في متصفح التاب على نفس الشبكة", compact ? 11 : 12, "#C4B8FF", false);
        siteIpText.setGravity(Gravity.RIGHT);
        LinearLayout.LayoutParams sp = lp(-1, -2);
        sp.topMargin = dp(4);
        labelCol.addView(siteIpText, sp);
        box.addView(labelCol, lp(-1, -2));

        final String siteUrl = "http://Focus.Local:" + FocusWebServer.PORT;
        TextView url = txt(siteUrl, compact ? 15 : 16, "#FFFFFF", true);
        url.setTextDirection(View.TEXT_DIRECTION_LTR);
        url.setGravity(Gravity.CENTER);
        url.setBackground(rounded(Color.parseColor("#3F4773"), 24, 1));
        url.setTextIsSelectable(false);
        url.setOnClickListener(v -> copyText(siteUrl));
        LinearLayout.LayoutParams up = lp(-1, compact ? 44 : 48);
        up.topMargin = dp(10);
        box.addView(url, up);

        TextView hint = txt("اضغط على العنوان لنسخه", compact ? 11 : 12, "#9A93C4", false);
        hint.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams hlp = lp(-1, -2);
        hlp.topMargin = dp(6);
        box.addView(hint, hlp);

        // Restart button (same place as "إعادة الاتصال بالهاتف" on the website)
        LinearLayout btnRow = horizontal();
        btnRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        TextView restart = txt("إعادة تشغيل الاتصال بالموقع", compact ? 14 : 15, "#FFFFFF", true);
        restart.setGravity(Gravity.CENTER);
        restart.setPadding(dp(18), 0, dp(18), 0);
        restart.setBackground(rounded(c("#5146D8"), 22, 0));
        btnRow.addView(restart, new LinearLayout.LayoutParams(-2, dp(44)));
        LinearLayout.LayoutParams bp = lp(-1, -2);
        bp.topMargin = dp(12);
        box.addView(btnRow, bp);
        restart.setOnClickListener(v -> {
            try {
                Intent i = new Intent(this, TimerService.class);
                i.setAction(TimerService.ACTION_RESTART_WEB_SERVER);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
                Toast.makeText(this, "جارٍ إعادة تشغيل الاتصال بالموقع", Toast.LENGTH_SHORT).show();
            } catch (Exception ignored) {}
            siteHandler.postDelayed(this::updateSiteConnectionState, 1500);
        });

        updateSiteConnectionState();
    }

    private static final int REQ_REMINDER_SOUND = 204;
    private TextView reminderTimeText;
    private TextView reminderSoundText;

    /** "التذكير": daily study reminder at a chosen time with a device alarm sound. */
    private void buildReminderCard(LinearLayout page) {
        LinearLayout box = card(page);

        // Header: switch on the left, title + alarm icon on the right (like the website card)
        LinearLayout head = horizontal();
        head.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        head.setGravity(Gravity.CENTER_VERTICAL);
        Switch sw = focusSwitch(ReminderScheduler.isEnabled(this));
        head.addView(sw);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        TextView title = txt("التذكير", compact ? 16 : 18, "#FFFFFF", true);
        title.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        head.addView(title);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_alarm);
        icon.setColorFilter(c("#A88BFF"));
        LinearLayout.LayoutParams ip = lp(24, 24);
        ip.leftMargin = dp(8);
        head.addView(icon, ip);
        LinearLayout.LayoutParams hp = lp(-1, 38);
        hp.bottomMargin = dp(4);
        box.addView(head, hp);

        TextView sub = txt("اختر وقتًا لتنبيهك ببدء المذاكرة.", compact ? 12 : 13, "#C4B8FF", false);
        sub.setGravity(Gravity.RIGHT);
        sub.setLineSpacing(dp(3), 1f);
        box.addView(sub, lp(-1, -2));

        LinearLayout rows = vertical();
        box.addView(rows, lp(-1, -2));

        // Time
        reminderTimeText = txt(ReminderScheduler.label(ReminderScheduler.hour(this), ReminderScheduler.minute(this)), 15, "#FFFFFF", true);
        LinearLayout timeRow = reminderRow(rows, "وقت التذكير", "صباحًا أو مساءً", reminderTimeText);
        timeRow.setOnClickListener(v -> {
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
        });

        // Sound (device alarm sounds)
        reminderSoundText = txt(reminderSoundTitle(), 15, "#FFFFFF", true);
        LinearLayout soundRow = reminderRow(rows, "صوت التنبيه", "اختر صوتًا من أصوات التنبيه في جهازك.", reminderSoundText);
        soundRow.setOnClickListener(v -> {
            Intent i = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER);
            i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALARM);
            i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, "صوت التذكير");
            i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false);
            i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, true);
            i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_DEFAULT_URI, android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_ALARM));
            i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, ReminderService.soundUri(this));
            try { startActivityForResult(i, REQ_REMINDER_SOUND); }
            catch (Exception e) { Toast.makeText(this, "تعذر فتح أصوات الجهاز", Toast.LENGTH_SHORT).show(); }
        });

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
        LinearLayout box = card(page);

        LinearLayout head = horizontal();
        head.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(new View(this), new LinearLayout.LayoutParams(0, 0, 1));
        TextView title = txt("تصدير البيانات", compact ? 16 : 18, "#FFFFFF", true);
        title.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        head.addView(title);
        ImageView icon = new ImageView(this);
        icon.setImageResource(R.drawable.ic_database);
        icon.setColorFilter(c("#A88BFF"));
        LinearLayout.LayoutParams ip = lp(24, 24);
        ip.leftMargin = dp(8);
        head.addView(icon, ip);
        LinearLayout.LayoutParams hp = lp(-1, 38);
        hp.bottomMargin = dp(4);
        box.addView(head, hp);


        LinearLayout btns = horizontal();
        btns.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        TextView exp = dataButton("تصدير البيانات", R.drawable.ic_download, true);
        TextView imp = dataButton("استيراد البيانات", R.drawable.ic_upload, false);
        LinearLayout.LayoutParams e1 = new LinearLayout.LayoutParams(0, dp(46), 1);
        e1.leftMargin = dp(6);
        LinearLayout.LayoutParams e2 = new LinearLayout.LayoutParams(0, dp(46), 1);
        e2.rightMargin = dp(6);
        btns.addView(exp, e1);
        btns.addView(imp, e2);
        LinearLayout.LayoutParams bp = lp(-1, -2);
        bp.topMargin = dp(12);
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
        b.setBackground(primary ? rounded(c("#5146D8"), 22, 0) : rounded(Color.argb(40, 255, 255, 255), 22, 1));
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
            android.media.Ringtone r = android.media.RingtoneManager.getRingtone(this, Uri.parse(s));
            String t = r != null ? r.getTitle(this) : null;
            return t != null && !t.isEmpty() ? t : "صوت مختار";
        } catch (Exception e) { return "صوت مختار"; }
    }

    private void updateSiteConnectionState() {
        if (siteStateText == null) return;
        int n = FocusWebServer.getConnectedCount();
        boolean up = FocusWebServer.isServerUp();
        int dot;
        if (n > 0) {
            siteStateText.setText(n == 1 ? "متصل" : "متصل (" + n + " أجهزة)");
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
    }

    @Override protected void onPause() {
        siteHandler.removeCallbacks(siteRefresh);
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

        LinearLayout pomodoroOpt = buildModeOption("بومودورو", R.drawable.ic_pomodoro, "pomodoro", currentMode.equals("pomodoro"), () -> {
            if (prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"))) {
                SessionLog.recordFreeIfAny(this, prefs);
                prefs.edit().putBoolean("running", false).putLong("free_elapsed_ms", 0L).putLong("free_start_at", 0L).apply();
            }
            if (prefs != null) prefs.edit().putString("timer_mode", "pomodoro").apply();
            renderModeOptions(container);
        });
        LinearLayout.LayoutParams p1 = lp(-1, -2);
        p1.bottomMargin = dp(8);
        container.addView(pomodoroOpt, p1);

        LinearLayout freeOpt = buildModeOption("التركيز الحر", R.drawable.ic_countup, "free", currentMode.equals("free"), () -> {
            if (prefs != null) prefs.edit().putString("timer_mode", "free").apply();
            renderModeOptions(container);
        });
        container.addView(freeOpt, lp(-1, -2));
    }

    private LinearLayout buildModeOption(String title, int iconRes, String modeKey, boolean selected, Runnable onSelect) {
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(14), dp(12), dp(14), dp(12));

        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(dp(16));
        if (selected) {
            bg.setColor(Color.argb(85, 81, 70, 216));
            bg.setStroke(dp(2), Color.parseColor("#8E75E8"));
        } else {
            bg.setColor(Color.argb(30, 255, 255, 255));
            bg.setStroke(dp(1), Color.argb(40, 255, 255, 255));
        }
        row.setBackground(bg);

        TextView label = txt(title, compact ? 15 : 16, selected ? "#FFFFFF" : "#D0C9EC", true);
        row.addView(label);

        ImageView icon = new ImageView(this);
        icon.setImageResource(iconRes);
        icon.setColorFilter(selected ? Color.WHITE : Color.parseColor("#A88BFF"));
        LinearLayout.LayoutParams ip = lp(22, 22);
        ip.rightMargin = dp(8);
        row.addView(icon, ip);

        View spacer = new View(this);
        row.addView(spacer, new LinearLayout.LayoutParams(0, 0, 1f));

        FrameLayout checkBadge = new FrameLayout(this);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setShape(GradientDrawable.OVAL);
        if (selected) {
            cbg.setColor(Color.parseColor("#8E75E8"));
            cbg.setStroke(dp(1), Color.WHITE);
        } else {
            cbg.setColor(Color.argb(40, 255, 255, 255));
            cbg.setStroke(dp(1), Color.argb(70, 255, 255, 255));
        }
        checkBadge.setBackground(cbg);

        if (selected) {
            ImageView check = new ImageView(this);
            check.setImageResource(R.drawable.ic_check_white);
            FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(dp(12), dp(12));
            clp.gravity = Gravity.CENTER;
            checkBadge.addView(check, clp);
        }
        row.addView(checkBadge, lp(22, 22));

        row.setOnClickListener(v -> onSelect.run());
        return row;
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

    private LinearLayout fieldColumn(String title, String key, int def, int icon, String unitLabel) {
        LinearLayout col = vertical();
        col.setPadding(dp(4), dp(4), dp(4), dp(4));
        LinearLayout titleRow = horizontal();
        titleRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        titleRow.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        TextView t = txt(title, compact ? 12 : 13, "#C4B8FF", false);
        t.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        t.setSingleLine(false);
        t.setMaxLines(2);
        titleRow.addView(t, new LinearLayout.LayoutParams(-2, -2));
        if (icon != 0) {
            ImageView ic = new ImageView(this);
            ic.setImageResource(icon);
            ic.setColorFilter(c("#A88BFF"));
            LinearLayout.LayoutParams icLp = lp(18, 18);
            icLp.leftMargin = dp(6);
            titleRow.addView(ic, icLp);
        }
        col.addView(titleRow, lp(-1, 36));

        int initial = prefs.getInt(key, def);
        EditText e = new EditText(this);
        e.setText(String.valueOf(initial));
        e.setTextSize(compact ? 18 : 20);
        e.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        e.setTextColor(Color.WHITE);
        e.setGravity(Gravity.CENTER);
        e.setBackground(null);
        e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        e.setSelectAllOnFocus(true);

        if (key.equals("study_minutes")) study = e;
        else if (key.equals("short_minutes")) shortBreak = e;
        else if (key.equals("long_minutes")) longBreak = e;
        else cycle = e;

        int pillH = dp(compact ? 44 : 48);
        float pillR = pillH / 2.0f;
        int borderColor = Color.parseColor("#7A7DA6");
        int leftColor = Color.parseColor("#5A5C8E");
        int rightColor = Color.parseColor("#3F4773");

        LinearLayout split = horizontal();
        split.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        split.setGravity(Gravity.CENTER_VERTICAL);

        GradientDrawable outerBg = new GradientDrawable();
        outerBg.setCornerRadius(pillR);
        outerBg.setColor(Color.TRANSPARENT);
        outerBg.setStroke(dp(1), borderColor);
        split.setBackground(outerBg);
        split.setPadding(dp(1), dp(1), dp(1), dp(1));

        float innerR = Math.max(0, pillR - dp(1));

        // 1. Left half (label: دقائق / جلسات)
        FrameLayout leftWrap = new FrameLayout(this);
        leftWrap.setBackground(roundedPart(leftColor, innerR, true));
        TextView unitView = txt(unitLabel != null ? unitLabel : "دقائق", compact ? 13 : 14, "#FFFFFF", false);
        unitView.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams utLp = new FrameLayout.LayoutParams(-1, -1);
        utLp.gravity = Gravity.CENTER;
        leftWrap.addView(unitView, utLp);
        split.addView(leftWrap, new LinearLayout.LayoutParams(0, -1, 1f));

        // 2. Vertical Divider line
        View divider = new View(this);
        divider.setBackgroundColor(borderColor);
        split.addView(divider, new LinearLayout.LayoutParams(dp(1), -1));

        // 3. Right half (input number)
        FrameLayout rightWrap = new FrameLayout(this);
        rightWrap.setBackground(roundedPart(rightColor, innerR, false));
        FrameLayout.LayoutParams eLp = new FrameLayout.LayoutParams(-1, -1);
        eLp.gravity = Gravity.CENTER;
        rightWrap.addView(e, eLp);
        split.addView(rightWrap, new LinearLayout.LayoutParams(0, -1, 1f));

        col.addView(split, lp(-1, compact ? 44 : 48));

        e.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) {}
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) {}
            @Override public void afterTextChanged(Editable s) {
                try {
                    int val = Integer.parseInt(s.toString().trim());
                    if (val >= 1 && val <= 600) prefs.edit().putInt(key, val).apply();
                } catch (Exception ignored) {}
            }
        });
        return col;
    }

    private void addSwitch(LinearLayout parent, String label, String key) {
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        row.setGravity(Gravity.CENTER_VERTICAL);

        Switch sw = focusSwitch(prefs.getBoolean(key, true));
        row.addView(sw);
        View spacer = new View(this);
        row.addView(spacer, new LinearLayout.LayoutParams(0, 0, 1));
        TextView t = txt(label, compact ? 13 : 14, "#FFFFFF", false);
        t.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        row.addView(t);
        sw.setOnCheckedChangeListener((v, checked) -> prefs.edit().putBoolean(key, checked).apply());
        parent.addView(row, lp(-1, 46));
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
            rp.topMargin = dp(i == 0 ? 0 : 8);
            row.addView(tiles.get(i), new LinearLayout.LayoutParams(0, dp(tileH), 1));
            View spacer = new View(this);
            row.addView(spacer, lp(8, tileH));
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
        FrameLayout tile = new FrameLayout(this);
        tile.setClipToOutline(true);
        tile.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        tile.setBackground(rounded(Color.argb(90, 20, 20, 36), 14, 0));

        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        Glide.with(this).load(Uri.parse(uriString))
                .apply(thumb())
                .into(iv);
        tile.addView(iv, new FrameLayout.LayoutParams(-1, -1));

        View scrim = new View(this);
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.argb(190, 10, 10, 22)});
        scrim.setBackground(gd);
        tile.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        TextView tv = txt("صورة الجهاز", compact ? 12 : 13, "#FFFFFF", true);
        tv.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tvLp = new FrameLayout.LayoutParams(-1, -2);
        tvLp.gravity = Gravity.BOTTOM;
        tvLp.bottomMargin = dp(8);
        tile.addView(tv, tvLp);

        boolean isSelected = prefs.getString("custom_background_uri", null) != null;
        if (isSelected) {
            View selected = new View(this);
            GradientDrawable stroke = new GradientDrawable();
            stroke.setColor(Color.TRANSPARENT);
            stroke.setCornerRadius(dp(14));
            stroke.setStroke(dp(3), c("#FFFFFF"));
            selected.setBackground(stroke);
            tile.addView(selected, new FrameLayout.LayoutParams(-1, -1));
        }

        tile.setOnClickListener(v -> {
            prefs.edit().putString("custom_background_uri", uriString).apply();
            renderThemes();
            sendBroadcast(new Intent("com.focus.app.THEME_CHANGED"));
            Toast.makeText(this, "تم تطبيق صورة الجهاز", Toast.LENGTH_SHORT).show();
        });
        return tile;
    }

    private FrameLayout themeTile(int index, int tileH) {
        String name = themeNames[index];
        String file = themeFiles[index];
        FrameLayout tile = new FrameLayout(this);
        tile.setClipToOutline(true);
        tile.setOutlineProvider(ViewOutlineProvider.BACKGROUND);
        tile.setBackground(rounded(Color.argb(90, 20, 20, 36), 14, 0));

        ImageView iv = new ImageView(this);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        loadImage(file, iv);
        tile.addView(iv, new FrameLayout.LayoutParams(-1, -1));

        View scrim = new View(this);
        GradientDrawable gd = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.TRANSPARENT, Color.argb(190, 10, 10, 22)});
        scrim.setBackground(gd);
        tile.addView(scrim, new FrameLayout.LayoutParams(-1, -1));

        TextView tv = txt(name, compact ? 12 : 13, "#FFFFFF", true);
        tv.setGravity(Gravity.CENTER);
        FrameLayout.LayoutParams tvLp = new FrameLayout.LayoutParams(-1, -2);
        tvLp.gravity = Gravity.BOTTOM;
        tvLp.bottomMargin = dp(8);
        tile.addView(tv, tvLp);

        boolean isSelected = prefs.getString("custom_background_uri", null) == null
                && name.equals(prefs.getString("selected_theme", "Morning Sun"));
        if (isSelected) {
            View selected = new View(this);
            GradientDrawable stroke = new GradientDrawable();
            stroke.setColor(Color.TRANSPARENT);
            stroke.setCornerRadius(dp(14));
            stroke.setStroke(dp(3), c("#FFFFFF"));
            selected.setBackground(stroke);
            tile.addView(selected, new FrameLayout.LayoutParams(-1, -1));
        }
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
        int max = ambientExpanded ? AMBIENT_ITEMS.length : 2;

        for (int i = 0; i < max; i += 2) {
            LinearLayout row = horizontal();
            row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
            LinearLayout.LayoutParams rp = lp(-1, -2);
            rp.topMargin = dp(i == 0 ? 0 : 8);

            AmbientSoundItem item1 = AMBIENT_ITEMS[i];
            View tile1 = createAmbientTile(item1, activeKeys.contains(item1.key));
            row.addView(tile1, new LinearLayout.LayoutParams(0, dp(126), 1));

            View spacer = new View(this);
            row.addView(spacer, lp(8, 126));

            if (i + 1 < max) {
                AmbientSoundItem item2 = AMBIENT_ITEMS[i + 1];
                View tile2 = createAmbientTile(item2, activeKeys.contains(item2.key));
                row.addView(tile2, new LinearLayout.LayoutParams(0, dp(126), 1));
            } else {
                View empty = new View(this);
                row.addView(empty, new LinearLayout.LayoutParams(0, dp(126), 1));
            }
            ambientGrid.addView(row, rp);
        }
    }

    private View createAmbientTile(AmbientSoundItem item, boolean isSelected) {
        LinearLayout tile = vertical();
        tile.setGravity(Gravity.CENTER);
        tile.setPadding(dp(6), dp(10), dp(6), dp(10));

        GradientDrawable gd = new GradientDrawable();
        if (isSelected) {
            gd.setColor(Color.argb(125, 81, 70, 216));
            gd.setCornerRadius(dp(16));
            gd.setStroke(dp(2), Color.parseColor("#A88BFF"));
        } else {
            gd.setColor(Color.argb(85, 20, 20, 38));
            gd.setCornerRadius(dp(16));
            gd.setStroke(dp(1), Color.argb(45, 255, 255, 255));
        }
        tile.setBackground(gd);

        ImageView iconView = new ImageView(this);
        iconView.setImageResource(item.iconRes);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams iip = lp(40, 40);
        iip.bottomMargin = dp(8);
        tile.addView(iconView, iip);

        TextView nameView = txt(item.name, compact ? 12 : 13, isSelected ? "#A88BFF" : "#FFFFFF", true);
        nameView.setGravity(Gravity.CENTER);
        nameView.setSingleLine(true);
        tile.addView(nameView);

        // Level of this sound only (like the slider under each sound on the website), shown while it is chosen
        SeekBar vol = new SeekBar(this);
        vol.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        vol.setMax(100);
        vol.setProgress(Math.round(ambientVol(item.key) * 100));
        vol.setPadding(dp(8), 0, dp(8), 0);
        if (Build.VERSION.SDK_INT >= 21) {
            vol.setProgressTintList(ColorStateList.valueOf(c("#7432FF")));
            vol.setProgressBackgroundTintList(ColorStateList.valueOf(Color.argb(110, 200, 200, 230)));
            vol.setThumbTintList(ColorStateList.valueOf(Color.WHITE));
        }
        vol.setVisibility(isSelected ? View.VISIBLE : View.INVISIBLE);
        vol.setEnabled(isSelected);
        LinearLayout.LayoutParams vlp = lp(-1, 24);
        vlp.topMargin = dp(6);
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

    private AlertChoice buildAlertChoice(LinearLayout parent, String label, int iconRes, int topMargin) {
        AlertChoice ch = new AlertChoice();
        LinearLayout row = horizontal();
        row.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(12), dp(10), dp(12), dp(10));
        row.setClickable(true);

        View radio = new View(this);
        LinearLayout.LayoutParams rp = lp(18, 18);
        rp.leftMargin = dp(10);
        row.addView(radio, rp);

        LinearLayout texts = vertical();
        LinearLayout labelLine = horizontal();
        labelLine.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        labelLine.setGravity(Gravity.CENTER_VERTICAL);
        ImageView ic = new ImageView(this);
        ic.setImageResource(iconRes);
        ic.setColorFilter(c("#C4B8FF"));
        LinearLayout.LayoutParams ip = lp(14, 14);
        ip.leftMargin = dp(5);
        labelLine.addView(ic, ip);
        labelLine.addView(txt(label, 12, "#C4B8FF", false));
        texts.addView(labelLine);

        LinearLayout nameLine = horizontal();
        nameLine.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        nameLine.setGravity(Gravity.CENTER_VERTICAL);
        TextView name = txt("", 15, "#FFFFFF", true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        name.setMaxWidth(dp(150));
        nameLine.addView(name, new LinearLayout.LayoutParams(-2, -2));
        TextView badge = txt("محدد", 10, "#FFFFFF", true);
        badge.setPadding(dp(8), dp(1), dp(8), dp(1));
        badge.setBackground(rounded(c("#2F9E7A"), 9, 0));
        LinearLayout.LayoutParams bp = new LinearLayout.LayoutParams(-2, -2);
        bp.rightMargin = dp(8);
        bp.leftMargin = dp(8);
        nameLine.addView(badge, bp);
        LinearLayout.LayoutParams nlp = lp(-1, -2);
        nlp.topMargin = dp(3);
        texts.addView(nameLine, nlp);
        row.addView(texts, new LinearLayout.LayoutParams(0, -2, 1));

        TextView change = txt("تغيير", 13, "#FFFFFF", true);
        change.setGravity(Gravity.CENTER);
        change.setPadding(dp(16), dp(6), dp(16), dp(6));
        change.setBackground(rounded(Color.argb(70, 255, 255, 255), 14, 1));
        row.addView(change);

        LinearLayout.LayoutParams rlp = lp(-1, -2);
        rlp.topMargin = dp(topMargin);
        parent.addView(row, rlp);
        ch.row = row; ch.name = name; ch.badge = badge; ch.change = change; ch.radio = radio;
        return ch;
    }

    private void styleAlertChoice(AlertChoice ch, boolean selected) {
        if (ch == null) return;
        GradientDrawable gd = new GradientDrawable();
        gd.setCornerRadius(dp(16));
        if (selected) { gd.setColor(Color.argb(135, 81, 70, 216)); gd.setStroke(dp(2), Color.WHITE); }
        else { gd.setColor(Color.argb(85, 20, 20, 38)); gd.setStroke(dp(1), Color.argb(45, 255, 255, 255)); }
        ch.row.setBackground(gd);
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        if (selected) { dot.setColor(Color.WHITE); dot.setStroke(dp(5), c("#7432FF")); }
        else { dot.setColor(Color.TRANSPARENT); dot.setStroke(dp(2), Color.argb(150, 255, 255, 255)); }
        ch.radio.setBackground(dot);
        ch.badge.setVisibility(selected ? View.VISIBLE : View.GONE);
    }

    private void refreshAlertUi() {
        if (isFinishing()) return;
        String key = prefs.getString("alert_sound_key", "sparkle");
        boolean device = "device".equals(key);
        String appKey = device ? prefs.getString("alert_app_sound_key", "sparkle") : key;
        if (appKey.isEmpty() || "device".equals(appKey)) appKey = "sparkle";
        if (alertAppChoice != null) alertAppChoice.name.setText(nameForSoundKey(appKey));
        if (alertDeviceChoice != null) {
            String n = prefs.getString("alert_device_name", "");
            alertDeviceChoice.name.setText(n.isEmpty() ? "لم تُختر نغمة بعد" : n);
        }
        styleAlertChoice(alertAppChoice, !device);
        styleAlertChoice(alertDeviceChoice, device);
        if (alertTilesRefresh != null) alertTilesRefresh.run();
        if (alertVolumeBarRef != null) alertVolumeBarRef.setProgress(prefs.getInt("alert_volume_percent", 80));
    }

    private void pickDeviceAlertSound() {
        Intent i = new Intent(android.media.RingtoneManager.ACTION_RINGTONE_PICKER);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TYPE, android.media.RingtoneManager.TYPE_ALL);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_TITLE, "صوت التنبيه من الهاتف");
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false);
        i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false);
        String cur = prefs.getString("alert_device_uri", "");
        if (!cur.isEmpty()) i.putExtra(android.media.RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(cur));
        try { startActivityForResult(i, REQ_ALERT_DEVICE); }
        catch (Exception e) { Toast.makeText(this, "تعذر فتح أصوات الهاتف", Toast.LENGTH_SHORT).show(); }
    }

    @Override protected void onDestroy() {
        try { prefs.unregisterOnSharedPreferenceChangeListener(syncListener); } catch (Exception ignored) {}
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
}
