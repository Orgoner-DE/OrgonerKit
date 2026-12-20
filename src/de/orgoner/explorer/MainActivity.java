package de.orgoner.explorer;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Color;
import android.media.MediaScannerConnection;
import android.media.ThumbnailUtils;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.MediaStore;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.MimeTypeMap;
import android.webkit.ValueCallback;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 2H4Y Explorer – Dateimanager für alle Laufwerke.
 * Oberfläche: assets/index.html (WebView). Datei-Operationen: FsCore (Java) über die Brücke window.FX.
 */
public class MainActivity extends Activity {
    static final String VERSION = "1.0.0";
    private static final int REQ_PERM = 7;
    private static final int TEXT_MAX = 2 * 1024 * 1024;

    private WebView web;
    private final ExecutorService tasks = Executors.newFixedThreadPool(2);
    private final ExecutorService thumbs = Executors.newFixedThreadPool(2);
    private final Map<String, AtomicBoolean> cancels = new ConcurrentHashMap<>();
    private final AtomicInteger seq = new AtomicInteger(1);
    private volatile boolean alive = true;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        int bg = Color.rgb(10, 10, 18);
        getWindow().setStatusBarColor(bg);
        getWindow().setNavigationBarColor(bg);
        web = new WebView(this);
        web.setBackgroundColor(bg);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(false);
        s.setTextZoom(100);
        web.addJavascriptInterface(new Bridge(), "FX");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("file".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) {}
                return true;
            }
        });
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    @Override
    protected void onResume() {
        super.onResume();
        emit("{\"ev\":\"access\",\"ok\":" + hasAccess() + "}");
    }

    @Override
    protected void onDestroy() {
        alive = false;
        for (AtomicBoolean b : cancels.values()) b.set(true);
        tasks.shutdownNow();
        thumbs.shutdownNow();
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        web.evaluateJavascript("(window.__fxBack&&window.__fxBack())?'1':'0'", new ValueCallback<String>() {
            @Override
            public void onReceiveValue(String v) {
                if (v == null || !v.contains("1")) finish();
            }
        });
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        emit("{\"ev\":\"access\",\"ok\":" + hasAccess() + "}");
    }

    // ------------------------------------------------------------ Rechte

    boolean hasAccess() {
        if (Build.VERSION.SDK_INT >= 30) return Environment.isExternalStorageManager();
        return checkSelfPermission(Manifest.permission.WRITE_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED;
    }

    void requestAccess() {
        if (Build.VERSION.SDK_INT >= 30) {
            try {
                startActivity(new Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:" + getPackageName())));
            } catch (Exception e) {
                try { startActivity(new Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)); } catch (Exception ignored) {}
            }
        } else {
            requestPermissions(new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_PERM);
        }
    }

    // ------------------------------------------------------------ Laufwerke

    String volumesJson() {
        LinkedHashMap<String, String> seen = new LinkedHashMap<>();
        StringBuilder b = new StringBuilder("{\"ok\":true,\"vols\":[");
        StorageManager sm = (StorageManager) getSystemService(Context.STORAGE_SERVICE);
        if (sm != null) {
            for (StorageVolume v : sm.getStorageVolumes()) {
                File dir = volumeDir(v);
                if (dir == null) continue;
                String path = dir.getAbsolutePath();
                if (seen.containsKey(path)) continue;
                String desc = v.getDescription(this);
                String kind = v.isPrimary() ? "intern"
                        : (desc != null && desc.toUpperCase(Locale.ROOT).contains("USB")) ? "usb"
                        : v.isRemovable() ? "sd" : "extern";
                seen.put(path, vol(desc == null ? dir.getName() : desc, path, kind, v.getState(), v.isRemovable()));
            }
        }
        // Rückfall: Laufwerke über die App-Ordner ermitteln
        File[] ext = getExternalFilesDirs(null);
        if (ext != null) for (File f : ext) {
            if (f == null) continue;
            String p = f.getAbsolutePath();
            int i = p.indexOf("/Android/data/");
            if (i <= 0) continue;
            String root = p.substring(0, i);
            if (!seen.containsKey(root)) seen.put(root, vol(new File(root).getName(), root, "extern", "mounted", true));
        }
        seen.put("/", vol("System (nur lesen)", "/", "system", "mounted", false));
        boolean first = true;
        for (String j : seen.values()) { if (!first) b.append(','); b.append(j); first = false; }
        b.append("],\"quick\":[");
        File base = Environment.getExternalStorageDirectory();
        String[][] q = {
            {"Downloads", Environment.DIRECTORY_DOWNLOADS}, {"Kamera", Environment.DIRECTORY_DCIM},
            {"Bilder", Environment.DIRECTORY_PICTURES}, {"Dokumente", "Documents"},
            {"Musik", Environment.DIRECTORY_MUSIC}, {"Videos", Environment.DIRECTORY_MOVIES}};
        first = true;
        for (String[] x : q) {
            File d = new File(base, x[1]);
            if (!d.isDirectory()) continue;
            if (!first) b.append(',');
            b.append("{\"name\":").append(FsCore.q(x[0])).append(",\"path\":").append(FsCore.q(d.getAbsolutePath())).append('}');
            first = false;
        }
        return b.append("]}").toString();
    }

    static String vol(String name, String path, String kind, String state, boolean removable) {
        File f = new File(path);
        return "{\"name\":" + FsCore.q(name) + ",\"path\":" + FsCore.q(path) + ",\"kind\":" + FsCore.q(kind)
                + ",\"state\":" + FsCore.q(state) + ",\"removable\":" + removable
                + ",\"total\":" + f.getTotalSpace() + ",\"free\":" + f.getUsableSpace() + ",\"r\":" + f.canRead() + "}";
    }

    static File volumeDir(StorageVolume v) {
        if (Build.VERSION.SDK_INT >= 30) return v.getDirectory();
        try {
            Method m = v.getClass().getMethod("getPathFile");
            return (File) m.invoke(v);
        } catch (Exception e) {
            try {
                Method m = v.getClass().getMethod("getPath");
                return new File((String) m.invoke(v));
            } catch (Exception e2) {
                return null;
            }
        }
    }

    // ------------------------------------------------------------ Ereignisse an die Oberfläche

    void emit(final String json) {
        if (!alive || web == null) return;
        runOnUiThread(new Runnable() {
            public void run() {
                if (alive) web.evaluateJavascript("window.__fxEvent&&window.__fxEvent(" + json + ")", null);
            }
        });
    }

    String startTask(final String kind, final String a, final String b, final String c) {
        final String id = "t" + seq.getAndIncrement();
        final AtomicBoolean cancel = new AtomicBoolean(false);
        cancels.put(id, cancel);
        tasks.execute(new Runnable() {
            public void run() {
                final long[] last = {0};
                FsCore.Progress p = new FsCore.Progress() {
                    public void update(long db, long tb, long di, long ti, String cur) {
                        long now = System.currentTimeMillis();
                        if (now - last[0] < 150) return;
                        last[0] = now;
                        emit("{\"ev\":\"task\",\"id\":\"" + id + "\",\"type\":\"progress\",\"db\":" + db + ",\"tb\":" + tb
                                + ",\"di\":" + di + ",\"ti\":" + ti + ",\"cur\":" + FsCore.q(cur) + "}");
                    }
                    public boolean cancelled() { return cancel.get() || !alive; }
                    public void found(String e) {
                        emit("{\"ev\":\"task\",\"id\":\"" + id + "\",\"type\":\"found\",\"e\":" + e + "}");
                    }
                };
                String res;
                try {
                    List<String> paths = FsCore.lines(a);
                    switch (kind) {
                        case "copy": res = FsCore.transfer(paths, b, false, p); break;
                        case "move": res = FsCore.transfer(paths, b, true, p); break;
                        case "delete": res = FsCore.delete(paths, p); break;
                        case "zip": res = FsCore.zip(paths, b, p); break;
                        case "unzip": res = FsCore.unzip(a.trim(), b, p); break;
                        case "search": res = FsCore.search(b, c, "1".equals(a), 2000, p); break;
                        case "size": res = FsCore.dirSize(a.trim(), p); break;
                        default: res = FsCore.err("Unbekannte Aufgabe");
                    }
                    if (!kind.equals("search") && !kind.equals("size")) scan(paths, b);
                } catch (Throwable t) {
                    res = FsCore.err("Fehler: " + t.getClass().getSimpleName() + " " + t.getMessage());
                }
                cancels.remove(id);
                emit("{\"ev\":\"task\",\"id\":\"" + id + "\",\"type\":\"done\",\"res\":" + res + "}");
            }
        });
        return id;
    }

    /** Medienbibliothek (Galerie, Musik) über Änderungen informieren. */
    void scan(List<String> paths, String dest) {
        ArrayList<String> all = new ArrayList<>(paths);
        if (dest != null && !dest.isEmpty()) all.add(dest);
        try {
            MediaScannerConnection.scanFile(getApplicationContext(), all.toArray(new String[0]), null, null);
        } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------ Vorschaubilder

    void thumb(final String path, final int size) {
        thumbs.execute(new Runnable() {
            public void run() {
                String src = null;
                try {
                    File f = new File(path);
                    String key = Integer.toHexString((path + f.lastModified() + f.length() + size).hashCode());
                    File dir = new File(getCacheDir(), "th");
                    dir.mkdirs();
                    File out = new File(dir, key + ".jpg");
                    if (out.exists()) src = Uri.fromFile(out).toString();
                    else {
                        Bitmap bm = null;
                        String mime = mime(path);
                        if (mime.startsWith("image/")) {
                            BitmapFactory.Options o = new BitmapFactory.Options();
                            o.inJustDecodeBounds = true;
                            BitmapFactory.decodeFile(path, o);
                            int ss = 1;
                            while (o.outWidth / (ss * 2) >= size && o.outHeight / (ss * 2) >= size) ss *= 2;
                            o = new BitmapFactory.Options();
                            o.inSampleSize = ss;
                            Bitmap full = BitmapFactory.decodeFile(path, o);
                            if (full != null) {
                                bm = ThumbnailUtils.extractThumbnail(full, size, size);
                                if (bm != full) full.recycle();
                            }
                        } else if (mime.startsWith("video/")) {
                            @SuppressWarnings("deprecation")
                            Bitmap v = ThumbnailUtils.createVideoThumbnail(path, MediaStore.Images.Thumbnails.MINI_KIND);
                            if (v != null) bm = ThumbnailUtils.extractThumbnail(v, size, size);
                        }
                        if (bm != null) {
                            try (FileOutputStream fo = new FileOutputStream(out)) {
                                bm.compress(Bitmap.CompressFormat.JPEG, 82, fo);
                            }
                            bm.recycle();
                            src = Uri.fromFile(out).toString();
                        }
                    }
                } catch (Throwable ignored) {}
                emit("{\"ev\":\"thumb\",\"p\":" + FsCore.q(path) + ",\"src\":" + FsCore.q(src) + "}");
            }
        });
    }

    // ------------------------------------------------------------ Öffnen / Teilen

    static String mime(String path) {
        String ext = "";
        int dot = path.lastIndexOf('.');
        if (dot >= 0) ext = path.substring(dot + 1).toLowerCase(Locale.ROOT);
        String m = MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext);
        if (m == null) {
            if (ext.equals("apk")) m = "application/vnd.android.package-archive";
            else if (ext.equals("md") || ext.equals("log") || ext.equals("ini") || ext.equals("cfg") || ext.equals("conf")) m = "text/plain";
            else m = "*/*";
        }
        return m;
    }

    String open(String path, boolean chooser) {
        File f = new File(path);
        if (!f.isFile()) return FsCore.err("Keine Datei");
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(FxProvider.uriFor(f), mime(path));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(chooser ? Intent.createChooser(i, "Öffnen mit") : i);
            return "{\"ok\":true}";
        } catch (ActivityNotFoundException e) {
            return FsCore.err("Keine App zum Öffnen von „" + f.getName() + "“ gefunden");
        }
    }

    String share(List<String> paths) {
        ArrayList<Uri> uris = new ArrayList<>();
        String type = null;
        for (String p : paths) {
            File f = new File(p);
            if (!f.isFile()) continue;
            uris.add(FxProvider.uriFor(f));
            String m = mime(p);
            if (type == null) type = m;
            else if (!type.equals(m)) type = type.split("/")[0].equals(m.split("/")[0]) ? type.split("/")[0] + "/*" : "*/*";
        }
        if (uris.isEmpty()) return FsCore.err("Nur Dateien können geteilt werden");
        Intent i;
        if (uris.size() == 1) {
            i = new Intent(Intent.ACTION_SEND);
            i.putExtra(Intent.EXTRA_STREAM, uris.get(0));
        } else {
            i = new Intent(Intent.ACTION_SEND_MULTIPLE);
            i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
        }
        i.setType(type);
        ClipData cd = ClipData.newRawUri("", uris.get(0));
        for (int k = 1; k < uris.size(); k++) cd.addItem(new ClipData.Item(uris.get(k)));
        i.setClipData(cd);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(Intent.createChooser(i, "Teilen"));
            return "{\"ok\":true}";
        } catch (Exception e) {
            return FsCore.err("Teilen nicht möglich");
        }
    }

    // ------------------------------------------------------------ Brücke

    final class Bridge {
        @JavascriptInterface public String info() {
            return "{\"ok\":true,\"version\":\"" + VERSION + "\",\"sdk\":" + Build.VERSION.SDK_INT
                    + ",\"access\":" + hasAccess() + ",\"model\":" + FsCore.q(Build.MANUFACTURER + " " + Build.MODEL) + "}";
        }
        @JavascriptInterface public boolean hasAccess() { return MainActivity.this.hasAccess(); }
        @JavascriptInterface public void requestAccess() {
            runOnUiThread(new Runnable() { public void run() { MainActivity.this.requestAccess(); } });
        }
        @JavascriptInterface public String volumes() { return volumesJson(); }
        @JavascriptInterface public String list(String path, boolean hidden) { return FsCore.list(path, hidden); }
        @JavascriptInterface public String stat(String path) { return FsCore.stat(path); }
        @JavascriptInterface public String readText(String path) { return FsCore.readText(path, TEXT_MAX); }
        @JavascriptInterface public String writeText(String path, String text) {
            String r = FsCore.writeText(path, text);
            scan(java.util.Collections.singletonList(path), null);
            return r;
        }
        @JavascriptInterface public String mkdir(String parent, String name) { return FsCore.mkdir(parent, name); }
        @JavascriptInterface public String mkfile(String parent, String name) { return FsCore.mkfile(parent, name); }
        @JavascriptInterface public String rename(String path, String name) {
            String r = FsCore.rename(path, name);
            scan(java.util.Collections.singletonList(path), new File(new File(path).getParentFile(), name.trim()).getAbsolutePath());
            return r;
        }
        @JavascriptInterface public String task(String kind, String a, String b, String c) { return startTask(kind, a, b, c); }
        @JavascriptInterface public void cancel(String id) {
            AtomicBoolean x = cancels.get(id);
            if (x != null) x.set(true);
        }
        @JavascriptInterface public void thumb(String path, int size) { MainActivity.this.thumb(path, Math.max(64, Math.min(size, 512))); }
        @JavascriptInterface public String open(final String path, final boolean chooser) {
            final String[] r = {"{\"ok\":true}"};
            runOnUiThread(new Runnable() {
                public void run() {
                    String x = MainActivity.this.open(path, chooser);
                    if (x.contains("\"ok\":false")) emit("{\"ev\":\"error\",\"res\":" + x + "}");
                }
            });
            return r[0];
        }
        @JavascriptInterface public void share(final String paths) {
            runOnUiThread(new Runnable() {
                public void run() {
                    String x = MainActivity.this.share(FsCore.lines(paths));
                    if (x.contains("\"ok\":false")) emit("{\"ev\":\"error\",\"res\":" + x + "}");
                }
            });
        }
        @JavascriptInterface public void copyText(String text) {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("Pfad", text));
        }
        @JavascriptInterface public void toast(final String msg) {
            runOnUiThread(new Runnable() { public void run() { Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show(); } });
        }
        @JavascriptInterface public String mime(String path) { return MainActivity.mime(path); }
    }
}
