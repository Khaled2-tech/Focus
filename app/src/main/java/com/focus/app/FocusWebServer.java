package com.focus.app;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.res.AssetManager;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.io.InputStream;
import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import fi.iki.elonen.NanoHTTPD;
import fi.iki.elonen.NanoWSD;

public class FocusWebServer extends NanoWSD {
    private static final String TAG = "FocusWebServer";
    public static final int PORT = 8080;

    public interface ActionListener {
        void onActionStart(String phase, String timerMode);
        void onActionSetPhase(String phase);
        void onActionPause();
        /** scope: "session" = this session only, "cycle" = the whole cycle. */
        void onActionReset(String scope);
        void onActionAddTime(long addSeconds);
        void onActionSkip();
        void onActionSetMode(String mode);
        JSONObject onRequestSyncState();
    }

    private final Context context;
    private final ActionListener listener;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService sendExecutor = Executors.newSingleThreadExecutor();
    private final Set<FocusSocket> activeSockets = Collections.newSetFromMap(new ConcurrentHashMap<>());

    public FocusWebServer(Context context, ActionListener listener) {
        super(PORT);
        this.context = context.getApplicationContext();
        this.listener = listener;
        prefs().registerOnSharedPreferenceChangeListener(prefsListener);
        // PING runs only while a tab is connected (see addSocket / removeSocket)
    }

    private SharedPreferences prefs() { return context.getSharedPreferences("focus_prefs", Context.MODE_PRIVATE); }

    @Override
    public void stop() {
        try { prefs().unregisterOnSharedPreferenceChangeListener(prefsListener); } catch (Exception ignored) {}
        mainHandler.removeCallbacks(keepAlive);
        mainHandler.removeCallbacks(ambientBroadcast);
        mainHandler.removeCallbacks(alertBroadcast);
        mainHandler.removeCallbacks(restBroadcast);
        super.stop();
    }

    /* ---------- keep the link open (a quiet socket must not look dead) ---------- */
    private final Runnable keepAlive = new Runnable() {
        @Override public void run() {
            if (activeSockets.isEmpty()) return;
            sendToAll(simpleMsg("PING", new JSONObject()));
            mainHandler.postDelayed(this, 4000);
        }
    };

    private String simpleMsg(String type, JSONObject payload) {
        try {
            JSONObject msg = new JSONObject();
            msg.put("type", type);
            msg.put("payload", payload);
            msg.put("timestamp", System.currentTimeMillis());
            msg.put("serverNow", System.currentTimeMillis());
            return msg.toString();
        } catch (Exception e) { return null; }
    }

    /** All frames leave from one background thread, in order (never from the main thread). */
    private void sendToAll(String str) {
        if (str == null || activeSockets.isEmpty()) return;
        sendExecutor.execute(() -> {
            for (FocusSocket s : activeSockets) {
                if (s.isOpen()) {
                    try { s.send(str); } catch (Exception e) { Log.w(TAG, "send failed", e); }
                }
            }
        });
    }

    private void sendToOne(FocusSocket socket, String str) {
        if (str == null) return;
        sendExecutor.execute(() -> {
            try { if (socket.isOpen()) socket.send(str); } catch (Exception e) { Log.w(TAG, "send failed", e); }
        });
    }

    /* ---------- ambience + alert sound shared with the website (the newest change wins) ---------- */
    private volatile long suppressAmbientUntil = 0, suppressAlertUntil = 0, suppressRestUntil = 0;
    private final Runnable restBroadcast = () -> sendToAll(restStateMsg());

