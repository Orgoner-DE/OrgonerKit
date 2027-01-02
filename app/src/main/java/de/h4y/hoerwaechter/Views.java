package de.h4y.hoerwaechter;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.View;

/** Schlanke Anzeigen ohne Bibliotheken: Objekte werden einmal angelegt, onDraw erzeugt nichts Neues. */
public final class Views {
    private Views() {}

    /** Stabilitätsring 0–100. */
    public static class Ring extends View {
        private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG), arc = new Paint(Paint.ANTI_ALIAS_FLAG),
                big = new Paint(Paint.ANTI_ALIAS_FLAG), small = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private int value;
        private String label = "Stabilität";

        public Ring(Context c) {
            super(c);
            float d = c.getResources().getDisplayMetrics().density;
            track.setStyle(Paint.Style.STROKE); track.setStrokeWidth(9 * d); track.setColor(0x24FFFFFF);
            arc.setStyle(Paint.Style.STROKE); arc.setStrokeWidth(9 * d); arc.setStrokeCap(Paint.Cap.ROUND);
            big.setColor(Color.WHITE); big.setTextAlign(Paint.Align.CENTER); big.setFakeBoldText(true); big.setTextSize(30 * d * Ui.SCALE);
            small.setColor(0xB3FFFFFF); small.setTextAlign(Paint.Align.CENTER); small.setTextSize(11.5f * d * Ui.SCALE);
        }

        public void set(int v, int color) { value = Math.max(0, Math.min(100, v)); arc.setColor(color); invalidate(); }

        @Override protected void onDraw(Canvas cv) {
            float s = Math.min(getWidth(), getHeight()), pad = track.getStrokeWidth() / 2 + 2;
            float l = (getWidth() - s) / 2;
            box.set(l + pad, pad, l + s - pad, s - pad);
            cv.drawArc(box, 0, 360, false, track);
            cv.drawArc(box, -90, 360f * value / 100f, false, arc);
            cv.drawText(String.valueOf(value), getWidth() / 2f, s / 2f + big.getTextSize() * 0.2f, big);
            cv.drawText(label, getWidth() / 2f, s / 2f + big.getTextSize() * 0.2f + small.getTextSize() * 1.6f, small);
        }
    }

    /** Signal-Monitor: feste 60 Messpunkte (Ringpuffer), dBm-Achse −45 … −95. */
    public static class Graph extends View {
        public static final int N = 60;
        private final float[] vals = new float[N];
        private int count, head;
        private final Paint line = new Paint(Paint.ANTI_ALIAS_FLAG), fill = new Paint(Paint.ANTI_ALIAS_FLAG),
                grid = new Paint(Paint.ANTI_ALIAS_FLAG), txt = new Paint(Paint.ANTI_ALIAS_FLAG), dot = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path(), area = new Path();
        private final float d;

        public Graph(Context c) {
            super(c);
            d = c.getResources().getDisplayMetrics().density;
            line.setStyle(Paint.Style.STROKE); line.setStrokeWidth(2.4f * d); line.setStrokeJoin(Paint.Join.ROUND); line.setColor(Ui.OK);
            grid.setColor(0x14FFFFFF); grid.setStrokeWidth(d);
            txt.setColor(0x73FFFFFF); txt.setTextSize(9.5f * d); txt.setTextAlign(Paint.Align.RIGHT);
            dot.setColor(Color.WHITE);
        }

        /** Neuer Wert; Float.NaN = kein Messwert (Lücke). */
        public void add(float dbm) {
            vals[head] = dbm;
            head = (head + 1) % N;
            if (count < N) count++;
            invalidate();
        }

        public void clear() { count = 0; head = 0; invalidate(); }

        private float y(float v, float top, float h) { return top + (v + 45f) / (-50f) * h; }

        @Override protected void onSizeChanged(int w, int h, int ow, int oh) {
            fill.setShader(new LinearGradient(0, 0, 0, h, Ui.alpha(Ui.OK, 0x55), Ui.alpha(Ui.OK, 0), Shader.TileMode.CLAMP));
        }

        @Override protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight(), top = 8 * d, gh = h - 16 * d, left = 4 * d, right = w - 30 * d;
            for (int g = -50; g >= -90; g -= 20) {
                float yy = y(g, top, gh);
                cv.drawLine(left, yy, w - 4 * d, yy, grid);
                cv.drawText(String.valueOf(g), w - 4 * d, yy - 3 * d, txt);
            }
            if (count == 0) return;
            path.reset(); area.reset();
            float step = (right - left) / (N - 1);
            boolean pen = false; float lx = 0, ly = 0, firstX = 0;
            for (int i = 0; i < count; i++) {
                float v = vals[(head - count + i + N) % N];
                float x = right - (count - 1 - i) * step;
                if (Float.isNaN(v)) { if (pen) { area.lineTo(lx, h); area.lineTo(firstX, h); area.close(); } pen = false; continue; }
                float yy = y(Math.max(-95, Math.min(-45, v)), top, gh);
                if (!pen) { path.moveTo(x, yy); area.moveTo(x, h); area.lineTo(x, yy); firstX = x; pen = true; }
                else { path.lineTo(x, yy); area.lineTo(x, yy); }
                lx = x; ly = yy;
            }
            if (pen) { area.lineTo(lx, h); area.lineTo(firstX, h); area.close(); }
            cv.drawPath(area, fill);
            cv.drawPath(path, line);
            if (pen) cv.drawCircle(lx, ly, 4.5f * d, dot);
        }
    }
}
