package de.h4y.blauzahn;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.LocationManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.core.content.FileProvider;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import org.json.JSONException;
import org.json.JSONObject;

public final class MainActivity extends Activity implements Radio.Out {
    private static final String HOME = "file:///android_asset/ui/index.html", REPO = "https://github.com/Orgoner-DE/";
    private static final int ASK = 1, SAVE = 2, ENABLE = 3;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView web; private Radio radio; private Esp esp; private SharedPreferences sp;
    private boolean want, wantLe = true, wantBr = true, back, awake = true, updating; private String saveText; private File waiting;

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b); sp = getSharedPreferences("app", MODE_PRIVATE); radio = new Radio(this, this); esp = new Esp(this, this::send);
        web = new WebView(this); web.setBackgroundColor(0xFF0B0F2A); web.setOverScrollMode(View.OVER_SCROLL_NEVER); WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setTextZoom(100); s.setMediaPlaybackRequiresUserGesture(false); s.setAllowContentAccess(false);
        web.addJavascriptInterface(new Bridge(), "BZ"); web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return !HOME.equals(String.valueOf(r.getUrl())); } // hier laeuft nur die eigene Oberflaeche
            @Override public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) { recreate(); return true; }
        });
        if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true);
        setContentView(web); web.loadUrl(HOME); File[] old = new File(getCacheDir(), "upd").listFiles(); if (old != null) for (File f : old) f.delete();
    }
    @Override protected void onResume() { super.onResume(); web.onResume(); try { send(new JSONObject().put("ev", "resume")); } catch (JSONException ignored) { } bt(); if (want && ready()) radio.start(wantLe, wantBr); if (waiting != null && getPackageManager().canRequestPackageInstalls()) install(waiting); }
    @Override protected void onPause() { radio.stop(); try { send(new JSONObject().put("ev", "pause")); } catch (JSONException ignored) { } web.onPause(); super.onPause(); }
    @Override protected void onDestroy() { radio.destroy(); esp.destroy(); web.destroy(); super.onDestroy(); }
    @SuppressWarnings("deprecation") @Override public void onBackPressed() { if (back) web.evaluateJavascript("onBack()", null); else super.onBackPressed(); }

    @Override public void send(JSONObject o) { String j = o.toString().replace("\u2028", " ").replace("\u2029", " "); ui.post(() -> { if (!isDestroyed()) web.evaluateJavascript("window.onHost&&onHost(" + j + ")", null); }); }
    @Override public void pairDone(String a, boolean ok) { try { send(new JSONObject().put("ev", "pair").put("a", a).put("ok", ok)); } catch (JSONException ignored) { } }
    @Override public void adapterChanged() { ui.post(() -> { bt(); if (want && ready()) radio.start(wantLe, wantBr); }); }

    /* ---- Rechte und Bluetooth-Zustand ---- */
    private String[] needed() { return Build.VERSION.SDK_INT >= 31 ? new String[]{Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION} : new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}; }
    private boolean allowed() { for (String p : needed()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) return false; return true; }
    private boolean location() { LocationManager m = getSystemService(LocationManager.class); if (m == null) return true; return Build.VERSION.SDK_INT >= 28 ? m.isLocationEnabled() : m.isProviderEnabled(LocationManager.GPS_PROVIDER) || m.isProviderEnabled(LocationManager.NETWORK_PROVIDER); }
    private boolean ready() { return radio.enabled() && allowed() && location(); }
    private JSONObject btState() throws JSONException { boolean asked = sp.getBoolean("asked", false); return new JSONObject().put("has", radio.has()).put("on", radio.enabled()).put("perm", allowed() || !asked).put("loc", !allowed() || location()); }
    private void bt() { try { send(new JSONObject().put("ev", "bt").put("bt", btState())); } catch (JSONException ignored) { } }
    private void ask() {
        boolean again = sp.getBoolean("asked", false), can = false; ArrayList<String> l = new ArrayList<>(); for (String p : needed()) if (checkSelfPermission(p) != PackageManager.PERMISSION_GRANTED) { l.add(p); can |= shouldShowRequestPermissionRationale(p); }
        if (l.isEmpty()) return; if (again && !can) { go(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); return; } // endgueltig abgelehnt: nur noch ueber die Einstellungen
        requestPermissions(needed(), ASK); // genau und ungefaehr muessen zusammen gefragt werden
    }
    @Override public void onRequestPermissionsResult(int rq, String[] p, int[] g) { if (rq != ASK) return; sp.edit().putBoolean("asked", true).apply(); bt(); if (allowed()) scan(); else { want = false; idle(); } }
    private void idle() { try { send(new JSONObject().put("ev", "state").put("on", false)); } catch (JSONException ignored) { } }
    private void scan() { want = true; if (!radio.has()) { want = false; bt(); idle(); } else if (!allowed()) ask(); else if (!radio.enabled()) { bt(); idle(); enable(); } else if (!location()) { bt(); idle(); } else radio.start(wantLe, wantBr); }
    @SuppressLint("MissingPermission") private void enable() { if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED) { ask(); return; } try { startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), ENABLE); } catch (RuntimeException e) { go(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)); } }
    private void go(Intent i) { try { startActivity(i); } catch (ActivityNotFoundException e) { toast("Das lässt sich auf diesem Gerät nicht öffnen."); } }
    private void toast(String m) { try { send(new JSONObject().put("ev", "toast").put("msg", m)); } catch (JSONException ignored) { } }
    private void screen(boolean on) { if (on && awake) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); }

    private final class Bridge { @JavascriptInterface public void call(String j) { ui.post(() -> { try { cmd(new JSONObject(j)); } catch (JSONException ignored) { } }); } }
    private void cmd(JSONObject m) throws JSONException {
        switch (m.optString("cmd")) {
            case "hello": send(new JSONObject().put("ev", "hello").put("version", BuildConfig.VERSION_NAME).put("name", Build.MODEL).put("bt", btState())); break;
            case "scan": if (m.optBoolean("on")) { wantLe = m.optBoolean("le", true); wantBr = m.optBoolean("br", true); screen(true); scan(); } else { want = false; screen(false); radio.stop(); idle(); } break;
            case "perm": ask(); break; case "btOn": enable(); break; case "locOn": go(new Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)); break;
            case "pair": radio.pair(m.optString("a")); break; case "awake": awake = m.optBoolean("on", true); screen(want); break; case "back": back = m.optBoolean("on"); break;
            case "ports": esp.ports(); break; case "espOpen": esp.open(m.optString("id")); break; case "espWifi": esp.wifi(); break; case "espClose": esp.close("Getrennt"); break; case "espSend": esp.send(m.optString("line")); break;
            case "open": { String u = m.optString("url"); if (u.startsWith("https://")) go(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); break; }
            case "save": saveText = m.optString("text"); try { startActivityForResult(new Intent(Intent.ACTION_CREATE_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType(m.optString("mime", "text/plain")).putExtra(Intent.EXTRA_TITLE, m.optString("name")), SAVE); } catch (ActivityNotFoundException e) { toast("Keine Dateiauswahl vorhanden."); } break;
            case "update": update(m.optString("url"), m.optString("sha256")); break;
            default:
        }
    }
    @Override protected void onActivityResult(int rq, int rc, Intent d) {
        super.onActivityResult(rq, rc, d); if (rq == ENABLE) { bt(); return; } if (rq != SAVE || saveText == null) return; String t = saveText; saveText = null; if (rc != RESULT_OK || d == null || d.getData() == null) return; Uri u = d.getData();
        new Thread(() -> { boolean ok = false; try (OutputStream o = getContentResolver().openOutputStream(u, "wt")) { o.write(t.getBytes(StandardCharsets.UTF_8)); ok = true; } catch (Exception ignored) { } try { send(new JSONObject().put("ev", "saved").put("ok", ok)); } catch (JSONException ignored) { } }).start();
    }

    /* ---- Update: nur aus dem eigenen GitHub-Konto, nur mit passender Pruefsumme ---- */
    private void upd(String k, Object v) { try { send(new JSONObject().put("ev", "update").put(k, v)); } catch (JSONException ignored) { } }
    private void update(String url, String sha) {
        if (updating) return; if (!url.startsWith(REPO) || sha.length() != 64) { upd("err", "Die Update-Adresse ist ungültig."); return; } updating = true;
        new Thread(() -> {
            HttpURLConnection c = null; try {
                File dir = new File(getCacheDir(), "upd"); dir.mkdirs(); File f = new File(dir, "blauzahn.apk"); c = (HttpURLConnection) new URL(url).openConnection(); c.setConnectTimeout(15000); c.setReadTimeout(30000); if (c.getResponseCode() != 200) throw new Exception("HTTP " + c.getResponseCode());
                long len = c.getContentLength(), n = 0; int last = -1; MessageDigest md = MessageDigest.getInstance("SHA-256"); byte[] b = new byte[65536]; int k; try (InputStream i = c.getInputStream(); OutputStream o = new FileOutputStream(f)) { while ((k = i.read(b)) > 0) { o.write(b, 0, k); md.update(b, 0, k); n += k; int p = len > 0 ? (int) (n * 100 / len) : 0; if (p != last) { last = p; upd("pct", p); } } }
                StringBuilder h = new StringBuilder(); for (byte x : md.digest()) h.append(String.format("%02x", x)); if (!h.toString().equalsIgnoreCase(sha)) { f.delete(); throw new Exception("Prüfsumme stimmt nicht"); }
                upd("done", true); ui.post(() -> install(f));
            } catch (Exception e) { upd("err", "Update fehlgeschlagen: " + e.getMessage()); } finally { updating = false; if (c != null) c.disconnect(); }
        }).start();
    }
    private void install(File f) {
        if (!getPackageManager().canRequestPackageInstalls()) { waiting = f; toast("Erlaube Blauzahn einmal, Updates zu installieren, und komm dann zurück."); go(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName()))); return; }
        waiting = null; go(new Intent(Intent.ACTION_VIEW).setDataAndType(FileProvider.getUriForFile(this, "de.h4y.blauzahn.files", f), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
    }
}
