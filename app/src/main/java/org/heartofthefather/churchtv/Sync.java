package org.heartofthefather.churchtv;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Keeps this TV's announcements (and special content) identical to another TV's: you upload to
 * one TV, and this one copies new files, removes deleted ones and follows the order and settings.
 * It signs in to the other TV once with its PIN and keeps only the sign-in token.
 */
public final class Sync {

    private Sync() { }

    private static final int PORT = 8080;

    /** Returns null on success, or a message to show. */
    public static String link(Store store, String ip, String pin, String ownIp) {
        if (ip == null || !ip.trim().matches("\\d{1,3}(\\.\\d{1,3}){3}")) return "Enter the other TV's address, like 192.168.1.154.";
        ip = ip.trim();
        if (ip.equals(ownIp)) return "That's this TV's own address. Enter the address of the TV to copy from.";
        if (!Store.validPinFormat(pin)) return "Enter the other TV's PIN (4 to 8 digits).";
        HttpURLConnection c = null;
        try {
            c = open("http://" + ip + ":" + PORT + "/api/login?pin=" + URLEncoder.encode(pin, "UTF-8"), null);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.getOutputStream().close();
            int code = c.getResponseCode();
            if (code != 200) return "The other TV said: " + readText(c);
            String token = null;
            List<String> cookies = c.getHeaderFields().get("Set-Cookie");
            if (cookies != null) for (String ck : cookies) {
                if (ck.startsWith("churchtv_auth=")) token = ck.substring(14, ck.indexOf(';') > 0 ? ck.indexOf(';') : ck.length());
            }
            if (token == null || token.isEmpty()) return "The other TV didn't accept the sign-in.";
            store.setSync(ip, token);
            store.setSyncStatus("Linked. Copying now…");
            return null;
        } catch (Exception e) {
            return "Couldn't reach a Church TV at " + ip + " (" + e.getClass().getSimpleName() + "). Is it on?";
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** One copy pass. Returns true if any files changed (so 4K copies can be made). */
    public static boolean run(Store store) {
        String ip = store.syncFrom(), token = store.syncToken();
        if (ip.isEmpty()) return false;
        if (token.isEmpty()) { store.setSyncStatus("Not linked: enter the other TV's PIN."); return false; }
        String base = "http://" + ip + ":" + PORT;
        try {
            HttpURLConnection c = open(base + "/api/state", token);
            int code = c.getResponseCode();
            if (code == 401) {
                store.setSync(ip, "");
                store.setSyncStatus("The other TV's PIN was changed. Enter it again to keep copying.");
                return false;
            }
            if (code != 200) { store.setSyncStatus("The other TV answered with an error (" + code + "). Will retry."); return false; }
            JSONObject st = new JSONObject(readText(c));
            c.disconnect();
            if (!st.optString("syncFrom").isEmpty()) {
                store.setSyncStatus("The TV at " + ip + " copies from another TV itself. Copy from the TV you upload to.");
                return false;
            }
            boolean changed = false;

            // ---- announcements
            JSONArray items = st.getJSONArray("items");
            List<String> order = new ArrayList<>();
            Set<String> keep = new HashSet<>();
            for (int i = 0; i < items.length(); i++) {
                JSONObject it = items.getJSONObject(i);
                String name = Store.sanitize(it.getString("name"));
                if (name == null) continue;
                order.add(name);
                keep.add(name);
                File f = new File(store.mediaDir(), name);
                // Compare the other TV's timestamp too: a replaced file can keep its name (and even its size).
                String ver = it.optLong("size") + "@" + it.optLong("v");
                if (!f.isFile() || f.length() != it.optLong("size") || !ver.equals(store.syncedVersion("m:" + name))) {
                    download(base + "/media/" + enc(name), token, f);
                    store.setSyncedVersion("m:" + name, ver);
                    changed = true;
                }
            }
            changed |= removeOthers(store.mediaDir(), keep);
            store.setPlaylist(order);

            // ---- special content (countdown, signage) and its cue links
            JSONArray sps = st.optJSONArray("specials");
            List<JSONObject> specials = new ArrayList<>();
            Set<String> keepSp = new HashSet<>();
            if (sps != null) for (int i = 0; i < sps.length(); i++) {
                JSONObject it = sps.getJSONObject(i);
                String file = Store.sanitize(it.optString("file"));
                if (file == null) continue;
                keepSp.add(file);
                File f = new File(store.specialDir(), file);
                String ver = it.optLong("size") + "@" + it.optLong("v");
                if (!f.isFile() || f.length() != it.optLong("size") || !ver.equals(store.syncedVersion("s:" + file))) {
                    download(base + "/special/" + enc(file), token, f);
                    store.setSyncedVersion("s:" + file, ver);
                    changed = true;
                }
                JSONObject o = new JSONObject();
                o.put("id", it.optString("id"));
                o.put("file", file);
                o.put("title", it.optString("title"));
                o.put("mode", it.optString("mode"));
                o.put("cue", it.optString("cue"));
                specials.add(o);
            }
            changed |= removeOthers(store.specialDir(), keepSp);
            if (!specials.toString().equals(store.specials().toString())) store.saveSpecials(specials);
            if (!st.optString("backCue").equals(store.backCue())) store.setBackCue(st.optString("backCue"));

            // ---- loop settings
            int secs = st.optInt("imageSeconds", store.imageSeconds());
            String tr = st.optString("transition", store.transition());
            int trMs = st.optInt("transitionMs", store.transitionMs());
            if (secs != store.imageSeconds() || !tr.equals(store.transition()) || trMs != store.transitionMs())
                store.updateSettings(null, secs, null, tr, trMs);

            store.setSyncStatus("Copied from " + st.optString("tvName", ip) + ": " + order.size() + " announcement(s), "
                    + specials.size() + " special item(s).");
            return changed;
        } catch (Exception e) {
            store.setSyncStatus("Couldn't reach the TV at " + ip + " (" + e.getClass().getSimpleName() + "). Will retry.");
            return false;
        }
    }

    private static boolean removeOthers(File dir, Set<String> keep) {
        boolean changed = false;
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) {
            if (f.isFile() && !keep.contains(f.getName())) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
                changed = true;
            }
        }
        return changed;
    }

