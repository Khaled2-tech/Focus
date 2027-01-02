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
    /** One card for every end of session (alert, "study ended", "break ended"): a new one replaces the old one. */
    static final int NOTIF_END = 11;
    private static final int NOTIF_BREAK_END = NOTIF_END;
    private long scheduledWakeAt = 0L;


    private static final String CHANNEL_TIMER = "focus_timer";
    private static final String CHANNEL_ALERTS = "focus_alerts_novibe";
    private static final String CHANNEL_ALERTS_OLD = "focus_alerts";
    private static final int NOTIF_STUDY_END = NOTIF_END;
    /** Old separate card ids from earlier versions, cleared once so nothing is left behind. */
    private static final int[] OLD_NOTIF_IDS = {12, 13};
    /** Break ended while the alert was ringing: its quiet card replaces the alert when the sound stops. */
    private int pendingBreakCard = 0;

    private final Handler handler = new Handler();
    private SharedPreferences prefs;
    private PowerManager.WakeLock wakeLock;
    private MediaPlayer alarmPlayer;
    /** Phone tone played by the phone's own player when the app's player can't open it. */
    private android.media.Ringtone alarmTone;
    /** Backup player for the app's own sounds when the phone's player can't open them. */
    private AmbientLoopPlayer alarmExo;
    private boolean isRinging() { return alarmPlayer != null || alarmTone != null || alarmExo != null; }
    // Several ambient sounds can play together (like Flocus): one seamless player per selected sound
    private final java.util.Map<String, AmbientLoopPlayer> ambientPlayers = new java.util.HashMap<>();

    // Fires exactly when the study session ends: the ambient sounds stop and the alert plays right after
    private final Runnable ambientStopRunnable = this::onSessionEndReached;
    private final Runnable alarmTimeoutRunnable = this::stopAlarmOnly;
    /** The alert sound rings for 5 minutes unless the user stops it first. */
    private static final long ALERT_RING_MS = 5 * 60 * 1000L;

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
                    && studySessionActive() && !isRinging()) {
                clearStudyEndNotice();
            }
            boolean isFree = "free".equals(prefs.getString("timer_mode", "pomodoro"));
            if (isFree) {
                long now = System.currentTimeMillis();
                long startAt = prefs.getLong("free_start_at", now);
                long elapsed = Math.max(0, now - startAt);
                updateTimerNotification(formatFreeTime(elapsed), true);
                broadcastWebState();
                long step = screenOff ? 60000L : 1000L;   // screen off: refresh once a minute
                handler.postDelayed(this, step - (elapsed % step) + 5);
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
            // Screen off: refresh once a minute (still wakes exactly at the end of the session)
            long step = screenOff ? 60000L : 1000L;
            long toNext = left % step;
            handler.postDelayed(this, (toNext == 0 ? step : toNext) + 5);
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
        registerScreenWatcher();
    }

    // ---------- Screen off: the notification is refreshed once a minute instead of every second ----------
    private volatile boolean screenOff = false;
    private BroadcastReceiver screenReceiver;

    private void registerScreenWatcher() {
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) screenOff = !pm.isInteractive();
            screenReceiver = new BroadcastReceiver() {
                @Override public void onReceive(Context c, Intent i) {
                    String a = i != null ? i.getAction() : null;
                    if (Intent.ACTION_SCREEN_OFF.equals(a)) {
                        screenOff = true;   // the next tick already waits up to a minute
                    } else if (Intent.ACTION_SCREEN_ON.equals(a)) {
                        screenOff = false;
                        // Show the right time at once, then back to every second
                        if (prefs != null && prefs.getBoolean("running", false)) {
                            handler.removeCallbacks(tick);
                            handler.post(tick);
                        }
                    }
                }
            };
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_SCREEN_OFF);
            f.addAction(Intent.ACTION_SCREEN_ON);
            registerReceiver(screenReceiver, f);
        } catch (Exception ignored) {}
    }

    private void unregisterScreenWatcher() {
        try { if (screenReceiver != null) unregisterReceiver(screenReceiver); } catch (Exception ignored) {}
        screenReceiver = null;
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
        boolean enabled = FocusWebServer.isEnabled(this);   // the switch on the connection page
        FocusWebServer.setWifiOff(!on);
        FocusWebServer.setDisabled(!enabled);
        if (on && enabled) {
            if (webServer == null) startWebServer();
        } else if (webServer != null) {
            Log.i("TimerService", enabled ? "Wi-Fi off: stopping Focus WebServer" : "Link turned off: stopping Focus WebServer");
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
                boolean ringing = isRinging();
                stopAlarmOnly();
                if (!ringing) {
                    // Pressed after the sound was already over: just remove the card
                    try {
                        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                        if (nm != null) nm.cancel(NOTIF_END);
                    } catch (Exception ignored) {}
                }
                return START_STICKY;
            } else if (ACTION_START_STUDY.equals(act)) {
                stopAlarmOnly();
                cancelBreakEndedNotification();
                clearStudyEndNotice();
                clearOldCards(this);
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
                    broadcastWebState();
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
                broadcastWebState();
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

        // Alert screen first, then the sound right after it (no wait between them)
        showCompletionAlert(phase);
        playAlarmForPhase(phase);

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
        if (isRinging()) { pendingBreakCard = endedPhase; return; }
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

    /**
     * A new session started: removes the end-of-session card, the daily reminder's leftover card
     * and the separate cards of older versions, so only the timer card stays.
     */
    static void clearOldCards(Context c) {
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return;
            nm.cancel(NOTIF_END);
            nm.cancel(ReminderService.NOTIF_ID);
            for (int id : OLD_NOTIF_IDS) nm.cancel(id);
        } catch (Exception ignored) {}
    }

    /** The alert sound is over: replace the alarm card with a quiet "study session ended" card. */
    private boolean settleStudyEndNotice() {
        if (prefs == null || !prefs.getBoolean("study_end_pending", false)) return false;
        // The break already started by itself: no second card, the timer card says "study ended" for 10 minutes
        if (prefs.getBoolean("running", false) && prefs.getInt("phase", 0) != 0
                && !"free".equals(prefs.getString("timer_mode", "pomodoro"))) {
            long endAt = prefs.getLong("study_end_at", System.currentTimeMillis());
            prefs.edit().putBoolean("study_end_pending", false).putBoolean("study_end_shown", false)
                    .putLong("study_end_merged_until", endAt + 10 * 60000L).apply();
            refreshTimerNotificationNow();
            return false;
        }
        prefs.edit().putBoolean("study_end_pending", false).putBoolean("study_end_shown", true).apply();
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm == null) return false;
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
                if (left <= 0) { prefs.edit().putBoolean("study_end_shown", false).apply(); return false; }
                if (Build.VERSION.SDK_INT >= 26) b.setTimeoutAfter(left);
                else handler.postDelayed(this::clearStudyEndNotice, left);
            }
            nm.notify(NOTIF_STUDY_END, b.build());
            return true;
        } catch (Exception ignored) {}
        return false;
    }

    /** A new study session started (app or website): remove the "study session ended" card. */
    private void clearStudyEndNotice() {
        if (prefs != null) prefs.edit().putBoolean("study_end_pending", false).putBoolean("study_end_shown", false)
                .putLong("study_end_merged_until", 0L).apply();
        if (isRinging()) return;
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
        pendingBreakCard = 0;
        if (isRinging()) return; // same card as the ringing alert: it goes when the sound stops
        if (!breakEndedShown) return;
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
        // Small info chips on the alert screen: ended session length and its place in the cycle
        alertIntent.putExtra("ended_seconds", sessionDuration() / 1000);
        if (endedPhase == 0 && prefs != null) {
            int cycleLen = Math.max(1, prefs.getInt("long_after", 4));
            alertIntent.putExtra("cycle_len", cycleLen);
            alertIntent.putExtra("cycle_pos", (prefs.getInt("completed_sessions", 0) % cycleLen) + 1);
        }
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
        // Works straight from the notification: the service starts the timer without opening the app
        PendingIntent piAction1 = Build.VERSION.SDK_INT >= 26
                ? PendingIntent.getForegroundService(this, 102, action1Intent, piFlags)
                : PendingIntent.getService(this, 102, action1Intent, piFlags);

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
            for (int id : OLD_NOTIF_IDS) nm.cancel(id);
            pendingBreakCard = 0;
            breakEndedShown = false;
            nm.notify(NOTIF_END, b.build());
        }
        if (endedPhase == 0 && prefs != null) {
            // After the alert, a quiet "study session ended" card stays in the shade
            prefs.edit().putBoolean("study_end_pending", true)
                    .putBoolean("study_end_auto", prefs.getBoolean("auto_short", true))
                    .putLong("study_end_at", System.currentTimeMillis()).apply();
        }

        // Open the alert screen right away. Android allows it when the app is on screen, when the screen is off,
        // or when "display over other apps" is on; otherwise the full-screen notification above shows it.
        try { startActivity(alertIntent); } catch (Exception ignored) {}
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
                && !isRinging();   // stay silent while the alert sound plays
        java.util.List<String> keys = selectedAmbientKeys();
        if (!shouldPlay || keys.isEmpty()) {
            stopAmbientPlayback();
            return;
        }
        float volume = prefs.getFloat("ambient_volume", 0.70f);
        java.util.Iterator<java.util.Map.Entry<String, AmbientLoopPlayer>> it = ambientPlayers.entrySet().iterator();
        while (it.hasNext()) {
            java.util.Map.Entry<String, AmbientLoopPlayer> e = it.next();
            if (!keys.contains(e.getKey())) {
                e.getValue().stop();
                it.remove();
            }
        }
        for (String key : keys) {
            int rawRes = rawResForAmbientKey(key);
            if (rawRes == 0) continue;
            AmbientLoopPlayer p = ambientPlayers.get(key);
            if (p == null) {
                p = new AmbientLoopPlayer(this);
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
        for (AmbientLoopPlayer p : ambientPlayers.values()) {
            try { p.stop(); } catch (Exception ignored) {}
        }
        ambientPlayers.clear();
    }

    private void playAlarmForPhase(int endedPhase) {
        stopAmbientPlayback();
        stopAlarm();
        handler.removeCallbacks(alarmTimeoutRunnable);

        try {
            String soundKey = prefs != null ? prefs.getString("alert_sound_key", "sparkle") : "sparkle";
            int resId = rawResForSoundKey(soundKey);
            final float vol = prefs != null ? prefs.getFloat("alert_volume", 0.8f) : 0.8f;

            android.net.Uri uri;
            if ("device".equals(soundKey)) {
                // A tone picked from the phone's own sounds
                String u = prefs.getString("alert_device_uri", "");
                uri = u.isEmpty() ? android.media.RingtoneManager.getDefaultUri(android.media.RingtoneManager.TYPE_RINGTONE) : android.net.Uri.parse(u);
            } else {
                uri = AlertSound.raw(this, resId);
            }
            // Level comes from the app's slider, not from the phone's volume
            alarmPlayer = AlertSound.create(getApplicationContext(), uri, vol);
            if (alarmPlayer == null && "device".equals(soundKey)) {
                // The phone's own player can read tones the app can't open
                alarmTone = AlertSound.systemTone(getApplicationContext(), uri, vol, true);
                if (alarmTone != null) {
                    handler.postDelayed(alarmTimeoutRunnable, ALERT_RING_MS);
                    if (Build.VERSION.SDK_INT < 28) handler.postDelayed(toneLoop, 1000);
                    return;
                }
                alarmPlayer = AlertSound.create(getApplicationContext(), AlertSound.raw(this, R.raw.sparkle), vol);
            }
            if (alarmPlayer == null) {
                // The app's own sound through the same player as the ambient sounds
                int res = "device".equals(soundKey) ? R.raw.sparkle : resId;
                try {
                    float gain = AlertSound.applyLevel(getApplicationContext(), vol);
                    alarmExo = new AmbientLoopPlayer(getApplicationContext(), true);
                    alarmExo.play(res, gain);
                    handler.postDelayed(alarmTimeoutRunnable, ALERT_RING_MS);
                    return;
                } catch (Exception e) {
                    alarmExo = null;
                }
            }
            if (alarmPlayer == null) {
                stopAlarmOnly();
                return;
            }
            // Keeps ringing until the user stops it, at most 5 minutes
            alarmPlayer.setLooping(true);
            alarmPlayer.setOnErrorListener((mp, what, extra) -> { stopAlarmOnly(); return true; });
            alarmPlayer.start();
            handler.postDelayed(alarmTimeoutRunnable, ALERT_RING_MS);
        } catch (Exception ignored) {
            stopAlarmOnly();
        }
    }

    private void stopAlarmOnly() {
        boolean wasRinging = isRinging();
        handler.removeCallbacks(alarmTimeoutRunnable);
        stopAlarm();
        boolean posted = settleStudyEndNotice();
        if (pendingBreakCard > 0) {
            int ended = pendingBreakCard;
            pendingBreakCard = 0;
            if (prefs != null && !prefs.getBoolean("running", false)) {
                showBreakEndedNotification(ended, 0);
                posted = true;
            }
        }
        // Alert over and nothing replaces it: remove the alert card so it doesn't pile up
        if (wasRinging && !posted) {
            try {
                NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
                if (nm != null) nm.cancel(NOTIF_END);
            } catch (Exception ignored) {}
        }
        // The alert is over: bring back the ambient sounds if a study session is running
        handler.post(this::syncAmbientPlayback);
        try {
            sendBroadcast(new Intent(ACTION_ALERT_STOPPED));
        } catch (Exception ignored) {}
    }

    /** Phones older than Android 9 can't loop a phone tone: start it again when it ends. */
    private final Runnable toneLoop = new Runnable() {
        @Override public void run() {
            if (alarmTone == null) return;
            try { if (!alarmTone.isPlaying()) alarmTone.play(); } catch (Exception ignored) {}
            handler.postDelayed(this, 1000);
        }
    };

    private void stopAlarm() {
        handler.removeCallbacks(toneLoop);
        if (alarmTone != null) {
            try { alarmTone.stop(); } catch (Exception ignored) {}
            alarmTone = null;
        }
        if (alarmExo != null) {
            try { alarmExo.stop(); } catch (Exception ignored) {}
            alarmExo = null;
        }
        if (alarmPlayer != null) {
            try {
                if (alarmPlayer.isPlaying()) alarmPlayer.stop();
                alarmPlayer.release();
            } catch (Exception ignored) {}
            alarmPlayer = null;
        }
        AlertSound.restore(this);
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
        PendingIntent piToggle = (!isRunning && Build.VERSION.SDK_INT >= 26)
                ? PendingIntent.getForegroundService(this, 1, toggleIntent, piFlags)
                : PendingIntent.getService(this, 1, toggleIntent, piFlags);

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
        // Study ended and the break started by itself: say it here instead of a second card (10 minutes)
        if (!isFree && prefs != null && prefs.getInt("phase", 0) != 0
                && System.currentTimeMillis() < prefs.getLong("study_end_merged_until", 0L)) {
            b.setSubText("✓ انتهت جلسة المذاكرة");
        }


        if (Build.VERSION.SDK_INT >= 21) {
            b.setVisibility(Notification.VISIBILITY_PUBLIC);
        }
        if (Build.VERSION.SDK_INT >= 16) {
            b.setPriority(Notification.PRIORITY_HIGH);
            java.util.List<Notification.Action> acts = new java.util.ArrayList<>();
            // Right: متابعة / بدء / إيقاف مؤقت
            acts.add(new Notification.Action(isRunning ? R.drawable.ic_pause : R.drawable.ic_play,
                        isRunning ? "إيقاف مؤقت" : (sessionNotStarted() ? "ابدأ" : "متابعة"), piToggle));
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
                // One speaker only: the emoji label, no second icon next to it
                acts.add(new Notification.Action(0, ambOn ? "🔊" : "🔇", piAmb));
            }
            // The system draws the buttons in its own direction: right-to-left on an Arabic phone (first button
            // on the far right), left-to-right on an English one. Reverse only on a left-to-right phone so
            // start / continue / pause is always far right and hide is far left (or in the middle with the speaker)
            boolean systemRtl = false;
            if (Build.VERSION.SDK_INT >= 17) {
                try {
                    systemRtl = android.content.res.Resources.getSystem().getConfiguration().getLayoutDirection()
                            == android.view.View.LAYOUT_DIRECTION_RTL;
                } catch (Exception ignored) {}
            }
            if (!systemRtl) java.util.Collections.reverse(acts);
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
        unregisterScreenWatcher();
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
                    @Override public void onActionReset(String scope) { handleWebReset(scope); }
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
        if (FocusWebServer.getConnectedCount() == 0) return;   // no tab open: nothing to send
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
        clearOldCards(this);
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

    private void handleWebReset(String scope) {
        boolean isFree = prefs != null && "free".equals(prefs.getString("timer_mode", "pomodoro"));
        handler.removeCallbacks(tick);
        stopAmbientPlayback();
        stopAlarmOnly();
        applyReset(this, prefs, !"session".equals(scope));
        updateTimerNotification(isFree ? formatFreeTime(0) : clock(sessionDuration()), false);
        broadcastWebState();
    }

    /**
     * Reset from the "إعادة ضبط المؤقت؟" dialog, on the phone or the website.
     * wholeCycle = back to the first study session with the session dots cleared;
     * otherwise only the current session goes back to its start. The time already spent is kept in the log.
     * Nothing starts until the user presses start.
     */
    static void applyReset(Context c, SharedPreferences p, boolean wholeCycle) {
        if (p == null) return;
        long now = System.currentTimeMillis();
        boolean running = p.getBoolean("running", false);
        SharedPreferences.Editor ed = p.edit();
        if ("free".equals(p.getString("timer_mode", "pomodoro"))) {
            SessionLog.recordFreeIfAny(c, p);
            ed.putBoolean("running", false).putLong("free_elapsed_ms", 0L).putLong("free_start_at", 0L);
            if (wholeCycle) ed.putInt("completed_sessions", 0).putInt("completed_cycles", 0);
            ed.apply();
            return;
        }
        int phase = p.getInt("phase", 0);
        long stored = p.getLong("session_duration_ms", 0L);
        long total = stored > 0 ? stored : resetMinutes(p, phase) * 60000L;
        long left = running ? Math.max(0, p.getLong("end_at", now) - now) : p.getLong("remaining_ms", total);
        long spent = Math.max(0, Math.min(total, total - left));
        String type = phase == 0 ? "focus" : (phase == 1 ? "short_break" : "long_break");
        SessionLog.record(c, type, spent / 1000, true);
        int next = wholeCycle ? 0 : phase;
        long d = resetMinutes(p, next) * 60000L;
        ed.putInt("phase", next).putBoolean("running", false).putLong("end_at", 0L)
                .putLong("remaining_ms", d).putLong("session_duration_ms", d);
        if (wholeCycle) ed.putInt("completed_sessions", 0).putInt("completed_cycles", 0);
        ed.apply();
    }

    private static int resetMinutes(SharedPreferences p, int phase) {
        if (phase == 0) return p.getInt("study_minutes", 25);
        if (phase == 1) return p.getInt("short_minutes", 5);
        return p.getInt("long_minutes", 15);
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
