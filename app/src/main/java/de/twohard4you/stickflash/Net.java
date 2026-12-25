package de.twohard4you.stickflash;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;

/** GitHub-Releases (Repo OrgonerKit) fuer StickDoc und die App selbst. */
public final class Net {
    public static final String REPO = "Orgoner-DE/OrgonerKit";

    public static final class Release {
        public String tag, name, body, zipUrl, shaUrl, apkUrl;
        public long sortKey;      // Versionsnummer zum Vergleichen
        public String version;
    }

    public interface Progress { boolean step(long done, long total); }

    static HttpURLConnection conn(String url) throws IOException {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(30000);
        c.setRequestProperty("User-Agent", "2H4Y-StickFlash");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setInstanceFollowRedirects(true);
        return c;
    }

    public static String getText(String url) throws IOException {
        HttpURLConnection c = conn(url);
        try {
            if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode());
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream b = new ByteArrayOutputStream();
                byte[] buf = new byte[16384]; int r;
                while ((r = in.read(buf)) > 0) b.write(buf, 0, r);
                return b.toString("UTF-8");
            }
        } finally { c.disconnect(); }
    }

    /** a.b.c -> sortierbare Zahl */
    static long key(String v) {
        long k = 0;
        String[] p = v.split("\\.");
        for (int i = 0; i < 3; i++) {
            long n = 0;
            if (i < p.length) try { n = Long.parseLong(p[i].replaceAll("[^0-9]", "")); } catch (NumberFormatException ignored) {}
            k = k * 100000 + Math.min(n, 99999);
        }
        return k;
    }

    /** Neueste Release mit Tag-Praefix (z. B. "stickdoc-" oder "stickflash-"). */
    public static Release latest(String prefix) throws Exception {
        JSONArray a = new JSONArray(getText("https://api.github.com/repos/" + REPO + "/releases?per_page=60"));
        Release best = null;
        for (int i = 0; i < a.length(); i++) {
            JSONObject o = a.getJSONObject(i);
            if (o.optBoolean("draft")) continue;
            String tag = o.optString("tag_name");
            if (!tag.startsWith(prefix)) continue;
            Release r = new Release();
            r.tag = tag; r.version = tag.substring(prefix.length()); r.sortKey = key(r.version);
            r.name = o.optString("name"); r.body = o.optString("body");
            JSONArray as = o.optJSONArray("assets");
            java.util.Map<String, String> byName = new java.util.HashMap<>();
            String zipName = null, apkName = null;
            if (as != null) for (int j = 0; j < as.length(); j++) {
                JSONObject x = as.getJSONObject(j);
                String n = x.optString("name"), u = x.optString("browser_download_url");
                byName.put(n, u);
                if (n.endsWith(".zip")) { r.zipUrl = u; zipName = n; }
                else if (n.endsWith(".apk")) { r.apkUrl = u; apkName = n; }
            }
            // Pruefsumme genau zur Datei (ein Release kann mehrere .sha256 haben)
            String main = zipName != null ? zipName : apkName;
            if (main != null) r.shaUrl = byName.get(main + ".sha256");
            if (r.shaUrl == null) for (java.util.Map.Entry<String, String> en : byName.entrySet()) if (en.getKey().endsWith(".sha256")) { r.shaUrl = en.getValue(); break; }
            if (best == null || r.sortKey > best.sortKey) best = r;
        }
        return best;
    }

    public static void download(String url, File dst, Progress p) throws IOException {
        HttpURLConnection c = conn(url);
        c.setRequestProperty("Accept", "application/octet-stream");
        try {
            if (c.getResponseCode() != 200) throw new IOException("Download HTTP " + c.getResponseCode());
            long total = c.getContentLengthLong();
            try (InputStream in = new BufferedInputStream(c.getInputStream()); OutputStream os = new FileOutputStream(dst)) {
                byte[] buf = new byte[65536]; int r; long done = 0;
                while ((r = in.read(buf)) > 0) {
                    os.write(buf, 0, r); done += r;
                    if (p != null && !p.step(done, total)) throw new IOException("abgebrochen");
                }
            }
        } finally { c.disconnect(); }
    }

    public static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (InputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[65536]; int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
        }
        StringBuilder sb = new StringBuilder();
        for (byte b : md.digest()) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    /** Laedt und prueft die SHA-256-Summe (Datei "<hash>  <name>"). */
    public static void downloadVerified(String url, String shaUrl, File dst, Progress p) throws Exception {
        download(url, dst, p);
        if (shaUrl != null) {
            String want = getText(shaUrl).trim().split("\\s+")[0].toLowerCase();
            String have = sha256(dst);
            if (!want.equals(have)) { dst.delete(); throw new IOException("Pruefsumme falsch - Download verworfen"); }
        }
    }
}
