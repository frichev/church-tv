package org.heartofthefather.churchtv;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * All app state lives here: the announcement playlist, settings, and the
 * current live/announcement mode. Shared by the web server, the live checker
 * and the on-screen player.
 */
public final class Store {

    public static final String DEFAULT_CHANNEL = "heartofthefatherministry";

    public interface Listener { void onModeChanged(String effectiveMode); }

    private static Store instance;

    public static synchronized Store get(Context ctx) {
        if (instance == null) instance = new Store(ctx.getApplicationContext());
        return instance;
    }

    private final SharedPreferences prefs;
    private final File mediaDir;
    private final File specialDir;
    private Listener listener;

    // Special content currently on screen (in memory: a restart always returns to normal)
    private String activeSpecial = null;   // special id
    private int specialSeq = 0;            // bumps on every cue, so a repeated cue restarts the item

    // Live status (in memory; re-detected after every restart)
    private boolean live = false;
    private String liveVideoId = null;
    private long lastCheck = 0;
    private String lastCheckResult = "Not checked yet";
    private int playlistVersion = 0;

    private Store(Context ctx) {
        prefs = ctx.getSharedPreferences("churchtv", Context.MODE_PRIVATE);
        mediaDir = new File(ctx.getFilesDir(), "media");
        //noinspection ResultOfMethodCallIgnored
        mediaDir.mkdirs();
        specialDir = new File(ctx.getFilesDir(), "special");
        //noinspection ResultOfMethodCallIgnored
        specialDir.mkdirs();
        // Remove anything left over from an upload that was cut off (e.g. the TV lost power).
        File[] leftovers = mediaDir.listFiles();
        if (leftovers != null) for (File f : leftovers) {
            if (f.isFile() && (f.getName().endsWith(".part") || Store.typeOf(f.getName()) == null)) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        syncPlaylistWithDisk();
    }

    public synchronized void setListener(Listener l) { listener = l; }

    // ---------- settings ----------

    public synchronized String channel() { return prefs.getString("channel", DEFAULT_CHANNEL); }

    public synchronized int imageSeconds() { return prefs.getInt("imageSeconds", 10); }

    /** "inapp" = play the stream inside this app; "youtubeapp" = hand off to the YouTube app. */
    public synchronized String playback() { return prefs.getString("playback", "inapp"); }

    /** "dissolve" (default), "black" (fade through black) or "none". */
    public synchronized String transition() { return prefs.getString("transition", "dissolve"); }

    public synchronized int transitionMs() { return prefs.getInt("transitionMs", 1000); }

    public synchronized void updateSettings(String channel, Integer imageSeconds, String playback) {
        updateSettings(channel, imageSeconds, playback, null, null);
    }

    public synchronized void updateSettings(String channel, Integer imageSeconds, String playback,
                                            String transition, Integer transitionMs) {
        if ("dissolve".equals(transition) || "black".equals(transition) || "none".equals(transition))
            prefs.edit().putString("transition", transition).apply();
        if (transitionMs != null) prefs.edit().putInt("transitionMs", Math.max(0, Math.min(5000, transitionMs))).apply();
        SharedPreferences.Editor e = prefs.edit();
        if (channel != null) {
            String c = channel.trim();
            int at = c.lastIndexOf('@');
            if (at >= 0) c = c.substring(at + 1);
            int slash = c.indexOf('/');
            if (slash >= 0) c = c.substring(0, slash);
            if (!c.isEmpty()) e.putString("channel", c);
        }
        if (imageSeconds != null) e.putInt("imageSeconds", Math.max(2, Math.min(600, imageSeconds)));
        if ("inapp".equals(playback) || "youtubeapp".equals(playback)) e.putString("playback", playback);
        e.apply();
        playlistVersion++;
    }

    // ---------- mode ----------

    /** null = automatic; otherwise "live" or "announcements". */
    public synchronized String override() { return prefs.getString("override", null); }

    public synchronized String effectiveMode() {
        if (activeSpecial != null && special(activeSpecial) != null) return "special";
        if (!livestreamEnabled()) return "announcements";
        String o = override();
        if (o != null) return o;
        return live ? "live" : "announcements";
    }

    public void setOverride(String mode) {
        String before, after;
        Listener l;
        synchronized (this) {
            before = effectiveMode();
            if ("live".equals(mode) && !livestreamEnabled()) mode = null;
            if ("live".equals(mode) || "announcements".equals(mode)) prefs.edit().putString("override", mode).apply();
            else prefs.edit().remove("override").apply();
            after = effectiveMode();
            l = listener;
        }
        if (l != null) l.onModeChanged(after);
    }

    /** Called by the live checker. A change in live status clears any manual override. */
    public void setLiveStatus(boolean isLive, String videoId, String note) {
        String after;
        boolean changed;
        Listener l;
        synchronized (this) {
            changed = isLive != live || (isLive && videoId != null && !videoId.equals(liveVideoId));
            String beforeMode = effectiveMode();
            if (isLive != live) prefs.edit().remove("override").apply();
            live = isLive;
            if (isLive) liveVideoId = videoId; else liveVideoId = null;
            lastCheck = System.currentTimeMillis();
            lastCheckResult = note;
            after = effectiveMode();
            changed = changed || !beforeMode.equals(after);
            l = listener;
        }
        if (changed && l != null) l.onModeChanged(after);
    }

    public synchronized void setCheckNote(String note) {
        lastCheck = System.currentTimeMillis();
        lastCheckResult = note;
    }

    public synchronized boolean isLive() { return live; }
    public synchronized String liveVideoId() { return liveVideoId; }

    // ---------- playlist ----------

    public File mediaDir() { return mediaDir; }

    public static String typeOf(String name) {
        String n = name.toLowerCase(Locale.US);
        if (n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".png") || n.endsWith(".gif")
                || n.endsWith(".webp") || n.endsWith(".bmp") || n.endsWith(".heic") || n.endsWith(".heif")) return "image";
        if (n.endsWith(".mp4") || n.endsWith(".m4v") || n.endsWith(".webm") || n.endsWith(".mkv")
                || n.endsWith(".mov") || n.endsWith(".3gp")) return "video";
        return null;
    }

