package com.brett1312.prox;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiInputPort;
import android.media.midi.MidiManager;
import android.media.midi.MidiOutputPort;
import android.media.midi.MidiReceiver;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** WebView-Hülle: Vollbild, Bildschirm bleibt an, Datei-Auswahl und WebMIDI-Brücke (android.media.midi). */
public class MainActivity extends Activity {
    private static final int FILE_REQ_CODE = 1312;
    private WebView webView;
    private ValueCallback<Uri[]> filePathCallback;
    private long lastBack = 0;

    // MIDI
    private MidiManager midiManager;
    private HandlerThread midiThread;
    private Handler midiHandler;
    private final Map<Integer, MidiDevice> openDevices = new HashMap<>();
    private final Map<String, MidiInputPort> sendPorts = new HashMap<>();   // "o<dev>_<n>" -> wir senden hinein
    private final List<MidiOutputPort> receivePorts = new ArrayList<>();    // vom Gerät empfangen
    private final List<JSONObject> portList = new ArrayList<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        webView = new WebView(this);
        webView.setBackgroundColor(0xFF05060B);
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setOffscreenPreRaster(true);
        ws.setUseWideViewPort(true);      // Viewport-Breite der Web-App beachten ...
        ws.setLoadWithOverviewMode(true); // ... und passend verkleinert anzeigen
        ws.setTextZoom(100);              // Systemschriftgröße darf das Layout nicht sprengen