    private final Runnable ambientBroadcast = () -> sendToAll(ambientStateMsg());
    private final Runnable alertBroadcast = () -> sendToAll(alertStateMsg());
    private final SharedPreferences.OnSharedPreferenceChangeListener prefsListener = (sp, key) -> {
        if (key == null) return;
        long now = System.currentTimeMillis();
        if (key.equals("ambient_sound_key") || key.equals("ambient_play_enabled") || key.equals("ambient_volume")
                || key.startsWith("ambient_vol_")) {
            if (now < suppressAmbientUntil) return;            // this change came from the website
            sp.edit().putLong("ambient_changed_at", now).apply();
            mainHandler.removeCallbacks(ambientBroadcast);
            mainHandler.postDelayed(ambientBroadcast, 120);
        } else if (key.equals("alert_sound_key") || key.equals("alert_volume_percent") || key.equals("alert_device_uri")) {
            if (now < suppressAlertUntil) return;
            sp.edit().putLong("alert_changed_at", now).apply();
            mainHandler.removeCallbacks(alertBroadcast);
            mainHandler.postDelayed(alertBroadcast, 120);
        } else if (key.equals("rest_enabled") || key.equals("rest_days")) {
            if (now < suppressRestUntil) return;
            sp.edit().putLong("rest_changed_at", now).apply();
            mainHandler.removeCallbacks(restBroadcast);
            mainHandler.postDelayed(restBroadcast, 120);
        }
    };

    /** "أيام الراحة": on / off and the chosen days, shared with the website. */
    private String restStateMsg() {
        try {
            SharedPreferences p = prefs();
            JSONObject o = new JSONObject();
            o.put("enabled", p.getBoolean("rest_enabled", false));
            JSONArray days = new JSONArray();
            for (int d : RestDays.parse(p.getString("rest_days", ""))) days.put(d);
            o.put("days", days);
            o.put("changedAt", p.getLong("rest_changed_at", 0L));
            return simpleMsg("REST_STATE", o);
        } catch (Exception e) { return null; }
    }

    /** Rest days set on the website (only if newer than the phone's last change). */
    private void applyWebRest(JSONObject o) {
        if (o == null) return;
        SharedPreferences p = prefs();
        long at = o.optLong("changedAt", System.currentTimeMillis());
        if (at <= p.getLong("rest_changed_at", 0L)) { sendToAll(restStateMsg()); return; }
        suppressRestUntil = System.currentTimeMillis() + 600;
        java.util.List<Integer> days = new java.util.ArrayList<>();
        JSONArray arr = o.optJSONArray("days");
        if (arr != null) for (int i = 0; i < arr.length(); i++) {
            int d = arr.optInt(i, -1);
            if (d >= 0 && d <= 6 && !days.contains(d)) days.add(d);
        }
        p.edit().putLong("rest_changed_at", at)
                .putBoolean("rest_enabled", o.optBoolean("enabled", false))
                .putString("rest_days", RestDays.join(days)).apply();
        // No reminder on the new rest days
        try { ReminderScheduler.schedule(context); } catch (Exception ignored) {}
    }

    private String ambientStateMsg() {
        try {
            SharedPreferences p = prefs();
            JSONObject o = new JSONObject();
            JSONArray sel = new JSONArray();
            String raw = p.getString("ambient_sound_key", "");
            if (raw != null) for (String k : raw.split(",")) { k = k.trim(); if (APP_AMBIENT_KEYS.contains(k)) sel.put(k); }
            JSONObject vols = new JSONObject();
            float shared = p.getFloat("ambient_volume", 0.70f);
            for (String k : APP_AMBIENT_KEYS) vols.put(k, (double) p.getFloat("ambient_vol_" + k, shared));
            o.put("selected", sel);
            o.put("volumes", vols);
            o.put("keys", new JSONArray(APP_AMBIENT_KEYS));
            o.put("enabled", p.getBoolean("ambient_play_enabled", false));
            o.put("changedAt", p.getLong("ambient_changed_at", 0L));
            return simpleMsg("AMBIENT_STATE", o);
        } catch (Exception e) { return null; }
    }

    private String alertStateMsg() {
        try {
            SharedPreferences p = prefs();
            JSONObject o = new JSONObject();
            o.put("key", p.getString("alert_sound_key", "sparkle"));
            o.put("volume", p.getInt("alert_volume_percent", 80));
            o.put("changedAt", p.getLong("alert_changed_at", 0L));
            return simpleMsg("ALERT_STATE", o);
        } catch (Exception e) { return null; }
    }

    private static final java.util.List<String> ALERT_KEYS = java.util.Arrays.asList(
            "sparkle", "train_arrival", "commuter_jingle", "game_show", "chime", "piano", "success", "none");