    public static String sanitize(String name) {
        if (name == null) return null;
        int slash = Math.max(name.lastIndexOf('/'), name.lastIndexOf('\\'));
        if (slash >= 0) name = name.substring(slash + 1);
        name = name.replaceAll("[^A-Za-z0-9._ \\-()]", "_").trim();
        if (name.isEmpty() || name.startsWith(".")) return null;
        if (name.length() > 120) {
            int dot = name.lastIndexOf('.');
            String ext = dot > 0 ? name.substring(dot) : "";
            name = name.substring(0, 120 - ext.length()) + ext;
        }
        return typeOf(name) == null ? null : name;
    }

    public synchronized List<String> playlist() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("playlist", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (JSONException ignored) { }
        return out;
    }

    private void savePlaylist(List<String> list) {
        JSONArray a = new JSONArray();
        for (String s : list) a.put(s);
        prefs.edit().putString("playlist", a.toString()).apply();
        playlistVersion++;
    }

    /** Drop entries whose file is gone; append files on disk that aren't listed. */
    public synchronized void syncPlaylistWithDisk() {
        List<String> list = playlist();
        List<String> kept = new ArrayList<>();
        for (String s : list) if (new File(mediaDir, s).isFile() && !kept.contains(s)) kept.add(s);
        File[] files = mediaDir.listFiles();
        if (files != null) for (File f : files) {
            String n = f.getName();
            if (f.isFile() && !n.endsWith(".part") && typeOf(n) != null && !kept.contains(n)) kept.add(n);
        }
        savePlaylist(kept);
    }

    public synchronized void added(String name) {
        List<String> list = playlist();
        if (!list.contains(name)) list.add(name);
        savePlaylist(list);
    }

    public synchronized boolean delete(String name) {
        List<String> list = playlist();
        boolean removed = list.remove(name);
        File f = new File(mediaDir, name);
        if (f.isFile()) removed |= f.delete();
        savePlaylist(list);
        return removed;
    }

