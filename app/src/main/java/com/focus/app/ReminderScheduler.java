package com.focus.app;

import android.app.AlarmManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;

import java.util.Calendar;

/** Daily study reminder: schedules the next ring at the chosen time (prefs: reminder_*). */
public final class ReminderScheduler {
    public static final String ACTION_REMINDER_FIRE = "com.focus.app.ACTION_REMINDER_FIRE";
    private ReminderScheduler() {}

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("focus_prefs", Context.MODE_PRIVATE); }

    static boolean isEnabled(Context c) { return prefs(c).getBoolean("reminder_enabled", false); }
    static int hour(Context c) { return prefs(c).getInt("reminder_hour", 20); }
    static int minute(Context c) { return prefs(c).getInt("reminder_minute", 0); }

    /** "8:05 مساءً" */
    static String label(int h, int m) {
        int h12 = h % 12 == 0 ? 12 : h % 12;
        return h12 + ":" + (m < 10 ? "0" + m : String.valueOf(m)) + (h < 12 ? " صباحًا" : " مساءً");
    }

    private static PendingIntent firePi(Context c) {
        Intent i = new Intent(c, ReminderReceiver.class);
        i.setAction(ACTION_REMINDER_FIRE);
        int flags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getBroadcast(c, 7300, i, flags);
    }

    static long nextTrigger(Context c) {
        Calendar cal = Calendar.getInstance();
        cal.set(Calendar.HOUR_OF_DAY, hour(c));
        cal.set(Calendar.MINUTE, minute(c));
        cal.set(Calendar.SECOND, 0);
        cal.set(Calendar.MILLISECOND, 0);
        if (cal.getTimeInMillis() <= System.currentTimeMillis() + 1000) cal.add(Calendar.DAY_OF_YEAR, 1);
        // Rest days get no reminder: move on to the next study day
        for (int i = 0; i < 7 && RestDays.isRestDay(c, cal); i++) cal.add(Calendar.DAY_OF_YEAR, 1);
        if (RestDays.isRestDay(c, cal)) return -1;
        return cal.getTimeInMillis();
    }

    /** Cancels any pending reminder, then schedules the next one when the switch is on. */
    public static void schedule(Context c) {
        AlarmManager am = (AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        PendingIntent pi = firePi(c);
        am.cancel(pi);
        if (!isEnabled(c)) return;
        long at = nextTrigger(c);
        if (at < 0) return;   // every day is a rest day
        try {
            if (Build.VERSION.SDK_INT >= 21) {
                Intent open = new Intent(c, SettingsActivity.class);
                open.putExtra(SettingsActivity.EXTRA_PAGE, SettingsActivity.PAGE_REMINDER);
                int flags = PendingIntent.FLAG_UPDATE_CURRENT;
                if (Build.VERSION.SDK_INT >= 23) flags |= PendingIntent.FLAG_IMMUTABLE;
                PendingIntent show = PendingIntent.getActivity(c, 7301, open, flags);
                am.setAlarmClock(new AlarmManager.AlarmClockInfo(at, show), pi);
            } else {
                am.setExact(AlarmManager.RTC_WAKEUP, at, pi);
            }
        } catch (Exception e) {
            try {
                if (Build.VERSION.SDK_INT >= 23) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pi);
                else am.set(AlarmManager.RTC_WAKEUP, at, pi);
            } catch (Exception ignored) {}
        }
    }
}
