package de.h4y.paulineswelt;

import android.Manifest;
import android.app.Activity;
import android.app.Presentation;
import android.content.Context;
import android.hardware.display.DisplayManager;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Display;
import android.view.Gravity;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;

/**
 * Paulines Welt – Hülle um das Web-Spiel.
 * Die Spieldateien liegen in assets/ und werden unter https://appassets.androidplatform.net/
 * ausgeliefert (sicherer Ursprung: Kamera, Speicher und KI funktionieren wie im Browser).
 */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidplatform.net";
    private static final String START = "https://" + HOST + "/index.html";
    private static final int REQ_CAM = 7;
    private static final int REQ_FILE = 8;

    private WebView web;
    private PermissionRequest pendingPerm;
    private ValueCallback<Uri[]> fileCb;
    private FrameLayout root;
    private DisplayManager dm;
    private Presentation tv;
    private final DisplayManager.DisplayListener dl = new DisplayManager.DisplayListener() {
        @Override public void onDisplayAdded(int id) { checkTv(); }
        @Override public void onDisplayRemoved(int id) { checkTv(); }
        @Override public void onDisplayChanged(int id) { }
    };

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(42, 31, 94));
        root = new FrameLayout(this);
        root.addView(web, new FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        setContentView(root);
        hideBars();

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        s.setUserAgentString(s.getUserAgentString() + " PaulinesWeltApp/" + appVersion());

        web.addJavascriptInterface(new Bridge(), "AndroidApp");
        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (!HOST.equals(u.getHost())) return null;
                String path = u.getPath();
                if (path == null || path.equals("/") || path.isEmpty()) path = "/index.html";
                try {
                    InputStream in = getAssets().open(path.substring(1));
                    WebResourceResponse res = new WebResourceResponse(mime(path), null, in);
                    Map<String, String> h = new HashMap<>();
                    h.put("Access-Control-Allow-Origin", "*");
                    h.put("Cache-Control", "no-cache");
                    res.setResponseHeaders(h);
                    return res;
                } catch (IOException e) {
                    return new WebResourceResponse("text/plain", "utf-8", 404, "Not Found", null, null);
                }
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if (HOST.equals(u.getHost())) return false;
                openExternal(u.toString());   // Links (GitHub, Update) im Browser öffnen
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(PermissionRequest req) {
                runOnUiThread(() -> {
                    boolean wantsCam = false;
                    for (String res : req.getResources())
                        if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(res)) wantsCam = true;
                    if (!wantsCam) { req.deny(); return; }
                    if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                        req.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
                    } else {
                        pendingPerm = req;
                        requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);
                    }
                });
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("audio/*");
                i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try {
                    startActivityForResult(Intent.createChooser(i, "Lied auswählen"), REQ_FILE);
                } catch (ActivityNotFoundException e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });

        // Auto-Freigabe: Kamera-Erlaubnis gleich beim ersten Start einholen, danach gibt die App sie selbst an die KI-Kamera weiter
        if (Build.VERSION.SDK_INT >= 23 && checkSelfPermission(Manifest.permission.CAMERA) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.CAMERA}, REQ_CAM);

        if (b != null) web.restoreState(b);
        else web.loadUrl(START);

        // Smart-TV: zweiter Bildschirm (HDMI/USB-C, Miracast erweitert) -> Spiel automatisch auf den Fernseher
        dm = (DisplayManager) getSystemService(Context.DISPLAY_SERVICE);
        dm.registerDisplayListener(dl, new Handler(Looper.getMainLooper()));
        web.postDelayed(this::checkTv, 1500);
    }

    private void checkTv() {
        Display[] ds = dm.getDisplays(DisplayManager.DISPLAY_CATEGORY_PRESENTATION);
        if (ds.length > 0 && tv == null) showOnTv(ds[0]);
        else if (ds.length == 0 && tv != null) backToTablet();
    }

    private void showOnTv(Display d) {
        try {
            root.removeView(web);
            tv = new Presentation(this, d);
            tv.setContentView(web);
            tv.setOnDismissListener(x -> { if (tv != null) backToTablet(); });
            tv.show();
            setContentView(remotePanel());
            web.evaluateJavascript("window.onTvMode&&onTvMode(true)", null);
        } catch (Exception e) {
            tv = null;
            ViewGroup p = (ViewGroup) web.getParent();
            if (p != null) p.removeView(web);
            root.removeAllViews();
            root.addView(web);
            setContentView(root);
        }
    }

    private void backToTablet() {
        Presentation p = tv;
        tv = null;
        ViewGroup par = (ViewGroup) web.getParent();
        if (par != null) par.removeView(web);
        if (p != null) try { p.dismiss(); } catch (Exception ignored) { }
        root.removeAllViews();
        root.addView(web);
        setContentView(root);
        web.evaluateJavascript("window.onTvMode&&onTvMode(false)", null);
    }

    /** Tablet als Fernbedienung: 4 Bahn-Tasten, Pause, zurück aufs Tablet */
    private View remotePanel() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Color.rgb(42, 31, 94));
        col.setPadding(24, 24, 24, 24);
        TextView t = new TextView(this);
        t.setText("Paulines Welt läuft auf dem Fernseher \uD83D\uDCFA\nKI-Kamera bleibt am Tablet – oder hier tippen:");
        t.setTextColor(Color.WHITE); t.setTextSize(20); t.setGravity(Gravity.CENTER);
        col.addView(t, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout lanes = new LinearLayout(this);
        lanes.setOrientation(LinearLayout.HORIZONTAL);
        int[] cols = {0xFFFF4FA3, 0xFFFFC93A, 0xFF38D4FF, 0xFF6FE36A};
        String[] keys = {"d", "f", "j", "k"};
        for (int i = 0; i < 4; i++) {
            Button bt = new Button(this);
            bt.setBackgroundColor(cols[i]);
            final String k = keys[i];
            bt.setOnTouchListener((v, ev) -> {
                if (ev.getAction() == android.view.MotionEvent.ACTION_DOWN)
                    web.evaluateJavascript("dispatchEvent(new KeyboardEvent('keydown',{key:'" + k + "'}))", null);
                return false;
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -1, 1f);
            lp.setMargins(10, 20, 10, 20);
            lanes.addView(bt, lp);
        }
        col.addView(lanes, new LinearLayout.LayoutParams(-1, 0, 1f));
        LinearLayout row = new LinearLayout(this);
        Button pause = new Button(this); pause.setText("Pause / Weiter");
        pause.setOnClickListener(v -> web.evaluateJavascript("(function(){var p=document.getElementById('pause');if(p&&!p.hidden){document.getElementById('resBtn').click()}else{var b=document.getElementById('pauseBtn');if(b&&!b.hidden)b.click()}})()", null));
        Button back = new Button(this); back.setText("Zurück aufs Tablet");
        back.setOnClickListener(v -> backToTablet());
        row.addView(pause, new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(back, new LinearLayout.LayoutParams(0, -2, 1f));
        col.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return col;
    }

    @Override
    protected void onDestroy() {
        try { dm.unregisterDisplayListener(dl); } catch (Exception ignored) { }
        if (tv != null) try { tv.dismiss(); } catch (Exception ignored) { }
        super.onDestroy();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code == REQ_CAM && pendingPerm != null) {
            if (res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED)
                pendingPerm.grant(new String[]{PermissionRequest.RESOURCE_VIDEO_CAPTURE});
            else pendingPerm.deny();
            pendingPerm = null;
        }
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (code == REQ_FILE && fileCb != null) {
            Uri[] uris = null;
            if (result == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int n = data.getClipData().getItemCount();
                    uris = new Uri[n];
                    for (int k = 0; k < n; k++) uris[k] = data.getClipData().getItemAt(k).getUri();
                } else if (data.getData() != null) uris = new Uri[]{data.getData()};
            }
            fileCb.onReceiveValue(uris);
            fileCb = null;
            return;
        }
        super.onActivityResult(code, result, data);
    }

    @Override
    public void onBackPressed() {
        if (tv != null) { backToTablet(); return; }
        // Zurück-Taste: im Spiel pausieren statt die App sofort zu schließen
        web.evaluateJavascript("(function(){var b=document.getElementById('pauseBtn');if(b&&!b.hidden){b.click();return 1}"
                + "var o=['settings','songs','story','map'].find(function(i){var e=document.getElementById(i);return e&&!e.hidden});"
                + "if(o){var k={settings:'setClose',songs:'songsBack',story:'storyBack',map:'mapBack'}[o];document.getElementById(k).click();return 1}return 0})()",
                v -> { if (!"1".equals(v)) MainActivity.super.onBackPressed(); });
    }

    @Override protected void onPause() { super.onPause(); web.onPause(); }
    @Override protected void onResume() { super.onResume(); web.onResume(); hideBars(); }
    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }
    @Override public void onWindowFocusChanged(boolean f) { super.onWindowFocusChanged(f); if (f) hideBars(); }

    private void hideBars() {
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                | View.SYSTEM_UI_FLAG_LAYOUT_STABLE | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN
                | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
    }

    private void openExternal(String url) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception ignored) { }
    }

    private String appVersion() {
        try { return getPackageManager().getPackageInfo(getPackageName(), 0).versionName; }
        catch (Exception e) { return "?"; }
    }

    private static String mime(String p) {
        p = p.toLowerCase();
        if (p.endsWith(".html")) return "text/html";
        if (p.endsWith(".js")) return "text/javascript";
        if (p.endsWith(".json") || p.endsWith(".webmanifest")) return "application/json";
        if (p.endsWith(".css")) return "text/css";
        if (p.endsWith(".png")) return "image/png";
        if (p.endsWith(".svg")) return "image/svg+xml";
        if (p.endsWith(".wasm")) return "application/wasm";
        return "application/octet-stream";
    }

    /** Schnittstelle für das Spiel (window.AndroidApp) */
    public class Bridge {
        @JavascriptInterface public String version() { return appVersion(); }
        @JavascriptInterface public void cast() {
            runOnUiThread(() -> {
                try { startActivity(new Intent(Settings.ACTION_CAST_SETTINGS)); }
                catch (Exception e) { try { startActivity(new Intent(Settings.ACTION_DISPLAY_SETTINGS)); } catch (Exception ignored) { } }
            });
        }
        @JavascriptInterface public void openUrl(String url) {
            if (url != null && url.startsWith("https://")) runOnUiThread(() -> openExternal(url));
        }
    }
}