    /** Alert sound picked on the website (only if it is newer than the phone's last change). */
    private void applyWebAlert(JSONObject o) {
        if (o == null) return;
        SharedPreferences p = prefs();
        long at = o.optLong("changedAt", System.currentTimeMillis());
        if (at <= p.getLong("alert_changed_at", 0L)) { sendToAll(alertStateMsg()); return; }
        suppressAlertUntil = System.currentTimeMillis() + 600;
        SharedPreferences.Editor ed = p.edit().putLong("alert_changed_at", at);
        String key = o.optString("key", "");
        if (ALERT_KEYS.contains(key)) ed.putString("alert_sound_key", key).putString("alert_app_sound_key", key);
        if (o.has("volume")) {
            int v = Math.max(0, Math.min(100, o.optInt("volume", 80)));
            ed.putInt("alert_volume_percent", v).putFloat("alert_volume", v / 100f);
        }
        ed.apply();
    }

    @Override
    protected WebSocket openWebSocket(IHTTPSession handshake) {
        return new FocusSocket(this, handshake);
    }

    @Override
    protected Response serveHttp(IHTTPSession session) {
        String uri = session.getUri();
        if (uri == null || uri.isEmpty() || uri.equals("/")) {
            uri = "/index.html";
        }
        if (uri.startsWith("/")) {
            uri = uri.substring(1);
        }
        if (uri.contains("..")) {
            return newFixedLengthResponse(Response.Status.FORBIDDEN, "text/plain", "Forbidden");
        }

        // Ambient sounds are served straight from res/raw (same files the app uses),
        // so they are not duplicated inside the APK: /sounds/rain.mp3 -> R.raw.rain
        if (uri.startsWith("sounds/") && uri.endsWith(".mp3")) {
            String name = uri.substring("sounds/".length(), uri.length() - 4);
            if (name.matches("[a-z0-9_]+")) {
                int resId = context.getResources().getIdentifier(name, "raw", context.getPackageName());
                if (resId != 0) {
                    try {
                        InputStream is = context.getResources().openRawResource(resId);
                        Response res = newChunkedResponse(Response.Status.OK, "audio/ogg", is);
                        res.addHeader("Cache-Control", "public, max-age=604800");
                        res.addHeader("Access-Control-Allow-Origin", "*");
                        return res;
                    } catch (Exception e) {
                        Log.w(TAG, "Sound not readable: " + name, e);
                    }
                }
            }
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not Found: " + uri);
        }

        try {
            AssetManager am = context.getAssets();
            InputStream is = am.open("web/" + uri);
            String mime = getMimeType(uri);
            Response res = newChunkedResponse(Response.Status.OK, mime, is);
            addNoCacheHeaders(res);
            return res;
        } catch (IOException e) {
            try {
                InputStream is = context.getAssets().open("web/index.html");
                Response res = newChunkedResponse(Response.Status.OK, "text/html; charset=UTF-8", is);
                addNoCacheHeaders(res);
                return res;
            } catch (IOException ignored) {}
            return newFixedLengthResponse(Response.Status.NOT_FOUND, "text/plain", "Not Found: " + uri);
        }
    }

    private void addNoCacheHeaders(Response res) {
        res.addHeader("Cache-Control", "no-cache, no-store, must-revalidate");
        res.addHeader("Pragma", "no-cache");
        res.addHeader("Expires", "0");
        res.addHeader("Access-Control-Allow-Origin", "*");
    }

    private String getMimeType(String uri) {
        String lower = uri.toLowerCase();
        if (lower.endsWith(".html") || lower.endsWith(".htm")) return "text/html; charset=UTF-8";
        if (lower.endsWith(".css")) return "text/css; charset=UTF-8";
        if (lower.endsWith(".js")) return "application/javascript; charset=UTF-8";
        if (lower.endsWith(".json")) return "application/json; charset=UTF-8";
        if (lower.endsWith(".svg")) return "image/svg+xml";
        if (lower.endsWith(".png")) return "image/png";
        if (lower.endsWith(".ico")) return "image/x-icon";
        if (lower.endsWith(".jpg") || lower.endsWith(".jpeg")) return "image/jpeg";
        if (lower.endsWith(".webp")) return "image/webp";
        if (lower.endsWith(".mp4")) return "video/mp4";
        if (lower.endsWith(".mp3")) return "audio/mpeg";
        if (lower.endsWith(".ttf")) return "font/ttf";
        if (lower.endsWith(".woff2")) return "font/woff2";
        return "application/octet-stream";
    }

