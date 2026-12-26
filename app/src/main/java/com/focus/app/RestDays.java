package com.focus.app;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.List;

/**
 * "أيام الراحة": days of the week that are a day off from studying.
 * prefs: rest_enabled (bool), rest_days ("6,5" = Saturday, Friday; numbers as JavaScript getDay: 0 Sunday … 6 Saturday),
 * rest_changed_at (newest change wins between the phone and the website).
 * On a rest day: no study reminder, and the day is left out of the stats unless a session was made on it.
 */
public final class RestDays {
    private RestDays() {}

    /** Saturday → Friday, as shown in the card. */
    public static final int[] ORDER = {6, 0, 1, 2, 3, 4, 5};
    public static final String[] LETTERS = {"س", "ح", "ن", "ث", "ر", "خ", "ج"};
    public static final String[] NAMES = {"السبت", "الأحد", "الاثنين", "الثلاثاء", "الأربعاء", "الخميس", "الجمعة"};

    static SharedPreferences prefs(Context c) { return c.getSharedPreferences("focus_prefs", Context.MODE_PRIVATE); }

    public static boolean isEnabled(Context c) { return prefs(c).getBoolean("rest_enabled", false); }

    public static List<Integer> days(Context c) { return parse(prefs(c).getString("rest_days", "")); }

    static List<Integer> parse(String raw) {
        List<Integer> out = new ArrayList<>();
        if (raw == null) return out;
        for (String s : raw.split(",")) {
            try {
                int d = Integer.parseInt(s.trim());
                if (d >= 0 && d <= 6 && !out.contains(d)) out.add(d);
            } catch (Exception ignored) {}
        }
        return out;
    }

    static String join(List<Integer> days) {
        StringBuilder b = new StringBuilder();
        for (int d : days) { if (b.length() > 0) b.append(','); b.append(d); }
        return b.toString();
    }

    /** 0 Sunday … 6 Saturday */
    public static int jsDay(Calendar cal) { return cal.get(Calendar.DAY_OF_WEEK) - 1; }

    public static boolean isRestDay(Context c, Calendar cal) {
        return isEnabled(c) && days(c).contains(jsDay(cal));
    }

    public static boolean isRestDay(Context c, long ms) {
        Calendar cal = Calendar.getInstance();
        cal.setTimeInMillis(ms);
        return isRestDay(c, cal);
    }

    public static boolean isRestToday(Context c) { return isRestDay(c, Calendar.getInstance()); }

    /** Every day of the week is a rest day (the reminder then has nothing to ring for). */
    public static boolean allWeek(Context c) { return isEnabled(c) && days(c).size() >= 7; }
}
