package de.h4y.xraydroid.gate;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.ArrayDeque;
import java.util.Deque;

/**
 * Signal-Radar + Ausrichthilfe + Kalibrierung. Ehrlich: ohne Root lässt sich die
 * Sendeleistung nicht erhöhen. "Boost" = Leistungsmodus (WLAN-Stromsparen aus, WifiLock
 * HIGH_PERF) für maximalen Durchsatz; der Radar hilft, das Gerät auf das stärkste Signal
 * auszurichten. Kalibrierung lernt dein echtes Min/Max und macht die Anzeige genauer.
 */
public class SignalActivity extends Activity {
    private static final int GREEN = Color.rgb(0, 255, 120), AMBER = Color.rgb(255, 180, 0),
            RED = Color.rgb(255, 45, 90), CYAN = Color.rgb(0, 210, 255), DIM = Color.rgb(0, 110, 60), BG = Color.rgb(3, 8, 5);

    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private WifiManager wm;
    private WifiManager.WifiLock lock;
    private Radar radar;
    private TextView readout, hint;
    private Button boostBtn, calibBtn;
    private boolean boost = false, calibrating = false;
    private long calibEnd = 0;
    private int calMin, calMax;
    private final Deque<Integer> hist = new ArrayDeque<>();
    private int peak = -200;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("gate", MODE_PRIVATE);
        wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        calMin = prefs.getInt("cal_min", -90); calMax = prefs.getInt("cal_max", -40);
        buildUi();
        ui.post(loop);
    }
    @Override protected void onDestroy() { ui.removeCallbacks(loop); releaseBoost(); super.onDestroy(); }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    private GradientDrawable box(int s) { GradientDrawable g = new GradientDrawable(); g.setColor(Color.BLACK); g.setStroke(dp(1), s); g.setCornerRadius(dp(6)); return g; }
    private Button btn(String t, int c) { Button b = new Button(this); b.setText(t); b.setAllCaps(true); b.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); b.setTextColor(c); b.setTextSize(12); b.setBackground(box(c)); LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f); lp.setMargins(dp(3), dp(3), dp(3), dp(3)); b.setLayoutParams(lp); return b; }

    private void buildUi() {
        getWindow().setStatusBarColor(Color.BLACK);
        LinearLayout root = new LinearLayout(this); root.setOrientation(LinearLayout.VERTICAL); root.setBackgroundColor(BG); root.setPadding(dp(12), dp(14), dp(12), dp(10));
        TextView title = new TextView(this); title.setText("SIGNAL-RADAR // 777"); title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); title.setTextColor(GREEN); title.setTextSize(20); title.setShadowLayer(10, 0, 0, GREEN); root.addView(title);

        radar = new Radar(this);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f); rlp.setMargins(0, dp(8), 0, dp(6)); radar.setLayoutParams(rlp); root.addView(radar);

        readout = new TextView(this); readout.setTypeface(Typeface.MONOSPACE, Typeface.BOLD); readout.setTextColor(GREEN); readout.setTextSize(14); readout.setPadding(dp(10), dp(8), dp(10), dp(8)); readout.setBackground(box(DIM)); root.addView(readout);
        hint = new TextView(this); hint.setTypeface(Typeface.MONOSPACE); hint.setTextColor(DIM); hint.setTextSize(12); hint.setPadding(dp(4), dp(6), dp(4), dp(6)); root.addView(hint);

        LinearLayout row = new LinearLayout(this);
        boostBtn = btn("⚡ Boost AUS", AMBER); calibBtn = btn("Kalibrieren", CYAN); Button reset = btn("Peak reset", DIM + 0x303030);
        row.addView(boostBtn); row.addView(calibBtn); row.addView(reset); root.addView(row);
        setContentView(root);

        boostBtn.setOnClickListener(v -> { if (boost) releaseBoost(); else acquireBoost(); });
        calibBtn.setOnClickListener(v -> startCalib());
        reset.setOnClickListener(v -> { peak = -200; Toast.makeText(this, "Spitzenwert zurückgesetzt.", Toast.LENGTH_SHORT).show(); });
    }

    private void acquireBoost() {
        try {
            lock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "secnet:boost");
            lock.acquire();
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            boost = true; boostBtn.setText("⚡ Boost AN"); boostBtn.setTextColor(GREEN); boostBtn.setBackground(box(GREEN));
            Toast.makeText(this, "Leistungsmodus: WLAN-Stromsparen aus (max. Durchsatz).", Toast.LENGTH_LONG).show();
        } catch (Throwable t) { Toast.makeText(this, "Boost nicht möglich: " + t.getMessage(), Toast.LENGTH_LONG).show(); }
    }
    private void releaseBoost() {
        try { if (lock != null && lock.isHeld()) lock.release(); } catch (Throwable ignored) {}
        lock = null; getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        boost = false; if (boostBtn != null) { boostBtn.setText("⚡ Boost AUS"); boostBtn.setTextColor(AMBER); boostBtn.setBackground(box(AMBER)); }
    }

    private void startCalib() {
        calibrating = true; calibEnd = System.currentTimeMillis() + 20000; // 20 s tieferes Abtasten
        calMin = 0; calMax = -200;
        Toast.makeText(this, "Kalibrierung: 20 s lang langsam drehen und umhergehen …", Toast.LENGTH_LONG).show();
        calibBtn.setText("… 20s");
    }

    @SuppressWarnings("deprecation")
    private int rssi() {
        try { WifiInfo wi = wm.getConnectionInfo(); return wi != null ? wi.getRssi() : 0; } catch (Throwable t) { return 0; }
    }
    @SuppressWarnings("deprecation")
    private String ssid() { try { WifiInfo wi = wm.getConnectionInfo(); String s = wi != null ? wi.getSSID() : null; return s == null ? "—" : s.replace("\"", ""); } catch (Throwable t) { return "—"; } }
    @SuppressWarnings("deprecation")
    private int link() { try { WifiInfo wi = wm.getConnectionInfo(); return wi != null ? wi.getLinkSpeed() : -1; } catch (Throwable t) { return -1; } }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            int r = rssi();
            if (r != 0) {
                hist.addLast(r); while (hist.size() > 60) hist.removeFirst();
                if (r > peak) peak = r;
                if (calibrating) {
                    if (r < calMin) calMin = r; if (r > calMax) calMax = r;
                    if (System.currentTimeMillis() > calibEnd) {
                        calibrating = false;
                        if (calMax - calMin < 5) { calMin -= 10; calMax += 2; }
                        prefs.edit().putInt("cal_min", calMin).putInt("cal_max", calMax).apply();
                        calibBtn.setText("Kalibrieren");
                        Toast.makeText(SignalActivity.this, "Kalibriert: " + calMin + " … " + calMax + " dBm.", Toast.LENGTH_LONG).show();
                    } else calibBtn.setText("… " + Math.max(0, (int) ((calibEnd - System.currentTimeMillis()) / 1000)) + "s");
                }
                update(r);
            } else { readout.setText("Kein WLAN verbunden."); hint.setText("Mit einem WLAN verbinden, dann ausrichten."); }
            radar.invalidate();
            ui.postDelayed(this, 450);
        }
    };

    private int pct(int dbm) {
        int lo = Math.min(calMin, calMax), hi = Math.max(calMin, calMax); if (hi - lo < 5) { lo = -90; hi = -40; }
        int p = (int) Math.round(100.0 * (dbm - lo) / (hi - lo));
        return Math.max(0, Math.min(100, p));
    }
    private double rollAvg() { if (hist.isEmpty()) return -100; double s = 0; int n = 0; for (int v : hist) { s += v; n++; if (n >= 8) {} } int take = Math.min(8, hist.size()); double sum = 0; int i = 0; java.util.Iterator<Integer> it = hist.descendingIterator(); while (it.hasNext() && i < take) { sum += it.next(); i++; } return sum / take; }

    private void update(int r) {
        int p = pct(r);
        String q = p > 70 ? "SEHR GUT" : p > 45 ? "GUT" : p > 25 ? "MÄSSIG" : "SCHWACH";
        readout.setText(ssid() + "   " + r + " dBm (" + p + "%, " + q + ")   " + (link() >= 0 ? link() + " Mbit/s" : ""));
        double avg = rollAvg();
        String arrow = r > avg + 1.5 ? "↑ besser — weiter so" : r < avg - 1.5 ? "↓ schlechter — zurück" : "→ halten (Peak " + peak + " dBm)";
        hint.setText("Ausrichtung: " + arrow + (boost ? "   · Leistungsmodus AN" : ""));
    }

    /** Radar-Canvas: Ringe, Sweep, aktueller Blip (nah=stark) + Peak-Marke. */
    private class Radar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float sweep = 0;
        Radar(Context c) { super(c); }
        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight(); float cx = w / 2f, cy = h / 2f; float R = Math.min(w, h) / 2f - dp(10);
            p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1)); p.setColor(Color.rgb(0, 60, 32));
            for (int i = 1; i <= 4; i++) c.drawCircle(cx, cy, R * i / 4f, p);
            c.drawLine(cx - R, cy, cx + R, cy, p); c.drawLine(cx, cy - R, cx, cy + R, p);
            // Sweep
            sweep = (sweep + 6) % 360;
            double rad = Math.toRadians(sweep);
            p.setStrokeWidth(dp(2)); p.setColor(Color.argb(140, 0, 255, 120));
            c.drawLine(cx, cy, cx + (float) Math.cos(rad) * R, cy + (float) Math.sin(rad) * R, p);
            // aktueller Wert als Blip: stark = nah an der Mitte
            int r = rssi();
            if (r != 0) {
                int pc = pct(r);
                float rr = R * (1f - pc / 100f);
                int col = pc > 70 ? GREEN : pc > 45 ? GREEN : pc > 25 ? AMBER : RED;
                double ang = Math.toRadians(sweep); // Blip wandert mit dem Sweep (keine echte Richtung ohne RF-Peilung)
                float bx = cx + (float) Math.cos(ang) * rr, by = cy + (float) Math.sin(ang) * rr;
                p.setStyle(Paint.Style.FILL); p.setColor(col); c.drawCircle(bx, by, dp(6), p);
                // Peak-Ring
                float pr = R * (1f - pct(peak) / 100f);
                p.setStyle(Paint.Style.STROKE); p.setStrokeWidth(dp(1.5f)); p.setColor(CYAN); c.drawCircle(cx, cy, Math.max(dp(3), pr), p);
                // Mittelpunkt + %
                p.setStyle(Paint.Style.FILL); p.setColor(Color.WHITE); c.drawCircle(cx, cy, dp(3), p);
                p.setColor(col); p.setTextAlign(Paint.Align.CENTER); p.setTextSize(sp(26)); p.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
                c.drawText(pc + "%", cx, cy - R - dp(0) + R + dp(0), p);
            }
            p.setColor(DIM); p.setTextAlign(Paint.Align.LEFT); p.setTextSize(sp(10)); p.setTypeface(Typeface.MONOSPACE);
            c.drawText("nah = stark · cyan = Peak", dp(4), h - dp(6), p);
        }
        private float sp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics()); }
    }
}