    private static volatile int connectedCount = 0;
    /** Devices connected right now: tabs of the same device (same address on the Wi-Fi) count once. */
    private static volatile int deviceCount = 0;
    public static int getDeviceCount() { return deviceCount; }

    private void recount() {
        java.util.Set<String> devices = new java.util.HashSet<>();
        for (FocusSocket s : activeSockets) devices.add(s.device);
        connectedCount = activeSockets.size();
        deviceCount = devices.size();
    }
    private static volatile boolean serverUp = false;

    /** Number of website pages connected right now (shown in the app settings). */
    public static int getConnectedCount() { return connectedCount; }
    public static boolean isServerUp() { return serverUp; }
    private static volatile boolean wifiOff = false;
    public static boolean isWifiOff() { return wifiOff; }
    public static void setWifiOff(boolean off) { wifiOff = off; }
    /** The user's on / off switch on the "الاتصال بالموقع" page (on by default). */
    public static final String PREF_ENABLED = "web_connection_enabled";
    private static volatile boolean disabled = false;
    public static void setDisabled(boolean off) { disabled = off; }
    public static boolean isEnabled(Context c) {
        try {
            return c.getSharedPreferences("focus_prefs", Context.MODE_PRIVATE).getBoolean(PREF_ENABLED, true);
        } catch (Exception e) { return !disabled; }
    }
    public static void setServerUp(boolean up) { serverUp = up; if (!up) { connectedCount = 0; deviceCount = 0; } }

    void addSocket(FocusSocket socket) {
        boolean first = activeSockets.isEmpty();
        activeSockets.add(socket);
        recount();
        if (first) {
            mainHandler.removeCallbacks(keepAlive);
            mainHandler.postDelayed(keepAlive, 4000);
        }
        if (listener != null) {
            JSONObject state = listener.onRequestSyncState();
            if (state != null) {
                sendStateToSocket(socket, state);
            }
        }
        sendHistory(socket);
        sendToOne(socket, ambientStateMsg());
        sendToOne(socket, alertStateMsg());
        sendToOne(socket, restStateMsg());
    }

