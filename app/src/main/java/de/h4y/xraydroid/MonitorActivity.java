package de.h4y.xraydroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.MediaStore;
import android.provider.Settings;
import android.text.InputType;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import de.h4y.xraydroid.monitor.Assess;
import de.h4y.xraydroid.monitor.Detector;
import de.h4y.xraydroid.monitor.MonitorBus;
import de.h4y.xraydroid.monitor.NetScan;
import de.h4y.xraydroid.monitor.RadioMonitorService;

public class MonitorActivity extends Activity implements MonitorBus.Listener {

    private static final int GREEN = Color.rgb(0, 255, 120);
    private static final int RED = Color.rgb(255, 40, 90);
    private static final int AMBER = Color.rgb(255, 180, 0);
    private static final int DIM = Color.rgb(0, 110, 60);
    private static final int BG = Color.rgb(3, 8, 5);
    private static final int REQ = 77;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final MonitorBus bus = MonitorBus.get();
    private SharedPreferences prefs;

    private TextView status, alertView, logView;
    private ScrollView logScroll, alertScroll;
    private EditText intervalField;
    private Button startBtn, stopBtn;
    private CheckBox stealth;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("xd", MODE_PRIVATE);
        buildUi();
        refreshAll();
    }

    @Override protected void onResume() {
        super.onResume();
        bus.setListener(this);
        refreshState();
        refreshAll();
    }

    @Override protected void onPause() {
        super.onPause();
        bus.setListener(null);
    }

    // ---------- UI-Helfer ----------

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable box(int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.BLACK);
        g.setStroke(dp(1), stroke);
        g.setCornerRadius(dp(6));
        return g;
    }

    private Button btn(String t, int color) {
        Button bt = new Button(this);
        bt.setText(t);
        bt.setAllCaps(true);
        bt.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        bt.setTextColor(color);
        bt.setTextSize(12);
        bt.setBackground(box(color));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        bt.setLayoutParams(lp);
        return bt;
    }

    private TextView label(String t) {
        TextView tv = new TextView(this);
        tv.setText(t);
        tv.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        tv.setTextColor(DIM);
        tv.setTextSize(11);
        tv.setPadding(dp(4), dp(8), dp(4), dp(2));
        return tv;
    }

    private void buildUi() {
        getWindow().setStatusBarColor(Color.BLACK);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(10), dp(12), dp(10), dp(10));

        TextView title = new TextView(this);
        title.setText("FUNK-MONITOR // 777");
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(GREEN);
        title.setTextSize(20);
        title.setShadowLayer(12, 0, 0, GREEN);
        root.addView(title);

        status = new TextView(this);
        status.setTypeface(Typeface.MONOSPACE);
        status.setTextColor(DIM);
        status.setTextSize(11);
        root.addView(status);

        intervalField = new EditText(this);
        intervalField.setHint("Scan-Intervall in Sekunden (min. 10)");
        intervalField.setText(String.valueOf(Math.max(10, prefs.getInt("mon_interval", 25))));
        intervalField.setSingleLine(true);
        intervalField.setInputType(InputType.TYPE_CLASS_NUMBER);
        intervalField.setTypeface(Typeface.MONOSPACE);
        intervalField.setTextColor(GREEN);
        intervalField.setHintTextColor(DIM);
        intervalField.setBackground(box(DIM));
        intervalField.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        ilp.setMargins(dp(3), dp(8), dp(3), dp(2));
        intervalField.setLayoutParams(ilp);
        root.addView(intervalField);

        LinearLayout row = new LinearLayout(this);
        startBtn = btn("▶ Überwachen", GREEN);
        stopBtn = btn("■ Stop", RED);
        row.addView(startBtn);
        row.addView(stopBtn);
        root.addView(row);

        stealth = new CheckBox(this);
        stealth.setText("Stealth/Lokal-Modus (keine Netz-Abfragen der App, kein Auto-Update)");
        stealth.setChecked(prefs.getBoolean("stealth", false));
        stealth.setTextColor(DIM);
        stealth.setTypeface(Typeface.MONOSPACE);
        stealth.setTextSize(11);
        stealth.setButtonTintList(android.content.res.ColorStateList.valueOf(DIM));
        stealth.setOnCheckedChangeListener((v, c) -> prefs.edit().putBoolean("stealth", c).apply());
        root.addView(stealth);

        LinearLayout row2 = new LinearLayout(this);
        Button netze = btn("Netze", GREEN);
        Button geraete = btn("Geräte", GREEN);
        Button karte = btn("Karte", GREEN);
        row2.addView(netze); row2.addView(geraete); row2.addView(karte);
        root.addView(row2);

        LinearLayout row3 = new LinearLayout(this);
        Button mac = btn("Spuren", GREEN);
        Button rep = btn("Bericht", GREEN);
        Button reset = btn("Reset", AMBER);
        Button wipe = btn("Löschen", RED);
        row3.addView(mac); row3.addView(rep); row3.addView(reset); row3.addView(wipe);
        root.addView(row3);

        root.addView(label("WARNUNGEN (neueste zuerst)"));
        alertScroll = new ScrollView(this);
        alertScroll.setBackground(box(RED));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.1f);
        alp.setMargins(dp(3), dp(2), dp(3), dp(4));
        alertScroll.setLayoutParams(alp);
        alertView = new TextView(this);
        alertView.setTypeface(Typeface.MONOSPACE);
        alertView.setTextSize(11);
        alertView.setTextColor(GREEN);
        alertView.setTextIsSelectable(true);
        alertView.setPadding(dp(8), dp(8), dp(8), dp(8));
        alertScroll.addView(alertView);
        root.addView(alertScroll);

        root.addView(label("LIVE-PROTOKOLL"));
        logScroll = new ScrollView(this);
        logScroll.setBackground(box(DIM));
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        llp.setMargins(dp(3), dp(2), dp(3), 0);
        logScroll.setLayoutParams(llp);
        logView = new TextView(this);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextSize(10f);
        logView.setTextColor(GREEN);
        logView.setPadding(dp(8), dp(8), dp(8), dp(8));
        logScroll.addView(logView);
        root.addView(logScroll);

        setContentView(root);

        startBtn.setOnClickListener(v -> start());
        stopBtn.setOnClickListener(v -> stop());
        netze.setOnClickListener(v -> showAssessments());
        geraete.setOnClickListener(v -> scanDevices());
        karte.setOnClickListener(v -> startActivity(new Intent(this, MapActivity.class)));
        mac.setOnClickListener(v -> spuren());
        rep.setOnClickListener(v -> exportReport());
        reset.setOnClickListener(v -> {
            new Detector(prefs).resetBaseline();
            toast("Lern-Basis zurückgesetzt – bekannte Netze/Zellen vergessen.");
        });
        wipe.setOnClickListener(v -> { bus.clear(); refreshAll(); toast("Protokoll gelöscht."); });
    }

    // ---------- Start / Stop + Rechte ----------

    private int interval() {
        try { return Math.max(10, Integer.parseInt(intervalField.getText().toString().trim())); }
        catch (Exception e) { return 25; }
    }

    private String[] needed() {
        java.util.List<String> p = new java.util.ArrayList<>();
        p.add(android.Manifest.permission.ACCESS_FINE_LOCATION);
        p.add(android.Manifest.permission.READ_PHONE_STATE);
        if (Build.VERSION.SDK_INT >= 33) {
            p.add("android.permission.POST_NOTIFICATIONS");
            p.add("android.permission.NEARBY_WIFI_DEVICES");
        }
        return p.toArray(new String[0]);
    }

    private boolean allGranted() {
        if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != android.content.pm.PackageManager.PERMISSION_GRANTED)
            return false;
        return true;
    }

    private void start() {
        prefs.edit().putInt("mon_interval", interval()).apply();
        if (!allGranted()) {
            requestPermissions(needed(), REQ);
            return;
        }
        launch();
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        if (req == REQ) {
            if (allGranted()) launch();
            else new AlertDialog.Builder(this)
                    .setTitle("Standortrecht nötig")
                    .setMessage("Android gibt WLAN-Scan-Ergebnisse und Funkzellen-Daten nur mit Standortberechtigung frei. "
                            + "Ohne sie kann der Monitor nichts sehen.")
                    .setPositiveButton("Einstellungen", (d, w) -> {
                        try { startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))); } catch (Exception ignored) {}
                    })
                    .setNegativeButton("Abbrechen", null)
                    .show();
        }
    }

    private void launch() {
        Intent i = new Intent(this, RadioMonitorService.class);
        i.putExtra(RadioMonitorService.EXTRA_INTERVAL, interval() * 1000);
        if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
        toast("Monitor läuft – Hintergrund möglich.");
        ui.postDelayed(this::refreshState, 400);
    }

    private void stop() {
        Intent i = new Intent(this, RadioMonitorService.class);
        i.setAction("STOP");
        startService(i);
        ui.postDelayed(this::refreshState, 400);
    }

    private void spuren() {
        new AlertDialog.Builder(this)
                .setTitle("Spuren verwischen")
                .setMessage("Was eine App ohne Root kann:\n\n"
                        + "• WLAN-MAC je Netz zufällig (verhindert WLAN-Tracking) – in den WLAN-Einstellungen pro Netz auf \"zufällige MAC\" stellen.\n"
                        + "• Stealth/Lokal-Modus hält die App ruhig: keine Update- oder Netz-Abfragen.\n"
                        + "• Protokoll und Lern-Basis lassen sich jederzeit löschen.\n"
                        + "• Funkstille = Flugmodus: schaltet WLAN und Mobilfunk ab, kein Senden mehr.\n\n"
                        + "Ehrlich: Gegen Mobilfunk-Ortung (IMSI/IMEI) hilft nur Flugmodus oder Gerät aus – eine normale App kann das nicht verbergen. "
                        + "Android deckelt WLAN-Scans (Vordergrund ~4 pro 2 Min); bei sehr kurzem Intervall liefert das System zwischendurch zwischengespeicherte Ergebnisse.")
                .setPositiveButton("WLAN-Einstellungen", (d, w) -> {
                    try { startActivity(new Intent(Settings.ACTION_WIFI_SETTINGS)); } catch (Exception ignored) {}
                })
                .setNeutralButton("Funkstille (Flugmodus)", (d, w) -> {
                    try { startActivity(new Intent(Settings.ACTION_AIRPLANE_MODE_SETTINGS)); } catch (Exception ignored) {}
                })
                .setNegativeButton("OK", null)
                .show();
    }

    // ---------- Netz-Bewertung ("warum angreifbar") ----------

    private void showAssessments() {
        List<Assess> a = bus.snapshotAssessments();
        if (a.isEmpty()) { toast("Noch keine WLAN-Bewertung – Monitor kurz laufen lassen."); return; }
        StringBuilder sb = new StringBuilder();
        for (Assess x : a) {
            String dot = x.rating.equals("ROT") ? "● ROT" : x.rating.equals("GELB") ? "● GELB" : "● GRÜN";
            sb.append(dot).append("  ").append(x.ssid).append("   (Risiko ").append(x.score).append("/100)\n");
            sb.append("  ").append(x.security).append(" · ").append(x.band);
            if (x.channel > 0) sb.append(" · Kanal ").append(x.channel);
            sb.append(" · ").append(x.level).append(" dBm");
            if (x.distanceM > 0) sb.append(" · ~").append((int) x.distanceM).append(" m");
            sb.append("\n  Hersteller: ").append(x.vendor);
            if (x.bssid != null && !x.bssid.isEmpty()) sb.append("  ").append(x.bssid);
            sb.append("\n");
            for (String r : x.reasons) sb.append("   ⚠ ").append(r).append("\n");
            for (String fx : x.fixes) sb.append("   → ").append(fx).append("\n");
            sb.append("\n");
        }
        showScroll("Netze – warum angreifbar", sb.toString());
    }

    // ---------- Geräte im eigenen WLAN ----------

    private void scanDevices() {
        final AlertDialog dlg = new AlertDialog.Builder(this)
                .setTitle("Geräte im eigenen WLAN")
                .setMessage("Suche läuft … (bis ~25 s)")
                .setNegativeButton("Schließen", null)
                .create();
        dlg.show();
        new Thread(() -> {
            List<NetScan.Host> hosts = NetScan.scan(getApplicationContext(),
                    (done, total, found) -> ui.post(() -> {
                        try { dlg.setMessage("Suche … " + done + "/" + total + "   gefunden: " + found); } catch (Exception ignored) {}
                    }));
            java.util.Set<String> known = prefs.getStringSet("known_dev", new java.util.HashSet<>());
            StringBuilder sb = new StringBuilder();
            if (hosts.isEmpty()) {
                sb.append("Kein eigenes WLAN verbunden oder keine Geräte gefunden.\n\n(Der Geräte-Wächter prüft nur das Netz, mit dem dein Handy verbunden ist.)");
            } else {
                sb.append(hosts.size()).append(" Geräte online:\n\n");
                for (NetScan.Host h : hosts) {
                    sb.append(h.self ? "• DU   " : (h.gateway ? "• ROUTER  " : "• "));
                    sb.append(h.ip);
                    if (!h.mac.isEmpty()) sb.append("   ").append(h.mac);
                    if (!h.vendor.isEmpty()) sb.append("   ").append(h.vendor);
                    if (!h.self && !known.isEmpty() && !known.contains(h.key())) sb.append("   [NEU]");
                    sb.append("\n");
                }
                sb.append("\nHinweis: Android gibt fremde MAC-Adressen teils nicht mehr frei – dann bleibt die MAC leer, es zählt die IP. Der Live-Wächter meldet neue Geräte automatisch.");
            }
            final String out = sb.toString();
            ui.post(() -> { try { dlg.setMessage(out); } catch (Exception ignored) {} });
        }, "device-scan-ui").start();
    }

    private void showScroll(String title, String body) {
        ScrollView sv = new ScrollView(this);
        TextView tv = new TextView(this);
        tv.setTypeface(Typeface.MONOSPACE);
        tv.setTextColor(GREEN);
        tv.setTextSize(11);
        tv.setTextIsSelectable(true);
        tv.setPadding(dp(14), dp(10), dp(14), dp(10));
        tv.setText(body);
        sv.addView(tv);
        new AlertDialog.Builder(this).setTitle(title).setView(sv).setPositiveButton("OK", null).show();
    }

    // ---------- Anzeige ----------

    private void refreshState() {
        boolean r = bus.isRunning();
        startBtn.setEnabled(!r); startBtn.setAlpha(r ? 0.4f : 1f);
        stopBtn.setEnabled(r); stopBtn.setAlpha(r ? 1f : 0.4f);
        int warns = 0, alerts = 0;
        for (MonitorBus.Alert a : bus.snapshotAlerts()) {
            if (a.severity >= MonitorBus.SEV_ALERT) alerts++;
            else if (a.severity == MonitorBus.SEV_WARN) warns++;
        }
        status.setText((r ? "● LÄUFT" : "○ GESTOPPT") + "  ·  " + alerts + " Warnungen, " + warns + " Hinweise  ·  v" + BuildConfig.VERSION_NAME);
        status.setTextColor(alerts > 0 ? RED : (warns > 0 ? AMBER : DIM));
    }

    private void refreshAll() {
        StringBuilder a = new StringBuilder();
        for (MonitorBus.Alert x : bus.snapshotAlerts()) {
            String tag = x.severity >= MonitorBus.SEV_ALERT ? "⚠ " : (x.severity == MonitorBus.SEV_WARN ? "! " : "· ");
            a.append(tag).append(fmt(x.time)).append("  ").append(x.text).append("\n\n");
        }
        alertView.setText(a.length() == 0 ? "— keine Auffälligkeiten —" : a.toString());

        List<String> log = bus.snapshotLog();
        StringBuilder l = new StringBuilder();
        int from = Math.max(0, log.size() - 400);
        for (int i = from; i < log.size(); i++) l.append(log.get(i)).append('\n');
        logView.setText(l);
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
        refreshState();
    }

    private static String fmt(long t) {
        return new SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(new Date(t));
    }

    // ---------- Listener (vom Service) ----------

    @Override public void onLog(String line) { ui.post(this::refreshAll); }
    @Override public void onAlert(MonitorBus.Alert a) { ui.post(this::refreshAll); }
    @Override public void onState(boolean running) { ui.post(this::refreshState); }

    // ---------- Bericht ----------

    private void exportReport() {
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.GERMANY).format(new Date());
        String name = "funkmonitor-" + stamp + ".html";
        StringBuilder h = new StringBuilder();
        h.append("<!doctype html><meta charset=utf-8><title>Funk-Monitor</title>")
                .append("<style>body{background:#030805;color:#0f8;font-family:monospace;padding:16px}")
                .append("h1{color:#0f8}.a{color:#ff285a}.w{color:#ffb400}.i{color:#06b}pre{white-space:pre-wrap}</style>")
                .append("<h1>2H4Y // Funk-Monitor</h1><p>").append(new Date()).append(" · v").append(BuildConfig.VERSION_NAME).append("</p>")
                .append("<h2>Warnungen</h2>");
        for (MonitorBus.Alert x : bus.snapshotAlerts()) {
            String cls = x.severity >= MonitorBus.SEV_ALERT ? "a" : (x.severity == MonitorBus.SEV_WARN ? "w" : "i");
            h.append("<p class=").append(cls).append(">[").append(fmt(x.time)).append("] ")
                    .append(esc(x.code)).append(" — ").append(esc(x.text)).append("</p>");
        }
        h.append("<h2>Protokoll</h2><pre>");
        for (String l : bus.snapshotLog()) h.append(esc(l)).append('\n');
        h.append("</pre>");
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
            cv.put(MediaStore.MediaColumns.MIME_TYPE, "text/html");
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/XrayDroid");
            Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (u == null) throw new Exception("MediaStore verweigert");
            try (OutputStream o = getContentResolver().openOutputStream(u)) {
                o.write(h.toString().getBytes(StandardCharsets.UTF_8));
            }
            toast("Gespeichert: Download/XrayDroid/" + name);
        } catch (Exception e) {
            toast("Export fehlgeschlagen: " + e.getMessage());
        }
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    private void toast(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }
}
