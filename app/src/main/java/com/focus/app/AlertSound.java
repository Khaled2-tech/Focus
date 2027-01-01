package com.focus.app;

import android.content.Context;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Build;

/**
 * Alert sounds play on the alarm channel at the level of the app's slider, not the phone's media volume:
 * slider at the end = loudest the phone can play, in the middle = half, and so on.
 * The phone's own alarm volume is put back as soon as the sound stops.
 */
final class AlertSound {
    private static int savedAlarmVolume = -1;

    private AlertSound() {}

    static Uri raw(Context c, int resId) {
        return Uri.parse("android.resource://" + c.getPackageName() + "/" + resId);
    }

    /** Ready-to-start player for the sound at the given slider level (0..1), or null if it can't be opened. */
    static MediaPlayer create(Context c, Uri uri, float level) {
        if (uri == null) return null;
        Context app = c.getApplicationContext();
        MediaPlayer mp = open(app, uri, 0);
        if (mp == null) mp = open(app, uri, 1);
        if (mp == null) mp = open(app, uri, 2);
        if (mp == null) return null;
        float gain = applyLevel(c, level);
        mp.setVolume(gain, gain);
        return mp;
    }

    /** Ready player on the alarm channel at the phone's own alarm volume (daily reminder), or null. */
    static MediaPlayer openPlain(Context c, Uri uri) {
        if (uri == null) return null;
        Context app = c.getApplicationContext();
        MediaPlayer mp = open(app, uri, 0);
        if (mp == null) mp = open(app, uri, 1);
        if (mp == null) mp = open(app, uri, 2);
        return mp;
    }

    /**
     * way 0: sounds of the app are read straight from the app package (no file path or permission involved);
     *        other sounds through the system's uri reader.
     * way 1: the file is opened through the content resolver (files picked from storage, ringtones).
     * way 2: the plain uri, as a last try.
     */
    private static MediaPlayer open(Context app, Uri uri, int way) {
        MediaPlayer mp = new MediaPlayer();
        android.content.res.AssetFileDescriptor afd = null;
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            } else {
                mp.setAudioStreamType(AudioManager.STREAM_ALARM);
            }
            int resId = rawId(app, uri);
            if (way == 0) {
                if (resId != 0) {
                    afd = app.getResources().openRawResourceFd(resId);
                    mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getLength());
                } else {
                    mp.setDataSource(app, uri);
                }
            } else if (way == 1) {
                if (resId != 0) throw new IllegalStateException("app sound already tried");
                afd = app.getContentResolver().openAssetFileDescriptor(uri, "r");
                if (afd == null) throw new IllegalStateException("no file");
                if (afd.getDeclaredLength() < 0) mp.setDataSource(afd.getFileDescriptor());
                else mp.setDataSource(afd.getFileDescriptor(), afd.getStartOffset(), afd.getDeclaredLength());
            } else {
                mp.setDataSource(uri.toString());
            }
            mp.prepare();
            return mp;
        } catch (Throwable e) {
            try { mp.release(); } catch (Exception ignored) {}
            return null;
        } finally {
            if (afd != null) try { afd.close(); } catch (Exception ignored) {}
        }
    }

    /** android.resource://<this app>/<number> -> the number, otherwise 0. */
    private static int rawId(Context app, Uri uri) {
        try {
            if (!"android.resource".equals(uri.getScheme())) return 0;
            if (!app.getPackageName().equals(uri.getAuthority())) return 0;
            java.util.List<String> seg = uri.getPathSegments();
            if (seg.size() != 1) return 0;
            return Integer.parseInt(seg.get(0));
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * Last resort for a phone tone the player can't open (for example a tone the app has no right to read):
     * the phone's own ringtone player plays it. Null if that fails too.
     */
    static android.media.Ringtone systemTone(Context c, Uri uri, float level, boolean loop) {
        if (uri == null || rawId(c.getApplicationContext(), uri) != 0) return null;
        try {
            android.media.Ringtone r = android.media.RingtoneManager.getRingtone(c.getApplicationContext(), uri);
            if (r == null) return null;
            if (Build.VERSION.SDK_INT >= 21) {
                r.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            } else {
                r.setStreamType(AudioManager.STREAM_ALARM);
            }
            float gain = applyLevel(c, level);
            if (Build.VERSION.SDK_INT >= 28) {
                r.setVolume(gain);
                r.setLooping(loop);
            }
            r.play();
            return r;
        } catch (Exception e) {
            return null;
        }
    }

    /** Sets the alarm channel to the slider level; returns the extra fine gain for the player. */
    static synchronized float applyLevel(Context c, float level) {
        level = Math.max(0f, Math.min(1f, level));
        try {
            AudioManager am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (am == null) return level;
            int max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM);
            if (max <= 0) return level;
            if (savedAlarmVolume < 0) savedAlarmVolume = am.getStreamVolume(AudioManager.STREAM_ALARM);
            int steps = (int) Math.ceil(level * max);
            am.setStreamVolume(AudioManager.STREAM_ALARM, steps, 0);
            return steps == 0 ? 0f : Math.min(1f, (level * max) / steps);
        } catch (Exception e) {
            return level;
        }
    }

    /** Puts the phone's alarm volume back the way it was. */
    static synchronized void restore(Context c) {
        if (savedAlarmVolume < 0) return;
        try {
            AudioManager am = (AudioManager) c.getApplicationContext().getSystemService(Context.AUDIO_SERVICE);
            if (am != null) am.setStreamVolume(AudioManager.STREAM_ALARM, savedAlarmVolume, 0);
        } catch (Exception ignored) {}
        savedAlarmVolume = -1;
    }
}
