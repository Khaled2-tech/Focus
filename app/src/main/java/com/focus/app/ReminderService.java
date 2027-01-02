package com.focus.app;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.PowerManager;

/**
 * Plays the chosen device alarm sound at the reminder time and shows a Focus notification
 * ("حان الوقت لبدء المذاكرة") with two buttons: أوقف الصوت / بدء جلسة مذاكرة.
 * The sound stops by itself after 3 minutes.
 */
public class ReminderService extends Service {
    public static final String ACTION_RING = "com.focus.app.REMINDER_RING";
    public static final String ACTION_STOP_SOUND = "com.focus.app.REMINDER_STOP_SOUND";
    public static final String ACTION_START_STUDY = "com.focus.app.REMINDER_START_STUDY";
    public static final String ACTION_DISMISS = "com.focus.app.REMINDER_DISMISS";
    /** Sent when ringing ends so the full-screen reminder closes itself. */
    public static final String ACTION_RING_ENDED = "com.focus.app.REMINDER_RING_ENDED";
    private static final String CHANNEL = "focus_reminder";
    static final int NOTIF_ID = 40;
    private static final long RING_MS = 3 * 60 * 1000L;

    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable autoStop = this::finishRinging;
    private MediaPlayer player;
    private android.media.Ringtone tone;
    private PowerManager.WakeLock wakeLock;

    @Override public IBinder onBind(Intent intent) { return null; }

