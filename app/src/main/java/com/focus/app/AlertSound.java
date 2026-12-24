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
        MediaPlayer mp = new MediaPlayer();
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                mp.setAudioAttributes(new AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build());
            } else {
                mp.setAudioStreamType(AudioManager.STREAM_ALARM);
            }
            mp.setDataSource(c.getApplicationContext(), uri);
            mp.prepare();
        } catch (Exception e) {
            try { mp.release(); } catch (Exception ignored) {}
            return null;
        }
        float gain = applyLevel(c, level);
        mp.setVolume(gain, gain);
        return mp;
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
