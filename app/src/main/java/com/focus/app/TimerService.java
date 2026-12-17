package com.focus.app;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.drawable.Icon;
import android.media.AudioAttributes;
import android.media.MediaPlayer;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.PowerManager;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.widget.RemoteViews;

import java.util.Locale;
import org.json.JSONObject;
import android.util.Log;
import android.content.BroadcastReceiver;
import android.content.IntentFilter;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.NetworkRequest;
import android.net.wifi.WifiManager;

public class TimerService extends Service {
    public static final String ACTION_REFRESH = "com.focus.app.REFRESH";
    public static final String ACTION_PAUSE = "com.focus.app.ACTION_PAUSE";
    public static final String ACTION_RESUME = "com.focus.app.ACTION_RESUME";
    public static final String ACTION_STOP_ALARM = "com.focus.app.ACTION_STOP_ALARM";
    public static final String ACTION_EXTRA_TIME = "com.focus.app.ACTION_EXTRA_TIME";
    public static final String ACTION_ALERT_STOPPED = "com.focus.app.ACTION_ALERT_STOPPED";
    public static final String ACTION_START_STUDY = "com.focus.app.ACTION_START_STUDY";
    public static final String ACTION_HIDE_NOTIFICATION = "com.focus.app.ACTION_HIDE_NOTIFICATION";
    public static final String ACTION_RESTART_WEB_SERVER = "com.focus.app.ACTION_RESTART_WEB_SERVER";
    public static final String ACTION_WAKE_CHECK = "com.focus.app.ACTION_WAKE_CHECK";
    public static final String ACTION_DISMISS_BREAK_END = "com.focus.app.ACTION_DISMISS_BREAK_END";
    public static final String ACTION_TOGGLE_AMBIENT = "com.focus.app.ACTION_TOGGLE_AMBIENT";
    private static final int NOTIF_BREAK_END = 12;
    private long scheduledWakeAt = 0L;


    private static final String CHANNEL_TIMER = "focus_timer";
    private static final String CHANNEL_ALERTS = "focus_alerts_novibe";
    private static final String CHANNEL_ALERTS_OLD = "focus_alerts";
    private static final int NOTIF_STUDY_END = 13;

    private final Handler handler = new Handler();
    private SharedPreferences prefs;
    private PowerManager.WakeLock wakeLock;
    private MediaPlayer alarmPlayer;
    // Several ambient sounds can play together (like Flocus): one seamless player per selected sound
    private final java.util.Map<String, SeamlessAmbientPlayer> ambientPlayers = new java.util.HashMap<>();

    // Fires exactly when the study session ends: the ambient sounds stop and the alert plays right after
    private final Runnable ambientStopRunnable = this::onSessionEndReached;
    private final Runnable alarmTimeoutRunnable = this::stopAlarmOnly;

    private final SharedPreferences.OnSharedPreferenceChangeListener ambientPrefsListener = (shared, key) -> {
        if ("ambient_play_enabled".equals(key) || "ambient_sound_key".equals(key)
                || "ambient_volume".equals(key) || (key != null && key.startsWith("ambient_vol_")) || "running".equals(key) || "phase".equals(key)
                || "end_at".equals(key) || "timer_mode".equals(key)) {
            handler.post(this::syncAmbientPlayback);
        }
    };

