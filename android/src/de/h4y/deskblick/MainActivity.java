package de.h4y.deskblick;

import android.app.Activity;
import android.content.*;
import android.graphics.Color;
import android.net.Uri;
import android.os.*;
import android.view.*;
import android.webkit.*;
import java.io.*;
import java.net.*;
import java.security.MessageDigest;
import java.util.*;
import java.util.concurrent.*;
import org.json.*;

/** Huelle um die gemeinsame Oberflaeche (assets/www). Alles Geraetenahe laeuft ueber call(). */
public final class MainActivity extends Activity {
  static final String HOST = "deskblick.app.local", RELEASE = "https://github.com/Orgoner-DE/OrgonerKit/releases/download/deskblick-v";
  static final String CSP = "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data: blob:; media-src 'self' blob: mediastream:; connect-src 'self' https://api.github.com; object-src 'none'; base-uri 'none'; form-action 'none'";
  WebView web; final ExecutorService pool = Executors.newCachedThreadPool();

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b); if ((getApplicationInfo().flags & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0) WebView.setWebContentsDebuggingEnabled(true); // nur im Test-Build
    File[] old = Files.dir(this).listFiles(); if (old != null) for (File f : old) if (System.currentTimeMillis() - f.lastModified() > 3600000L) f.delete(); build();
  }
  private void build() {
    int bg = Color.parseColor("#1a1536"); web = new WebView(this); web.setBackgroundColor(bg); setContentView(web); WebSettings s = web.getSettings(); s.setJavaScriptEnabled(true); s.setDomStorageEnabled(true); s.setAllowFileAccess(false); s.setAllowContentAccess(false); s.setSupportZoom(false); s.setTextZoom(100); s.setMediaPlaybackRequiresUserGesture(false);
    web.setWebViewClient(new Client()); web.setOverScrollMode(View.OVER_SCROLL_NEVER); web.addJavascriptInterface(new Bridge(), "DBAndroid"); java.util.regex.Matcher m = java.util.regex.Pattern.compile("Chrome/(\\d+)").matcher(s.getUserAgentString());
    if (m.find() && Integer.parseInt(m.group(1)) < 100) { web.loadDataWithBaseURL("https://" + HOST + "/alt", "<!doctype html><html lang=de><meta charset=utf-8><meta name=viewport content='width=device-width'><body style='background:#1a1536;color:#f4f1ff;font:17px/1.5 sans-serif;padding:32px 24px'><h2>Android System WebView ist zu alt</h2><p>DeskBlick braucht Version 100 oder neuer, installiert ist " + m.group(1) + ". Aktualisiere die App \u201eAndroid System WebView\u201c im Play Store und starte DeskBlick neu.</p></body></html>", "text/html", "utf-8", null); return; }
    web.loadUrl("https://" + HOST + "/");
  }
  @Override protected void onDestroy() { pool.shutdownNow(); web.destroy(); super.onDestroy(); }
  @Override protected void onPause() { super.onPause(); web.onPause(); }
  @Override protected void onResume() { super.onResume(); web.onResume(); if (immersive) bars(true); }
  @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f && immersive) bars(true); }
  @Override public void onBackPressed() { web.evaluateJavascript("window.__dbBack?window.__dbBack():false", new ValueCallback<String>() { public void onReceiveValue(String v) { if (!"true".equals(v)) moveTaskToBack(true); } }); }
  boolean immersive; void bars(boolean hide) { immersive = hide; getWindow().getDecorView().setSystemUiVisibility(hide ? View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION : 0); setRequestedOrientation(hide ? android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE : android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED); }
  void js(final String code) { runOnUiThread(new Runnable() { public void run() { if (!isDestroyed()) web.evaluateJavascript(code, null); } }); }
  void event(String name, String json) { js("window.__dbEvent(" + JSONObject.quote(name) + "," + json + ")"); }

  final class Client extends WebViewClient {
    public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) { return !HOST.equals(r.getUrl().getHost()); } // nur die eigene Oberflaeche
    @Override public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
      Uri u = r.getUrl(); if (!HOST.equals(u.getHost())) return null; String p = u.getPath(); if (p == null || p.equals("/")) p = "/index.html"; Map<String, String> h = new HashMap<String, String>(); h.put("Content-Security-Policy", CSP); h.put("X-Content-Type-Options", "nosniff"); h.put("Cache-Control", "no-cache");
      String t = p.endsWith(".html") ? "text/html" : p.endsWith(".js") ? "text/javascript" : p.endsWith(".css") ? "text/css" : p.endsWith(".svg") ? "image/svg+xml" : p.endsWith(".woff2") ? "font/woff2" : "application/octet-stream";
      try { if (p.contains("..")) throw new FileNotFoundException(); return new WebResourceResponse(t, t.startsWith("text") ? "utf-8" : null, 200, "OK", h, getAssets().open("www" + p)); } catch (IOException e) { return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", h, new ByteArrayInputStream(new byte[0])); }
    }
    public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) { ((ViewGroup) web.getParent()).removeView(web); web.destroy(); build(); return true; }
  }
  final class Bridge {
    @JavascriptInterface public String model() { String m = Build.MODEL == null ? "" : Build.MODEL, v = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER; return m.toLowerCase(Locale.ROOT).startsWith(v.toLowerCase(Locale.ROOT)) ? m : v + " " + m; }
    @JavascriptInterface public void call(final String id, final String name, final String arg) {
      if (!id.matches("\\d+")) return; pool.execute(new Runnable() { public void run() {
        String out; boolean ok = true; try { Object r = run1(name, "null".equals(arg) ? null : new JSONTokener(arg).nextValue()); out = r == null ? "null" : r.toString(); } catch (Exception e) { ok = false; out = JSONObject.quote(e.getMessage() == null ? "Das hat nicht geklappt." : e.getMessage()); }
        js("window.__dbReply('" + id + "'," + ok + "," + out.replace("\u2028", "\\u2028").replace("\u2029", "\\u2029") + ")"); } });
    }
  }
  Object run1(String name, final Object a) throws Exception {
    if (name.equals("request")) return Net.request((JSONObject) a); if (name.equals("discover")) return Net.discover(); if (name.equals("usb")) return Usb.list(this); if (name.equals("install")) { install((JSONObject) a); return null; }
    if (name.equals("uvc")) { startActivity(new Intent(this, UvcActivity.class).putExtra("id", ((JSONObject) a).getString("id"))); return null; }
    if (name.equals("open-url")) { String u = String.valueOf(a); if (u.startsWith("https://github.com/Orgoner-DE/")) startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u))); return null; }
    if (name.equals("immersive")) { runOnUiThread(new Runnable() { public void run() { bars(Boolean.TRUE.equals(a)); } }); return null; }
    if (name.equals("awake")) { runOnUiThread(new Runnable() { public void run() { if (Boolean.TRUE.equals(a)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); } }); return null; }
    throw new IOException("Unbekannter Befehl.");
  }
  private void install(JSONObject a) throws Exception {
    String url = a.getString("url"), want = a.getString("sha256"); if (!url.startsWith(RELEASE) || !want.matches("[0-9a-f]{64}")) throw new IOException("Unbekannte Update-Quelle.");
    if (!(Boolean) android.content.pm.PackageManager.class.getMethod("canRequestPackageInstalls").invoke(getPackageManager())) { startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + getPackageName()))); throw new IOException("Erlaube DeskBlick zuerst das Installieren von Apps und tippe dann noch mal auf „Jetzt aktualisieren“."); }
    File f = new File(Files.dir(this), "DeskBlick-Update.apk"); HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(); c.setConnectTimeout(15000); c.setReadTimeout(30000); if (c.getResponseCode() != 200) throw new IOException("Download-Fehler " + c.getResponseCode() + "."); MessageDigest h = MessageDigest.getInstance("SHA-256"); long n = 0, all = a.optLong("size", c.getContentLength()); int last = -1; InputStream i = c.getInputStream(); FileOutputStream o = new FileOutputStream(f);
    try { byte[] b = new byte[65536]; int k; while ((k = i.read(b)) > 0) { o.write(b, 0, k); h.update(b, 0, k); n += k; int p = (int) (n * 100 / Math.max(1, all)); if (p != last) { last = p; event("download", "{\"done\":" + n + ",\"total\":" + all + "}"); } } } finally { i.close(); o.close(); }
    StringBuilder s = new StringBuilder(); for (byte b : h.digest()) s.append(String.format("%02x", b & 255)); if (!s.toString().equals(want)) { f.delete(); throw new IOException("Die Prüfsumme stimmt nicht. Es wurde nichts installiert."); } startActivity(new Intent(Intent.ACTION_VIEW).setDataAndType(Files.uri(f), "application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION));
  }
}
