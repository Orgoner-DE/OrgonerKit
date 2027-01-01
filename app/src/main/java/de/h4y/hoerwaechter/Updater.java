package de.h4y.hoerwaechter;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.provider.Settings;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Update-Funktion: prüft GitHub-Releases (Tag "hoer-waechter-N"), lädt die neue APK und startet die Installation. */
public class Updater {
    public static final String REPO = "Orgoner-DE/OrgonerKit";
    public static final String TAG_PREFIX = "hoer-waechter-";

    public static class Info {
        public int code;
        public String name;
        public String apkUrl;
        public String page;
        public String notes;
    }

    /** Netzwerk-Aufruf: nicht im UI-Thread ausführen. Gibt null zurück, wenn nichts gefunden. */
    public static Info fetchLatest() throws Exception {
        URL url = new URL("https://api.github.com/repos/" + REPO + "/releases?per_page=100");
        HttpURLConnection c = (HttpURLConnection) url.openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "HoerWaechter");
        int rc = c.getResponseCode();
        if (rc != 200) throw new Exception("GitHub HTTP " + rc);
        InputStream in = c.getInputStream();
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) != -1) b.write(buf, 0, n);
        in.close();
        JSONArray arr = new JSONArray(b.toString("UTF-8"));
        Info best = null;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject r = arr.getJSONObject(i);
            if (r.optBoolean("draft")) continue;
            String tag = r.optString("tag_name", "");
            if (!tag.startsWith(TAG_PREFIX)) continue;
            int run;
            try { run = Integer.parseInt(tag.substring(TAG_PREFIX.length())); } catch (NumberFormatException e) { continue; }
            int code = 100 + run;
            if (best != null && best.code >= code) continue;
            String apk = null;
            JSONArray assets = r.optJSONArray("assets");
            if (assets != null) {
                for (int k = 0; k < assets.length(); k++) {
                    JSONObject a = assets.getJSONObject(k);
                    if (a.optString("name").endsWith(".apk")) { apk = a.optString("browser_download_url"); break; }
                }
            }
            if (apk == null) continue;
            Info inf = new Info();
            inf.code = code;
            inf.name = r.optString("name", tag);
            inf.apkUrl = apk;
            inf.page = r.optString("html_url");
            inf.notes = r.optString("body", "");
            best = inf;
        }
        return best;
    }

    public static void offer(Activity act, Info inf) {
        new AlertDialog.Builder(act)
                .setTitle("Update verfügbar")
                .setMessage(inf.name + "\n\nInstalliert: " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"
                        + "\nNeu: Code " + inf.code
                        + "\n\nEinstellungen und Protokoll bleiben erhalten.")
                .setPositiveButton("Jetzt aktualisieren", (d, w) -> download(act, inf))
                .setNeutralButton("Release-Seite", (d, w) -> {
                    try { act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(inf.page))); } catch (Exception ignored) {}
                })
                .setNegativeButton("Später", null)
                .show();
    }

    private static void download(Activity act, Info inf) {
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(act, "Bitte \"Unbekannte Apps installieren\" für Simple Device Connect erlauben, dann erneut auf Update tippen.", Toast.LENGTH_LONG).show();
            try {
                act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + act.getPackageName())));
            } catch (Exception ignored) {}
            return;
        }
        DownloadManager dm = (DownloadManager) act.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(inf.apkUrl));
        rq.setTitle("Simple Device Connect Update");
        rq.setMimeType("application/vnd.android.package-archive");
        rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        rq.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "SimpleDeviceConnect-" + inf.code + ".apk");
        final long id = dm.enqueue(rq);
        Toast.makeText(act, "Update wird geladen …", Toast.LENGTH_SHORT).show();
        BroadcastReceiver rc = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                long got = i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
                if (got != id) return;
                try { act.getApplicationContext().unregisterReceiver(this); } catch (Exception ignored) {}
                Uri u = dm.getUriForDownloadedFile(id);
                if (u == null) {
                    Toast.makeText(act, "Download fehlgeschlagen.", Toast.LENGTH_LONG).show();
                    return;
                }
                Intent inst = new Intent(Intent.ACTION_VIEW);
                inst.setDataAndType(u, "application/vnd.android.package-archive");
                inst.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                try { act.startActivity(inst); } catch (Exception e) {
                    Toast.makeText(act, "Installer nicht startbar: " + e.getMessage(), Toast.LENGTH_LONG).show();
                }
            }
        };
        IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) {
            act.getApplicationContext().registerReceiver(rc, f, Context.RECEIVER_EXPORTED);
        } else {
            act.getApplicationContext().registerReceiver(rc, f);
        }
    }
}
