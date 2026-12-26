package de.h4y.xraydroid.netmon;

import de.h4y.xraydroid.BuildConfig;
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

/** Update-Funktion: prüft GitHub-Releases (Tag "netmon-N"), lädt die neue APK, startet die Installation. */
public class Updater {
    static final String REPO = "Orgoner-DE/OrgonerKit";
    static final String TAG_PREFIX = "secnet-";

    public static void check(Activity act, boolean manual) {
        if (manual) Toast.makeText(act, "Suche Updates …", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                URL url = new URL("https://api.github.com/repos/" + REPO + "/releases?per_page=40");
                HttpURLConnection c = (HttpURLConnection) url.openConnection();
                c.setConnectTimeout(10000);
                c.setReadTimeout(15000);
                c.setRequestProperty("Accept", "application/vnd.github+json");
                c.setRequestProperty("User-Agent", "NetMon");
                if (c.getResponseCode() != 200) throw new Exception("GitHub HTTP " + c.getResponseCode());
                InputStream in = c.getInputStream();
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) bo.write(buf, 0, n);
                in.close();
                JSONArray arr = new JSONArray(bo.toString("UTF-8"));
                int bestCode = -1;
                String apk = null, name = null, page = null;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject r = arr.getJSONObject(i);
                    if (r.optBoolean("draft")) continue;
                    String tag = r.optString("tag_name", "");
                    if (!tag.startsWith(TAG_PREFIX)) continue;
                    int run;
                    try { run = Integer.parseInt(tag.substring(TAG_PREFIX.length())); } catch (Exception e) { continue; }
                    int code = 100 + run;
                    if (code <= bestCode) continue;
                    String a = null;
                    JSONArray assets = r.optJSONArray("assets");
                    if (assets != null) for (int k = 0; k < assets.length(); k++) {
                        JSONObject as = assets.getJSONObject(k);
                        if (as.optString("name").endsWith(".apk")) { a = as.optString("browser_download_url"); break; }
                    }
                    if (a == null) continue;
                    bestCode = code; apk = a; name = r.optString("name", tag); page = r.optString("html_url");
                }
                final int code = bestCode;
                final String fApk = apk, fName = name, fPage = page;
                act.runOnUiThread(() -> {
                    if (act.isFinishing()) return;
                    if (code > BuildConfig.VERSION_CODE && fApk != null) {
                        new AlertDialog.Builder(act)
                                .setTitle("Update verfügbar")
                                .setMessage(fName + "\n\nInstalliert: " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")\nNeu: Code " + code)
                                .setPositiveButton("Jetzt aktualisieren", (d, w) -> download(act, fApk, code))
                                .setNeutralButton("Release-Seite", (d, w) -> open(act, fPage))
                                .setNegativeButton("Später", null)
                                .show();
                    } else if (manual) {
                        Toast.makeText(act, "Aktuell: " + BuildConfig.VERSION_NAME, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                if (manual) act.runOnUiThread(() -> Toast.makeText(act, "Update-Prüfung fehlgeschlagen: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private static void open(Activity act, String u) {
        try { if (u != null) act.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); } catch (Exception ignored) {}
    }

    private static void download(Activity act, String apkUrl, int code) {
        if (Build.VERSION.SDK_INT >= 26 && !act.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(act, "Bitte \"Unbekannte Apps installieren\" für NETMON erlauben, dann erneut auf Update tippen.", Toast.LENGTH_LONG).show();
            try { act.startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + act.getPackageName()))); } catch (Exception ignored) {}
            return;
        }
        DownloadManager dm = (DownloadManager) act.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(apkUrl));
        rq.setTitle("NETMON Update");
        rq.setMimeType("application/vnd.android.package-archive");
        rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        rq.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "SecNet-" + code + ".apk");
        final long id = dm.enqueue(rq);
        Toast.makeText(act, "Update wird geladen …", Toast.LENGTH_SHORT).show();
        BroadcastReceiver rc = new BroadcastReceiver() {
            @Override public void onReceive(Context ctx, Intent i) {
                if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return;
                try { act.getApplicationContext().unregisterReceiver(this); } catch (Exception ignored) {}
                Uri u = dm.getUriForDownloadedFile(id);
                if (u == null) { Toast.makeText(act, "Download fehlgeschlagen.", Toast.LENGTH_LONG).show(); return; }
                Intent inst = new Intent(Intent.ACTION_VIEW);
                inst.setDataAndType(u, "application/vnd.android.package-archive");
                inst.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                try { act.startActivity(inst); } catch (Exception e) { Toast.makeText(act, "Installer nicht startbar.", Toast.LENGTH_LONG).show(); }
            }
        };
        IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) act.getApplicationContext().registerReceiver(rc, f, Context.RECEIVER_EXPORTED);
        else act.getApplicationContext().registerReceiver(rc, f);
    }
}
