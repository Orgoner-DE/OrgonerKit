package de.h4y.stufenlos;

import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.widget.Toast;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;

/** Update-Funktion: GitHub-Releases mit Tag "stufenlos-N". */
final class Updater {
    static final String REPO = "Orgoner-DE/OrgonerKit";
    static final String TAG = "stufenlos-";

    private Updater() {}

    static int installed() { return BuildConfig.VERSION_CODE - 100; }

    /** Neueste Laufnummer oder 0. Netzwerk – nicht im UI-Thread. */
    static int latest() throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(
                "https://api.github.com/repos/" + REPO + "/git/matching-refs/tags/" + TAG).openConnection();
        c.setConnectTimeout(10000);
        c.setReadTimeout(15000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "Stufenlos");
        try {
            if (c.getResponseCode() != 200) throw new Exception("GitHub HTTP " + c.getResponseCode());
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            try (InputStream in = c.getInputStream()) {
                byte[] buf = new byte[8192];
                int n;
                while ((n = in.read(buf)) != -1) b.write(buf, 0, n);
            }
            JSONArray a = new JSONArray(b.toString("UTF-8"));
            int best = 0;
            for (int i = 0; i < a.length(); i++) {
                String ref = a.getJSONObject(i).optString("ref");
                try { best = Math.max(best, Integer.parseInt(ref.substring(ref.lastIndexOf('-') + 1))); }
                catch (NumberFormatException ignored) {}
            }
            return best;
        } finally { c.disconnect(); }
    }

    static void download(Context act, int run) {
        Context app = act.getApplicationContext();
        DownloadManager dm = (DownloadManager) app.getSystemService(Context.DOWNLOAD_SERVICE);
        DownloadManager.Request rq = new DownloadManager.Request(Uri.parse(
                "https://github.com/" + REPO + "/releases/download/" + TAG + run + "/Stufenlos.apk"));
        rq.setTitle("Stufenlos Update 1.0." + run);
        rq.setMimeType("application/vnd.android.package-archive");
        rq.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        rq.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, "Stufenlos-1.0." + run + ".apk");
        final long id = dm.enqueue(rq);
        Toast.makeText(app, "Update wird geladen …", Toast.LENGTH_SHORT).show();
        BroadcastReceiver rx = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                if (i.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1) != id) return;
                try { app.unregisterReceiver(this); } catch (Exception ignored) {}
                Uri u = dm.getUriForDownloadedFile(id);
                if (u == null) {
                    Toast.makeText(app, "Download fehlgeschlagen. Bitte später noch mal versuchen.", Toast.LENGTH_LONG).show();
                    return;
                }
                Intent in = new Intent(Intent.ACTION_VIEW)
                        .setDataAndType(u, "application/vnd.android.package-archive")
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
                try { app.startActivity(in); } catch (Exception e) {
                    Toast.makeText(app, "Bitte die Datei im Ordner Downloads antippen.", Toast.LENGTH_LONG).show();
                }
            }
        };
        IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        if (Build.VERSION.SDK_INT >= 33) app.registerReceiver(rx, f, Context.RECEIVER_EXPORTED);
        else app.registerReceiver(rx, f);
    }
}
