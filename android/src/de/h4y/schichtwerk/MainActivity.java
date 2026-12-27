// SPDX-License-Identifier: AGPL-3.0-only
package de.h4y.schichtwerk;

import android.app.Activity;
import android.content.*;
import android.database.Cursor;
import android.graphics.Color;
import android.net.Uri;
import android.net.wifi.WifiManager;
import android.os.*;
import android.provider.OpenableColumns;
import android.util.Base64;
import android.view.*;
import android.webkit.*;
import android.widget.Toast;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

public final class MainActivity extends Activity {
  static final String HOST = "schichtwerk.app.local", RELEASE = "https://github.com/Orgoner-DE/OrgonerKit/releases/download/schichtwerk-v";
  static final String CSP = "default-src 'self'; script-src 'self' 'wasm-unsafe-eval'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; worker-src 'self'; connect-src 'self' https://api.github.com; object-src 'none'; base-uri 'none'; form-action 'none'";
  WebView web; ValueCallback<Uri[]> chooser; final ExecutorService pool = Executors.newCachedThreadPool(); final Map<String, Uri> opened = new ConcurrentHashMap<String, Uri>(); final Map<String, File> parts = new ConcurrentHashMap<String, File>(); final List<String> waiting = new ArrayList<String>(); boolean ready;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b); if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true); // nur im Test-Build
    getWindow().getDecorView().setBackgroundColor(Color.parseColor("#0b0d14")); web = new WebView(this); web.setBackgroundColor(Color.parseColor("#0b0d14")); setContentView(web); WebSettings s = web.getSettings();
    s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setSupportZoom(false); s.setTextZoom(100); s.setMediaPlaybackRequiresUserGesture(true);
    web.setWebViewClient(new Client()); web.setWebChromeClient(new Chrome()); web.addJavascriptInterface(new Bridge(), "SWAndroid"); web.setOverScrollMode(View.OVER_SCROLL_NEVER);
    for (File f : Files.dir(this).listFiles()) if (System.currentTimeMillis() - f.lastModified() > 86400000L) f.delete(); java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/(\\d+)").matcher(s.getUserAgentString());
    if (m.find() && Integer.parseInt(m.group(1)) < 100) { web.loadDataWithBaseURL("https://" + HOST + "/alt", "<!doctype html><html lang=de><meta charset=utf-8><meta name=viewport content='width=device-width'><body style='background:#0b0d14;color:#edf1fa;font:17px/1.5 sans-serif;padding:32px 24px'><h2>Android System WebView ist zu alt</h2><p>SchichtWerk braucht Version 100 oder neuer, installiert ist " + m.group(1) + ". Aktualisiere die App \u201eAndroid System WebView\u201c im Play Store und starte SchichtWerk neu.</p><p><a style='color:#19e3ff;font-weight:bold' href='market://details?id=com.google.android.webview'>Play Store \u00f6ffnen</a></p></body></html>", "text/html", "utf-8", null); return; }
    web.loadUrl("https://" + HOST + "/"); take(getIntent());
  }
  @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); take(i); }
  @Override protected void onDestroy() { pool.shutdownNow(); web.destroy(); super.onDestroy(); }
  @Override protected void onPause() { super.onPause(); web.onPause(); } @Override protected void onResume() { super.onResume(); web.onResume(); }
  @Override public void onBackPressed() { web.evaluateJavascript("window.__swBack?window.__swBack():false", new ValueCallback<String>() { public void onReceiveValue(String v) { if (!"true".equals(v)) moveTaskToBack(true); } }); }
  private void take(Intent i) { if (i == null) return; Uri u = Intent.ACTION_VIEW.equals(i.getAction()) ? i.getData() : Intent.ACTION_SEND.equals(i.getAction()) ? (Uri) i.getParcelableExtra(Intent.EXTRA_STREAM) : null; if (u == null || !"content".equals(u.getScheme())) return; i.setAction(Intent.ACTION_MAIN); String id = UUID.randomUUID().toString(); opened.put(id, u); try { String d = new JSONObject().put("url", "https://" + HOST + "/_open/" + id).put("name", name(u)).toString(); if (ready) event("open", d); else waiting.add(d); } catch (JSONException e) { /* nie */ } }
  private String name(Uri u) { try { Cursor c = getContentResolver().query(u, new String[] { OpenableColumns.DISPLAY_NAME }, null, null, null); if (c != null) try { if (c.moveToFirst() && c.getString(0) != null) return c.getString(0); } finally { c.close(); } } catch (RuntimeException e) { /* dann der Pfad */ } String l = u.getLastPathSegment(); return l == null ? "modell.stl" : l.substring(l.lastIndexOf('/') + 1); }
  void js(final String code) { runOnUiThread(new Runnable() { public void run() { web.evaluateJavascript(code, null); } }); }
  void event(String name, String json) { js("window.__swEvent(" + JSONObject.quote(name) + "," + json + ")"); }
  void reply(int id, boolean ok, String json) { js("window.__swReply(" + id + "," + ok + "," + (json == null ? "null" : json) + ")"); }

  private final class Client extends WebViewClient {
    /* ab API 24 */ public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { if ("market".equals(r.getUrl().getScheme())) try { startActivity(new Intent(Intent.ACTION_VIEW, r.getUrl())); } catch (ActivityNotFoundException e) { /* kein Play Store */ } return !HOST.equals(r.getUrl().getHost()); }
    @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
      Uri u = r.getUrl(); if (!HOST.equals(u.getHost())) return null; String p = u.getPath(); Map<String, String> h = new HashMap<String, String>(); h.put("Content-Security-Policy", p.startsWith("/vendor/occt/") ? CSP.replace("'wasm-unsafe-eval'", "'unsafe-eval'") : CSP); // Der STEP-Leser braucht das, laeuft aber abgeschottet in einem eigenen Worker h.put("Cross-Origin-Opener-Policy", "same-origin"); h.put("Cross-Origin-Embedder-Policy", "require-corp"); h.put("Cross-Origin-Resource-Policy", "same-origin"); h.put("X-Content-Type-Options", "nosniff"); h.put("Cache-Control", "no-cache");
      try { InputStream in; if (p.startsWith("/_open/")) { Uri f = opened.get(p.substring(7)); if (f == null) throw new FileNotFoundException(); in = getContentResolver().openInputStream(f); } else in = getAssets().open("www" + ("/".equals(p) ? "/index.html" : p), AssetManagerMode.STREAMING); return new WebResourceResponse(type(p), text(p) ? "utf-8" : null, 200, "OK", h, in); }
      catch (IOException e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, new ByteArrayInputStream(new byte[0])); } catch (SecurityException e) { return new WebResourceResponse("text/plain", "utf-8", 403, "Forbidden", h, new ByteArrayInputStream(new byte[0])); }
    }
    /* ab API 26 */ public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) { Toast.makeText(MainActivity.this, "Der Arbeitsspeicher hat nicht gereicht. SchichtWerk startet neu.", Toast.LENGTH_LONG).show(); recreate(); return true; }
    private boolean text(String p) { return p.matches(".*\\.(html|js|mjs|css|json|svg)$") || "/".equals(p); }
    private String type(String p) { if ("/".equals(p) || p.endsWith(".html")) return "text/html"; if (p.endsWith(".js") || p.endsWith(".mjs")) return "text/javascript"; if (p.endsWith(".css")) return "text/css"; if (p.endsWith(".json")) return "application/json"; if (p.endsWith(".wasm")) return "application/wasm"; if (p.endsWith(".svg")) return "image/svg+xml"; if (p.endsWith(".woff2")) return "font/woff2"; return "application/octet-stream"; }
  }
  static final class AssetManagerMode { static final int STREAMING = android.content.res.AssetManager.ACCESS_STREAMING; }
  private final class Chrome extends WebChromeClient {
    @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) { if (chooser != null) chooser.onReceiveValue(null); chooser = cb; Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT); i.addCategory(Intent.CATEGORY_OPENABLE); i.setType("*/*"); i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true); try { startActivityForResult(i, 1); } catch (ActivityNotFoundException e) { chooser = null; cb.onReceiveValue(null); } return true; }
    @Override public boolean onConsoleMessage(ConsoleMessage m) { android.util.Log.i("SchichtWerk", m.message() + " @" + m.lineNumber()); return true; }
  }
  @Override protected void onActivityResult(int q, int r, Intent d) { if (q != 1 || chooser == null) return; Uri[] u = null; if (r == RESULT_OK && d != null) { ClipData c = d.getClipData(); if (c != null) { u = new Uri[c.getItemCount()]; for (int i = 0; i < u.length; i++) u[i] = c.getItemAt(i).getUri(); } else if (d.getData() != null) u = new Uri[] { d.getData() }; } chooser.onReceiveValue(u); chooser = null; }

  private final class Bridge {
    @JavascriptInterface public String begin(String name) { String t = UUID.randomUUID().toString(); parts.put(t, new File(Files.dir(MainActivity.this), t + ".tmp")); return t; }
    @JavascriptInterface public boolean chunk(String t, String b64) { File f = parts.get(t); if (f == null) return false; try { FileOutputStream o = new FileOutputStream(f, true); try { o.write(Base64.decode(b64, Base64.DEFAULT)); } finally { o.close(); } return true; } catch (IOException e) { return false; } }
    @JavascriptInterface public void call(final int id, final String m, final String args) { pool.execute(new Runnable() { public void run() { try { JSONObject r = handle(m, new JSONObject(args)); reply(id, true, r == null ? null : r.has("list") ? r.getJSONArray("list").toString() : r.toString()); } catch (Throwable e) { android.util.Log.w("SchichtWerk", m, e); reply(id, false, JSONObject.quote(e.getMessage() == null ? "Fehler (" + e.getClass().getSimpleName() + ")" : e.getMessage())); } } }); }
  }
  private File done(JSONObject a, String name) throws Exception { File f = parts.remove(a.getString("token")), n = new File(Files.dir(this), new File(name).getName()); if (f == null) throw new IOException("Datei fehlt."); n.delete(); if (!f.renameTo(n)) throw new IOException("Datei konnte nicht abgelegt werden."); return n; }
  JSONObject handle(String m, final JSONObject a) throws Exception {
    if (m.equals("ready")) { runOnUiThread(new Runnable() { public void run() { ready = true; for (String d : waiting) event("open", d); waiting.clear(); } }); return null; }
    if (m.equals("awake")) { final boolean on = a.getBoolean("on"); runOnUiThread(new Runnable() { public void run() { if (on) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); } }); return null; }
    if (m.equals("open")) { String u = a.getString("url"); if (u.matches("https://(github\\.com|orgoner-de\\.github\\.io)/.*")) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); return null; }
    if (m.equals("save")) return new JSONObject().put("place", save(done(a, a.getString("name"))));
    if (m.equals("share")) { File f = done(a, a.getString("name")); Intent i = new Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, Files.uri(f)).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION); i.setClipData(ClipData.newRawUri(f.getName(), Files.uri(f))); startActivity(Intent.createChooser(i, f.getName())); return null; }
    if (m.equals("discover")) { WifiManager.MulticastLock l = ((WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE)).createMulticastLock("schichtwerk"); l.acquire(); try { JSONArray r = new JSONArray(); for (Map<String, String> d : Lan.discover(6000, 2021)) r.put(new JSONObject(d)); return new JSONObject().put("list", r); } finally { l.release(); } }
    if (m.equals("send")) return send(a); if (m.equals("install")) return install(a); throw new IOException("Unbekannter Befehl " + m);
  }
  private String save(File f) throws Exception {
    if (Build.VERSION.SDK_INT >= 29) { ContentValues v = new ContentValues(); v.put("_display_name", f.getName()); v.put("mime_type", "application/octet-stream"); v.put("relative_path", "Download/SchichtWerk"); v.put("is_pending", 1); Uri u = getContentResolver().insert(Uri.parse("content://media/external/downloads"), v); if (u == null) throw new IOException("Der Download-Ordner ist nicht erreichbar."); OutputStream o = getContentResolver().openOutputStream(u); copy(new FileInputStream(f), o); v.clear(); v.put("is_pending", 0); getContentResolver().update(u, v, null, null); String n = name(u); f.delete(); return "Downloads/SchichtWerk/" + n; }
    File d = new File(getExternalFilesDir(null), f.getName()); copy(new FileInputStream(f), new FileOutputStream(d)); f.delete(); return d.getPath();
  }
  static void copy(InputStream i, OutputStream o) throws IOException { try { byte[] b = new byte[65536]; int n; while ((n = i.read(b)) > 0) o.write(b, 0, n); o.flush(); } finally { i.close(); o.close(); } }
  private JSONObject send(JSONObject a) throws Exception {
    final SharedPreferences sp = getSharedPreferences("pins", MODE_PRIVATE); Lan lan = new Lan(new Lan.Pins() { public String get(String k) { return sp.getString(k, null); } public void set(String k, String v) { sp.edit().putString(k, v).apply(); } }); Lan.Job j = new Lan.Job(); j.ip = a.getString("ip"); j.serial = a.optString("serial"); j.code = a.getString("code"); j.file = a.getString("file"); j.print = a.getBoolean("print"); boolean ams = a.getBoolean("useAms");
    j.commandJson = new JSONObject().put("print", new JSONObject().put("sequence_id", "1").put("command", "project_file").put("param", "Metadata/plate_1.gcode").put("project_id", "0").put("profile_id", "0").put("task_id", "0").put("subtask_id", "0").put("subtask_name", a.getString("title")).put("file", "").put("url", "ftp:///" + j.file).put("md5", "").put("timelapse", a.getBoolean("timelapse")).put("bed_type", "auto").put("bed_levelling", a.getBoolean("bedLevel")).put("flow_cali", a.getBoolean("flowCali")).put("vibration_cali", true).put("layer_inspect", false).put("use_ams", ams).put("ams_mapping", ams ? a.getJSONArray("amsMapping") : new JSONArray())).toString().replace("\\/", "/");
    File f = done(a, j.file); try { String[] r = lan.send(j, f, new Lan.Step() { public void at(String t, int p) { event("send", "{\"text\":" + JSONObject.quote(t) + ",\"pct\":" + p + "}"); } }); return new JSONObject().put("message", r[0]).put("warn", !r[1].isEmpty()); } finally { f.delete(); }
  }
  private JSONObject install(JSONObject a) throws Exception {
    String url = a.getString("url"), want = a.getString("sha256"); if (!url.startsWith(RELEASE) || !want.matches("[0-9a-f]{64}")) throw new IOException("Unbekannte Update-Quelle.");
    if (!(Boolean) android.content.pm.PackageManager.class.getMethod("canRequestPackageInstalls").invoke(getPackageManager())) { startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + getPackageName()))); throw new IOException("Erlaube SchichtWerk zuerst das Installieren von Apps und tippe dann noch mal auf Update."); }
    File f = new File(Files.dir(this), "SchichtWerk-Update.apk"); HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(); c.setConnectTimeout(15000); c.setReadTimeout(30000); if (c.getResponseCode() != 200) throw new IOException("Download-Fehler " + c.getResponseCode()); MessageDigest h = MessageDigest.getInstance("SHA-256"); long n = 0, all = a.optLong("size", c.getContentLength()); int last = -1; InputStream i = c.getInputStream(); FileOutputStream o = new FileOutputStream(f);
    try { byte[] b = new byte[65536]; int k; while ((k = i.read(b)) > 0) { o.write(b, 0, k); h.update(b, 0, k); n += k; int p = (int) (n * 100 / Math.max(1, all)); if (p != last) { last = p; event("download", "{\"done\":" + n + ",\"total\":" + all + "}"); } } } finally { i.close(); o.close(); }
    StringBuilder s = new StringBuilder(); for (byte b : h.digest()) s.append(String.format("%02x", b & 255)); if (!s.toString().equals(want)) { f.delete(); throw new IOException("Die Prüfsumme stimmt nicht. Es wurde nichts installiert."); } startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Files.uri(f), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)); return null;
  }
}
