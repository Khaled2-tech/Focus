package com.focus.app;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.os.Build;

/** Fires the study reminder, and re-schedules it after reboot or a clock/time-zone change. */
public class ReminderReceiver extends BroadcastReceiver {
    @Override public void onReceive(Context context, Intent intent) {
        String a = intent != null ? intent.getAction() : null;
        if (ReminderScheduler.ACTION_REMINDER_FIRE.equals(a)) {
            if (!ReminderScheduler.isEnabled(context)) return;
            // A rest day: no reminder today, only schedule the next study day
            if (RestDays.isRestToday(context)) { ReminderScheduler.schedule(context); return; }
            Intent s = new Intent(context, ReminderService.class);
            s.setAction(ReminderService.ACTION_RING);
            try {
                if (Build.VERSION.SDK_INT >= 26) context.startForegroundService(s); else context.startService(s);
            } catch (Exception ignored) {}
            // Tomorrow, same time
            ReminderScheduler.schedule(context);
        } else {
            ReminderScheduler.schedule(context);
        }
    }
}