        webView.addJavascriptInterface(new MidiBridge(), "AndroidMidi");
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                filePathCallback = callback;
                boolean audio = Arrays.toString(params.getAcceptTypes()).contains("audio");
                Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                intent.addCategory(Intent.CATEGORY_OPENABLE);
                intent.setType(audio ? "audio/*" : "*/*");
                intent.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, params.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try {
                    startActivityForResult(Intent.createChooser(intent, audio ? "Tracks auswählen" : "Datei auswählen"), FILE_REQ_CODE);
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
                return true;
            }
        });
        setContentView(webView);
        hideSystemBars();
        setupMidi();
        webView.loadUrl("file:///android_asset/index.html");
    }

    // ---------- Vollbild ----------
    private void hideSystemBars() {
        if (Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController c = getWindow().getInsetsController();
            if (c != null) {
                c.hide(WindowInsets.Type.systemBars());
                c.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            }
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN
                            | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                            | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    /** Schutz beim Auflegen: Zurück zweimal drücken zum Beenden. */
    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        if (now - lastBack < 2000) {
            super.onBackPressed();
        } else {
            lastBack = now;
            Toast.makeText(this, "Nochmal ZURÜCK zum Beenden", Toast.LENGTH_SHORT).show();
        }
    }

    // ---------- Datei-Auswahl ----------
    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == FILE_REQ_CODE && filePathCallback != null) {
            Uri[] results = null;
            if (res == RESULT_OK && data != null) {
                if (data.getClipData() != null) {
                    int count = data.getClipData().getItemCount();
                    results = new Uri[count];
                    for (int i = 0; i < count; i++) results[i] = data.getClipData().getItemAt(i).getUri();
                } else if (data.getData() != null) {
                    results = new Uri[]{data.getData()};
                }
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
        super.onActivityResult(req, res, data);
    }

    // ---------- MIDI ----------
    private void setupMidi() {
        if (!getPackageManager().hasSystemFeature("android.software.midi")) return;
        midiManager = (MidiManager) getSystemService(Context.MIDI_SERVICE);
        if (midiManager == null) return;
        midiThread = new HandlerThread("midi", android.os.Process.THREAD_PRIORITY_URGENT_AUDIO);
        midiThread.start();
        midiHandler = new Handler(midiThread.getLooper());
        midiManager.registerDeviceCallback(new MidiManager.DeviceCallback() {
            @Override public void onDeviceAdded(MidiDeviceInfo info) { openDevice(info); }
            @Override public void onDeviceRemoved(MidiDeviceInfo info) { closeDevice(info.getId()); }
        }, midiHandler);
        midiHandler.post(() -> {
            for (MidiDeviceInfo info : midiManager.getDevices()) openDevice(info);
        });
    }

    private static String deviceName(MidiDeviceInfo info) {
        Bundle p = info.getProperties();
        String n = p.getString(MidiDeviceInfo.PROPERTY_NAME);
        if (n == null) n = p.getString(MidiDeviceInfo.PROPERTY_PRODUCT);
        return n != null ? n : "MIDI " + info.getId();
    }

    private final java.util.Set<Integer> pendingDevices = new java.util.HashSet<>();

    private void openDevice(MidiDeviceInfo info) {
        synchronized (this) {
            if (openDevices.containsKey(info.getId()) || !pendingDevices.add(info.getId())) return;
        }
        midiManager.openDevice(info, device -> {
            synchronized (this) { pendingDevices.remove(info.getId()); }
            if (device == null) return;
            synchronized (this) {
                openDevices.put(info.getId(), device);
                String name = deviceName(info);
                // Ausgänge des Geräts = MIDI IN für die App
                for (int i = 0; i < info.getOutputPortCount(); i++) {
                    MidiOutputPort out = device.openOutputPort(i);
                    if (out == null) continue;
                    String id = "i" + info.getId() + "_" + i;
                    out.connect(new JsReceiver(id));
                    receivePorts.add(out);
                    portList.add(port(id, name, "input"));
                }
                // Eingänge des Geräts = MIDI OUT (LED-Feedback)
                for (int i = 0; i < info.getInputPortCount(); i++) {
                    MidiInputPort in = device.openInputPort(i);
                    if (in == null) continue;
                    String id = "o" + info.getId() + "_" + i;
                    sendPorts.put(id, in);
                    portList.add(port(id, name, "output"));
                }
            }
            pushPorts();
        }, midiHandler);
    }

    private synchronized void closeDevice(int devId) {
        MidiDevice d = openDevices.remove(devId);
        String prefixI = "i" + devId + "_", prefixO = "o" + devId + "_";
        portList.removeIf(p -> p.optString("id").startsWith(prefixI) || p.optString("id").startsWith(prefixO));
        sendPorts.keySet().removeIf(k -> k.startsWith(prefixO));
        if (d != null) try { d.close(); } catch (IOException ignored) {}
        pushPorts();
    }

    private static JSONObject port(String id, String name, String type) {
        JSONObject o = new JSONObject();
        try { o.put("id", id); o.put("name", name); o.put("type", type); } catch (Exception ignored) {}
        return o;
    }

    private void pushPorts() {
        String json;
        synchronized (this) { json = new JSONArray(portList).toString(); }
        final String js = "window.__midiPorts&&__midiPorts(" + json + ")";
        runOnUiThread(() -> webView.evaluateJavascript(js, null));
    }

    /** Leitet empfangene MIDI-Bytes direkt an die WebView weiter. */
    private class JsReceiver extends MidiReceiver {
        private final String id;
        JsReceiver(String id) { this.id = id; }
        @Override
        public void onSend(byte[] msg, int offset, int count, long timestamp) {
            if (count <= 0) return;
            StringBuilder sb = new StringBuilder(24 + count * 4);
            sb.append("window.__midiIn&&__midiIn('").append(id).append("',[");
            for (int i = 0; i < count; i++) {
                if (i > 0) sb.append(',');
                sb.append(msg[offset + i] & 0xFF);
            }
            sb.append("])");
            final String js = sb.toString();
            webView.post(() -> webView.evaluateJavascript(js, null));
        }
    }

    /** window.AndroidMidi.post(json) aus dem WebMIDI-Polyfill. */
    class MidiBridge {
        @JavascriptInterface
        public void post(String json) {
            try {
                JSONObject o = new JSONObject(json);
                String cmd = o.optString("cmd");
                if ("list".equals(cmd)) {
                    pushPorts();
                } else if ("send".equals(cmd)) {
                    MidiInputPort p;
                    synchronized (MainActivity.this) { p = sendPorts.get(o.optString("id")); }
                    JSONArray a = o.optJSONArray("data");
                    if (p == null || a == null || a.length() == 0 || a.length() > 256) return;
                    byte[] b = new byte[a.length()];
                    for (int i = 0; i < b.length; i++) b[i] = (byte) a.optInt(i);
                    if (midiHandler != null) midiHandler.post(() -> {
                        try { p.send(b, 0, b.length); } catch (IOException ignored) {}
                    });
                }
            } catch (Exception ignored) {
            }
        }
    }

    @Override
    protected void onDestroy() {
        synchronized (this) {
            for (MidiDevice d : openDevices.values()) try { d.close(); } catch (IOException ignored) {}
            openDevices.clear();
        }
        if (midiThread != null) midiThread.quitSafely();
        if (webView != null) webView.destroy();
        super.onDestroy();
    }
}