    private int currentRepeat;
    private int totalRepeats;
    private boolean finishing;
    private FocusWebServer webServer;
    private FocusMdnsHelper mdnsHelper;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (prefs == null || !prefs.getBoolean("running", false)) {
                return;
            }
            if ((prefs.getBoolean("study_end_shown", false) || prefs.getBoolean("study_end_pending", false))
                    && studySessionActive() && alarmPlayer == null) {
                clearStudyEndNotice();
            }
            boolean isFree = "free".equals(prefs.getString("timer_mode", "pomodoro"));
            if (isFree) {
                long now = System.currentTimeMillis();
                long startAt = prefs.getLong("free_start_at", now);
                long elapsed = Math.max(0, now - startAt);
                updateTimerNotification(formatFreeTime(elapsed), true);
                broadcastWebState();
                handler.postDelayed(this, 1000 - (elapsed % 1000) + 5);
                return;
            }
            long left = prefs.getLong("end_at", 0L) - System.currentTimeMillis();
            if (left <= 0) {
                stopAmbientPlayback();
                finishSession();
                return;
            }
            updateTimerNotification(clock(left), true);
            broadcastWebState();
            long toNext = left % 1000;
            handler.postDelayed(this, (toNext == 0 ? 1000 : toNext) + 5);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("focus_prefs", MODE_PRIVATE);
        prefs.registerOnSharedPreferenceChangeListener(ambientPrefsListener);
        createChannels();
        PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
        if (pm != null) wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "focus:timer");
        registerWifiWatcher();
        applyWifiState();
    }

    // ---------- WebSocket only while Wi-Fi (or the phone's hotspot) is on ----------
    private ConnectivityManager.NetworkCallback wifiCallback;
    private BroadcastReceiver wifiReceiver;
    private final Runnable wifiCheck = this::applyWifiState;

    private void scheduleWifiCheck() {
        handler.removeCallbacks(wifiCheck);
        handler.postDelayed(wifiCheck, 1500); // settle before starting / stopping, no flapping
    }

    private boolean isLocalNetworkOn() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                for (Network n : cm.getAllNetworks()) {
                    NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                    if (nc != null && (nc.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                            || nc.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET))) return true;
                }
            }
        } catch (Exception ignored) {}
        try {
            // The tab may be joined to the phone's own hotspot
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm != null) {
                java.lang.reflect.Method m = wm.getClass().getDeclaredMethod("isWifiApEnabled");
                m.setAccessible(true);
                Object on = m.invoke(wm);
                if (on instanceof Boolean && (Boolean) on) return true;
            }
        } catch (Throwable ignored) {}
        return false;
    }

    private void applyWifiState() {
        boolean on = isLocalNetworkOn();
        FocusWebServer.setWifiOff(!on);
        if (on) {
            if (webServer == null) startWebServer();
        } else if (webServer != null) {
            Log.i("TimerService", "Wi-Fi off: stopping Focus WebServer");
            stopWebServer();
        }
    }

    private void registerWifiWatcher() {
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null) {
                NetworkRequest req = new NetworkRequest.Builder()
                        .addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build();
                wifiCallback = new ConnectivityManager.NetworkCallback() {
                    @Override public void onAvailable(Network network) { handler.post(TimerService.this::scheduleWifiCheck); }
                    @Override public void onLost(Network network) { handler.post(TimerService.this::scheduleWifiCheck); }
                };
                cm.registerNetworkCallback(req, wifiCallback);
            }
        } catch (Exception ignored) {}
        try {
            wifiReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) { scheduleWifiCheck(); }
            };
            IntentFilter f = new IntentFilter();
            f.addAction(WifiManager.WIFI_STATE_CHANGED_ACTION);
            f.addAction("android.net.wifi.WIFI_AP_STATE_CHANGED");
            registerReceiver(wifiReceiver, f);
        } catch (Exception ignored) {}
    }

    private void unregisterWifiWatcher() {
        handler.removeCallbacks(wifiCheck);
        try {
            ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm != null && wifiCallback != null) cm.unregisterNetworkCallback(wifiCallback);
        } catch (Exception ignored) {}
        wifiCallback = null;
        try { if (wifiReceiver != null) unregisterReceiver(wifiReceiver); } catch (Exception ignored) {}
        wifiReceiver = null;
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        holdWake();

        if (intent != null && intent.getAction() != null) {
            String act = intent.getAction();
            if (ACTION_DISMISS_BREAK_END.equals(act)) {
                cancelBreakEndedNotification();
                return START_STICKY;
            } else if (ACTION_TOGGLE_AMBIENT.equals(act)) {
                boolean on = prefs.getBoolean("ambient_play_enabled", false);
                prefs.edit().putBoolean("ambient_play_enabled", !on).apply();
                syncAmbientPlayback();
                refreshTimerNotificationNow();
                return START_STICKY;
            } else if (ACTION_RESTART_WEB_SERVER.equals(act)) {
                stopWebServer();
                applyWifiState();
                postForeground(buildTimerNotification(refreshText(), prefs.getBoolean("running", false)));
                return START_STICKY;
            } else if (ACTION_HIDE_NOTIFICATION.equals(act)) {
                prefs.edit().putBoolean("notif_hidden", true).apply();
                removeTimerNotification();
                scheduleWakeCheck();
                return START_STICKY;
            } else if (ACTION_WAKE_CHECK.equals(act)) {
                scheduledWakeAt = 0L;
                boolean run = prefs.getBoolean("running", false);
                postForeground(buildTimerNotification("", run));
                if (run) {
                    handler.removeCallbacks(tick);
                    handler.post(tick);
                } else if (isNotificationHidden()) {
                    stopSelf();
                }
                return START_STICKY;
            } else if (ACTION_STOP_ALARM.equals(act)) {
                stopAlarmOnly();
                try {
                    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                    if (nm != null) nm.cancel(11);
                } catch (Exception ignored) {}
                return START_STICKY;
            } else if (ACTION_START_STUDY.equals(act)) {
                stopAlarmOnly();
                cancelBreakEndedNotification();
                try {
                    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                    if (nm != null) nm.cancel(11);
                } catch (Exception ignored) {}
                long dur = minutesFor(0) * 60000L;
                long endAt = System.currentTimeMillis() + dur;
                prefs.edit()
                        .putInt("phase", 0)
                        .putBoolean("running", true)
                        .putLong("session_duration_ms", dur)
                        .putLong("remaining_ms", dur)
                        .putLong("end_at", endAt)
                        .apply();
                handler.removeCallbacks(tick);
                syncAmbientPlayback();
                postForeground(buildTimerNotification(clock(dur), true));
                handler.post(tick);
                broadcastWebState();
                return START_STICKY;
            } else if (ACTION_EXTRA_TIME.equals(act)) {
                stopAlarmOnly();
                try {
                    NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                    if (nm != null) nm.cancel(11);
                } catch (Exception ignored) {}
                int ep = intent.getIntExtra("ended_phase", 0);
                long addMs = 5 * 60 * 1000L;
                long total = sessionDuration() + addMs;
                long endAt = System.currentTimeMillis() + addMs;
                prefs.edit()
                        .putInt("phase", ep)
                        .putBoolean("running", true)
                        .putLong("session_duration_ms", total)
                        .putLong("remaining_ms", addMs)
                        .putLong("end_at", endAt)
                        .apply();
                handler.removeCallbacks(tick);
                syncAmbientPlayback();
                postForeground(buildTimerNotification(clock(addMs), true));
                handler.post(tick);
                broadcastWebState();
                return START_STICKY;
            } else if (ACTION_PAUSE.equals(act)) {
                boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
                if (isFree) {
                    long now = System.currentTimeMillis();
                    long elapsed = Math.max(0, now - prefs.getLong("free_start_at", now));
                    prefs.edit().putBoolean("running", false).putLong("free_elapsed_ms", elapsed).apply();
                    handler.removeCallbacks(tick);
                    stopAmbientPlayback();
                    updateTimerNotification(formatFreeTime(elapsed), false);
                    broadcastWebState();
                    return START_STICKY;
                }
                long now = System.currentTimeMillis();
                long left = Math.max(0, prefs.getLong("end_at", now) - now);
                prefs.edit().putBoolean("running", false).putLong("remaining_ms", left).apply();
                handler.removeCallbacks(tick);
                stopAmbientPlayback();
                updateTimerNotification(clock(left), false);
                broadcastWebState();
                return START_STICKY;
            } else if (ACTION_RESUME.equals(act)) {
                boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
                if (isFree) {
                    long now = System.currentTimeMillis();
                    long elapsed = prefs.getLong("free_elapsed_ms", 0L);
                    long startAt = now - elapsed;
                    prefs.edit().putBoolean("running", true).putLong("free_start_at", startAt).apply();
                    handler.removeCallbacks(tick);
                    syncAmbientPlayback();
                    postForeground(buildTimerNotification(formatFreeTime(elapsed), true));
                    handler.post(tick);
                    return START_STICKY;
                }
                long total = sessionDuration();
                long left = prefs.getLong("remaining_ms", total);
                if (left <= 0 || left > total) left = total;
                long endAt = System.currentTimeMillis() + left;
                prefs.edit().putBoolean("running", true).putLong("end_at", endAt).apply();
                handler.removeCallbacks(tick);
                syncAmbientPlayback();
                postForeground(buildTimerNotification(clock(left), true));
                handler.post(tick);
                return START_STICKY;
            }
        }

        stopAlarm();
        boolean isRunning = prefs != null && prefs.getBoolean("running", false);
        boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
        String displayTime;
        if (isFree) {
            long now = System.currentTimeMillis();
            long elapsed = isRunning ? Math.max(0, now - prefs.getLong("free_start_at", now)) : prefs.getLong("free_elapsed_ms", 0L);
            displayTime = formatFreeTime(elapsed);
        } else {
            long now = System.currentTimeMillis();
            long left = isRunning ? Math.max(0, prefs.getLong("end_at", now) - now) : prefs.getLong("remaining_ms", sessionDuration());
            displayTime = clock(left);
        }
        postForeground(buildTimerNotification(displayTime, isRunning));
        broadcastWebState();

        handler.removeCallbacks(tick);
        if (isRunning) {
            syncAmbientPlayback();
            handler.post(tick);
        }
        return START_STICKY;
    }

    public static void stopAlarmNow(Context context) {
        try {
            Intent i = new Intent(context, TimerService.class);
            i.setAction(ACTION_STOP_ALARM);
            context.startService(i);
        } catch (Exception ignored) {}
    }

    public static void addExtraTime(Context context, int endedPhase) {
        try {
            Intent i = new Intent(context, TimerService.class);
            i.setAction(ACTION_EXTRA_TIME);
            i.putExtra("ended_phase", endedPhase);
            if (Build.VERSION.SDK_INT >= 26) {
                context.startForegroundService(i);
            } else {
                context.startService(i);
            }
        } catch (Exception ignored) {}
    }

    @Override
    public void onTaskRemoved(Intent rootIntent) {
        if (prefs != null && prefs.getBoolean("running", false)) {
            Intent again = new Intent(this, TimerService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(again); else startService(again);
        }
        super.onTaskRemoved(rootIntent);
    }

    private void finishSession() {
        if (finishing || prefs == null) return;
        finishing = true;
        int phase = prefs.getInt("phase", 0);
        int completed = prefs.getInt("completed_sessions", 0);
        int cycle = Math.max(1, prefs.getInt("long_after", 4));
        boolean advance;
        int next;
        if (phase == 0) {
            completed += 1;
            next = completed % cycle == 0 ? 2 : 1;
            // One full cycle = all the study sessions before the long break
            if (next == 2) prefs.edit().putInt("completed_cycles", prefs.getInt("completed_cycles", 0) + 1).apply();
            advance = prefs.getBoolean("auto_short", true);
        } else if (phase == 1) {
            next = 0;
            advance = prefs.getBoolean("auto_study", true);
        } else {
            next = 0;
            advance = prefs.getBoolean("auto_long", true);
        }
        stopAmbientPlayback();
        SessionLog.recordPhase(this, phase, sessionDuration() / 1000);
        long dur = minutesFor(next) * 60000L;
        SharedPreferences.Editor editor = prefs.edit()
                .putInt("completed_sessions", completed)
                .putInt("phase", next)
                .putLong("session_duration_ms", dur)
                .putLong("remaining_ms", dur);

        playAlarmForPhase(phase);
        showCompletionAlert(phase);

        if (advance) {
            editor.putBoolean("running", true).putLong("end_at", System.currentTimeMillis() + dur).apply();
            syncAmbientPlayback();
            updateTimerNotification(clock(dur), true);
            finishing = false;
            broadcastWebState();
            handler.post(tick);
            return;
        }

        editor.putBoolean("running", false).apply();
        try {
            stopForeground(true);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(10);
        } catch (Exception ignored) {}
        if (phase != 0) showBreakEndedNotification(phase, dur);
        handler.removeCallbacks(tick);
        finishing = false;
        broadcastWebState();
    }

    /** Card in the notification shade after a break ends (same look as the timer card) with a "start study" button. */
    private void showBreakEndedNotification(int endedPhase, long studyMs) {
        try {
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;

            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent piOpen = PendingIntent.getActivity(this, 130, open, piFlags);

            Intent startI = new Intent(this, TimerService.class);
            startI.setAction(ACTION_START_STUDY);
            PendingIntent piStart = Build.VERSION.SDK_INT >= 26
                    ? PendingIntent.getForegroundService(this, 131, startI, piFlags)
                    : PendingIntent.getService(this, 131, startI, piFlags);

            Intent hideI = new Intent(this, TimerService.class);
            hideI.setAction(ACTION_DISMISS_BREAK_END);
            PendingIntent piHide = PendingIntent.getService(this, 132, hideI, piFlags);

            String title = (endedPhase == 1 ? "انتهت الاستراحة القصيرة" : "انتهت الاستراحة الطويلة");


            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL_TIMER)
                    : new Notification.Builder(this);
            b.setSmallIcon(R.drawable.ic_focus_logo)
             .setContentTitle(title)
             .setContentText("حان وقت العودة إلى المذاكرة")
             .setContentIntent(piOpen)
             .setDeleteIntent(piHide)
             .setOnlyAlertOnce(true);
            if (Build.VERSION.SDK_INT >= 21) b.setVisibility(Notification.VISIBILITY_PUBLIC);
            if (Build.VERSION.SDK_INT >= 16) {
                b.setPriority(Notification.PRIORITY_HIGH);
                b.addAction(R.drawable.ic_play, "بدء المذاكرة", piStart);
            }
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_BREAK_END, b.build());
            breakEndedShown = true;
        } catch (Exception ignored) {}
    }

    private boolean breakEndedShown;

    /** The alert sound is over: replace the alarm card with a quiet "study session ended" card. */
    private void settleStudyEndNotice() {
        if (prefs == null || !prefs.getBoolean("study_end_pending", false)) return;
        prefs.edit().putBoolean("study_end_pending", false).putBoolean("study_end_shown", true).apply();
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            nm.cancel(11);
            int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
            Intent open = new Intent(this, MainActivity.class);
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            PendingIntent piOpen = PendingIntent.getActivity(this, 140, open, piFlags);
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CHANNEL_TIMER)
                    : new Notification.Builder(this);
            b.setSmallIcon(R.drawable.ic_focus_logo)
             .setContentTitle("انتهت جلسة المذاكرة!")
             .setContentText("أحسنت! لقد أنهيت جلسة المذاكرة!")
             .setContentIntent(piOpen)
             .setAutoCancel(false)
             .setOnlyAlertOnce(true);
            if (Build.VERSION.SDK_INT >= 21) b.setVisibility(Notification.VISIBILITY_PUBLIC);
            if (Build.VERSION.SDK_INT >= 17) {
                b.setShowWhen(true);
                b.setWhen(prefs.getLong("study_end_at", System.currentTimeMillis()));
            }
            // Auto move to the short break on: the card stays 10 minutes. Off: until swiped or a study session starts.
            if (prefs.getBoolean("study_end_auto", true)) {
                long left = 10 * 60000L - (System.currentTimeMillis() - prefs.getLong("study_end_at", System.currentTimeMillis()));
                if (left <= 0) { prefs.edit().putBoolean("study_end_shown", false).apply(); return; }
                if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(left);
                else handler.postDelayed(this::clearStudyEndNotice, left);
            }
            nm.notify(NOTIF_STUDY_END, b.build());
        } catch (Exception ignored) {}
    }

    /** A new study session started (app or website): remove the "study session ended" card. */
    private void clearStudyEndNotice() {
        if (prefs != null) prefs.edit().putBoolean("study_end_pending", false).putBoolean("study_end_shown", false).apply();
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_STUDY_END);
        } catch (Exception ignored) {}
    }

    private boolean studySessionActive() {
        if (prefs == null || !prefs.getBoolean("running", false)) return false;
        return "free".equals(prefs.getString("timer_mode", "pomodoro")) || prefs.getInt("phase", 0) == 0;
    }

    private void cancelBreakEndedNotification() {
        breakEndedShown = false;
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_BREAK_END);
        } catch (Exception ignored) {}
    }

    private void showCompletionAlert(int endedPhase) {
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;

        // Interactive full-screen intent over lockscreen
        Intent alertIntent = new Intent(this, SessionAlertActivity.class);
        alertIntent.putExtra("ended_phase", endedPhase);
        alertIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent fullScreenPending = PendingIntent.getActivity(this, 100, alertIntent, piFlags);

        // Content intent:
        // For study session: opens session alert screen
        // For break: opens main timer screen
        Intent contentIntent;
        if (endedPhase == 0) {
            contentIntent = alertIntent;
        } else {
            contentIntent = new Intent(this, MainActivity.class);
            contentIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        }
        PendingIntent contentPending = PendingIntent.getActivity(this, 101, contentIntent, piFlags);

        // Action 1: Extra Time (+5 min) or Start Study
        Intent action1Intent = new Intent(this, TimerService.class);
        if (endedPhase == 0) {
            action1Intent.setAction(ACTION_EXTRA_TIME);
            action1Intent.putExtra("ended_phase", endedPhase);
        } else {
            action1Intent.setAction(ACTION_START_STUDY);
        }
        PendingIntent piAction1 = PendingIntent.getService(this, 102, action1Intent, piFlags);

        // Action 2: Stop Alarm
        Intent stopIntent = new Intent(this, TimerService.class);
        stopIntent.setAction(ACTION_STOP_ALARM);
        PendingIntent piStop = PendingIntent.getService(this, 103, stopIntent, piFlags);

        // Exact texts from Notifications_System.md
        String title;
        String text;
        String action1Text;
        int action1Icon;
        if (endedPhase == 0) {
            title = "انتهت جلسة المذاكرة!";
            text = "أحسنت! لقد أنهيت جلسة المذاكرة!";
            action1Text = "وقت إضافي";
            action1Icon = R.drawable.ic_clock_white;
        } else if (endedPhase == 1) {
            title = "انتهت الاستراحة القصيرة!";
            text = "حان وقت العودة إلى المذاكرة!";
            action1Text = "بدء المذاكرة";
            action1Icon = R.drawable.ic_play;
        } else {
            title = "انتهت الاستراحة الطويلة!";
            text = "انتهت استراحتك الطويلة، استعد لجلسة مذاكرة جديدة!";
            action1Text = "بدء المذاكرة";
            action1Icon = R.drawable.ic_play;
        }



        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL_ALERTS);
        } else {
            b = new Notification.Builder(this);
        }

        b.setSmallIcon(R.drawable.ic_focus_logo)
         .setContentTitle(title)
         .setContentText(text)
         .setContentIntent(contentPending)
         .setFullScreenIntent(fullScreenPending, true)
         .setAutoCancel(true)
         .setOnlyAlertOnce(true);


        if (Build.VERSION.SDK_INT >= 21) {
            b.setCategory(Notification.CATEGORY_ALARM);
            b.setVisibility(Notification.VISIBILITY_PUBLIC);
        }
        if (Build.VERSION.SDK_INT >= 16) {
            b.setPriority(Notification.PRIORITY_MAX);
            b.addAction(action1Icon, action1Text, piAction1);
            b.addAction(R.drawable.ic_close_white, "إيقاف", piStop);
        }


        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(11, b.build());
        }
        if (endedPhase == 0 && prefs != null) {
            // After the alert, a quiet "study session ended" card stays in the shade
            prefs.edit().putBoolean("study_end_pending", true)
                    .putBoolean("study_end_auto", prefs.getBoolean("auto_short", true))
                    .putLong("study_end_at", System.currentTimeMillis()).apply();
        }

        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null && !pm.isInteractive()) {
                startActivity(alertIntent);
            }
        } catch (Exception ignored) {}
    }

    private int minutesFor(int phase) {
        if (phase == 0) return prefs.getInt("study_minutes", 25);
        if (phase == 1) return prefs.getInt("short_minutes", 5);
        return prefs.getInt("long_minutes", 15);
    }

    private long sessionDuration() {
        if (prefs == null) return 25 * 60000L;
        int p = prefs.getInt("phase", 0);
        long stored = prefs.getLong("session_duration_ms", 0L);
        return stored > 0 ? stored : (minutesFor(p) * 60000L);
    }

    private String phaseName(int phase) {
        if (phase == 0) return "مذاكرة";
        if (phase == 1) return "استراحة قصيرة";
        return "استراحة طويلة";
    }

    private String clock(long ms) {
        long s = Math.max(0, (ms + 999) / 1000);
        return String.format(Locale.US, "%02d:%02d", s / 60, s % 60);
    }

    private int rawResForSoundKey(String key) {
        if (key == null) return R.raw.sparkle;
        switch (key) {
            case "chime": return R.raw.chime;
            case "piano": return R.raw.piano;
            case "success": return R.raw.success;
            case "game_show": return R.raw.game_show;
            case "train_arrival": return R.raw.train_arrival;
            case "commuter_jingle": return R.raw.commuter_jingle;
            case "sparkle":
            default:
                return R.raw.sparkle;
        }
    }

    private int rawResForAmbientKey(String key) {
        if (key == null) return 0;
        switch (key) {
            case "rain": return R.raw.rain;
            case "light_rain": return R.raw.light_rain;
            case "heavy_rain": return R.raw.heavy_rain;
            case "light_rain_on_tent": return R.raw.light_rain_on_tent;
            case "thunderstorm": return R.raw.thunderstorm;
            case "ocean": return R.raw.ocean;
            case "waterfall": return R.raw.waterfall;
            case "campfire": return R.raw.campfire;
            case "fireplace": return R.raw.fireplace;
            case "wind": return R.raw.wind;
            case "birds_in_the_woods": return R.raw.birds_in_the_woods;
            case "summer_night": return R.raw.summer_night;
            case "exam_hall": return R.raw.exam_hall;
            default: return 0;
        }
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

    /** Selected ambient sounds, saved comma separated in "ambient_sound_key" (one key = the old single choice). */
    private java.util.List<String> selectedAmbientKeys() {
        java.util.List<String> out = new java.util.ArrayList<>();
        String raw = prefs != null ? prefs.getString("ambient_sound_key", "") : "";
        if (raw == null) return out;
        for (String k : raw.split(",")) {
            k = k.trim();
            if (!k.isEmpty() && !out.contains(k)) out.add(k);
        }
        return out;
    }

    private void syncAmbientPlayback() {
        if (prefs == null) return;
        boolean isFree = "free".equals(prefs.getString("timer_mode", "pomodoro"));
        boolean isStudy = isFree || prefs.getInt("phase", 0) == 0;
        boolean shouldPlay = prefs.getBoolean("running", false)
                && isStudy
                && prefs.getBoolean("ambient_play_enabled", false)
                && alarmPlayer == null;   // stay silent while the alert sound plays
        java.util.List<String> keys = selectedAmbientKeys();
        if (!shouldPlay || keys.isEmpty()) {
            stopAmbientPlayback();
            return;
        }
        float volume = prefs.getFloat("ambient_volume", 0.70f);
        java.util.Iterator<java.util.Map.Entry<String, SeamlessAmbientPlayer>> it = ambientPlayers.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<String, SeamlessAmbientPlayer> e = it.next();
            if (!keys.contains(e.getKey())) {
                e.getValue().stop();
                it.remove();
            }
        }
        for (String key : keys) {
            int rawRes = rawResForAmbientKey(key);
            if (rawRes == 0) continue;
            SeamlessAmbientPlayer p = ambientPlayers.get(key);
            if (p == null) {
                p = new SeamlessAmbientPlayer(this);
                ambientPlayers.put(key, p);
            }
            // Volume chosen for this sound on the website (if any), otherwise the shared ambience volume
            float v = prefs.getFloat("ambient_vol_" + key, volume);
            if (!p.isPlaying()) p.play(rawRes, v);
            else p.setVolume(v);
        }
        if (ambientPlayers.isEmpty()) {
            stopAmbientPlayback();
            return;
        }
        scheduleAmbientStop();
    }

    /** Wakes up exactly at the end of the study session (the 1-second ticker can be up to a second late). */
    private void scheduleAmbientStop() {
        handler.removeCallbacks(ambientStopRunnable);
        if (prefs == null || ambientPlayers.isEmpty()) return;
        if ("free".equals(prefs.getString("timer_mode", "pomodoro"))) return;
        long delay = Math.max(0L, prefs.getLong("end_at", 0L) - System.currentTimeMillis());
        handler.postDelayed(ambientStopRunnable, delay);
    }

    private void onSessionEndReached() {
        if (prefs == null || !prefs.getBoolean("running", false)
                || "free".equals(prefs.getString("timer_mode", "pomodoro"))) return;
        long left = prefs.getLong("end_at", 0L) - System.currentTimeMillis();
        if (left > 50L) {
            scheduleAmbientStop();
            return;
        }
        handler.removeCallbacks(tick);
        // finishSession() silences the ambient sounds and starts the alert immediately after
        finishSession();
    }

    private void stopAmbientPlayback() {
        handler.removeCallbacks(ambientStopRunnable);
        for (SeamlessAmbientPlayer p : ambientPlayers.values()) {
            try { p.stop(); } catch (Exception ignored) {}
        }
        ambientPlayers.clear();
    }

    /**
     * SeamlessAmbientPlayer maintains two alternating MediaPlayer instances.
     * Before the active track finishes, the second player is started at 0 offset,
     * cross-overlapping by ~700ms to eliminate any pause or silence gap during looping.
     */
    private static class SeamlessAmbientPlayer {
        private final Context context;
        private final Handler handler = new Handler();
        private int rawRes;
        private float volume = 0.70f;
        private boolean isPlaying = false;

        private MediaPlayer playerA;
        private MediaPlayer playerB;
        private boolean isCurrentA = true;
        private int trackDuration = 0;

        private final Runnable loopTransitionRunnable = this::onLoopHandoff;
        private final Runnable stopPrevRunnable = new Runnable() {
            @Override
            public void run() {
                if (!isPlaying) return;
                MediaPlayer prev = isCurrentA ? playerB : playerA;
                if (prev != null) {
                    try {
                        if (prev.isPlaying()) prev.pause();
                        prev.seekTo(0);
                    } catch (Exception ignored) {}
                }
            }
        };

        public SeamlessAmbientPlayer(Context context) {
            this.context = context.getApplicationContext();
        }

        public synchronized void play(int resId, float vol) {
            stop();
            this.rawRes = resId;
            this.volume = vol;
            try {
                playerA = MediaPlayer.create(context, rawRes);
                if (playerA == null) return;
                trackDuration = playerA.getDuration();
                playerA.setVolume(volume, volume);

                try {
                    playerB = MediaPlayer.create(context, rawRes);
                    if (playerB != null) {
                        playerB.setVolume(volume, volume);
                    }
                } catch (Exception ignored) {
                    playerB = null;
                }

                if (playerB == null || trackDuration <= 1500) {
                    playerA.setLooping(true);
                }

                isCurrentA = true;
                isPlaying = true;
                playerA.start();
                scheduleNextHandoff(trackDuration - 700);
            } catch (Exception ignored) {
                stop();
            }
        }

        public synchronized void setVolume(float vol) {
            this.volume = vol;
            if (playerA != null) {
                try { playerA.setVolume(vol, vol); } catch (Exception ignored) {}
            }
            if (playerB != null) {
                try { playerB.setVolume(vol, vol); } catch (Exception ignored) {}
            }
        }

        private void scheduleNextHandoff(long delayMs) {
            handler.removeCallbacks(loopTransitionRunnable);
            if (!isPlaying || playerB == null || trackDuration <= 1500) return;
            long delay = Math.max(200, delayMs);
            handler.postDelayed(loopTransitionRunnable, delay);
        }

        private void onLoopHandoff() {
            if (!isPlaying) return;
            try {
                MediaPlayer next = isCurrentA ? playerB : playerA;
                if (next != null) {
                    next.seekTo(0);
                    next.setVolume(volume, volume);
                    next.start();
                }

                isCurrentA = !isCurrentA;

                handler.removeCallbacks(stopPrevRunnable);
                handler.postDelayed(stopPrevRunnable, 750);

                scheduleNextHandoff(trackDuration - 700);
            } catch (Exception ignored) {}
        }

        public synchronized void stop() {
            isPlaying = false;
            handler.removeCallbacks(loopTransitionRunnable);
            handler.removeCallbacks(stopPrevRunnable);
            if (playerA != null) {
                try {
                    playerA.setVolume(0f, 0f);
                    if (playerA.isPlaying()) playerA.pause();
                    playerA.stop();
                    playerA.reset();
                    playerA.release();
                } catch (Exception ignored) {}
                playerA = null;
            }
            if (playerB != null) {
                try {
                    playerB.setVolume(0f, 0f);
                    if (playerB.isPlaying()) playerB.pause();
                    playerB.stop();
                    playerB.reset();
                    playerB.release();
                } catch (Exception ignored) {}
                playerB = null;
            }
            trackDuration = 0;
        }

        public synchronized boolean isPlaying() {
            MediaPlayer cur = isCurrentA ? playerA : playerB;
            return isPlaying && cur != null && cur.isPlaying();
        }
    }

    private void playAlarmForPhase(int endedPhase) {
        stopAmbientPlayback();
        stopAlarm();
        handler.removeCallbacks(alarmTimeoutRunnable);

        try {
            String soundKey = prefs != null ? prefs.getString("alert_sound_key", "sparkle") : "sparkle";
            int resId = rawResForSoundKey(soundKey);
            final float vol = prefs != null ? prefs.getFloat("alert_volume", 0.8f) : 0.8f;

            if ("device".equals(soundKey)) {
                // A tone picked from the phone's own sounds
                String u = prefs.getString("alert_device_uri", "");
                android.net.Uri uri = u.isEmpty() ? android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_NOTIFICATION) : android.net.Uri.parse(u);
                try { alarmPlayer = MediaPlayer.create(getApplicationContext(), uri); } catch (Exception e) { alarmPlayer = null; }
                if (alarmPlayer == null) alarmPlayer = MediaPlayer.create(getApplicationContext(), R.raw.sparkle);
            } else
            alarmPlayer = MediaPlayer.create(getApplicationContext(), resId);
            if (alarmPlayer == null) {
                stopAlarmOnly();
                return;
            }
            alarmPlayer.setVolume(vol, vol);
            alarmPlayer.setOnCompletionListener(mp -> stopAlarmOnly());
            alarmPlayer.setOnErrorListener((mp, what, extra) -> { stopAlarmOnly(); return true; });
            alarmPlayer.start();

            // Maximum 1 minute alert sound duration as specified in Notifications_System.md
            handler.postDelayed(alarmTimeoutRunnable, 60000L);
        } catch (Exception ignored) {
            stopAlarmOnly();
        }
    }

    private void stopAlarmOnly() {
        handler.removeCallbacks(alarmTimeoutRunnable);
        stopAlarm();
        settleStudyEndNotice();
        // The alert is over: bring back the ambient sounds if a study session is running
        handler.post(this::syncAmbientPlayback);
        try {
            sendBroadcast(new Intent(ACTION_ALERT_STOPPED));
        } catch (Exception ignored) {}
    }

    private void stopAlarm() {
        if (alarmPlayer != null) {
            try {
                if (alarmPlayer.isPlaying()) alarmPlayer.stop();
                alarmPlayer.release();
            } catch (Exception ignored) {}
            alarmPlayer = null;
        }
    }

    private void vibrate() {
        try {
            Vibrator vibrator = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (vibrator == null) return;
            if (Build.VERSION.SDK_INT >= 26) vibrator.vibrate(VibrationEffect.createOneShot(400, VibrationEffect.DEFAULT_AMPLITUDE));
            else vibrator.vibrate(400);
        } catch (Exception ignored) {}
    }

    private void holdWake() {
        try {
            if (wakeLock != null && !wakeLock.isHeld()) wakeLock.acquire(4 * 60 * 60 * 1000L);
        } catch (Exception ignored) {}
    }

    private void releaseWake() {
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
    }

    private void createChannels() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;

            NotificationChannel cTimer = new NotificationChannel(CHANNEL_TIMER, "مؤقّت Focus", NotificationManager.IMPORTANCE_DEFAULT);
            cTimer.setDescription("العداد لحالة المؤقت");
            cTimer.setSound(null, null);
            cTimer.enableVibration(false);
            cTimer.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            cTimer.setShowBadge(false);
            nm.createNotificationChannel(cTimer);

            NotificationChannel cAlert = new NotificationChannel(CHANNEL_ALERTS, "تنبيهات انتهاء الجلسات", NotificationManager.IMPORTANCE_HIGH);
            cAlert.setDescription("تنبيه عند انتهاء وقت الجلسة أو الاستراحة");
            // No vibration and no channel sound: the chosen alert sound is the only signal
            cAlert.enableVibration(false);
            cAlert.setVibrationPattern(new long[]{0});
            cAlert.setSound(null, null);
            cAlert.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
            cAlert.setBypassDnd(true);
            nm.createNotificationChannel(cAlert);
            try { nm.deleteNotificationChannel(CHANNEL_ALERTS_OLD); } catch (Exception ignored) {}
        }
    }

    private boolean isNotificationHidden() {
        return prefs != null && prefs.getBoolean("notif_hidden", false);
    }

    /** Foreground start that respects "hide notification": the service stays alive for the timer, the card is removed. */
    private void postForeground(Notification n) {
        if (prefs != null && prefs.getBoolean("running", false)) cancelBreakEndedNotification();
        startForeground(10, n);
        if (isNotificationHidden()) {
            removeTimerNotification();
            scheduleWakeCheck();
        }
    }

    private void removeTimerNotification() {
        try {
            if (Build.VERSION.SDK_INT >= 24) stopForeground(Service.STOP_FOREGROUND_REMOVE); else stopForeground(true);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(10);
        } catch (Exception ignored) {}
    }

    /** While hidden, Android may stop the service; wake it exactly at the session end so the alert still fires. */
    private void scheduleWakeCheck() {
        try {
            if (prefs == null || !prefs.getBoolean("running", false)) return;
            if ("free".equals(prefs.getString("timer_mode", "pomodoro"))) return;
            long endAt = prefs.getLong("end_at", 0L);
            if (endAt <= System.currentTimeMillis() || endAt == scheduledWakeAt) return;
            AlarmManager am = (AlarmManager) getSystemService(ALARM_SERVICE);
            if (am == null) return;
            Intent i = new Intent(this, TimerService.class);
            i.setAction(ACTION_WAKE_CHECK);
            int fl = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= 23) fl |= PendingIntent.FLAG_IMMUTABLE;
            PendingIntent pi = Build.VERSION.SDK_INT >= 26
                    ? PendingIntent.getForegroundService(this, 120, i, fl)
                    : PendingIntent.getService(this, 120, i, fl);
            if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi);
            else am.setExact(AlarmManager.RTC_WAKEUP, endAt, pi);
            scheduledWakeAt = endAt;
        } catch (Exception ignored) {}
    }

    private String refreshText() {
        boolean run = prefs.getBoolean("running", false);
        long now = System.currentTimeMillis();
        if ("free".equals(prefs.getString("timer_mode", "pomodoro"))) {
            return formatFreeTime(run ? Math.max(0, now - prefs.getLong("free_start_at", now)) : prefs.getLong("free_elapsed_ms", 0L));
        }
        return clock(run ? Math.max(0, prefs.getLong("end_at", now) - now) : prefs.getLong("remaining_ms", 0L));
    }

    /** Rebuilds the timer notification for the current state (used after the ambient toggle). */
    private void refreshTimerNotificationNow() {
        if (prefs == null) return;
        boolean run = prefs.getBoolean("running", false);
        boolean isFree = "free".equals(prefs.getString("timer_mode", "pomodoro"));
        long now = System.currentTimeMillis();
        String text;
        if (isFree) {
            long el = run ? Math.max(0, now - prefs.getLong("free_start_at", now)) : prefs.getLong("free_elapsed_ms", 0L);
            text = formatFreeTime(el);
        } else {
            long left = run ? Math.max(0, prefs.getLong("end_at", now) - now) : prefs.getLong("remaining_ms", 0L);
            text = clock(left);
        }
        updateTimerNotification(text, run);
    }

    /** Nothing has run yet in the current session (app just opened): the button says "بدء". */
    private boolean sessionNotStarted() {
        if (prefs == null || prefs.getBoolean("running", false)) return false;
        if ("free".equals(prefs.getString("timer_mode", "pomodoro"))) return prefs.getLong("free_elapsed_ms", 0L) <= 0;
        long total = sessionDuration();
        return prefs.getLong("remaining_ms", total) + 800 >= total;
    }

    private void updateTimerNotification(String countdownStr, boolean isRunning) {
        if (isNotificationHidden()) { scheduleWakeCheck(); return; }
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.notify(10, buildTimerNotification(countdownStr, isRunning));
        }
    }

    private Notification buildTimerNotification(String countdownStr, boolean isRunning) {
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) piFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent piOpen = PendingIntent.getActivity(this, 0, open, piFlags);

        Intent toggleIntent = new Intent(this, TimerService.class);
        toggleIntent.setAction(isRunning ? ACTION_PAUSE : ACTION_RESUME);
        PendingIntent piToggle = PendingIntent.getService(this, 1, toggleIntent, piFlags);

        boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
        String statusText;
        if (isFree) {
            statusText = isRunning ? "التركيز الحر جارٍ" : "التركيز الحر متوقف مؤقتاً";
        } else {
            int phase = prefs != null ? prefs.getInt("phase", 0) : 0;
            if (phase == 0) {
                statusText = isRunning ? "جلسة مذاكرة جارية" : "جلسة مذاكرة متوقفة مؤقتاً";
            } else if (phase == 1) {
                statusText = isRunning ? "استراحة قصيرة" : "استراحة قصيرة متوقفة";
            } else {
                statusText = isRunning ? "استراحة طويلة" : "استراحة طويلة متوقفة";
            }
        }
        // Session icon like Flocus, shown on the right of the title (RTL):
        // ⚡ study / free focus, ☕️ short break, 🛏️ long break
        String sessionIcon;
        if (isFree) {
            sessionIcon = "⚡";
        } else {
            int ph = prefs != null ? prefs.getInt("phase", 0) : 0;
            sessionIcon = ph == 0 ? "⚡" : (ph == 1 ? "☕️" : "🛏️");
        }
        String headerTitle = sessionIcon + " " + statusText;



        Intent hideIntent = new Intent(this, TimerService.class);
        hideIntent.setAction(ACTION_HIDE_NOTIFICATION);
        PendingIntent piHide = PendingIntent.getService(this, 4, hideIntent, piFlags);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= 26) {
            b = new Notification.Builder(this, CHANNEL_TIMER);
        } else {
            b = new Notification.Builder(this);
        }

        b.setSmallIcon(R.drawable.ic_focus_logo)
         .setContentTitle(headerTitle)
         .setContentText(countdownStr)
         .setContentIntent(piOpen)
         .setOngoing(true)
         .setOnlyAlertOnce(true);


        if (Build.VERSION.SDK_INT >= 21) {
            b.setVisibility(Notification.VISIBILITY_PUBLIC);
        }
        if (Build.VERSION.SDK_INT >= 16) {
            b.setPriority(Notification.PRIORITY_HIGH);
            java.util.List<Notification.Action> acts = new java.util.ArrayList<>();
            // Right: متابعة / بدء / إيقاف مؤقت
            acts.add(new Notification.Action(isRunning ? R.drawable.ic_pause : R.drawable.ic_play,
                        isRunning ? "إيقاف مؤقت" : (sessionNotStarted() ? "بدء" : "متابعة"), piToggle));
            // Middle: hides the notification (it comes back when the app is opened)
            acts.add(new Notification.Action(R.drawable.ic_close_white, "إخفاء الإشعار", piHide));
            // Left: speaker (ambience on / off), no words
            boolean isStudyPhase = isFree || (prefs != null && prefs.getInt("phase", 0) == 0);
            boolean hasAmbient = prefs != null && !prefs.getString("ambient_sound_key", "").isEmpty();
            if (isStudyPhase && hasAmbient) {
                boolean ambOn = prefs.getBoolean("ambient_play_enabled", false);
                Intent ambI = new Intent(this, TimerService.class);
                ambI.setAction(ACTION_TOGGLE_AMBIENT);
                PendingIntent piAmb = PendingIntent.getService(this, 5, ambI, piFlags);
                // Speaker when the ambience is playing, speaker with a slash when it is stopped
                acts.add(new Notification.Action(ambOn ? R.drawable.ic_volume_on : R.drawable.ic_volume_off, ambOn ? "🔊" : "🔇", piAmb));
            }
            // Arabic phones lay buttons right-to-left; on an English phone add them in reverse so the order is the same
            boolean ltr = Build.VERSION.SDK_INT >= 17
                    && getResources().getConfiguration().getLayoutDirection() == android.view.View.LAYOUT_DIRECTION_LTR;
            if (ltr) java.util.Collections.reverse(acts);
            for (Notification.Action ac : acts) b.addAction(ac);
        }


        if (Build.VERSION.SDK_INT >= 24) {
            // Title row: the same ⚡ / ☕️ / 🛏️ picture as the website, on the right of the text
            try {
                RemoteViews rv = new RemoteViews(getPackageName(), R.layout.notification_timer_content);
                int ph = prefs != null ? prefs.getInt("phase", 0) : 0;
                int emoji = isFree || ph == 0 ? R.drawable.emoji_zap : (ph == 1 ? R.drawable.emoji_coffee : R.drawable.emoji_bed);
                rv.setImageViewResource(R.id.notif_emoji, emoji);
                rv.setTextViewText(R.id.notif_title, statusText);
                rv.setTextViewText(R.id.notif_time, countdownStr);
                b.setCustomContentView(rv);
                b.setStyle(new Notification.DecoratedCustomViewStyle());
            } catch (Exception ignored) {}
        }

        if (Build.VERSION.SDK_INT >= 21) {
            b.setVisibility(Notification.VISIBILITY_PUBLIC);
        }

        return b.build();
    }

    @Override
    public void onDestroy() {
        handler.removeCallbacks(tick);
        handler.removeCallbacks(alarmTimeoutRunnable);
        if (prefs != null) prefs.unregisterOnSharedPreferenceChangeListener(ambientPrefsListener);
        stopAmbientPlayback();
        stopAlarm();
        try {
            stopForeground(true);
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(10);
        } catch (Exception ignored) {}
        releaseWake();
        unregisterWifiWatcher();
        stopWebServer();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private void startWebServer() {
        try {
            if (webServer == null) {
                webServer = new FocusWebServer(this, new FocusWebServer.ActionListener() {
                    @Override public void onActionStart(String phase, String timerMode) { handleWebStart(phase, timerMode); }
                    @Override public void onActionSetPhase(String phase) { handleWebSetPhase(phase); }
                    @Override public void onActionPause() { handleWebPause(); }
                    @Override public void onActionReset() { handleWebReset(); }
                    @Override public void onActionAddTime(long addSeconds) { handleWebAddTime(addSeconds); }
                    @Override public void onActionSkip() { handleWebSkip(); }
                    @Override public void onActionSetMode(String mode) { handleWebSetMode(mode); }
                    @Override public JSONObject onRequestSyncState() { return getCurrentStateJson(); }
                });
                webServer.start(20000, false);
                FocusWebServer.setServerUp(true);
                final FocusWebServer server = webServer;
                SessionLog.setListener(added -> server.broadcastSessions(added));
                Log.i("TimerService", "Focus WebServer started on port " + FocusWebServer.PORT);
            }
            if (mdnsHelper == null) {
                mdnsHelper = new FocusMdnsHelper(this);
                mdnsHelper.start(FocusWebServer.PORT);
            }
        } catch (Exception e) {
            Log.w("TimerService", "Failed to start WebServer / mDNS", e);
        }
    }

    private void stopWebServer() {
        if (webServer != null) {
            SessionLog.setListener(null);
            try { webServer.stop(); } catch (Exception ignored) {}
            webServer = null;
            FocusWebServer.setServerUp(false);
        }
        if (mdnsHelper != null) {
            try { mdnsHelper.stop(); } catch (Exception ignored) {}
            mdnsHelper = null;
        }
    }

    private void broadcastWebState() {
        if (webServer == null || prefs == null) return;
        try {
            boolean isFree = "free".equals(prefs.getString("timer_mode", "pomodoro"));
            boolean isRunning = prefs.getBoolean("running", false);
            long now = System.currentTimeMillis();
            if (isFree) {
                long elapsed = isRunning ? Math.max(0, now - prefs.getLong("free_start_at", now)) : prefs.getLong("free_elapsed_ms", 0L);
                webServer.broadcastState("free", "free", elapsed / 1000, 0, isRunning);
            } else {
                int p = prefs.getInt("phase", 0);
                String phaseStr = (p == 0) ? "study" : (p == 1 ? "short_break" : "long_break");
                long total = sessionDuration();
                long left = isRunning ? Math.max(0, prefs.getLong("end_at", now) - now) : prefs.getLong("remaining_ms", total);
                webServer.broadcastState("pomodoro", phaseStr, Math.max(0, (left + 999) / 1000), total / 1000, isRunning);
            }
        } catch (Exception ignored) {}
    }

    private JSONObject getCurrentStateJson() {
        try {
            boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
            boolean isRunning = prefs != null && prefs.getBoolean("running", false);
            long now = System.currentTimeMillis();
            JSONObject payload = new JSONObject();
            if (isFree) {
                payload.put("mode", "free");
                payload.put("phase", "free");
                long elapsed = isRunning ? Math.max(0, now - prefs.getLong("free_start_at", now)) : prefs.getLong("free_elapsed_ms", 0L);
                payload.put("remainingSeconds", elapsed / 1000);
                payload.put("totalSeconds", 0);
            } else {
                payload.put("mode", "pomodoro");
                int p = prefs != null ? prefs.getInt("phase", 0) : 0;
                payload.put("phase", (p == 0) ? "study" : (p == 1 ? "short_break" : "long_break"));
                long total = sessionDuration();
                long left = isRunning ? Math.max(0, prefs.getLong("end_at", now) - now) : prefs.getLong("remaining_ms", total);
                payload.put("remainingSeconds", Math.max(0, (left + 999) / 1000));
                payload.put("totalSeconds", total / 1000);
            }
            payload.put("state", isRunning ? "running" : "paused");
            return payload;
        } catch (Exception e) {
            return null;
        }
    }

    /** study / focus -> 0, short_break -> 1, long_break -> 2, anything else -> -1 */
    private static int phaseIndex(String phase) {
        if (phase == null) return -1;
        switch (phase) {
            case "study": case "focus": return 0;
            case "short_break": return 1;
            case "long_break": return 2;
            default: return -1;
        }
    }

    /** Clears end-of-session cards and the alarm, and brings back a hidden timer notification. */
    private void clearEndAlertsForNewSession() {
        stopAlarmOnly();
        cancelBreakEndedNotification();
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(11);
        } catch (Exception ignored) {}
        if (prefs != null) prefs.edit().putBoolean("notif_hidden", false).apply();
    }

    /** A session started on the website runs here exactly as if it was started in the app. */
    private void handleWebStart(String phase, String timerMode) {
        if (prefs == null) return;
        if (("free".equals(timerMode) || "pomodoro".equals(timerMode))
                && !timerMode.equals(prefs.getString("timer_mode", "pomodoro"))) {
            handleWebSetMode(timerMode);
        }
        clearEndAlertsForNewSession();
        boolean isFree = "free".equals(prefs.getString("timer_mode", "pomodoro"));
        int wanted = phaseIndex(phase);
        if (!isFree && wanted >= 0 && wanted != prefs.getInt("phase", 0)) {
            long d = minutesFor(wanted) * 60000L;
            prefs.edit().putInt("phase", wanted).putLong("session_duration_ms", d).putLong("remaining_ms", d).apply();
        }
        if (isFree) {
            long now = System.currentTimeMillis();
            long elapsed = prefs.getLong("free_elapsed_ms", 0L);
            long startAt = now - elapsed;
            prefs.edit().putBoolean("running", true).putLong("free_start_at", startAt).apply();
            handler.removeCallbacks(tick);
            syncAmbientPlayback();
            postForeground(buildTimerNotification(formatFreeTime(elapsed), true));
            handler.post(tick);
            broadcastWebState();
            return;
        }
        long total = sessionDuration();
        long left = prefs.getLong("remaining_ms", total);
        if (left <= 0 || left > total) left = total;
        long endAt = System.currentTimeMillis() + left;
        prefs.edit().putBoolean("running", true).putLong("end_at", endAt).apply();
        handler.removeCallbacks(tick);
        syncAmbientPlayback();
        postForeground(buildTimerNotification(clock(left), true));
        handler.post(tick);
        broadcastWebState();
    }

    private void handleWebPause() {
        boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
        if (isFree) {
            long now = System.currentTimeMillis();
            long elapsed = Math.max(0, now - prefs.getLong("free_start_at", now));
            prefs.edit().putBoolean("running", false).putLong("free_elapsed_ms", elapsed).apply();
            handler.removeCallbacks(tick);
            stopAmbientPlayback();
            updateTimerNotification(formatFreeTime(elapsed), false);
            broadcastWebState();
            return;
        }
        long now = System.currentTimeMillis();
        long left = Math.max(0, prefs.getLong("end_at", now) - now);
        prefs.edit().putBoolean("running", false).putLong("remaining_ms", left).apply();
        handler.removeCallbacks(tick);
        stopAmbientPlayback();
        updateTimerNotification(clock(left), false);
        broadcastWebState();
    }

    private void handleWebReset() {
        boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
        handler.removeCallbacks(tick);
        stopAmbientPlayback();
        stopAlarmOnly();
        if (isFree) {
            SessionLog.recordFreeIfAny(this, prefs);
            prefs.edit().putBoolean("running", false).putLong("free_elapsed_ms", 0L).apply();
            updateTimerNotification(formatFreeTime(0), false);
        } else {
            long total = sessionDuration();
            if (prefs.getInt("phase", 0) == 0) {
                long now = System.currentTimeMillis();
                long left = prefs.getBoolean("running", false)
                        ? Math.max(0, prefs.getLong("end_at", now) - now)
                        : prefs.getLong("remaining_ms", total);
                SessionLog.record(this, "focus", Math.max(0, total - left) / 1000, true);
            }
            prefs.edit().putBoolean("running", false).putLong("remaining_ms", total)
                    .putInt("completed_sessions", 0).putInt("completed_cycles", 0).apply();
            updateTimerNotification(clock(total), false);
        }
        broadcastWebState();
    }

    private void handleWebAddTime(long addSeconds) {
        boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
        if (isFree) return;
        long addMs = addSeconds * 1000L;
        boolean isRunning = prefs != null && prefs.getBoolean("running", false);
        long total = sessionDuration() + addMs;
        if (isRunning) {
            long endAt = prefs.getLong("end_at", System.currentTimeMillis()) + addMs;
            long left = Math.max(0, endAt - System.currentTimeMillis());
            prefs.edit().putLong("session_duration_ms", total).putLong("end_at", endAt).putLong("remaining_ms", left).apply();
            updateTimerNotification(clock(left), true);
        } else {
            long left = prefs.getLong("remaining_ms", sessionDuration()) + addMs;
            prefs.edit().putLong("session_duration_ms", total).putLong("remaining_ms", left).apply();
            updateTimerNotification(clock(left), false);
        }
        broadcastWebState();
    }

    private void handleWebSkip() {
        boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
        if (isFree) return;
        stopAmbientPlayback();
        stopAlarmOnly();
        handler.removeCallbacks(tick);
        int currentPhase = prefs != null ? prefs.getInt("phase", 0) : 0;
        if (currentPhase == 0 && prefs != null) {
            // Skipping a study session keeps the minutes already studied (focus time, not a completed session)
            long now = System.currentTimeMillis();
            long total = sessionDuration();
            long left = prefs.getBoolean("running", false)
                    ? Math.max(0, prefs.getLong("end_at", now) - now)
                    : prefs.getLong("remaining_ms", total);
            long studied = Math.max(0, Math.min(total, total - left));
            SessionLog.record(this, "focus", studied / 1000, true);
        }
        int nextPhase = (currentPhase == 0) ? 1 : 0;
        long nextDur = minutesFor(nextPhase) * 60000L;
        prefs.edit()
                .putInt("phase", nextPhase)
                .putBoolean("running", false)
                .putLong("session_duration_ms", nextDur)
                .putLong("remaining_ms", nextDur)
                .apply();
        updateTimerNotification(clock(nextDur), false);
        broadcastWebState();
    }

    /** The website picked a session tab (study / short break / long break). */
    private void handleWebSetPhase(String phase) {
        if (prefs == null || "free".equals(prefs.getString("timer_mode", "pomodoro"))) return;
        int p = phaseIndex(phase);
        if (p < 0) return;
        handler.removeCallbacks(tick);
        stopAmbientPlayback();
        stopAlarmOnly();
        long d = minutesFor(p) * 60000L;
        prefs.edit().putInt("phase", p).putBoolean("running", false)
                .putLong("session_duration_ms", d).putLong("remaining_ms", d).apply();
        updateTimerNotification(clock(d), false);
        broadcastWebState();
    }

    private void handleWebSetMode(String mode) {
        if (!"pomodoro".equals(mode) && !"free".equals(mode)) return;
        if (!mode.equals(prefs.getString("timer_mode", "pomodoro"))) SessionLog.recordFreeIfAny(this, prefs);
        handler.removeCallbacks(tick);
        stopAmbientPlayback();
        stopAlarmOnly();
        prefs.edit()
                .putString("timer_mode", mode)
                .putBoolean("running", false)
                .putLong("free_elapsed_ms", 0L)
                .apply();
        if ("free".equals(mode)) {
            updateTimerNotification(formatFreeTime(0), false);
        } else {
            long dur = sessionDuration();
            prefs.edit().putLong("remaining_ms", dur).apply();
            updateTimerNotification(clock(dur), false);
        }
        broadcastWebState();
    }

}
