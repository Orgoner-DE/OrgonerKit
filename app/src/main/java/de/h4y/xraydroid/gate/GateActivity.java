package de.h4y.xraydroid.gate;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.TypedValue;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.net.NetworkInterface;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.h4y.xraydroid.BuildConfig;
import de.h4y.xraydroid.monitor.MonitorBus;
import de.h4y.xraydroid.monitor.NetScan;

/**
 * SECNET GATE — das Handy als Schutz-Gateway vor dem PC.
 * Ohne Root KEINE echte Paketfilterung des durchgereichten PC-Verkehrs (das macht die
 * Windows-Firewall am PC). Das Handy ist Relais + Wächter + Melder: es scannt das
 * geteilte Netz, führt eine Sperrliste und stellt beides als lokalen Status (HTTP :8787)
 * bereit, den die Windows-SECNET-App abruft und in Firewall-Regeln umsetzt.
 */
public class GateActivity extends Activity implements GateServer.State {

    private static final int GREEN = Color.rgb(0, 255, 120), AMBER = Color.rgb(255, 180, 0),
            RED = Color.rgb(255, 45, 90), CYAN = Color.rgb(0, 210, 255), DIM = Color.rgb(0, 110, 60), BG = Color.rgb(3, 8, 5);

    // Starter-Sperrliste (Tracker/Schad-Indikatoren). Defensiv, erweiterbar; der PC kann zusätzlich öffentliche Listen laden.
    private static final String[] BLOCK = {
            "doubleclick.net", "googleadservices.com", "ads.yahoo.com", "adservice.google.com",
            "track.adform.net", "scorecardresearch.com", "quantserve.com", "taboola.com", "outbrain.com",
            "coin-hive.com", "cnhv.co", "cryptonight.net",          // Krypto-Miner
            "malwaredomainlist.com", "phishtank-example.invalid"     // Platzhalter – PC ersetzt/ergänzt durch echte Feeds
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private GateServer server;
    private boolean on = false;
    private volatile int devices = 0, unknown = 0, rfAlerts = 0;
    private volatile String ampel = "green";

    private TextView statusBig, info, log;
    private Button toggle;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("gate", MODE_PRIVATE);
        server = new GateServer(this);
        buildUi();
        refreshInfo();
    }
    @Override protected void onDestroy() { ui.removeCallbacks(watch); if (server != null) server.stop(); super.onDestroy(); }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    private GradientDrawable box(int s) { GradientDrawable g = new GradientDrawable(); g.setColor(Color.BLACK); g.setStroke(dp(1), s); g.setCornerRadius(dp(6)); return g; }
    private Button btn(String t, int c) {
        Button b = new Button(this); b.setText(t); b.setAllCaps(true); b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        b.setTextColor(c); b.setTextSize(12); b.setBackground(box(c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f); lp.setMargins(dp(3), dp(3), dp(3), dp(3)); b.setLayoutParams(lp); return b;
    }

    private void buildUi() {
        getWindow().setStatusBarColor(Color.BLACK);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BG); root.setPadding(dp(12), dp(14), dp(12), dp(10));
        TextView title = new TextView(this); title.setText("2H4Y // SECNET GATE"); title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(GREEN); title.setTextSize(21); title.setShadowLayer(12, 0, 0, GREEN); root.addView(title);
        TextView sub = new TextView(this); sub.setText("Handy als Schutz-Schranke vor dem PC · v" + BuildConfig.VERSION_NAME);
        sub.setTypeface(Typeface.MONOSPACE); sub.setTextColor(DIM); sub.setTextSize(11); root.addView(sub);

        statusBig = new TextView(this); statusBig.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); statusBig.setTextSize(20);
        statusBig.setPadding(dp(12), dp(12), dp(12), dp(12)); statusBig.setBackground(box(GREEN)); statusBig.setTextColor(GREEN);
        statusBig.setText("SCHUTZ: AUS");
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); slp.setMargins(0, dp(10), 0, dp(6)); statusBig.setLayoutParams(slp);
        root.addView(statusBig);

        LinearLayout row1 = new LinearLayout(this);
        toggle = btn("▶ Schutz starten", GREEN);
        Button usb = btn("USB-Tethering", CYAN);
        Button ap = btn("Hotspot", CYAN);
        row1.addView(toggle); row1.addView(usb); row1.addView(ap); root.addView(row1);

        LinearLayout row0 = new LinearLayout(this);
        Button sig = btn("📡 Signal-Radar / Boost", GREEN);
        row0.addView(sig); root.addView(row0);
        sig.setOnClickListener(v -> startActivity(new Intent(this, SignalActivity.class)));

        info = new TextView(this); info.setTypeface(Typeface.MONOSPACE); info.setTextColor(GREEN); info.setTextSize(12); info.setPadding(dp(10), dp(10), dp(10), dp(10)); info.setBackground(box(DIM));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT); ilp.setMargins(0, dp(6), 0, dp(6)); info.setLayoutParams(ilp);
        root.addView(info);

        ScrollView sv = new ScrollView(this); LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f); sv.setLayoutParams(lp2); sv.setBackground(box(DIM));
        log = new TextView(this); log.setTypeface(Typeface.MONOSPACE); log.setTextColor(DIM); log.setTextSize(11); log.setPadding(dp(8), dp(8), dp(8), dp(8)); sv.addView(log); root.addView(sv);

        setContentView(root);
        toggle.setOnClickListener(v -> { if (on) stop(); else start(); });
        usb.setOnClickListener(v -> openTether("com.android.settings", "com.android.settings.TetherSettings"));
        ap.setOnClickListener(v -> openTether("com.android.settings", "com.android.settings.wifi.tether.WifiTetherSettings"));
    }

    private void openTether(String pkg, String cls) {
        try { Intent i = new Intent(); i.setComponent(new ComponentName(pkg, cls)); i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(i); return; } catch (Exception ignored) {}
        try { startActivity(new Intent(Settings.ACTION_WIRELESS_SETTINGS)); } catch (Exception e) { Toast.makeText(this, "Einstellungen manuell öffnen: Verbindungen → Hotspot/Tethering.", Toast.LENGTH_LONG).show(); }
    }

    private void start() {
        try { server.start(); } catch (Exception e) { Toast.makeText(this, "Port 8787 belegt? " + e.getMessage(), Toast.LENGTH_LONG).show(); return; }
        on = true; toggle.setText("■ Schutz stoppen"); addLog("[+] Schutz-Gateway aktiv. HTTP-Status auf Port " + GateServer.PORT + ".");
        ui.post(watch); refreshInfo();
    }
    private void stop() { on = false; server.stop(); ui.removeCallbacks(watch); toggle.setText("▶ Schutz starten"); setStatus("green", "SCHUTZ: AUS"); addLog("[=] Gateway gestoppt."); refreshInfo(); }

    private final Runnable watch = new Runnable() {
        @Override public void run() {
            if (!on) return;
            new Thread(() -> {
                List<NetScan.Host> hosts = NetScan.scan(getApplicationContext(), null);
                Set<String> known = new HashSet<>(prefs.getStringSet("gate_known", new HashSet<>()));
                boolean first = known.isEmpty(); int unk = 0;
                for (NetScan.Host h : hosts) { if (h.self) { known.add(h.key()); continue; } if (!known.contains(h.key())) { unk++; known.add(h.key()); } }
                prefs.edit().putStringSet("gate_known", known).apply();
                int rf = 0;
                try { for (MonitorBus.Alert a : MonitorBus.get().snapshotAlerts()) if (a.severity >= MonitorBus.SEV_WARN) rf++; } catch (Throwable ignored) {}
                devices = hosts.size(); unknown = first ? 0 : unk; rfAlerts = rf;
                String amp = (rfAlerts > 0 || unknown > 0) ? (rfAlerts > 0 ? "red" : "amber") : "green";
                ampel = amp;
                ui.post(() -> {
                    String txt = amp.equals("red") ? "SCHUTZ: ROT — Funk-Bedrohung" : amp.equals("amber") ? "SCHUTZ: GELB — neues Gerät" : "SCHUTZ: GRÜN";
                    setStatus(amp, txt);
                    addLog("[*] " + devices + " Geräte" + (unknown > 0 ? ", " + unknown + " neu" : "") + (rfAlerts > 0 ? ", " + rfAlerts + " Funk-Warnung(en)" : "") + ".");
                    refreshInfo();
                });
            }, "gate-watch").start();
            ui.postDelayed(this, 30000);
        }
    };

    private void setStatus(String amp, String text) {
        int c = amp.equals("red") ? RED : amp.equals("amber") ? AMBER : GREEN;
        statusBig.setTextColor(c); statusBig.setBackground(box(c)); statusBig.setText(text);
    }

    private void refreshInfo() {
        List<String> ips = localIps();
        StringBuilder sb = new StringBuilder();
        sb.append(on ? "Status-Adresse(n) für den PC:\n" : "So geht's:\n");
        if (on) {
            for (String ip : ips) sb.append("  http://").append(ip).append(":").append(GateServer.PORT).append("/status\n");
            if (ips.isEmpty()) sb.append("  (noch keine Tether-Adresse — Tethering/Hotspot einschalten)\n");
            sb.append("Sperrliste: http://<obige IP>:").append(GateServer.PORT).append("/blocklist (").append(BLOCK.length).append(" Einträge)");
        } else {
            sb.append("  1) Hotspot ODER USB-Tethering einschalten (Buttons oben)\n");
            sb.append("  2) PC damit verbinden\n  3) \"Schutz starten\" — dann in SECNET-Windows die Handy-Adresse eintragen.");
        }
        info.setText(sb.toString());
    }

    private void addLog(String s) { log.append(s + "\n"); }

    /** IPv4-Adressen des Geräts, Tether-Kandidaten (USB 192.168.42., Hotspot 192.168.43.) zuerst. */
    private List<String> localIps() {
        List<String> all = new ArrayList<>();
        try {
            Enumeration<NetworkInterface> ifs = NetworkInterface.getNetworkInterfaces();
            while (ifs != null && ifs.hasMoreElements()) {
                NetworkInterface ni = ifs.nextElement();
                if (!ni.isUp() || ni.isLoopback()) continue;
                Enumeration<java.net.InetAddress> as = ni.getInetAddresses();
                while (as.hasMoreElements()) {
                    java.net.InetAddress a = as.nextElement();
                    if (a instanceof java.net.Inet4Address && !a.isLoopbackAddress()) all.add(a.getHostAddress());
                }
            }
        } catch (Throwable ignored) {}
        Collections.sort(all, (x, y) -> rank(y) - rank(x));
        return all;
    }
    private int rank(String ip) { if (ip.startsWith("192.168.42.")) return 3; if (ip.startsWith("192.168.43.")) return 2; if (ip.startsWith("192.168.")) return 1; return 0; }

    // ---- GateServer.State ----
    @Override public String statusJson() {
        List<String> ips = localIps();
        StringBuilder j = new StringBuilder();
        j.append("{\"app\":\"SECNET-GATE\",\"version\":\"").append(BuildConfig.VERSION_NAME).append("\",");
        j.append("\"protection\":").append(on ? "true" : "false").append(",");
        j.append("\"ampel\":\"").append(ampel).append("\",");
        j.append("\"devices\":").append(devices).append(",\"unknown\":").append(unknown).append(",\"rfAlerts\":").append(rfAlerts).append(",");
        j.append("\"blocklistCount\":").append(BLOCK.length).append(",\"ts\":").append(System.currentTimeMillis()).append(",");
        j.append("\"ips\":[");
        for (int i = 0; i < ips.size(); i++) { if (i > 0) j.append(","); j.append("\"").append(ips.get(i)).append("\""); }
        j.append("]}");
        return j.toString();
    }
    @Override public String blocklist() {
        StringBuilder s = new StringBuilder();
        for (String b : BLOCK) s.append(b).append("\n");
        return s.toString();
    }
}
