package de.h4y.xraydroid;

import android.Manifest;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.telephony.TelephonyManager;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.io.File;
import java.io.FileInputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Funk-Wächter: Live-Überwachung von WLAN und Mobilfunk/LTE mit Erkennung
 * auffälliger Muster, Warnungen und Privatsphäre-Prüfung. Alles passiv.
 */
public class GuardActivity extends Activity {

    private static final int GREEN = Color.rgb(0, 255, 120);
    private static final int RED = Color.rgb(255, 40, 90);
    private static final int AMBER = Color.rgb(255, 180, 0);
    private static final int DIM = Color.rgb(0, 110, 60);
    private static final int BG = Color.rgb(3, 8, 5);
    private static final int REQ = 71;

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WifiManager wm;
    private TelephonyManager tm;
    private SharedPreferences prefs;
    private TextView out;
    private ScrollView scroll;
    private Button liveBtn;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        prefs = getSharedPreferences("guard", MODE_PRIVATE);
        buildUi();
        ensurePerms();
        append(new Finding(Finding.Level.INFO, "Funk-Wächter",
                "Passive Überwachung von WLAN, Mobilfunk und LTE. Erkennt auffällige Muster (falscher Access-Point, 2G-Herabstufung, verdächtige Funkzellen) und warnt. Kein Eingriff ins Funknetz."));
    }

    @Override
    protected void onResume() {
        super.onResume();
        updateLiveBtn();
    }

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable box(int c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.BLACK);
        g.setStroke(dp(1), c);
        g.setCornerRadius(dp(6));
        return g;
    }

    private Button btn(String t, int c) {
        Button b = new Button(this);
        b.setText(t);
        b.setAllCaps(false);
        b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        b.setTextColor(c);
        b.setTextSize(12);
        b.setBackground(box(c));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(46), 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        b.setLayoutParams(lp);
        return b;
    }

    private void buildUi() {
        getWindow().setStatusBarColor(Color.BLACK);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(10), dp(12), dp(10), dp(10));

        TextView title = new TextView(this);
        title.setText("FUNK-WÄCHTER");
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(GREEN);
        title.setTextSize(20);
        title.setShadowLayer(12, 0, 0, GREEN);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("WLAN · Mobilfunk · LTE  ·  2HARD4YOU");
        sub.setTypeface(Typeface.MONOSPACE);
        sub.setTextColor(DIM);
        sub.setTextSize(11);
        root.addView(sub);

        LinearLayout r1 = new LinearLayout(this);
        Button wifi = btn("WLAN prüfen", GREEN);
        Button cell = btn("Funkzellen", GREEN);
        r1.addView(wifi); r1.addView(cell);
        root.addView(r1);

        LinearLayout r2 = new LinearLayout(this);
        Button priv = btn("Spuren / Privatsphäre", GREEN);
        Button full = btn("Komplett-Check", GREEN);
        r2.addView(priv); r2.addView(full);
        root.addView(r2);

        LinearLayout r3 = new LinearLayout(this);
        liveBtn = btn("Live-Überwachung starten", GREEN);
        Button logb = btn("Protokoll", GREEN);
        r3.addView(liveBtn); r3.addView(logb);
        root.addView(r3);

        LinearLayout r4 = new LinearLayout(this);
        Button stealth = btn("⦻ Stealth / Funkstille", AMBER);
        r4.addView(stealth);
        root.addView(r4);

        scroll = new ScrollView(this);
        scroll.setBackground(box(DIM));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.setMargins(dp(3), dp(6), dp(3), 0);
        scroll.setLayoutParams(slp);
        out = new TextView(this);
        out.setTypeface(Typeface.MONOSPACE);
        out.setTextColor(GREEN);
        out.setTextSize(10.5f);
        out.setTextIsSelectable(true);
        out.setPadding(dp(8), dp(8), dp(8), dp(8));
        scroll.addView(out);
        root.addView(scroll);

        setContentView(root);

        wifi.setOnClickListener(v -> run(() -> checkWifi()));
        cell.setOnClickListener(v -> run(() -> checkCell()));
        priv.setOnClickListener(v -> run(() -> checkPrivacy()));
        full.setOnClickListener(v -> run(() -> { checkWifi(); checkCell(); checkPrivacy(); }));
        liveBtn.setOnClickListener(v -> toggleLive());
        logb.setOnClickListener(v -> showLog());
        stealth.setOnClickListener(v -> stealth());
    }

    /**
     * Stealth / Funkstille. Ehrlich: Eine App ohne Root kann den Flugmodus nicht
     * selbst schalten und das Gerät nicht wirklich "unsichtbar" machen. Dieser
     * Schalter bündelt die wirksamen Schritte und führt mit einem Tipp dorthin.
     */
    private void stealth() {
        header("Stealth / Funkstille");
        appendRaw("Ziel: so wenig Funk-Spuren wie möglich. Was ohne Root wirklich hilft:\n");
        append(new Finding(Finding.Level.INFO, "1. Funkstille",
                "Flugmodus an = Sender aus. Kein Mast, kein WLAN-Probe, keine IMSI mehr sichtbar. Der sicherste Zustand."));
        append(new Finding(Finding.Level.INFO, "2. Zufällige MAC",
                "Pro WLAN auf \"zufällige MAC\" stellen, damit Netze dein Gerät nicht wiedererkennen."));
        append(new Finding(Finding.Level.INFO, "3. Bekannte Netze aufräumen",
                "Gespeicherte offene Netze löschen und \"automatisch verbinden\" aus – sonst ruft das Gerät ihre Namen in die Luft."));
        append(new Finding(Finding.Level.INFO, "4. 2G sperren",
                "Wenn dein Gerät es erlaubt: 2G abschalten. Nimmt dem Catcher den einfachsten Weg."));
        append(new Finding(Finding.Level.WARN, "Grenze",
                "Komplett \"unerkannt\" geht auf einem normalen Handy nicht – nur der Flugmodus ist echte Funkstille. Alles andere senkt nur die Wiedererkennbarkeit."));
        ui.post(this::stealthShortcuts);
    }

    private void stealthShortcuts() {
        final String[] labels = {
                "Flugmodus / Funkstille öffnen",
                "WLAN-Einstellungen (zufällige MAC)",
                "Mobilfunk-Einstellungen (2G abschalten)"
        };
        final String[] actions = {
                android.provider.Settings.ACTION_AIRPLANE_MODE_SETTINGS,
                android.provider.Settings.ACTION_WIFI_SETTINGS,
                "android.settings.NETWORK_OPERATOR_SETTINGS"
        };
        new android.app.AlertDialog.Builder(this)
                .setTitle("Direkt zu den Einstellungen")
                .setItems(labels, (d, i) -> {
                    try { startActivity(new Intent(actions[i])); }
                    catch (Exception e) {
                        try { startActivity(new Intent(android.provider.Settings.ACTION_SETTINGS)); }
                        catch (Exception ignored) { toast("Einstellungen nicht erreichbar."); }
                    }
                })
                .setNegativeButton("Schließen", null)
                .show();
    }

    // ---- Checks ----

    private void run(Runnable r) {
        if (!hasLocation()) { ensurePerms(); toast("Standortfreigabe nötig."); return; }
        new Thread(r).start();
    }

    private void checkWifi() {
        header("WLAN-Scan");
        try { wm.startScan(); } catch (Throwable ignored) {}
        try { Thread.sleep(1500); } catch (InterruptedException ignored) {}
        WifiAnalyzer.Result r = WifiAnalyzer.analyze(wm, prefs);
        for (Finding f : r.findings) append(f);
        if (!r.aps.isEmpty()) appendRaw("\nSichtbare Netze:\n  " + String.join("\n  ", r.aps) + "\n");
    }

    private void checkCell() {
        header("Mobilfunk / LTE");
        CellAnalyzer.Result r = CellAnalyzer.analyze(tm, prefs);
        appendRaw("Serving-Zelle: " + r.serving + "\n");
        for (Finding f : r.findings) append(f);
        if (!r.cells.isEmpty()) appendRaw("\nSichtbare Zellen (➤ = eigene):\n  " + String.join("\n  ", r.cells) + "\n");
    }

    private void checkPrivacy() {
        header("Spuren / Privatsphäre");
        for (Finding f : WifiAnalyzer.privacy(wm)) append(f);
    }

    // ---- Live ----

    private void toggleLive() {
        if (RadioGuardService.running) {
            startService(new Intent(this, RadioGuardService.class).setAction(RadioGuardService.ACTION_STOP));
            toast("Live-Überwachung gestoppt.");
            ui.postDelayed(this::updateLiveBtn, 400);
        } else {
            if (!hasLocation()) { ensurePerms(); toast("Erst Standortfreigabe erteilen."); return; }
            Intent i = new Intent(this, RadioGuardService.class);
            if (Build.VERSION.SDK_INT >= 26) startForegroundService(i); else startService(i);
            toast("Läuft im Hintergrund weiter – auch während eines xray-Scans.");
            ui.postDelayed(this::updateLiveBtn, 400);
        }
    }

    private void updateLiveBtn() {
        boolean on = RadioGuardService.running;
        liveBtn.setText(on ? "■ Live-Überwachung stoppen" : "Live-Überwachung starten");
        liveBtn.setTextColor(on ? RED : GREEN);
        liveBtn.setBackground(box(on ? RED : GREEN));
    }

    private void showLog() {
        File f = new File(new File(getFilesDir(), "guard"), "guard-log.txt");
        if (!f.exists() || f.length() == 0) { toast("Protokoll ist leer."); return; }
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(f.length(), 60000)];
            in.skip(Math.max(0, f.length() - b.length));
            int n = in.read(b);
            header("Wächter-Protokoll (letzte Einträge)");
            appendRaw(new String(b, 0, Math.max(0, n), "UTF-8"));
        } catch (Exception e) {
            toast("Protokoll: " + e.getMessage());
        }
    }

    // ---- Ausgabe ----

    private void header(String s) {
        appendRaw("\n═══ " + s + " ═══\n");
    }

    private void append(Finding f) {
        final int c = f.level == Finding.Level.ALERT ? RED : f.level == Finding.Level.WARN ? AMBER : GREEN;
        final String line = f.tag() + " " + f.title + "\n     " + f.detail + "\n";
        ui.post(() -> {
            int start = out.getText().length();
            out.append(line);
            android.text.Spannable sp = (android.text.Spannable) out.getText();
            try { sp.setSpan(new android.text.style.ForegroundColorSpan(c), start, start + line.length(),
                    android.text.Spannable.SPAN_EXCLUSIVE_EXCLUSIVE); } catch (Throwable ignored) {}
            scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN));
        });
    }

    private void appendRaw(String s) {
        ui.post(() -> { out.append(s + "\n"); scroll.post(() -> scroll.fullScroll(View.FOCUS_DOWN)); });
    }

    private void toast(String s) { ui.post(() -> Toast.makeText(this, s, Toast.LENGTH_LONG).show()); }

    // ---- Berechtigungen ----

    private boolean hasLocation() {
        return checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private void ensurePerms() {
        List<String> need = new ArrayList<>();
        if (!hasLocation()) need.add(Manifest.permission.ACCESS_FINE_LOCATION);
        if (checkSelfPermission(Manifest.permission.READ_PHONE_STATE) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.READ_PHONE_STATE);
        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), REQ);
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] p, int[] res) {
        super.onRequestPermissionsResult(req, p, res);
        if (req == REQ && hasLocation()) toast("Freigabe erteilt. Jetzt prüfen.");
    }
}
