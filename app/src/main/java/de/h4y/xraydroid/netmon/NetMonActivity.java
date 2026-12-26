package de.h4y.xraydroid.netmon;

import de.h4y.xraydroid.BuildConfig;
import android.app.Activity;
import android.app.AlertDialog;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.TrafficStats;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

public class NetMonActivity extends Activity {

    private static final int GREEN = Color.rgb(0, 255, 120);
    private static final int CYAN = Color.rgb(0, 210, 255);
    private static final int AMBER = Color.rgb(255, 180, 0);
    private static final int RED = Color.rgb(255, 45, 90);
    private static final int DIM = Color.rgb(0, 110, 60);
    private static final int BG = Color.rgb(3, 8, 5);
    private static final int[] PORTS = {21, 22, 23, 53, 80, 139, 443, 445, 554, 631, 1883, 3389, 5000, 8080, 8443, 9100, 62078};

    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private LinearLayout content;
    private TextView status;
    private int section = 0;
    private boolean scanning = false;

    private long lastRx = -1, lastTx = -1, lastT = 0;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("netmon", MODE_PRIVATE);
        buildUi();
        createChannel();
        requestPerms();
        show(0);
        ui.post(live);
    }

    @Override protected void onDestroy() { ui.removeCallbacks(live); super.onDestroy(); }

    private void requestPerms() {
        List<String> need = new ArrayList<>();
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.ACCESS_FINE_LOCATION);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.POST_NOTIFICATIONS);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(android.Manifest.permission.NEARBY_WIFI_DEVICES) != PackageManager.PERMISSION_GRANTED)
            need.add(android.Manifest.permission.NEARBY_WIFI_DEVICES);
        if (!need.isEmpty()) try { requestPermissions(need.toArray(new String[0]), 7); } catch (Throwable ignored) {}
    }

    // ---------- UI-Gerüst ----------
    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    private GradientDrawable box(int stroke) { GradientDrawable g = new GradientDrawable(); g.setColor(Color.BLACK); g.setStroke(dp(1), stroke); g.setCornerRadius(dp(6)); return g; }

    private Button btn(String t, int color) {
        Button b = new Button(this);
        b.setText(t); b.setAllCaps(true); b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        b.setTextColor(color); b.setTextSize(12); b.setBackground(box(color));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f); lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        b.setLayoutParams(lp); return b;
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BG); root.setPadding(dp(10), dp(12), dp(10), dp(8));
        getWindow().setStatusBarColor(Color.BLACK);

        TextView title = new TextView(this);
        title.setText("2H4Y // NETMON"); title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(GREEN); title.setTextSize(22); title.setShadowLayer(12, 0, 0, GREEN);
        root.addView(title);

        status = new TextView(this);
        status.setTypeface(Typeface.MONOSPACE); status.setTextColor(DIM); status.setTextSize(11);
        status.setText("Netzwerkmonitor · v" + BuildConfig.VERSION_NAME + " · bereit");
        root.addView(status);

        LinearLayout nav = new LinearLayout(this);
        String[] tabs = {"Übersicht", "Geräte", "Daten", "Optionen", "Scanner"};
        for (int i = 0; i < tabs.length; i++) { final int idx = i; Button t = btn(tabs[i], GREEN); t.setOnClickListener(v -> show(idx)); nav.addView(t); }
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        nlp.setMargins(0, dp(8), 0, dp(2)); nav.setLayoutParams(nlp); root.addView(nav);

        ScrollView sc = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        sc.setLayoutParams(slp);
        content = new LinearLayout(this); content.setOrientation(LinearLayout.VERTICAL); content.setPadding(0, dp(6), 0, dp(10));
        sc.addView(content); root.addView(sc);

        setContentView(root);
    }

    private void setStatus(String s, int c) { status.setText("Netzwerkmonitor · v" + BuildConfig.VERSION_NAME + " · " + s); status.setTextColor(c); }

    private TextView head(String t) { TextView v = new TextView(this); v.setText(t); v.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); v.setTextColor(GREEN); v.setTextSize(15); v.setPadding(0, dp(6), 0, dp(6)); return v; }

    private View kv(String k, String val, int color) {
        LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); r.setPadding(dp(10), dp(6), dp(10), dp(6));
        r.setBackground(box(DIM)); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); lp.setMargins(0, dp(3), 0, dp(3)); r.setLayoutParams(lp);
        TextView a = new TextView(this); a.setText(k); a.setTypeface(Typeface.MONOSPACE); a.setTextColor(DIM); a.setTextSize(12);
        a.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f));
        TextView bb = new TextView(this); bb.setText(val); bb.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); bb.setTextColor(color); bb.setTextSize(13); bb.setGravity(android.view.Gravity.END);
        bb.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f));
        r.addView(a); r.addView(bb); return r;
    }

    private void show(int idx) {
        section = idx; content.removeAllViews();
        switch (idx) { case 0: overview(); break; case 1: devicesView(); break; case 2: dataView(); break; case 4: scannerView(); break; default: options(); }
    }

    // ---------- Live-Schleife ----------
    private final Runnable live = new Runnable() {
        @Override public void run() {
            try {
                if (section == 0) overviewRefresh();
                else if (section == 2) dataRefresh();
            } catch (Throwable ignored) {}
            ui.postDelayed(this, 2000);
        }
    };

    // ---------- Übersicht ----------
    private TextView ovRssi, ovInternet;
    private void overview() {
        content.addView(head("Mein Netz"));
        Net.Info n = Net.info(this);
        content.addView(kv("Verbindung", n.type, n.wifi ? GREEN : AMBER));
        content.addView(kv("WLAN (SSID)", n.ssid, GREEN));
        content.addView(kv("Router-MAC (BSSID)", n.bssid, DIM + 0x303030));
        content.addView(kv("Band / Frequenz", n.band + (n.freq > 0 ? " · " + n.freq + " MHz" : ""), CYAN));
        content.addView(kv("Linkrate", n.linkMbps >= 0 ? n.linkMbps + " Mbit/s" : "—", CYAN));
        ovRssi = new TextView(this);
        content.addView(kvView("Signal", ovRssi));
        content.addView(kv("Eigene IP", n.ip, GREEN));
        content.addView(kv("Gateway (Router)", n.gateway, GREEN));
        content.addView(kv("Subnetzmaske", n.netmask, DIM + 0x303030));
        content.addView(kv("DNS-Server", n.dns, CYAN));
        ovInternet = new TextView(this);
        content.addView(kvView("Internet", ovInternet));

        LinearLayout row = new LinearLayout(this);
        Button test = btn("Internet-Test", GREEN); Button pub = btn("Öffentliche IP", CYAN); Button upd = btn("Update", AMBER);
        test.setOnClickListener(v -> internetTest()); pub.setOnClickListener(v -> publicIp()); upd.setOnClickListener(v -> Updater.check(this, true));
        row.addView(test); row.addView(pub); row.addView(upd);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); rlp.setMargins(0, dp(6), 0, 0); row.setLayoutParams(rlp);
        content.addView(row);
        overviewRefresh();
    }
    private View kvView(String k, TextView val) {
        LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); r.setPadding(dp(10), dp(6), dp(10), dp(6)); r.setBackground(box(DIM));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); lp.setMargins(0, dp(3), 0, dp(3)); r.setLayoutParams(lp);
        TextView a = new TextView(this); a.setText(k); a.setTypeface(Typeface.MONOSPACE); a.setTextColor(DIM); a.setTextSize(12);
        a.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.1f));
        val.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); val.setTextSize(13); val.setGravity(android.view.Gravity.END); val.setTextColor(GREEN);
        val.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1.5f));
        r.addView(a); r.addView(val); return r;
    }
    private void overviewRefresh() {
        if (ovRssi == null) return;
        Net.Info n = Net.info(this);
        if (n.wifi && n.rssi != 0) { int pct = Net.rssiPct(n.rssi); ovRssi.setText(n.rssi + " dBm (" + pct + "%)"); ovRssi.setTextColor(pct > 55 ? GREEN : pct > 30 ? AMBER : RED); }
        else { ovRssi.setText("—"); ovRssi.setTextColor(DIM); }
    }
    private void internetTest() {
        setStatus("Internet-Test…", AMBER);
        new Thread(() -> {
            int g = Net.latency(Net.info(this).gateway, 1200);
            int w = Net.latency("1.1.1.1", 2000);
            ui.post(() -> { if (ovInternet != null) {
                boolean on = w >= 0;
                ovInternet.setText(on ? "erreichbar · " + w + " ms" : (g >= 0 ? "nur lokal (Router " + g + " ms)" : "offline"));
                ovInternet.setTextColor(on ? GREEN : RED);
            } setStatus("bereit", DIM); });
        }).start();
    }
    private void publicIp() {
        setStatus("öffentliche IP…", AMBER);
        new Thread(() -> { String ip = Net.publicIp(); ui.post(() -> { Toast.makeText(this, ip != null ? "Öffentliche IP: " + ip : "Keine Antwort (offline?)", Toast.LENGTH_LONG).show(); setStatus("bereit", DIM); }); }).start();
    }

    // ---------- Geräte ----------
    private LinearLayout devList; private TextView devInfo;
    private void devicesView() {
        content.addView(head("Geräte im eigenen WLAN"));
        devInfo = new TextView(this); devInfo.setTypeface(Typeface.MONOSPACE); devInfo.setTextColor(DIM); devInfo.setTextSize(12);
        devInfo.setText("Scan tastet dein verbundenes Netz ab (bis ~30 s). Tippe ein Gerät für Eigenschaften.");
        content.addView(devInfo);
        LinearLayout row = new LinearLayout(this);
        Button scan = btn("Scan starten", GREEN); Button reset = btn("Bekannte vergessen", AMBER);
        scan.setOnClickListener(v -> startScan()); reset.setOnClickListener(v -> { prefs.edit().remove("known").apply(); Toast.makeText(this, "Normalzustand zurückgesetzt.", Toast.LENGTH_SHORT).show(); });
        row.addView(scan); row.addView(reset);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); rlp.setMargins(0, dp(6), 0, dp(4)); row.setLayoutParams(rlp);
        content.addView(row);
        devList = new LinearLayout(this); devList.setOrientation(LinearLayout.VERTICAL); content.addView(devList);
    }
    private void startScan() {
        if (scanning) return; scanning = true; setStatus("Scan läuft…", AMBER);
        if (devList != null) devList.removeAllViews();
        final int timeout = prefs.getInt("timeout", 600);
        final boolean names = prefs.getBoolean("names", false);
        new Thread(() -> {
            List<Scan.Host> hosts = Scan.devices(this, timeout, names, (d, t, f) -> ui.post(() -> { if (devInfo != null) devInfo.setText("Scan … " + d + "/" + t + "   gefunden: " + f); }));
            Set<String> known = new HashSet<>(prefs.getStringSet("known", new HashSet<>()));
            boolean first = known.isEmpty();
            List<Scan.Host> fresh = new ArrayList<>();
            for (Scan.Host h : hosts) { if (h.self) { known.add(h.key()); continue; } if (!known.contains(h.key())) { fresh.add(h); known.add(h.key()); } }
            prefs.edit().putStringSet("known", known).apply();
            ui.post(() -> {
                scanning = false; setStatus(hosts.size() + " Geräte", GREEN);
                if (devInfo != null) devInfo.setText(hosts.size() + " Geräte online" + (first ? " – als Normalzustand gelernt." : "."));
                if (devList != null) { devList.removeAllViews(); for (Scan.Host h : hosts) devList.addView(deviceRow(h, !first && fresh.contains(h))); }
            });
            if (!first && prefs.getBoolean("alert", true)) for (Scan.Host h : fresh) notifyNew(h);
        }).start();
    }
    private View deviceRow(Scan.Host h, boolean isNew) {
        LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.HORIZONTAL); r.setPadding(dp(10), dp(9), dp(10), dp(9)); r.setBackground(box(isNew ? RED : DIM));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); lp.setMargins(0, dp(3), 0, dp(3)); r.setLayoutParams(lp);
        LinearLayout left = new LinearLayout(this); left.setOrientation(LinearLayout.VERTICAL); left.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        TextView t1 = new TextView(this); t1.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); t1.setTextSize(14);
        t1.setText((h.self ? "DU · " : h.gateway ? "ROUTER · " : "") + h.ip); t1.setTextColor(h.gateway ? CYAN : GREEN);
        TextView t2 = new TextView(this); t2.setTypeface(Typeface.MONOSPACE); t2.setTextSize(11); t2.setTextColor(DIM);
        String sub = (h.mac.isEmpty() ? "MAC –" : h.mac) + (h.vendor.isEmpty() ? "" : " · " + h.vendor) + (h.latency >= 0 ? " · " + h.latency + " ms" : "");
        t2.setText(sub + (h.name.isEmpty() ? "" : "\n" + h.name));
        left.addView(t1); left.addView(t2);
        TextView badge = new TextView(this); badge.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); badge.setTextSize(11);
        badge.setText(isNew ? "NEU" : "›"); badge.setTextColor(isNew ? RED : DIM); badge.setGravity(android.view.Gravity.CENTER_VERTICAL);
        r.addView(left); r.addView(badge);
        r.setOnClickListener(v -> deviceDetail(h));
        return r;
    }
    private void deviceDetail(Scan.Host h) {
        final TextView tv = new TextView(this); tv.setTypeface(Typeface.MONOSPACE); tv.setTextColor(GREEN); tv.setTextSize(12); tv.setPadding(dp(14), dp(12), dp(14), dp(12)); tv.setTextIsSelectable(true);
        StringBuilder sb = new StringBuilder();
        sb.append("IP:        ").append(h.ip).append("\n");
        sb.append("MAC:       ").append(h.mac.isEmpty() ? "– (Android gibt sie evtl. nicht frei)" : h.mac).append("\n");
        sb.append("Hersteller:").append(h.vendor.isEmpty() ? " –" : " " + h.vendor).append("\n");
        sb.append("Name:      ").append(h.name.isEmpty() ? "–" : h.name).append("\n");
        sb.append("Latenz:    ").append(h.latency >= 0 ? h.latency + " ms" : "–").append("\n");
        sb.append("Rolle:     ").append(h.self ? "dieses Gerät" : h.gateway ? "Router/Gateway" : "Gerät").append("\n\n");
        sb.append("Ports: wird geprüft …");
        tv.setText(sb.toString());
        ScrollView sv = new ScrollView(this); sv.addView(tv);
        AlertDialog dlg = new AlertDialog.Builder(this).setTitle("Eigenschaften · " + h.ip).setView(sv).setPositiveButton("OK", null).create();
        dlg.show();
        final int timeout = prefs.getInt("timeout", 600);
        new Thread(() -> {
            List<Integer> open = Net.portScan(h.ip, PORTS, timeout);
            StringBuilder ps = new StringBuilder();
            if (open.isEmpty()) ps.append("Ports: keine der geprüften offen.");
            else { ps.append("Offene Ports:\n"); for (int p : open) ps.append("  ").append(p).append("  ").append(Net.portName(p)).append("\n"); }
            ps.append("\n(Geprüft im eigenen Netz. Offene Ports = erreichbare Dienste, nicht automatisch unsicher.)");
            final String out = sb.substring(0, sb.indexOf("Ports: wird")) + ps;
            ui.post(() -> tv.setText(out));
        }).start();
    }
    private void notifyNew(Scan.Host h) {
        try {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            android.app.Notification.Builder b = (Build.VERSION.SDK_INT >= 26)
                    ? new android.app.Notification.Builder(this, "netmon")
                    : new android.app.Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.stat_sys_warning).setContentTitle("Neues Gerät im WLAN")
                    .setContentText(h.ip + (h.vendor.isEmpty() ? "" : " · " + h.vendor)).setAutoCancel(true);
            nm.notify((int) (System.currentTimeMillis() & 0xFFFFFF), b.build());
        } catch (Throwable ignored) {}
    }

    // ---------- Daten ----------
    private TextView dRx, dTx, dUp, dDown;
    private void dataView() {
        content.addView(head("Datenverbrauch (seit Boot)"));
        dRx = new TextView(this); dTx = new TextView(this); dUp = new TextView(this); dDown = new TextView(this);
        content.addView(kvView("Empfangen (RX)", dRx));
        content.addView(kvView("Gesendet (TX)", dTx));
        content.addView(kvView("Rate ↓", dDown));
        content.addView(kvView("Rate ↑", dUp));
        TextView note = new TextView(this); note.setTypeface(Typeface.MONOSPACE); note.setTextColor(DIM); note.setTextSize(11); note.setPadding(0, dp(8), 0, 0);
        note.setText("Gesamter Datenverkehr des Geräts (alle Apps). Werte setzen sich beim Neustart zurück.");
        content.addView(note);
        lastRx = -1; dataRefresh();
    }
    private void dataRefresh() {
        if (dRx == null) return;
        long rx = TrafficStats.getTotalRxBytes(), tx = TrafficStats.getTotalTxBytes(), now = System.currentTimeMillis();
        if (rx == TrafficStats.UNSUPPORTED) { dRx.setText("nicht verfügbar"); return; }
        dRx.setText(fmt(rx)); dTx.setText(fmt(tx));
        if (lastRx >= 0 && now > lastT) {
            double dt = (now - lastT) / 1000.0;
            dDown.setText(rate((rx - lastRx) / dt)); dUp.setText(rate((tx - lastTx) / dt));
        } else { dDown.setText("… misst"); dUp.setText("… misst"); }
        lastRx = rx; lastTx = tx; lastT = now;
    }
    private static String fmt(long b) {
        double v = b; String[] u = {"B", "KB", "MB", "GB", "TB"}; int i = 0;
        while (v >= 1024 && i < u.length - 1) { v /= 1024; i++; }
        return String.format(Locale.GERMANY, "%.1f %s", v, u[i]);
    }
    private static String rate(double bps) { return fmt((long) bps) + "/s"; }

    // ---------- Scanner (Port-Scan) ----------
    private boolean scanBusy = false;

    private EditText numField(String hint, String val) {
        EditText e = new EditText(this);
        e.setHint(hint); e.setText(val); e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_NUMBER);
        e.setTextColor(GREEN); e.setHintTextColor(DIM); e.setTypeface(Typeface.MONOSPACE); e.setTextSize(13);
        e.setBackground(box(DIM)); e.setPadding(dp(8), dp(8), dp(8), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3)); e.setLayoutParams(lp);
        return e;
    }
    private int pint(EditText e, int def) { try { return Integer.parseInt(e.getText().toString().trim()); } catch (Exception x) { return def; } }

    private void scannerView() {
        content.addView(head("Port-Scanner"));
        TextView hintTv = new TextView(this);
        hintTv.setTypeface(Typeface.MONOSPACE); hintTv.setTextColor(DIM); hintTv.setTextSize(11);
        hintTv.setText("Ziel im eigenen Netz / mit Erlaubnis. Dienste + Banner werden erkannt.");
        content.addView(hintTv);

        Net.Info ni = Net.info(this);
        final EditText host = new EditText(this);
        host.setText((ni.gateway != null && !ni.gateway.equals("—")) ? ni.gateway : (ni.base != null ? ni.base + "1" : ""));
        host.setHint("Ziel-IP"); host.setSingleLine(true);
        host.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        host.setTextColor(GREEN); host.setHintTextColor(DIM); host.setTypeface(Typeface.MONOSPACE); host.setTextSize(14);
        host.setBackground(box(DIM)); host.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        hlp.setMargins(dp(3), dp(6), dp(3), dp(4)); host.setLayoutParams(hlp);
        content.addView(host);

        final CheckBox banner = new CheckBox(this);
        banner.setText("Banner lesen (Dienst-Kennung)"); banner.setChecked(true);
        banner.setTextColor(GREEN); banner.setTypeface(Typeface.MONOSPACE); banner.setTextSize(12);
        banner.setButtonTintList(android.content.res.ColorStateList.valueOf(GREEN));
        content.addView(banner);

        final TextView out = new TextView(this);
        out.setTypeface(Typeface.MONOSPACE); out.setTextColor(GREEN); out.setTextSize(11); out.setTextIsSelectable(true);
        out.setPadding(dp(8), dp(8), dp(8), dp(8));
        final ScrollView sv = new ScrollView(this); sv.setBackground(box(DIM)); sv.addView(out);
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(300));
        svlp.setMargins(dp(3), dp(6), dp(3), 0); sv.setLayoutParams(svlp);

        LinearLayout r1 = new LinearLayout(this);
        Button b20 = btn("Top 20", GREEN), b100 = btn("Top 100", GREEN), b1k = btn("1–1024", GREEN);
        r1.addView(b20); r1.addView(b100); r1.addView(b1k); content.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        final EditText from = numField("von", "1"), to = numField("bis", "1024");
        Button bc = btn("Bereich", GREEN);
        r2.addView(from); r2.addView(to); r2.addView(bc); content.addView(r2);

        content.addView(sv);

        b20.setOnClickListener(v -> runPortScan(host.getText().toString().trim(), Net.TOP20, banner.isChecked(), out, sv));
        b100.setOnClickListener(v -> runPortScan(host.getText().toString().trim(), Net.TOP100, banner.isChecked(), out, sv));
        b1k.setOnClickListener(v -> runPortScan(host.getText().toString().trim(), Net.range(1, 1024), banner.isChecked(), out, sv));
        bc.setOnClickListener(v -> runPortScan(host.getText().toString().trim(), Net.range(pint(from, 1), pint(to, 1024)), banner.isChecked(), out, sv));
    }

    private void runPortScan(String host, int[] ports, boolean banner, TextView out, ScrollView sv) {
        if (host == null || host.isEmpty()) { Toast.makeText(this, "Ziel fehlt.", Toast.LENGTH_SHORT).show(); return; }
        if (scanBusy) { Toast.makeText(this, "Scan läuft bereits.", Toast.LENGTH_SHORT).show(); return; }
        scanBusy = true;
        final int timeout = prefs.getInt("timeout", 600);
        out.setText("Scanne " + host + " — " + ports.length + " Ports …\n");
        final String tgt = host;
        new Thread(() -> {
            boolean up = Net.reachable(tgt, 1000);
            ui.post(() -> out.append(up ? "Host erreichbar.\n\n" : "Host antwortet nicht auf Ping — scanne trotzdem.\n\n"));
            ExecutorService pool = Executors.newFixedThreadPool(48);
            final CountDownLatch latch = new CountDownLatch(ports.length);
            final AtomicInteger openN = new AtomicInteger(0);
            for (int p : ports) {
                final int port = p;
                pool.execute(() -> {
                    try {
                        String b = Net.grab(tgt, port, timeout);
                        if (b != null) {
                            openN.incrementAndGet();
                            final String line = "  OFFEN  " + port + "  " + Net.portName(port) + (b.isEmpty() ? "" : "  — " + b) + "\n";
                            ui.post(() -> { out.append(line); sv.post(() -> sv.fullScroll(View.FOCUS_DOWN)); });
                        }
                    } finally { latch.countDown(); }
                });
            }
            try { latch.await(5, TimeUnit.MINUTES); } catch (InterruptedException ignored) {}
            pool.shutdownNow();
            ui.post(() -> out.append("\nFertig. " + openN.get() + " offene Ports von " + ports.length + " geprüft.\n"));
            scanBusy = false;
        }, "portscan").start();
    }

    // ---------- Optionen ----------
    private void options() {
        content.addView(head("Optionen / Eigenschaften"));
        content.addView(checkOpt("Geräte-Namen auflösen (Reverse-DNS)", "names", false, "Zeigt Hostnamen, macht den Scan aber langsamer."));
        content.addView(checkOpt("Alarm bei neuem Gerät", "alert", true, "Benachrichtigung, wenn ein unbekanntes Gerät auftaucht."));
        content.addView(checkOpt("Bildschirm anlassen", "awake", false, "Display bleibt an, solange die App offen ist."));
        applyAwake();

        content.addView(sliderOpt("Timeout pro Gerät", "timeout", 200, 1500, 100, "ms"));

        TextView info = new TextView(this); info.setTypeface(Typeface.MONOSPACE); info.setTextColor(DIM); info.setTextSize(11); info.setPadding(0, dp(12), 0, 0);
        info.setText("2H4Y NETMON v" + BuildConfig.VERSION_NAME + " (Code " + BuildConfig.VERSION_CODE + ")\n"
                + "Rein passiv und nur im eigenen, verbundenen Netz. Kein Login, kein Angriff.\n"
                + "Ehrlich: Ohne Root sind manche Infos begrenzt (fremde MAC-Adressen gibt Android 10+ oft nicht frei; "
                + "Latenz wird über TCP statt echtem Ping gemessen).\n"
                + "Updates & Quellcode: GitHub " + Updater.REPO + " (Branch netmon).");
        content.addView(info);
        Button upd = btn("Update prüfen", AMBER); upd.setOnClickListener(v -> Updater.check(this, true));
        LinearLayout row = new LinearLayout(this); row.addView(upd);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); rlp.setMargins(0, dp(8), 0, 0); row.setLayoutParams(rlp);
        content.addView(row);
    }
    private View checkOpt(String label, String key, boolean def, String desc) {
        LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.VERTICAL); r.setPadding(dp(10), dp(8), dp(10), dp(8)); r.setBackground(box(DIM));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); lp.setMargins(0, dp(3), 0, dp(3)); r.setLayoutParams(lp);
        CheckBox cb = new CheckBox(this); cb.setText(label); cb.setTextColor(GREEN); cb.setTypeface(Typeface.MONOSPACE); cb.setTextSize(13);
        cb.setButtonTintList(android.content.res.ColorStateList.valueOf(GREEN)); cb.setChecked(prefs.getBoolean(key, def));
        cb.setOnCheckedChangeListener((v, c) -> { prefs.edit().putBoolean(key, c).apply(); if (key.equals("awake")) applyAwake(); });
        TextView d = new TextView(this); d.setText(desc); d.setTypeface(Typeface.MONOSPACE); d.setTextColor(DIM); d.setTextSize(11);
        r.addView(cb); r.addView(d); return r;
    }
    private View sliderOpt(String label, String key, int min, int max, int step, String unit) {
        LinearLayout r = new LinearLayout(this); r.setOrientation(LinearLayout.VERTICAL); r.setPadding(dp(10), dp(8), dp(10), dp(8)); r.setBackground(box(DIM));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); lp.setMargins(0, dp(3), 0, dp(3)); r.setLayoutParams(lp);
        final TextView t = new TextView(this); t.setTypeface(Typeface.MONOSPACE); t.setTextColor(GREEN); t.setTextSize(13);
        int cur = prefs.getInt(key, 600); t.setText(label + ": " + cur + " " + unit);
        android.widget.SeekBar sb = new android.widget.SeekBar(this);
        sb.setMax((max - min) / step); sb.setProgress((cur - min) / step);
        sb.getProgressDrawable().setColorFilter(GREEN, android.graphics.PorterDuff.Mode.SRC_IN);
        sb.getThumb().setColorFilter(GREEN, android.graphics.PorterDuff.Mode.SRC_IN);
        sb.setOnSeekBarChangeListener(new android.widget.SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(android.widget.SeekBar s, int p, boolean u) { int val = min + p * step; t.setText(label + ": " + val + " " + unit); prefs.edit().putInt(key, val).apply(); }
            public void onStartTrackingTouch(android.widget.SeekBar s) {}
            public void onStopTrackingTouch(android.widget.SeekBar s) {}
        });
        r.addView(t); r.addView(sb); return r;
    }
    private void applyAwake() {
        if (prefs.getBoolean("awake", false)) getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
    }

    private void createChannel() {
        if (Build.VERSION.SDK_INT >= 26) {
            NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            NotificationChannel ch = new NotificationChannel("netmon", "Netzwerk-Alarme", NotificationManager.IMPORTANCE_HIGH);
            nm.createNotificationChannel(ch);
        }
    }
}
