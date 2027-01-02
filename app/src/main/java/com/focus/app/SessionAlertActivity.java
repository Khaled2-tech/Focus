package com.focus.app;

import android.app.Activity;
import android.app.KeyguardManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

public class SessionAlertActivity extends Activity {
    private int endedPhase = 0;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private boolean isDismissed = false;

    private final BroadcastReceiver stopReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            // Keep screen visible for the full 1 minute duration even after sound completes
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestWindowFeature(Window.FEATURE_NO_TITLE);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true);
            setTurnScreenOn(true);
            KeyguardManager km = (KeyguardManager) getSystemService(KEYGUARD_SERVICE);
            if (km != null) km.requestDismissKeyguard(this, null);
        } else {
            getWindow().addFlags(
                WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED |
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON |
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD
            );
        }
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        if (Build.VERSION.SDK_INT >= 21) {
            Window w = getWindow();
            w.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS);
            w.setStatusBarColor(Color.parseColor("#5A3FA0"));
            w.setNavigationBarColor(Color.parseColor("#1B1838"));
        }

        endedPhase = getIntent().getIntExtra("ended_phase", 0);

        IntentFilter filter = new IntentFilter(TimerService.ACTION_ALERT_STOPPED);
        if (Build.VERSION.SDK_INT >= 33) {
            registerReceiver(stopReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(stopReceiver, filter);
        }

        buildUi();

        // Keep screen visible for 1 minute then dismiss automatically
        handler.postDelayed(this::autoDismissOnTimeout, 60000L);
    }

    private int dp(float v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private Typeface loadFont(String name, Typeface fallback) {
        try { return Typeface.createFromAsset(getAssets(), name); }
        catch (Exception e) { return fallback; }
    }

    private GradientDrawable rounded(int color, float radiusDp, int strokeColor) {
        GradientDrawable d = new GradientDrawable();
        d.setCornerRadius(dp(radiusDp));
        d.setColor(color);
        if (strokeColor != 0) d.setStroke(dp(1), strokeColor);
        return d;
    }

    private LinearLayout chip(String label, String value, Typeface labelFont, Typeface valueFont) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.HORIZONTAL);
        c.setGravity(Gravity.CENTER_VERTICAL);
        c.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        c.setPadding(dp(13), dp(7), dp(13), dp(7));
        c.setBackground(rounded(Color.argb(20, 255, 255, 255), 14, Color.argb(36, 255, 255, 255)));
        TextView l = new TextView(this);
        l.setText(label);
        l.setTextColor(Color.argb(218, 255, 255, 255));
        l.setTextSize(13);
        l.setTypeface(labelFont);
        c.addView(l, new LinearLayout.LayoutParams(-2, -2));
        TextView v = new TextView(this);
        v.setText(value);
        v.setTextColor(Color.WHITE);
        v.setTextSize(13);
        v.setTypeface(valueFont);
        v.setTextDirection(View.TEXT_DIRECTION_LTR);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(-2, -2);
        vLp.setMarginStart(dp(6));
        c.addView(v, vLp);
        return c;
    }

    private void buildUi() {
        Typeface archivoBold = loadFont("Archivo-ExtraBold.ttf", Typeface.DEFAULT_BOLD);
        Typeface archivoSemi = loadFont("Archivo-SemiBold.ttf", Typeface.DEFAULT_BOLD);
        Typeface tajawalBold = loadFont("Tajawal-Bold.ttf", Typeface.DEFAULT_BOLD);
        Typeface tajawalMedium = loadFont("Tajawal-Medium.ttf", Typeface.DEFAULT);

        // Same drawn purple gradient as the timeline screen (no images, no blur)
        FrameLayout root = new FrameLayout(this);
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{
                Color.parseColor("#5A3FA0"), Color.parseColor("#3D2C7E"),
                Color.parseColor("#2A2060"), Color.parseColor("#1B1838") }));

        View glow = new View(this);
        GradientDrawable glowD = new GradientDrawable();
        glowD.setShape(GradientDrawable.OVAL);
        glowD.setGradientType(GradientDrawable.RADIAL_GRADIENT);
        glowD.setGradientRadius(dp(210));
        glowD.setColors(new int[]{ Color.argb(95, 130, 100, 230), Color.argb(0, 130, 100, 230) });
        glow.setBackground(glowD);
        FrameLayout.LayoutParams glowLp = new FrameLayout.LayoutParams(dp(420), dp(420));
        glowLp.gravity = Gravity.CENTER_HORIZONTAL;
        glowLp.topMargin = dp(150);
        root.addView(glow, glowLp);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setVerticalScrollBarEnabled(false);

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(20), dp(28), dp(20), dp(22));

        // Lock-screen clock and date (updates once a minute)
        android.widget.TextClock clock = new android.widget.TextClock(this);
        clock.setFormat12Hour("h:mm");
        clock.setFormat24Hour("H:mm");
        clock.setTextColor(Color.WHITE);
        clock.setTextSize(58);
        clock.setTypeface(archivoBold);
        clock.setIncludeFontPadding(false);
        clock.setTextDirection(View.TEXT_DIRECTION_LTR);
        content.addView(clock, new LinearLayout.LayoutParams(-2, -2));

        android.widget.TextClock date = new android.widget.TextClock(this);
        date.setFormat12Hour("EEEE، d MMMM");
        date.setFormat24Hour("EEEE، d MMMM");
        date.setTextColor(Color.argb(180, 255, 255, 255));
        date.setTextSize(15);
        date.setTypeface(tajawalMedium);
        LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(-2, -2);
        dateLp.topMargin = dp(6);
        content.addView(date, dateLp);

        ImageView logoView = new ImageView(this);
        logoView.setImageResource(R.drawable.ic_focus_logo);
        logoView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        LinearLayout.LayoutParams logoLp = new LinearLayout.LayoutParams(dp(44), dp(44));
        logoLp.topMargin = dp(26);
        content.addView(logoView, logoLp);

        TextView focusTitle = new TextView(this);
        focusTitle.setText("Focus");
        focusTitle.setTextColor(Color.WHITE);
        focusTitle.setTextSize(20);
        focusTitle.setTypeface(archivoBold);
        focusTitle.setLetterSpacing(0.05f);
        LinearLayout.LayoutParams ftLp = new LinearLayout.LayoutParams(-2, -2);
        ftLp.topMargin = dp(4);
        content.addView(focusTitle, ftLp);

        // Glass card
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setGravity(Gravity.CENTER_HORIZONTAL);
        card.setPadding(dp(22), dp(30), dp(22), dp(22));
        GradientDrawable cardBg = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ Color.argb(41, 255, 255, 255), Color.argb(15, 255, 255, 255) });
        cardBg.setCornerRadius(dp(32));
        cardBg.setStroke(dp(1), Color.argb(46, 255, 255, 255));
        card.setBackground(cardBg);

        // Check tile with two soft rings
        FrameLayout tile = new FrameLayout(this);
        View ring2 = new View(this);
        ring2.setBackground(rounded(Color.TRANSPARENT, 36, Color.argb(38, 139, 124, 255)));
        tile.addView(ring2, new FrameLayout.LayoutParams(dp(116), dp(116), Gravity.CENTER));
        View ring1 = new View(this);
        ring1.setBackground(rounded(Color.TRANSPARENT, 30, Color.argb(90, 139, 124, 255)));
        tile.addView(ring1, new FrameLayout.LayoutParams(dp(96), dp(96), Gravity.CENTER));
        FrameLayout square = new FrameLayout(this);
        GradientDrawable sq = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{ Color.parseColor("#8B7CFF"), Color.parseColor("#5B4EE0") });
        sq.setCornerRadius(dp(24));
        square.setBackground(sq);
        ImageView check = new ImageView(this);
        check.setImageResource(R.drawable.ic_check_white);
        square.addView(check, new FrameLayout.LayoutParams(dp(36), dp(36), Gravity.CENTER));
        tile.addView(square, new FrameLayout.LayoutParams(dp(76), dp(76), Gravity.CENTER));
        LinearLayout.LayoutParams tileLp = new LinearLayout.LayoutParams(dp(116), dp(116));
        tileLp.bottomMargin = dp(8);
        card.addView(tile, tileLp);

        TextView mainTitle = new TextView(this);
        mainTitle.setText("انتهى الوقت");
        mainTitle.setTextColor(Color.WHITE);
        mainTitle.setTextSize(27);
        mainTitle.setTypeface(tajawalBold);
        mainTitle.setGravity(Gravity.CENTER);
        card.addView(mainTitle, new LinearLayout.LayoutParams(-2, -2));

        TextView subTitle = new TextView(this);
        subTitle.setText(endedPhase == 0
                ? "أحسنت! لقد ركزت على ما يهمك."
                : "انتهت الاستراحة، عد إلى المذاكرة الآن!");
        subTitle.setTextColor(Color.argb(184, 255, 255, 255));
        subTitle.setTextSize(15);
        subTitle.setTypeface(tajawalMedium);
        subTitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subLp = new LinearLayout.LayoutParams(-2, -2);
        subLp.topMargin = dp(6);
        card.addView(subTitle, subLp);

        // Chips: ended session + its place in the cycle (study only)
        long secs = getIntent().getLongExtra("ended_seconds", 0L);
        String label = endedPhase == 0 ? "⚡ جلسة مذاكرة" : endedPhase == 1 ? "☕️ استراحة قصيرة" : "🛏️ استراحة طويلة";
        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setGravity(Gravity.CENTER);
        chips.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        String dur = secs > 0 ? String.format(java.util.Locale.US, "%02d:%02d", secs / 60, secs % 60) : "";
        chips.addView(chip(label, dur, tajawalMedium, archivoSemi), new LinearLayout.LayoutParams(-2, -2));
        int cycleLen = getIntent().getIntExtra("cycle_len", 0);
        int cyclePos = getIntent().getIntExtra("cycle_pos", 0);
        if (endedPhase == 0 && cycleLen > 0 && cyclePos > 0) {
            LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(-2, -2);
            c2.setMarginStart(dp(10));
            chips.addView(chip("الجلسة", cyclePos + " / " + cycleLen, tajawalMedium, archivoSemi), c2);
        }
        LinearLayout.LayoutParams chipsLp = new LinearLayout.LayoutParams(-2, -2);
        chipsLp.topMargin = dp(18);
        card.addView(chips, chipsLp);

        // Dotted divider
        View dots = new View(this);
        GradientDrawable dl = new GradientDrawable();
        dl.setShape(GradientDrawable.LINE);
        dl.setStroke(dp(1.5f), Color.argb(56, 255, 255, 255), dp(2), dp(3));
        dots.setBackground(dl);
        dots.setLayerType(View.LAYER_TYPE_SOFTWARE, null);
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(-1, dp(4));
        dotsLp.topMargin = dp(20);
        dotsLp.bottomMargin = dp(18);
        card.addView(dots, dotsLp);

        // Primary: وقت إضافي
        LinearLayout btnExtra = new LinearLayout(this);
        btnExtra.setOrientation(LinearLayout.HORIZONTAL);
        btnExtra.setGravity(Gravity.CENTER);
        btnExtra.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        GradientDrawable exBg = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{ Color.parseColor("#8B7CFF"), Color.parseColor("#5B4EE0") });
        exBg.setCornerRadius(dp(18));
        btnExtra.setBackground(exBg);
        ImageView plus = new ImageView(this);
        plus.setImageResource(R.drawable.ic_plus);
        LinearLayout.LayoutParams plusLp = new LinearLayout.LayoutParams(dp(20), dp(20));
        plusLp.setMarginEnd(dp(10));
        btnExtra.addView(plus, plusLp);
        TextView extraText = new TextView(this);
        extraText.setText("وقت إضافي");
        extraText.setTextColor(Color.WHITE);
        extraText.setTextSize(17);
        extraText.setTypeface(tajawalBold);
        btnExtra.addView(extraText, new LinearLayout.LayoutParams(-2, -2));
        card.addView(btnExtra, new LinearLayout.LayoutParams(-1, dp(54)));
        btnExtra.setOnClickListener(v -> onExtraTimeClicked());

        // Secondary: إيقاف
        LinearLayout btnStop = new LinearLayout(this);
        btnStop.setOrientation(LinearLayout.HORIZONTAL);
        btnStop.setGravity(Gravity.CENTER);
        btnStop.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        btnStop.setBackground(rounded(Color.argb(20, 255, 255, 255), 18, Color.argb(51, 255, 255, 255)));
        View stopSq = new View(this);
        stopSq.setBackground(rounded(Color.WHITE, 2.5f, 0));
        LinearLayout.LayoutParams sqLp = new LinearLayout.LayoutParams(dp(12), dp(12));
        sqLp.setMarginEnd(dp(12));
        btnStop.addView(stopSq, sqLp);
        TextView stopText = new TextView(this);
        stopText.setText("إيقاف");
        stopText.setTextColor(Color.WHITE);
        stopText.setTextSize(17);
        stopText.setTypeface(tajawalBold);
        btnStop.addView(stopText, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(-1, dp(54));
        stopLp.topMargin = dp(12);
        card.addView(btnStop, stopLp);
        btnStop.setOnClickListener(v -> onStopAlertClicked());

        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.topMargin = dp(22);
        content.addView(card, cardLp);

        View spacer = new View(this);
        LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(1, 0);
        spLp.weight = 1f;
        content.addView(spacer, spLp);

        TextView tag = new TextView(this);
        tag.setText("FOCUS TODAY\nA BETTER TOMORROW");
        tag.setTextColor(Color.argb(107, 255, 255, 255));
        tag.setTextSize(11);
        tag.setTypeface(archivoBold);
        tag.setLetterSpacing(0.3f);
        tag.setGravity(Gravity.CENTER);
        tag.setLineSpacing(dp(4), 1f);
        LinearLayout.LayoutParams tagLp = new LinearLayout.LayoutParams(-2, -2);
        tagLp.topMargin = dp(24);
        content.addView(tag, tagLp);

        scroll.addView(content, new FrameLayout.LayoutParams(-1, -1));
        root.addView(scroll, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
    }

    private void onStopAlertClicked() {
        TimerService.stopAlarmNow(this);
        dismissScreen();
    }

    private void onExtraTimeClicked() {
        TimerService.addExtraTime(this, endedPhase);
        Intent main = new Intent(this, MainActivity.class);
        main.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        startActivity(main);
        dismissScreen();
    }

    private void autoDismissOnTimeout() {
        if (isDismissed || isFinishing()) return;
        isDismissed = true;
        handler.removeCallbacksAndMessages(null);
        // Turn off full-screen to allow display to sleep, but keep notification in status bar
        finish();
        overridePendingTransition(0, android.R.anim.fade_out);
    }

    private void dismissScreen() {
        if (isDismissed || isFinishing()) return;
        isDismissed = true;
        handler.removeCallbacksAndMessages(null);
        try {
            android.app.NotificationManager nm = (android.app.NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(11);
        } catch (Exception ignored) {}
        finish();
        overridePendingTransition(0, android.R.anim.fade_out);
    }

    @Override
    public void onBackPressed() {
        onStopAlertClicked();
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        handler.removeCallbacksAndMessages(null);
        try { unregisterReceiver(stopReceiver); } catch (Exception ignored) {}
        super.onDestroy();
    }
}
