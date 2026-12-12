package de.h4y.xraydroid;

import android.app.Activity;
import android.graphics.Color;
import android.os.Bundle;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import java.io.File;

/** Zeigt einen xray-HTML-Bericht offline im App-internen WebView. */
public class ReportActivity extends Activity {
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        String path = getIntent().getStringExtra("path");
        WebView w = new WebView(this);
        w.setBackgroundColor(Color.BLACK);
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setAllowFileAccess(true);
        s.setDomStorageEnabled(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        w.setWebViewClient(new WebViewClient());
        setContentView(w);
        if (path != null && new File(path).exists()) {
            w.loadUrl("file://" + path);
        } else {
            w.loadData("<body style='background:#000;color:#0f8;font-family:monospace'>Bericht nicht gefunden.</body>", "text/html", "UTF-8");
        }
    }
}
