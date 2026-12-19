package de.orgoner.samplelive;

import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiInputPort;
import android.media.midi.MidiManager;
import android.media.midi.MidiOutputPort;
import android.media.midi.MidiReceiver;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** WebView-Hülle für Sample Live 10 mit nativer USB-/BLE-MIDI-Brücke (android.media.midi). */
public class MainActivity extends Activity {
    private static final int FILE_REQ = 42;
    private WebView web;
    private MidiManager midi;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Map<String, MidiInputPort> sendPorts = new ConcurrentHashMap<>();
    private final Map<String, MidiOutputPort> recvPorts = new LinkedHashMap<>();
    private final Map<String, String[]> ports = new LinkedHashMap<>(); // id -> {name, type}
    private final Map<Integer, MidiDevice> devices = new LinkedHashMap<>();
    private ValueCallback<Uri[]> fileCb;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        web = new WebView(this);
        web.setBackgroundColor(Color.rgb(13, 16, 20));
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                Uri u = r.getUrl();
                if ("file".equals(u.getScheme())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    startActivityForResult(p.createIntent(), FILE_REQ);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });
        web.addJavascriptInterface(new Bridge(), "NativeMIDI");
        setContentView(web);

        if (getPackageManager().hasSystemFeature(PackageManager.FEATURE_MIDI)) {
            midi = (MidiManager) getSystemService(MIDI_SERVICE);
            if (midi != null) {
                midi.registerDeviceCallback(new MidiManager.DeviceCallback() {
                    @Override public void onDeviceAdded(MidiDeviceInfo info) { openDevice(info); }
                    @Override public void onDeviceRemoved(MidiDeviceInfo info) { closeDevice(info.getId()); push(); }
                }, ui);
                for (MidiDeviceInfo info : midi.getDevices()) openDevice(info);
            }
        }
        if (state == null) web.loadUrl("file:///android_asset/www/index.html");
        else web.restoreState(state);
    }

    @Override protected void onSaveInstanceState(Bundle out) { super.onSaveInstanceState(out); web.saveState(out); }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == FILE_REQ && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCb = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack(); else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        for (Integer id : new ArrayList<>(devices.keySet())) closeDevice(id);
        web.destroy();
        super.onDestroy();
    }

    private void openDevice(final MidiDeviceInfo info) {
        if (midi == null || devices.containsKey(info.getId())) return;
        midi.openDevice(info, dev -> {
            if (dev == null) return;
            devices.put(info.getId(), dev);
            String base = "d" + info.getId();
            Bundle pr = info.getProperties();
            String name = pr.getString(MidiDeviceInfo.PROPERTY_NAME);
            if (name == null) name = pr.getString(MidiDeviceInfo.PROPERTY_PRODUCT, "MIDI " + info.getId());
            int nIn = info.getInputPortCount(), nOut = info.getOutputPortCount();
            for (MidiDeviceInfo.PortInfo pi : info.getPorts()) {
                int n = pi.getPortNumber();
                if (pi.getType() == MidiDeviceInfo.PortInfo.TYPE_INPUT) {
                    // Eingang des Geräts = Ausgang der App
                    MidiInputPort ip = dev.openInputPort(n);
                    if (ip == null) continue;
                    String id = base + "-i" + n;
                    sendPorts.put(id, ip);
                    ports.put(id, new String[]{nIn > 1 ? name + " " + (n + 1) : name, "output"});
                } else {
                    MidiOutputPort op = dev.openOutputPort(n);
                    if (op == null) continue;
                    final String id = base + "-o" + n;
                    recvPorts.put(id, op);
                    ports.put(id, new String[]{nOut > 1 ? name + " " + (n + 1) : name, "input"});
                    op.connect(new MidiReceiver() {
                        @Override
                        public void onSend(byte[] msg, int off, int count, long ts) {
                            StringBuilder sb = new StringBuilder(count * 4 + 40);
                            sb.append("window.__midiIn&&__midiIn('").append(id).append("',[");
                            for (int i = 0; i < count; i++) {
                                if (i > 0) sb.append(',');
                                sb.append(msg[off + i] & 0xFF);
                            }
                            sb.append("])");
                            final String js = sb.toString();
                            ui.post(() -> web.evaluateJavascript(js, null));
                        }
                    });
                }
            }
            push();
        }, ui);
    }

    private void closeDevice(int devId) {
        String prefix = "d" + devId + "-";
        for (Iterator<Map.Entry<String, String[]>> it = ports.entrySet().iterator(); it.hasNext(); ) {
            String id = it.next().getKey();
            if (!id.startsWith(prefix)) continue;
            it.remove();
            MidiInputPort ip = sendPorts.remove(id);
            MidiOutputPort op = recvPorts.remove(id);
            try { if (ip != null) ip.close(); if (op != null) op.close(); } catch (IOException ignored) { }
        }
        MidiDevice d = devices.remove(devId);
        try { if (d != null) d.close(); } catch (IOException ignored) { }
    }

    private void push() {
        JSONArray a = new JSONArray();
        try {
            for (Map.Entry<String, String[]> e : ports.entrySet()) {
                JSONObject o = new JSONObject();
                o.put("id", e.getKey());
                o.put("name", e.getValue()[0]);
                o.put("type", e.getValue()[1]);
                a.put(o);
            }
        } catch (Exception ignored) { }
        web.evaluateJavascript("window.__midiPorts&&__midiPorts(" + a + ")", null);
    }

    /** Von JavaScript aufgerufen (Binder-Thread). */
    public class Bridge {
        @JavascriptInterface
        public void list() { ui.post(MainActivity.this::push); }

        @JavascriptInterface
        public void send(String id, String json) {
            MidiInputPort p = sendPorts.get(id);
            if (p == null) return;
            try {
                JSONArray a = new JSONArray(json);
                byte[] b = new byte[a.length()];
                for (int i = 0; i < b.length; i++) b[i] = (byte) a.getInt(i);
                p.send(b, 0, b.length);
            } catch (Exception ignored) { }
        }
    }
}