    private static void download(String url, String token, File dest) throws Exception {
        File part = new File(dest.getPath() + ".part");
        HttpURLConnection c = open(url, token);
        c.setReadTimeout(120000);
        try {
            if (c.getResponseCode() != 200) throw new java.io.IOException("download failed (" + c.getResponseCode() + ")");
            long expected = -1;
            try { expected = Long.parseLong(c.getHeaderField("Content-Length")); } catch (Exception ignored) { }
            long got = 0;
            try (InputStream in = c.getInputStream(); FileOutputStream out = new FileOutputStream(part)) {
                byte[] buf = new byte[65536];
                int n;
                while ((n = in.read(buf)) > 0) { out.write(buf, 0, n); got += n; }
            }
            if (expected >= 0 && got != expected) throw new java.io.IOException("download cut off");
            //noinspection ResultOfMethodCallIgnored
            dest.delete();
            if (!part.renameTo(dest)) throw new java.io.IOException("couldn't save " + dest.getName());
        } catch (Exception e) {
            //noinspection ResultOfMethodCallIgnored
            part.delete();
            throw e;
        } finally {
            c.disconnect();
        }
    }

    private static HttpURLConnection open(String url, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(20000);
        c.setUseCaches(false);
        if (token != null) c.setRequestProperty("Cookie", "churchtv_auth=" + token);
        return c;
    }

    private static String readText(HttpURLConnection c) throws Exception {
        InputStream in;
        try { in = c.getInputStream(); } catch (Exception e) { in = c.getErrorStream(); }
        if (in == null) return "";
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) b.write(buf, 0, n);
        in.close();
        return b.toString("UTF-8");
    }

    private static String enc(String s) throws Exception { return URLEncoder.encode(s, "UTF-8").replace("+", "%20"); }
}