    static Uri soundUri(Context c) {
        String s = ReminderScheduler.prefs(c).getString("reminder_sound_uri", "");
        if (s != null && !s.isEmpty()) return Uri.parse(s);
        Uri u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM);
        if (u == null) u = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION);
        return u;
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        String a = intent != null ? intent.getAction() : null;
        createChannel();
        if (ACTION_STOP_SOUND.equals(a)) {
            finishRinging();
        } else if (ACTION_START_STUDY.equals(a)) {
            stopSound();
            cancelNotification();
            try {
                Intent t = new Intent(this, TimerService.class);
                t.setAction(TimerService.ACTION_START_STUDY);
                if (Build.VERSION.SDK_INT >= 26) startForegroundService(t); else startService(t);
            } catch (Exception ignored) {}
            stopSelf();
        } else if (ACTION_DISMISS.equals(a)) {
            stopSound();
            cancelNotification();
            stopSelf();
        } else {
            boolean busy = studying();
            // No full-screen reminder when already studying
            startForeground(NOTIF_ID, build(!busy));
            if (busy) {
                // Already studying at reminder time: no ringing, the card just goes away
                cancelNotification();
                stopSelf();
            } else {
                startSound();
            }
        }
        return START_NOT_STICKY;
    }

    private PendingIntent servicePi(String action, int code) {
        Intent i = new Intent(this, ReminderService.class);
        i.setAction(action);
        int f = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) f |= PendingIntent.FLAG_IMMUTABLE;
        return Build.VERSION.SDK_INT >= 26 && ACTION_START_STUDY.equals(action)
                ? PendingIntent.getForegroundService(this, code, i, f)
                : PendingIntent.getService(this, code, i, f);
    }

    private Notification build(boolean ringing) {
        int f = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) f |= PendingIntent.FLAG_IMMUTABLE;
        Intent open = new Intent(this, MainActivity.class);
        open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent piOpen = PendingIntent.getActivity(this, 7310, open, f);

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CHANNEL)
                : new Notification.Builder(this);
        b.setSmallIcon(R.drawable.ic_focus_logo)
         .setContentTitle("⏰ حان الوقت لبدء المذاكرة")
         .setContentText(ringing ? "Focus • تذكير المذاكرة" : "Focus • ابدأ جلسة مذاكرة الآن")
         .setContentIntent(piOpen)
         .setDeleteIntent(servicePi(ACTION_DISMISS, 7313))
         .setOngoing(ringing)
         .setAutoCancel(!ringing)
         .setOnlyAlertOnce(true);
        if (Build.VERSION.SDK_INT >= 21) {
            b.setVisibility(Notification.VISIBILITY_PUBLIC);
            b.setCategory(Notification.CATEGORY_ALARM);
            b.setColor(0xFF5146D8);
        }
        if (Build.VERSION.SDK_INT >= 17) { b.setShowWhen(true); b.setWhen(System.currentTimeMillis()); }
        b.setPriority(Notification.PRIORITY_HIGH);
        // Same place as "متابعة" in the session notification
        if (ringing) {
            // Full-screen reminder over the lock screen (same as the session alert)
            Intent full = new Intent(this, ReminderAlertActivity.class);
            full.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            b.setFullScreenIntent(PendingIntent.getActivity(this, 7314, full, f), true);
        }
        if (ringing) b.addAction(R.drawable.ic_volume_off, "أوقف الصوت", servicePi(ACTION_STOP_SOUND, 7311));
        b.addAction(R.drawable.ic_play, "بدء جلسة مذاكرة", servicePi(ACTION_START_STUDY, 7312));
        return b.build();
    }

    private void startSound() {
        stopSound();
        try {
            PowerManager pm = (PowerManager) getSystemService(POWER_SERVICE);
            if (pm != null) {
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "Focus:Reminder");
                wakeLock.acquire(RING_MS + 10000L);
            }
        } catch (Exception ignored) {}
        try {
            // Same opener as the alert sound: app sounds, phone ringtones and files picked from storage
            player = AlertSound.openPlain(this, soundUri(this));
            if (player == null) throw new IllegalStateException("can't open the chosen sound");
            player.setLooping(true);
            player.setOnErrorListener((mp, what, extra) -> { finishRinging(); return true; });
            player.start();
        } catch (Exception e) {
            try { if (player != null) player.release(); } catch (Exception ignored) {}
            player = null;
            // The phone's own tone player can read tones the app can't open
            try {
                tone = RingtoneManager.getRingtone(this, soundUri(this));
                if (tone != null) {
                    if (Build.VERSION.SDK_INT >= 21) tone.setAudioAttributes(new AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build());
                    if (Build.VERSION.SDK_INT >= 28) tone.setLooping(true);
                    tone.play();
                    handler.removeCallbacks(autoStop);
                    handler.postDelayed(autoStop, RING_MS);
                    return;
                }
            } catch (Exception ignored) { tone = null; }
            // Fall back to the default alarm sound
            try {
                player = AlertSound.openPlain(this, RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM));
                if (player != null) { player.setLooping(true); player.start(); }
            } catch (Exception ignored) {}
        }
        handler.removeCallbacks(autoStop);
        handler.postDelayed(autoStop, RING_MS);
    }

    private void stopSound() {
        handler.removeCallbacks(autoStop);
        if (tone != null) { try { tone.stop(); } catch (Exception ignored) {} tone = null; }
        if (player != null) {
            try { player.stop(); } catch (Exception ignored) {}
            try { player.release(); } catch (Exception ignored) {}
            player = null;
        }
        try { if (wakeLock != null && wakeLock.isHeld()) wakeLock.release(); } catch (Exception ignored) {}
    }

    /** Sound off (button or after 3 minutes): keep a quiet card with "بدء جلسة مذاكرة". */
    private void finishRinging() {
        stopSound();
        closeAlertScreen();
        try { stopForeground(true); } catch (Exception ignored) {}
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.notify(NOTIF_ID, build(false));
        } catch (Exception ignored) {}
        stopSelf();
    }

    private void closeAlertScreen() {
        try { sendBroadcast(new Intent(ACTION_RING_ENDED).setPackage(getPackageName())); } catch (Exception ignored) {}
    }

    private void cancelNotification() {
        closeAlertScreen();
        try { stopForeground(true); } catch (Exception ignored) {}
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.cancel(NOTIF_ID);
        } catch (Exception ignored) {}
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null || nm.getNotificationChannel(CHANNEL) != null) return;
        NotificationChannel ch = new NotificationChannel(CHANNEL, "تذكير المذاكرة", NotificationManager.IMPORTANCE_HIGH);
        ch.setDescription("تنبيه يومي في الوقت الذي تختاره لبدء المذاكرة");
        ch.setSound(null, null);   // the chosen alarm sound is played by the app
        ch.enableVibration(false);
        ch.setLockscreenVisibility(Notification.VISIBILITY_PUBLIC);
        ch.setBypassDnd(true);
        nm.createNotificationChannel(ch);
    }

    /** A study session (or free focus) is running right now. */
    private boolean studying() {
        android.content.SharedPreferences p = ReminderScheduler.prefs(this);
        if (!p.getBoolean("running", false)) return false;
        return "free".equals(p.getString("timer_mode", "pomodoro")) || p.getInt("phase", 0) == 0;
    }

    @Override public void onDestroy() {
        stopSound();
        super.onDestroy();
    }
}
