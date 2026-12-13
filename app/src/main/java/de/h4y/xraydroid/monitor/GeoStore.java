package de.h4y.xraydroid.monitor;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Speichert eigene Messpunkte (GPS + gesehenes WLAN/Zelle + Pegel) als CSV und
 * schätzt daraus Standorte per signalgewichtetem Schwerpunkt (Wardriving).
 * Reiner Empfang – es wird nichts gesendet oder abgefragt.
 * Ehrlich: die echten Mast-Koordinaten gibt Android nicht heraus; das hier ist eine
 * Schätzung, die mit mehr Messpunkten aus verschiedenen Richtungen genauer wird.
 */
public final class GeoStore {

    public static final char CELL = 'C', WIFI = 'W';
    private static final int MAX_LINES = 6000;

    public static final class Sighting {
        public long t; public double lat, lon; public char kind; public String id; public int gen, dbm;
    }

    public static final class Estimate {
        public String id; public char kind; public int gen; public double lat, lon; public int count, bestDbm;
    }

    private GeoStore() {}

    private static File file(Context c) {
        File d = new File(c.getFilesDir(), "geo");
        d.mkdirs();
        return new File(d, "sightings.csv");
    }

    public static synchronized void append(Context c, double lat, double lon, char kind, String id, int gen, int dbm) {
        if (id == null) return;
        id = id.replace(',', '_').replace('\n', ' ');
        try (FileWriter w = new FileWriter(file(c), true)) {
            w.write(System.currentTimeMillis() + "," + lat + "," + lon + "," + kind + "," + id + "," + gen + "," + dbm + "\n");
        } catch (Exception ignored) {}
    }

    public static synchronized List<Sighting> readAll(Context c) {
        List<Sighting> out = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return out;
        try (BufferedReader br = new BufferedReader(new FileReader(f))) {
            String l;
            while ((l = br.readLine()) != null) {
                String[] p = l.split(",", 7);
                if (p.length < 7) continue;
                try {
                    Sighting s = new Sighting();
                    s.t = Long.parseLong(p[0]);
                    s.lat = Double.parseDouble(p[1]);
                    s.lon = Double.parseDouble(p[2]);
                    s.kind = p[3].isEmpty() ? '?' : p[3].charAt(0);
                    s.id = p[4];
                    s.gen = Integer.parseInt(p[5]);
                    s.dbm = Integer.parseInt(p[6]);
                    out.add(s);
                } catch (Exception ignored) {}
            }
        } catch (Exception ignored) {}
        // Datei beschneiden, falls zu groß
        if (out.size() > MAX_LINES) {
            List<Sighting> keep = out.subList(out.size() - (MAX_LINES * 4 / 5), out.size());
            rewrite(c, keep);
            return new ArrayList<>(keep);
        }
        return out;
    }

    private static void rewrite(Context c, List<Sighting> keep) {
        try (FileWriter w = new FileWriter(file(c), false)) {
            for (Sighting s : keep)
                w.write(s.t + "," + s.lat + "," + s.lon + "," + s.kind + "," + s.id + "," + s.gen + "," + s.dbm + "\n");
        } catch (Exception ignored) {}
    }

    public static void clear(Context c) {
        try { file(c).delete(); } catch (Exception ignored) {}
    }

    /** Signalgewichteter Schwerpunkt je Sender-ID. */
    public static List<Estimate> estimates(List<Sighting> all) {
        Map<String, double[]> acc = new HashMap<>(); // id -> {sumW*lat, sumW*lon, sumW, count, bestDbm, kind, gen}
        Map<String, Character> kinds = new HashMap<>();
        Map<String, Integer> gens = new HashMap<>();
        for (Sighting s : all) {
            double w = Math.pow(10.0, s.dbm / 20.0); // lineares "Gewicht" aus dBm
            if (w <= 0 || Double.isNaN(w)) w = 1e-9;
            double[] a = acc.get(s.id);
            if (a == null) { a = new double[]{0, 0, 0, 0, -999}; acc.put(s.id, a); }
            a[0] += w * s.lat; a[1] += w * s.lon; a[2] += w; a[3] += 1;
            if (s.dbm > a[4]) a[4] = s.dbm;
            kinds.put(s.id, s.kind);
            if (s.gen > 0) gens.put(s.id, s.gen);
        }
        List<Estimate> out = new ArrayList<>();
        for (Map.Entry<String, double[]> e : acc.entrySet()) {
            double[] a = e.getValue();
            if (a[2] <= 0) continue;
            Estimate es = new Estimate();
            es.id = e.getKey();
            es.lat = a[0] / a[2];
            es.lon = a[1] / a[2];
            es.count = (int) a[3];
            es.bestDbm = (int) a[4];
            es.kind = kinds.getOrDefault(e.getKey(), '?');
            es.gen = gens.getOrDefault(e.getKey(), 0);
            out.add(es);
        }
        return out;
    }
}