    /** Full session history (phone + tablet) for the Overview page. */
    private void sendHistory(FocusSocket socket) {
        sendExecutor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("sessions", SessionLog.all(context));
                JSONObject msg = new JSONObject();
                msg.put("type", "HISTORY");
                msg.put("payload", payload);
                msg.put("timestamp", System.currentTimeMillis());
                if (socket.isOpen()) socket.send(msg.toString());
            } catch (Exception e) {
                Log.w(TAG, "Error sending history", e);
            }
        });
    }

    /** Pushes newly finished sessions to every open page. */
    public void broadcastSessions(JSONArray added) {
        if (added == null || added.length() == 0 || activeSockets.isEmpty()) return;
        sendExecutor.execute(() -> {
            try {
                JSONObject payload = new JSONObject();
                payload.put("sessions", added);
                JSONObject msg = new JSONObject();
                msg.put("type", "SESSIONS_ADDED");
                msg.put("payload", payload);
                msg.put("timestamp", System.currentTimeMillis());
                String str = msg.toString();
                for (FocusSocket s : activeSockets) {
                    if (s.isOpen()) {
                        try { s.send(str); } catch (Exception ignored) {}
                    }
                }
            } catch (Exception e) {
                Log.w(TAG, "Error broadcasting sessions", e);
            }
        });
    }

    void removeSocket(FocusSocket socket) {
        activeSockets.remove(socket);
        recount();
        // No tab left: stop the PING loop, the server just waits quietly for the next tab
        if (activeSockets.isEmpty()) mainHandler.removeCallbacks(keepAlive);
    }

    public void broadcastState(String mode, String phase, long remainingSeconds, long totalSeconds, boolean isRunning) {
        if (activeSockets.isEmpty()) return;
        try {
            JSONObject payload = new JSONObject();
            payload.put("mode", mode);
            payload.put("phase", phase);
            payload.put("remainingSeconds", remainingSeconds);
            payload.put("totalSeconds", totalSeconds);
            payload.put("state", isRunning ? "running" : "paused");
            payload.put("settings", readSettings());
            payload.put("completed", readCompleted());

            sendToAll(simpleMsg("SYNC_STATE", payload));
        } catch (Exception e) {
            Log.w(TAG, "Error broadcasting state", e);
        }
    }

    private void sendStateToSocket(FocusSocket socket, JSONObject payload) {
        try {
            if (!payload.has("settings")) payload.put("settings", readSettings());
            if (!payload.has("completed")) payload.put("completed", readCompleted());
            sendToOne(socket, simpleMsg("SYNC_STATE", payload));
        } catch (Exception e) {
            Log.w(TAG, "Error sending state to socket", e);
        }
    }

    private int readCompleted() {
        try {
            return context.getSharedPreferences("focus_prefs", Context.MODE_PRIVATE).getInt("completed_sessions", 0);
        } catch (Exception e) { return 0; }
    }

    /** Session lengths + auto-advance, shared with the website (same keys as SettingsActivity). */
    private JSONObject readSettings() {
        JSONObject o = new JSONObject();
        try {
            SharedPreferences p = context.getSharedPreferences("focus_prefs", Context.MODE_PRIVATE);
            o.put("study", p.getInt("study_minutes", 25));
            o.put("short", p.getInt("short_minutes", 5));
            o.put("long", p.getInt("long_minutes", 15));
            o.put("longAfter", Math.max(1, Math.min(12, p.getInt("long_after", 4))));
            o.put("autoShort", p.getBoolean("auto_short", true));
            o.put("autoStudy", p.getBoolean("auto_study", true));
            o.put("autoLong", p.getBoolean("auto_long", true));
        } catch (Exception ignored) {}
        return o;
    }

    private static int clampInt(JSONObject o, String key, int def, int min, int max) {
        int v = o.optInt(key, def);
        return Math.max(min, Math.min(max, v));
    }

    /** Applies settings saved from the website, exactly like SettingsActivity.saveSettings(). */
    private void applyWebSettings(JSONObject o) {
        if (o == null) return;
        try {
            SharedPreferences prefs = context.getSharedPreferences("focus_prefs", Context.MODE_PRIVATE);
            int a = clampInt(o, "study", prefs.getInt("study_minutes", 25), 1, 600);
            int b = clampInt(o, "short", prefs.getInt("short_minutes", 5), 1, 600);
            int d = clampInt(o, "long", prefs.getInt("long_minutes", 15), 1, 600);
            int e = clampInt(o, "longAfter", prefs.getInt("long_after", 4), 1, 12);
            int currentPhase = prefs.getInt("phase", 0);
            boolean isFree = "free".equals(prefs.getString("timer_mode", "pomodoro"));
            boolean isRunning = prefs.getBoolean("running", false);
            long now = System.currentTimeMillis();
            SharedPreferences.Editor editor = prefs.edit()
                    .putInt("study_minutes", a).putInt("short_minutes", b).putInt("long_minutes", d).putInt("long_after", e)
                    .putBoolean("auto_short", o.optBoolean("autoShort", prefs.getBoolean("auto_short", true)))
                    .putBoolean("auto_study", o.optBoolean("autoStudy", prefs.getBoolean("auto_study", true)))
                    .putBoolean("auto_long", o.optBoolean("autoLong", prefs.getBoolean("auto_long", true)));
            if (!isFree) {
                long oldTotal = prefs.getLong("session_duration_ms", Math.max(1, prefs.getInt(currentPhase == 0 ? "study_minutes" : currentPhase == 1 ? "short_minutes" : "long_minutes", currentPhase == 0 ? 25 : currentPhase == 1 ? 5 : 15)) * 60000L);
                long oldLeft = isRunning ? Math.max(0, prefs.getLong("end_at", now) - now) : prefs.getLong("remaining_ms", oldTotal);
                long elapsed = Math.max(0, oldTotal - oldLeft);
                long newTotal = (currentPhase == 0 ? a : currentPhase == 1 ? b : d) * 60000L;
                long newLeft = Math.max(0, newTotal - elapsed);
                editor.putLong("session_duration_ms", newTotal).putLong("remaining_ms", newLeft);
                if (isRunning) editor.putLong("end_at", now + newLeft);
            }
            editor.apply();
            if (isRunning && !isFree) {
                Intent refresh = new Intent(context, TimerService.class);
                refresh.setAction(TimerService.ACTION_REFRESH);
                if (android.os.Build.VERSION.SDK_INT >= 26) context.startForegroundService(refresh); else context.startService(refresh);
            }
        } catch (Exception ex) {
            Log.w(TAG, "Error applying web settings", ex);
        }
    }

    private static final java.util.List<String> APP_AMBIENT_KEYS = java.util.Arrays.asList(
            "rain", "light_rain", "heavy_rain", "light_rain_on_tent", "thunderstorm", "ocean", "waterfall",
            "campfire", "fireplace", "wind", "birds_in_the_woods", "summer_night", "exam_hall");

    private void applyWebAmbient(JSONObject payload) {
        if (payload == null) return;
        try {
            SharedPreferences prefs = context.getSharedPreferences("focus_prefs", Context.MODE_PRIVATE);
            long at = payload.optLong("changedAt", System.currentTimeMillis());
            if (at <= prefs.getLong("ambient_changed_at", 0L)) {
                // The phone changed it more recently: the website takes the phone's state
                sendToAll(ambientStateMsg());
                return;
            }
            suppressAmbientUntil = System.currentTimeMillis() + 600;
            JSONArray sel = payload.optJSONArray("selected");
            JSONObject vols = payload.optJSONObject("volumes");
            java.util.List<String> keys = new java.util.ArrayList<>();
            if (sel != null) {
                for (int i = 0; i < sel.length(); i++) {
                    String k = sel.optString(i, "");
                    if (APP_AMBIENT_KEYS.contains(k) && !keys.contains(k)) keys.add(k);
                }
            }
            SharedPreferences.Editor ed = prefs.edit();
            ed.putLong("ambient_changed_at", at);
            ed.putString("ambient_sound_key", android.text.TextUtils.join(",", keys));
            if (vols != null) {
                for (String k : APP_AMBIENT_KEYS) {
                    if (vols.has(k)) {
                        float v = (float) Math.max(0.0, Math.min(1.0, vols.optDouble(k, 0.5)));
                        ed.putFloat("ambient_vol_" + k, v);
                    }
                }
            }
            // Play / stop pressed on the website = play / stop on the phone
            if (payload.has("enabled")) ed.putBoolean("ambient_play_enabled", payload.optBoolean("enabled") && !keys.isEmpty());
            else if (!keys.isEmpty()) ed.putBoolean("ambient_play_enabled", true);
            ed.apply();
        } catch (Exception ex) {
            Log.w(TAG, "Error applying web ambience", ex);
        }
    }

    void handleClientMessage(FocusSocket from, String jsonStr) {
        if (jsonStr == null || jsonStr.trim().isEmpty()) return;
        try {
            JSONObject msg = new JSONObject(jsonStr);
            String type = msg.optString("type", "");
            JSONObject payload = msg.optJSONObject("payload");

            // Session history is handled here (no timer change, no main thread needed)
            if ("REQUEST_HISTORY".equals(type)) {
                for (FocusSocket s : activeSockets) sendHistory(s);
                return;
            }
            // Ambience chosen on the website: same sounds + volumes on the phone, only for sounds the app has
            if ("AMBIENT_SETTINGS".equals(type)) {
                applyWebAmbient(payload);
                return;
            }
            if ("ALERT_SETTINGS".equals(type)) {
                applyWebAlert(payload);
                return;
            }
            if ("REST_SETTINGS".equals(type)) {
                applyWebRest(payload);
                return;
            }
            if ("PING".equals(type)) {
                if (from != null) sendToOne(from, simpleMsg("PONG", new JSONObject()));
                return;
            }
            if ("PONG".equals(type)) return;
            // Sessions made on the website stay on the tablet only
            if ("UPLOAD_SESSIONS".equals(type)) return;
            // The tablet saved these phone sessions for good; the phone may clear them when its log is full
            if ("ACK_SESSIONS".equals(type)) {
                JSONArray ids = payload != null ? payload.optJSONArray("ids") : null;
                if (ids != null) SessionLog.markSynced(context, ids);
                return;
            }

            mainHandler.post(() -> {
                if (listener == null) return;
                switch (type) {
                    case "ACTION_START":
                        // The website says which session it started (study / short / long, pomodoro / free)
                        listener.onActionStart(payload != null ? payload.optString("phase", null) : null,
                                payload != null ? payload.optString("timerMode", null) : null);
                        break;
                    case "SET_PHASE":
                        if (payload != null && payload.has("phase")) listener.onActionSetPhase(payload.optString("phase"));
                        break;
                    case "ACTION_SET_MODE": {
                        // Older pages send the session tab here (focus / short_break / long_break)
                        String m = payload != null ? payload.optString("mode", "") : "";
                        if ("pomodoro".equals(m) || "free".equals(m)) listener.onActionSetMode(m);
                        else if (!m.isEmpty()) listener.onActionSetPhase(m);
                        break;
                    }
                    case "ACTION_PAUSE":
                        listener.onActionPause();
                        break;
                    case "ACTION_RESET":
                        listener.onActionReset(payload != null ? payload.optString("scope", "cycle") : "cycle");
                        break;
                    case "ACTION_ADD_TIME":
                        long secs = payload != null ? payload.optLong("seconds", 300) : 300;
                        listener.onActionAddTime(secs);
                        break;
                    case "ACTION_SKIP":
                        listener.onActionSkip();
                        break;
                    case "SET_MODE":
                        if (payload != null && payload.has("mode")) {
                            listener.onActionSetMode(payload.optString("mode"));
                        }
                        break;
                    case "SAVE_SETTINGS": {
                        applyWebSettings(payload);
                        JSONObject st = listener.onRequestSyncState();
                        if (st != null) {
                            for (FocusSocket s : activeSockets) sendStateToSocket(s, st);
                        }
                        break;
                    }
                    case "REQUEST_SYNC":
                        JSONObject state = listener.onRequestSyncState();
                        if (state != null) {
                            for (FocusSocket s : activeSockets) {
                                sendStateToSocket(s, state);
                            }
                        }
                        break;
                }
            });
        } catch (Exception e) {
            Log.w(TAG, "Error parsing client message: " + jsonStr, e);
        }
    }

    private static class FocusSocket extends NanoWSD.WebSocket {
        private final FocusWebServer server;

        /** Address of the device on the Wi-Fi: every tab of one device has the same one. */
        final String device;

        public FocusSocket(FocusWebServer server, NanoHTTPD.IHTTPSession handshake) {
            super(handshake);
            this.server = server;
            String ip = null;
            try {
                java.util.Map<String, String> h = handshake.getHeaders();
                if (h != null) ip = h.get("remote-addr");
                if (ip == null && h != null) ip = h.get("http-client-ip");
            } catch (Exception ignored) {}
            if (ip == null || ip.isEmpty()) ip = "?" + System.identityHashCode(this);
            if (ip.startsWith("::ffff:")) ip = ip.substring(7);
            if (ip.equals("::1") || ip.equals("0:0:0:0:0:0:0:1")) ip = "127.0.0.1";
            device = ip;
        }

        @Override
        protected void onOpen() {
            server.addSocket(this);
        }

        @Override
        protected void onClose(NanoWSD.WebSocketFrame.CloseCode code, String reason, boolean initiatedByRemote) {
            server.removeSocket(this);
        }

        @Override
        protected void onMessage(NanoWSD.WebSocketFrame message) {
            server.handleClientMessage(this, message.getTextPayload());
        }

        @Override
        protected void onPong(NanoWSD.WebSocketFrame pong) {}

        @Override
        protected void onException(IOException exception) {
            server.removeSocket(this);
        }
    }
}
