package de.h4y.pixielab;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

/**
 * PIXIE LAB 777 – Android-Hülle um das Lern-Spiel (liegt als assets/index.html im APK).
 * Das Spiel selbst ist eine reine Simulation: erfundene Router, kein echtes WLAN,
 * kein echter Angriff, kein lauffähiger Exploit.
 */
public class MainActivity extends Activity {

    private WebView web;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        web = new WebView(this);
        web.setBackgroundColor(Color.parseColor("#030805"));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setAllowFileAccess(true);
        s.setCacheMode(WebSettings.LOAD_DEFAULT);
        web.setWebViewClient(new WebViewClient());
        // Brücke: der „Update prüfen"-Knopf im Spiel ruft die native Update-Funktion
        web.addJavascriptInterface(new Bridge(), "H4Y");
        setContentView(web);
        web.loadUrl("file:///android_asset/index.html");
    }

    private class Bridge {
        @JavascriptInterface
        public void update() {
            runOnUiThread(() -> Updater.check(MainActivity.this, true));
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }
}