    /**
     * Copies an announcement so it can play more than once in the loop. The copy is a new file
     * ("Name (2).jpg", "Name (3).jpg", ...) placed right after the original. Returns the copy's
     * name, or null if the original isn't in the playlist. Throws if the copy can't be written.
     */
    public String duplicate(String name) throws java.io.IOException {
        File src;
        String copyName;
        File part;
        synchronized (this) {
            if (name == null || !playlist().contains(name)) return null;
            src = new File(mediaDir, name);
            if (!src.isFile()) return null;
            if (mediaDir.getUsableSpace() < src.length() + 200L * 1024 * 1024)
                throw new java.io.IOException("Not enough space on the TV to copy this file.");
            copyName = copyNameFor(name);
            part = new File(mediaDir, copyName + ".part");
        }
        // Copy outside the lock: a big video can take a while, and the TV keeps playing meanwhile.
        try (java.io.FileInputStream fi = new java.io.FileInputStream(src);
             java.io.FileOutputStream fo = new java.io.FileOutputStream(part)) {
            byte[] buf = new byte[65536];
            int n;
            while ((n = fi.read(buf)) > 0) fo.write(buf, 0, n);
        } catch (java.io.IOException e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw e;
        }
        synchronized (this) {
            File dest = new File(mediaDir, copyName);
            if (dest.exists()) { copyName = copyNameFor(name); dest = new File(mediaDir, copyName); }
            if (!part.renameTo(dest)) {
                //noinspection ResultOfMethodCallIgnored
                part.delete();
                throw new java.io.IOException("Couldn't save the copy.");
            }
            List<String> list = playlist();
            list.remove(copyName);
            int i = list.indexOf(name);
            list.add(i < 0 ? list.size() : i + 1, copyName);
            savePlaylist(list);
            return copyName;
        }
    }

    /** "Name.jpg" or "Name (2).jpg" becomes the first free "Name (N).jpg". */
    private String copyNameFor(String name) {
        int dot = name.lastIndexOf('.');
        String ext = dot > 0 ? name.substring(dot) : "";
        String base = dot > 0 ? name.substring(0, dot) : name;
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("^(.*) \\((\\d+)\\)$").matcher(base);
        if (m.matches()) base = m.group(1);
        for (int n = 2; ; n++) {
            String suffix = " (" + n + ")";
            String b = base;
            if (b.length() + suffix.length() + ext.length() > 120) b = b.substring(0, Math.max(1, 120 - suffix.length() - ext.length()));
            String c = b + suffix + ext;
            File f = new File(mediaDir, c);
            if (!f.exists() && !new File(mediaDir, c + ".part").exists()) return c;
        }
    }

    /** New order from drag-and-drop. Must contain exactly the current items, or nothing changes. */
    public synchronized boolean reorder(List<String> names) {
        List<String> cur = playlist();
        if (names.size() != cur.size() || !new java.util.HashSet<>(names).equals(new java.util.HashSet<>(cur))) return false;
        savePlaylist(new ArrayList<>(names));
        return true;
    }

    // ---------- control-page colors (per TV) ----------

    public synchronized JSONObject theme() {
        try { return new JSONObject(prefs.getString("theme", "{}")); } catch (JSONException e) { return new JSONObject(); }
    }

