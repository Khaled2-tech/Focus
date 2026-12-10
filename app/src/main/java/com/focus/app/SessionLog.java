package com.focus.app;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashSet;
import java.util.Set;

/**
 * Permanent history of finished study sessions and breaks.
 * Shared by the phone app and the Focus web page (the tablet uploads the
 * sessions it ran on its own, the phone sends the full history back).
 *
 * Each entry: {id, type: focus|short_break|long_break|free, seconds, end (ms), src: app|web}
 */
public final class SessionLog {
    private static final String PREFS = "focus_history";
    private static final String KEY = "sessions";
    /** When the stored log goes over ~1 MB, the oldest sessions already saved on the tablet are cleared. */
    private static final int MAX_CHARS = 1024 * 1024;

    public interface Listener { void onSessionsAdded(JSONArray added); }
    private static volatile Listener listener;

    private SessionLog() {}

    public static void setListener(Listener l) { listener = l; }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    public static synchronized JSONArray all(Context c) {
        try {
            return new JSONArray(prefs(c).getString(KEY, "[]"));
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    /** Phase index used by the app: 0 study, 1 short break, 2 long break. */
    public static void recordPhase(Context c, int phase, long seconds) {
        String type = phase == 0 ? "focus" : (phase == 1 ? "short_break" : "long_break");
        record(c, type, seconds);
    }

    public static void record(Context c, String type, long seconds) {
        record(c, type, seconds, false);
    }

    /** partial = study time kept when the timer is reset mid-session (counts as focus time, not as a session). */
    public static void record(Context c, String type, long seconds, boolean partial) {
        if (seconds < 60) return; // ignore anything shorter than a minute
        try {
            long now = System.currentTimeMillis();
            JSONObject e = new JSONObject();
            e.put("id", "a-" + now + "-" + (int) (Math.random() * 100000));
            e.put("type", type);
            e.put("seconds", seconds);
            e.put("end", now);
            e.put("src", "app");
            if (partial) e.put("partial", true);
            JSONArray one = new JSONArray();
            one.put(e);
            merge(c, one);
        } catch (Exception ignored) {}
    }

    /** Saves the free-focus time on the clock (if any) before it gets cleared. */
    public static void recordFreeIfAny(Context c, SharedPreferences timerPrefs) {
        if (timerPrefs == null) return;
        if (!"free".equals(timerPrefs.getString("timer_mode", "pomodoro"))) return;
        long now = System.currentTimeMillis();
        boolean running = timerPrefs.getBoolean("running", false);
        long elapsed = running
                ? Math.max(0, now - timerPrefs.getLong("free_start_at", now))
                : timerPrefs.getLong("free_elapsed_ms", 0L);
        record(c, "free", elapsed / 1000);
    }

    /** The tablet confirmed these sessions are saved there: mark them, then free space if the log is over 1 MB. */
    public static void markSynced(Context c, JSONArray ids) {
        if (ids == null || ids.length() == 0) return;
        synchronized (SessionLog.class) {
            try {
                Set<String> set = new HashSet<>();
                for (int i = 0; i < ids.length(); i++) set.add(ids.optString(i, ""));
                JSONArray current = all(c);
                boolean changed = false;
                for (int i = 0; i < current.length(); i++) {
                    JSONObject o = current.optJSONObject(i);
                    if (o != null && !o.optBoolean("synced", false) && set.contains(o.optString("id"))) {
                        o.put("synced", true);
                        changed = true;
                    }
                }
                if (!changed) return;
                current = trim(current);
                prefs(c).edit().putString(KEY, current.toString()).apply();
            } catch (Exception ignored) {}
        }
    }

    /** Removes the oldest sessions that the tablet already has until the log is under MAX_CHARS.
     *  Sessions the tablet hasn't confirmed are never removed. */
    private static JSONArray trim(JSONArray current) {
        int total = current.toString().length();
        if (total <= MAX_CHARS) return current;
        boolean[] drop = new boolean[current.length()];
        for (int i = 0; i < current.length() && total > MAX_CHARS; i++) {
            JSONObject o = current.optJSONObject(i);
            if (o == null || !o.optBoolean("synced", false)) continue;
            drop[i] = true;
            total -= o.toString().length() + 1;
        }
        JSONArray kept = new JSONArray();
        for (int i = 0; i < current.length(); i++) if (!drop[i]) kept.put(current.opt(i));
        return kept;
    }

    /** Adds entries that are not stored yet (matched by id). Returns the new ones. */
    public static JSONArray merge(Context c, JSONArray incoming) {
        JSONArray added = new JSONArray();
        synchronized (SessionLog.class) {
            try {
                JSONArray current = all(c);
                Set<String> ids = new HashSet<>();
                for (int i = 0; i < current.length(); i++) {
                    JSONObject o = current.optJSONObject(i);
                    if (o != null) ids.add(o.optString("id"));
                }
                for (int i = 0; i < incoming.length(); i++) {
                    JSONObject o = incoming.optJSONObject(i);
                    if (o == null) continue;
                    String id = o.optString("id", "");
                    String type = o.optString("type", "");
                    long secs = o.optLong("seconds", 0);
                    long end = o.optLong("end", 0);
                    if (id.isEmpty() || ids.contains(id) || secs <= 0 || end <= 0) continue;
                    if (!type.equals("focus") && !type.equals("free")
                            && !type.equals("short_break") && !type.equals("long_break")) continue;
                    JSONObject clean = new JSONObject();
                    clean.put("id", id);
                    clean.put("type", type);
                    clean.put("seconds", secs);
                    clean.put("end", end);
                    clean.put("src", o.optString("src", "web"));
                    if (o.optBoolean("partial", false)) clean.put("partial", true);
                    current.put(clean);
                    added.put(clean);
                    ids.add(id);
                }
                if (added.length() == 0) return added;
                current = trim(current);
                prefs(c).edit().putString(KEY, current.toString()).apply();
            } catch (Exception ignored) {
                return added;
            }
        }
        Listener l = listener;
        if (l != null && added.length() > 0) {
            try { l.onSessionsAdded(added); } catch (Exception ignored) {}
        }
        return added;
    }
}
