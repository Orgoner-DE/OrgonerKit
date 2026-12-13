package de.h4y.xraydroid;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import de.h4y.xraydroid.monitor.GeoStore;

/**
 * Offline-Lagekarte (ohne Karten-Server, ohne externe Engine – reines Android-Canvas,
 * darum keine Lizenz-/Performance-Probleme). Zeigt die eigenen Messpunkte und die
 * signalgewichtet geschätzten Sender-Positionen, filterbar nach WLAN / 2G / 3G / 4G / 5G.
 */
public class MapActivity extends Activity {

    private static final int GREEN = Color.rgb(0, 255, 120);
    private static final int DIM = Color.rgb(0, 110, 60);
    private static final int BG = Color.rgb(3, 8, 5);

    private MapView map;
    private String filter = "ALLE";

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(Color.BLACK);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(8), dp(10), dp(8), dp(8));

        TextView title = new TextView(this);
        title.setText("LAGEKARTE // 777");
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(GREEN);
        title.setTextSize(18);
        title.setShadowLayer(10, 0, 0, GREEN);
        root.addView(title);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        LinearLayout bar = new LinearLayout(this);
        String[] f = {"ALLE", "WLAN", "2G", "3G", "4G", "5G"};
        for (String name : f) {
            Button bt = chip(name);
            bt.setOnClickListener(v -> { filter = name; map.setFilter(name); });
            bar.addView(bt);
        }
        Button clr = chip("LÖSCHEN");
        clr.setOnClickListener(v -> { GeoStore.clear(this); map.reload(); });
        bar.addView(clr);
        hs.addView(bar);
        root.addView(hs);

        map = new MapView(this);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        mlp.setMargins(dp(2), dp(6), dp(2), dp(4));
        map.setLayoutParams(mlp);
        GradientDrawable bd = new GradientDrawable();
        bd.setColor(Color.BLACK);
        bd.setStroke(dp(1), DIM);
        map.setBackground(bd);
        root.addView(map);

        TextView note = new TextView(this);
        note.setTypeface(Typeface.MONOSPACE);
        note.setTextColor(DIM);
        note.setTextSize(10);
        note.setText("Eigene Messpunkte (klein) + geschätzte Sender (groß). Positionen sind Schätzungen aus Signalstärke – je mehr du dich bewegst, desto genauer. Keine echten Mast-Koordinaten.");
        root.addView(note);

        setContentView(root);
    }

    @Override protected void onResume() { super.onResume(); if (map != null) map.reload(); }

    private int dp(int v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }

    private Button chip(String t) {
        Button bt = new Button(this);
        bt.setText(t);
        bt.setAllCaps(true);
        bt.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        bt.setTextColor(GREEN);
        bt.setTextSize(11);
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.BLACK);
        g.setStroke(dp(1), GREEN);
        g.setCornerRadius(dp(6));
        bt.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, dp(38));
        lp.setMargins(dp(3), dp(4), dp(3), dp(4));
        bt.setLayoutParams(lp);
        bt.setPadding(dp(14), 0, dp(14), 0);
        return bt;
    }

    private static int colorFor(char kind, int gen) {
        if (kind == GeoStore.WIFI) return Color.rgb(255, 60, 200);
        switch (gen) {
            case 2: return Color.rgb(255, 60, 70);
            case 3: return Color.rgb(255, 170, 0);
            case 4: return Color.rgb(0, 255, 120);
            case 5: return Color.rgb(0, 210, 255);
            default: return Color.rgb(180, 180, 180);
        }
    }

    private static boolean pass(String filter, char kind, int gen) {
        switch (filter) {
            case "WLAN": return kind == GeoStore.WIFI;
            case "2G": return kind == GeoStore.CELL && gen == 2;
            case "3G": return kind == GeoStore.CELL && gen == 3;
            case "4G": return kind == GeoStore.CELL && gen == 4;
            case "5G": return kind == GeoStore.CELL && gen == 5;
            default: return true;
        }
    }

    /** Eigenständige Canvas-Karte, kein Kartendienst. */
    private class MapView extends View {
        private List<GeoStore.Sighting> all = new ArrayList<>();
        private List<GeoStore.Estimate> est = new ArrayList<>();
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);

        MapView(Activity a) { super(a); reload(); }

        void setFilter(String f) { invalidate(); }

        void reload() {
            new Thread(() -> {
                final List<GeoStore.Sighting> s = GeoStore.readAll(MapActivity.this);
                final List<GeoStore.Estimate> e = GeoStore.estimates(s);
                post(() -> { all = s; est = e; invalidate(); });
            }).start();
        }

        @Override protected void onDraw(Canvas c) {
            int w = getWidth(), h = getHeight();
            p.setTypeface(Typeface.MONOSPACE);

            if (all.isEmpty()) {
                p.setColor(DIM);
                p.setTextSize(sp(13));
                p.setTextAlign(Paint.Align.CENTER);
                c.drawText("Noch keine Messpunkte.", w / 2f, h / 2f - sp(10), p);
                c.drawText("Funk-Monitor starten und herumlaufen.", w / 2f, h / 2f + sp(10), p);
                p.setTextAlign(Paint.Align.LEFT);
                return;
            }

            double minLat = 90, maxLat = -90, minLon = 180, maxLon = -180;
            for (GeoStore.Sighting s : all) {
                minLat = Math.min(minLat, s.lat); maxLat = Math.max(maxLat, s.lat);
                minLon = Math.min(minLon, s.lon); maxLon = Math.max(maxLon, s.lon);
            }
            double midLat = (minLat + maxLat) / 2;
            double mPerLat = 111320.0;
            double mPerLon = 111320.0 * Math.cos(Math.toRadians(midLat));
            double spanX = Math.max((maxLon - minLon) * mPerLon, 30);
            double spanY = Math.max((maxLat - minLat) * mPerLat, 30);
            int pad = dp(28);
            double sx = (w - 2 * pad) / spanX;
            double sy = (h - 2 * pad) / spanY;
            double sc = Math.min(sx, sy);

            // Gitter
            p.setColor(Color.rgb(0, 45, 25));
            p.setStrokeWidth(1);
            for (int gx = pad; gx < w - pad; gx += dp(40)) c.drawLine(gx, pad, gx, h - pad, p);
            for (int gy = pad; gy < h - pad; gy += dp(40)) c.drawLine(pad, gy, w - pad, gy, p);

            // eigene Messpunkte (klein, gedimmt)
            for (GeoStore.Sighting s : all) {
                if (!pass(filter, s.kind, s.gen)) continue;
                float[] xy = proj(s.lon, s.lat, minLon, minLat, mPerLon, mPerLat, sc, pad, h);
                p.setColor(colorFor(s.kind, s.gen));
                p.setAlpha(70);
                c.drawCircle(xy[0], xy[1], dp(2), p);
            }
            p.setAlpha(255);

            // geschätzte Sender (groß, beschriftet)
            p.setTextSize(sp(9));
            int shown = 0;
            for (GeoStore.Estimate e : est) {
                if (!pass(filter, e.kind, e.gen)) continue;
                float[] xy = proj(e.lon, e.lat, minLon, minLat, mPerLon, mPerLat, sc, pad, h);
                int col = colorFor(e.kind, e.gen);
                p.setColor(col);
                p.setStyle(Paint.Style.STROKE);
                p.setStrokeWidth(dp(2));
                c.drawCircle(xy[0], xy[1], dp(7), p);
                p.setStyle(Paint.Style.FILL);
                c.drawCircle(xy[0], xy[1], dp(2.5f), p);
                String lbl = (e.kind == GeoStore.WIFI ? "W" : (e.gen > 0 ? e.gen + "G" : "C")) + " " + shortId(e.id);
                c.drawText(lbl, xy[0] + dp(9), xy[1] + dp(3), p);
                shown++;
            }

            // eigene aktuelle/letzte Position (Fadenkreuz)
            GeoStore.Sighting last = all.get(all.size() - 1);
            float[] me = proj(last.lon, last.lat, minLon, minLat, mPerLon, mPerLat, sc, pad, h);
            p.setColor(Color.WHITE);
            p.setStrokeWidth(dp(1.5f));
            c.drawLine(me[0] - dp(8), me[1], me[0] + dp(8), me[1], p);
            c.drawLine(me[0], me[1] - dp(8), me[0], me[1] + dp(8), p);
            c.drawCircle(me[0], me[1], dp(4), p);

            // Legende / Maßstab
            p.setColor(DIM);
            p.setTextSize(sp(10));
            c.drawText(est.size() + " Sender, " + all.size() + " Messpunkte · Filter " + filter, pad, h - dp(8), p);
            double barM = niceMeters(spanY / 4);
            float barPx = (float) (barM * sc);
            if (barPx > dp(20) && barPx < w) {
                p.setColor(GREEN);
                p.setStrokeWidth(dp(2));
                float by = pad + dp(6);
                c.drawLine(pad, by, pad + barPx, by, p);
                p.setTextSize(sp(9));
                c.drawText(fmtM(barM), pad, by - dp(4), p);
            }
        }

        private float[] proj(double lon, double lat, double minLon, double minLat,
                             double mPerLon, double mPerLat, double sc, int pad, int h) {
            float x = (float) (pad + (lon - minLon) * mPerLon * sc);
            float y = (float) (h - pad - (lat - minLat) * mPerLat * sc);
            return new float[]{x, y};
        }

        private float sp(float v) { return TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, getResources().getDisplayMetrics()); }
        private int dp(float v) { return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()); }
    }

    private static String shortId(String id) {
        if (id == null) return "";
        if (id.length() <= 14) return id;
        return id.substring(0, 6) + "…" + id.substring(id.length() - 5);
    }

    private static double niceMeters(double m) {
        double[] steps = {10, 25, 50, 100, 250, 500, 1000, 2000, 5000};
        for (double s : steps) if (m <= s) return s;
        return 10000;
    }

    private static String fmtM(double m) {
        return m >= 1000 ? (int) (m / 1000) + " km" : (int) m + " m";
    }
}