    /** Keeps only known keys with #rrggbb values. */
    public synchronized void setTheme(String json) {
        JSONObject clean = new JSONObject();
        try {
            JSONObject in = new JSONObject(json);
            java.util.Iterator<String> it = in.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = in.optString(k);
                if (k.matches("page|accent|barAll|panelAll|sec[A-Za-z]{2,24}") && v.matches("#[0-9a-fA-F]{6}")) clean.put(k, v);
                else if (k.matches("opt(Bars|Cols|Corners|Size)") && v.matches("[a-z0-9]{1,12}")) clean.put(k, v);
            }
        } catch (JSONException ignored) { }
        prefs.edit().putString("theme", clean.toString()).apply();
    }

    public synchronized void move(String name, int delta) {
        List<String> list = playlist();
        int i = list.indexOf(name);
        int j = i + delta;
        if (i < 0 || j < 0 || j >= list.size()) return;
        list.remove(i);
        list.add(j, name);
        savePlaylist(list);
    }

    // ---------- this TV ----------

    public synchronized String tvName() { return prefs.getString("tvName", "Church TV"); }

    /** false = a pure announcement display (never checks YouTube, never switches to a stream). */
    public synchronized boolean livestreamEnabled() { return prefs.getBoolean("livestream", true); }

    /** Keep the app (and Wi-Fi) awake while the TV is in standby, so the control page still works. */
    public synchronized boolean stayAwake() { return prefs.getBoolean("stayAwake", true); }
    public synchronized void setStayAwake(boolean on) { prefs.edit().putBoolean("stayAwake", on).apply(); }

    public void updateDevice(String name, Boolean livestream) {
        Listener l; String after;
        synchronized (this) {
            SharedPreferences.Editor e = prefs.edit();
            if (name != null) {
                String n = name.trim().replaceAll("[\\p{Cntrl}<>]", "");
                if (n.length() > 40) n = n.substring(0, 40);
                if (!n.isEmpty()) e.putString("tvName", n);
            }
            if (livestream != null) {
                e.putBoolean("livestream", livestream);
                if (!livestream) { e.remove("override"); live = false; liveVideoId = null; }
            }
            e.apply();
            after = effectiveMode();
            l = listener;
        }
        if (l != null) l.onModeChanged(after);
    }

    // ---------- copying announcements from another TV ----------

    /** IP of the TV this one copies its announcements from, or "" (this TV is managed directly). */
    public synchronized String syncFrom() { return prefs.getString("syncFrom", ""); }
    public synchronized String syncToken() { return prefs.getString("syncToken", ""); }

    public synchronized void setSync(String ip, String token) {
        prefs.edit().putString("syncFrom", ip == null ? "" : ip).putString("syncToken", token == null ? "" : token).apply();
    }

    private String syncStatus = "";
    private long syncTime = 0;
    public synchronized void setSyncStatus(String s) { syncStatus = s; syncTime = System.currentTimeMillis(); }

    /** Replace the playlist order (used when copying from another TV). */
    public synchronized void setPlaylist(List<String> names) {
        List<String> kept = new ArrayList<>();
        for (String n : names) if (new File(mediaDir, n).isFile() && !kept.contains(n)) kept.add(n);
        savePlaylist(kept);
    }

    // ---------- special content (countdown, signage) ----------

    public File specialDir() { return specialDir; }

    /** All special items: {id, file, title, mode ("once"|"hold"), cue (Rosstalk command)}. */
    public synchronized List<JSONObject> specials() {
        List<JSONObject> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("specials", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getJSONObject(i));
        } catch (JSONException ignored) { }
        return out;
    }

    public synchronized JSONObject special(String id) {
        for (JSONObject o : specials()) if (id != null && id.equals(o.optString("id"))) return o;
        return null;
    }

    public synchronized void saveSpecials(List<JSONObject> list) {
        JSONArray a = new JSONArray();
        for (JSONObject o : list) a.put(o);
        prefs.edit().putString("specials", a.toString()).apply();
        playlistVersion++;
    }

    public synchronized String addSpecial(String file, String title) {
        List<JSONObject> list = specials();
        String id = randomHex(4);
        JSONObject o = new JSONObject();
        try {
            o.put("id", id);
            o.put("file", file);
            String t = title == null || title.trim().isEmpty() ? file.replaceAll("\\.[^.]*$", "") : title.trim();
            o.put("title", t.length() > 60 ? t.substring(0, 60) : t);
            o.put("mode", "video".equals(typeOf(file)) ? "once" : "hold");
            o.put("cue", "");
        } catch (JSONException ignored) { }
        list.add(o);
        saveSpecials(list);
        return id;
    }

    public synchronized boolean hasSpecialFile(String file) {
        for (JSONObject o : specials()) if (file.equals(o.optString("file"))) return true;
        return false;
    }

    /** A special item's file was replaced by a newer version (lets the TV pick it up). */
    public synchronized void specialFileReplaced() { playlistVersion++; }

    /** Versions (source timestamps) of files copied from another TV, so same-name replacements are noticed. */
    public synchronized String syncedVersion(String key) {
        try { return new JSONObject(prefs.getString("syncVersions", "{}")).optString(key, ""); } catch (JSONException e) { return ""; }
    }

    public synchronized void setSyncedVersion(String key, String v) {
        try {
            JSONObject o = new JSONObject(prefs.getString("syncVersions", "{}"));
            o.put(key, v);
            prefs.edit().putString("syncVersions", o.toString()).apply();
        } catch (JSONException ignored) { }
    }

    public synchronized boolean updateSpecial(String id, String title, String mode, String cue) {
        List<JSONObject> list = specials();
        boolean found = false;
        for (JSONObject o : list) {
            if (!id.equals(o.optString("id"))) continue;
            try {
                if (title != null && !title.trim().isEmpty()) o.put("title", title.trim().length() > 60 ? title.trim().substring(0, 60) : title.trim());
                if ("once".equals(mode) || "hold".equals(mode)) o.put("mode", mode);
                if (cue != null) o.put("cue", cue.trim().length() > 60 ? cue.trim().substring(0, 60) : cue.trim());
            } catch (JSONException ignored) { }
            found = true;
        }
        if (found) saveSpecials(list);
        return found;
    }

    public void deleteSpecial(String id) {
        boolean wasActive;
        synchronized (this) {
            List<JSONObject> list = specials();
            List<JSONObject> kept = new ArrayList<>();
            for (JSONObject o : list) {
                if (id.equals(o.optString("id"))) {
                    File f = new File(specialDir, o.optString("file"));
                    //noinspection ResultOfMethodCallIgnored
                    f.delete();
                } else kept.add(o);
            }
            saveSpecials(kept);
            wasActive = id.equals(activeSpecial);
        }
        if (wasActive) stopSpecial();
    }

    /** Puts a special item on screen (a repeat of the same cue restarts it). */
    public void startSpecial(String id) {
        Listener l; String after;
        synchronized (this) {
            if (special(id) == null) return;
            activeSpecial = id;
            specialSeq++;
            after = effectiveMode();
            l = listener;
        }
        Diag.log("Special content on: " + special(id).optString("title"));
        if (l != null) l.onModeChanged(after);
    }

    /** Back to normal (announcements, or the livestream on a TV that does livestreams). */
    public void stopSpecial() {
        Listener l; String after;
        synchronized (this) {
            if (activeSpecial == null) return;
            activeSpecial = null;
            after = effectiveMode();
            l = listener;
        }
        Diag.log("Special content off");
        if (l != null) l.onModeChanged(after);
    }

    /** Called when a "play once" item finishes; ignored if a newer cue has replaced it. */
    public void specialFinished(int seq) {
        synchronized (this) { if (seq != specialSeq || activeSpecial == null) return; }
        stopSpecial();
    }

    public synchronized String activeSpecial() { return activeSpecial; }
    public synchronized int specialSeq() { return specialSeq; }

    // ---------- cues (ProPresenter Rosstalk, Companion HTTP) ----------

    /** Secret part of the HTTP cue links, so only Companion/your devices can trigger them. */
    public synchronized String cueKey() {
        String k = prefs.getString("cueKey", null);
        if (k == null) { k = randomHex(8); prefs.edit().putString("cueKey", k).apply(); }
        return k;
    }

    public synchronized void newCueKey() { prefs.edit().putString("cueKey", randomHex(8)).apply(); }

    /** Rosstalk command that means "back to normal". */
    public synchronized String backCue() { return prefs.getString("backCue", ""); }
    public synchronized void setBackCue(String c) { prefs.edit().putString("backCue", c == null ? "" : c.trim()).apply(); }

    /** Only accept Rosstalk from this address ("" = from anywhere on the network). */
    public synchronized String rosstalkFrom() { return prefs.getString("rosstalkFrom", ""); }
    public synchronized void setRosstalkFrom(String ip) { prefs.edit().putString("rosstalkFrom", ip == null ? "" : ip.trim()).apply(); }

    /** "CC 1:5", "cc 1:5" and "1:5" all count as the same command (ProPresenter adds "CC"). */
    public static String normCue(String c) {
        if (c == null) return "";
        String n = c.trim().replaceAll("\\s+", " ").toUpperCase(Locale.US);
        if (n.startsWith("CC ")) n = n.substring(3).trim();
        return n;
    }

    private final java.util.ArrayDeque<String> cueLog = new java.util.ArrayDeque<>();
    private String lastCueAction = "";
    private long lastCueTime = 0;

    private synchronized void logCue(String line) {
        cueLog.addFirst(new java.text.SimpleDateFormat("HH:mm:ss", Locale.US).format(new java.util.Date()) + "  " + line);
        while (cueLog.size() > 15) cueLog.removeLast();
        Diag.log("Cue: " + line);
    }

    /**
     * Runs a cue. action = special id, "back", "announcements", "auto" or "live".
     * The same cue twice within 10 seconds (e.g. sent by both ProPresenter and Companion) counts once.
     */
    public String runCue(String action, String source) {
        synchronized (this) {
            long now = System.currentTimeMillis();
            if (action.equals(lastCueAction) && now - lastCueTime < 10000) {
                logCue(source + " -> ignored (same cue a moment ago)");
                return "duplicate ignored";
            }
            lastCueAction = action;
            lastCueTime = now;
        }
        JSONObject sp = special(action);
        if (sp != null) {
            logCue(source + " -> show \"" + sp.optString("title") + "\"");
            startSpecial(action);
            return "showing " + sp.optString("title");
        }
        switch (action) {
            case "back":
                logCue(source + " -> back to normal");
                stopSpecial();
                return "back to normal";
            case "announcements":
                logCue(source + " -> announcements");
                stopSpecial();
                if (livestreamEnabled()) setOverride("announcements");
                return "announcements";
            case "auto":
                logCue(source + " -> automatic");
                stopSpecial();
                setOverride(null);
                return "automatic";
            case "live":
                if (!livestreamEnabled()) { logCue(source + " -> livestream (off on this TV)"); return "livestream is off on this TV"; }
                logCue(source + " -> livestream");
                stopSpecial();
                setOverride("live");
                return "livestream";
        }
        logCue(source + " -> unknown cue");
        return "unknown cue";
    }

    /** A Rosstalk message arrived: find what it's mapped to. */
    public void rosstalk(String message, String fromIp) {
        String allowed = rosstalkFrom();
        if (!allowed.isEmpty() && !allowed.equals(fromIp)) {
            synchronized (this) { logCue("Rosstalk \"" + message + "\" from " + fromIp + " -> refused (only " + allowed + " allowed)"); }
            return;
        }
        String n = normCue(message);
        String action = null;
        for (JSONObject o : specials()) if (!o.optString("cue").isEmpty() && normCue(o.optString("cue")).equals(n)) { action = o.optString("id"); break; }
        if (action == null && !backCue().isEmpty() && normCue(backCue()).equals(n)) action = "back";
        if (action == null) {
            synchronized (this) { logCue("Rosstalk \"" + message + "\" from " + fromIp + " -> not linked to anything yet"); }
            return;
        }
        runCue(action, "Rosstalk \"" + message + "\" from " + fromIp);
    }

    // ---------- control-page PIN ----------

    public static boolean validPinFormat(String pin) {
        return pin != null && pin.matches("[0-9]{4,8}");
    }

    public synchronized boolean hasPin() { return prefs.getString("pinHash", null) != null; }

    private static String sha256Hex(String s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("SHA-256").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte x : d) sb.append(String.format(Locale.US, "%02x", x));
            return sb.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private static String randomHex(int bytes) {
        byte[] b = new byte[bytes];
        new java.security.SecureRandom().nextBytes(b);
        StringBuilder sb = new StringBuilder();
        for (byte x : b) sb.append(String.format(Locale.US, "%02x", x));
        return sb.toString();
    }

    public synchronized boolean checkPin(String pin) {
        String hash = prefs.getString("pinHash", null), salt = prefs.getString("pinSalt", "");
        if (hash == null || pin == null) return false;
        return java.security.MessageDigest.isEqual(hash.getBytes(), sha256Hex(salt + pin).getBytes());
    }

    /** Sets a new PIN and signs out every device. */
    public synchronized void setPin(String pin) {
        String salt = randomHex(16);
        prefs.edit().putString("pinSalt", salt).putString("pinHash", sha256Hex(salt + pin))
                .putString("tokens", "[]").apply();
    }

    public synchronized void resetPin() {
        prefs.edit().remove("pinHash").remove("pinSalt").putString("tokens", "[]").apply();
    }

    /** A sign-in token for one browser; only its hash is stored. */
    public synchronized String newToken() {
        String t = randomHex(24);
        List<String> list = tokenHashes();
        list.add(sha256Hex(t));
        while (list.size() > 30) list.remove(0);
        saveTokenHashes(list);
        return t;
    }

    public synchronized boolean validToken(String t) {
        return t != null && t.length() == 48 && hasPin() && tokenHashes().contains(sha256Hex(t));
    }

    public synchronized void revokeToken(String t) {
        if (t == null) return;
        List<String> list = tokenHashes();
        if (list.remove(sha256Hex(t))) saveTokenHashes(list);
    }

    private List<String> tokenHashes() {
        List<String> out = new ArrayList<>();
        try {
            JSONArray a = new JSONArray(prefs.getString("tokens", "[]"));
            for (int i = 0; i < a.length(); i++) out.add(a.getString(i));
        } catch (JSONException ignored) { }
        return out;
    }

    private void saveTokenHashes(List<String> list) {
        JSONArray a = new JSONArray();
        for (String s : list) a.put(s);
        prefs.edit().putString("tokens", a.toString()).apply();
    }

    // ---------- JSON for the web pages ----------

    public synchronized JSONObject stateJson(String controlUrl, boolean autoStartReady) {
        JSONObject o = new JSONObject();
        try {
            o.put("mode", effectiveMode());
            o.put("override", override() == null ? JSONObject.NULL : override());
            o.put("live", live);
            o.put("videoId", liveVideoId == null ? JSONObject.NULL : liveVideoId);
            o.put("channel", channel());
            o.put("imageSeconds", imageSeconds());
            o.put("playback", playback());
            o.put("transition", transition());
            o.put("transitionMs", transitionMs());
            o.put("lastCheck", lastCheck);
            o.put("lastCheckResult", lastCheckResult);
            o.put("controlUrl", controlUrl);
            o.put("autoStartReady", autoStartReady);
            o.put("playlistVersion", playlistVersion);
            JSONArray items = new JSONArray();
            for (String s : playlist()) {
                File f = new File(mediaDir, s);
                JSONObject it = new JSONObject();
                it.put("name", s);
                it.put("type", typeOf(s));
                it.put("size", f.length());
                it.put("v", f.lastModified());
                items.put(it);
            }
            o.put("items", items);
            o.put("freeBytes", mediaDir.getUsableSpace());
            o.put("tvName", tvName());
            o.put("stayAwake", stayAwake());
            o.put("theme", theme());
            o.put("livestreamEnabled", livestreamEnabled());
            o.put("syncFrom", syncFrom());
            o.put("syncLinked", !syncToken().isEmpty());
            o.put("syncStatus", syncStatus);
            o.put("syncTime", syncTime);
            JSONArray sp = new JSONArray();
            for (JSONObject x : specials()) {
                JSONObject c = new JSONObject(x.toString());
                File f = new File(specialDir, x.optString("file"));
                c.put("type", typeOf(x.optString("file")));
                c.put("size", f.length());
                c.put("v", f.lastModified());
                sp.put(c);
            }
            o.put("specials", sp);
            o.put("activeSpecial", activeSpecial == null ? JSONObject.NULL : activeSpecial);
            if (activeSpecial != null && special(activeSpecial) != null) {
                JSONObject a = special(activeSpecial);
                o.put("specialFile", a.optString("file"));
                o.put("specialMode", a.optString("mode"));
                o.put("specialTitle", a.optString("title"));
            }
            o.put("specialSeq", specialSeq);
            o.put("cueKey", cueKey());
            o.put("backCue", backCue());
            o.put("rosstalkFrom", rosstalkFrom());
            JSONArray log = new JSONArray();
            for (String l : cueLog) log.put(l);
            o.put("cueLog", log);
        } catch (JSONException ignored) { }
        return o;
    }
}
