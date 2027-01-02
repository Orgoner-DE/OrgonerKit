package de.h4y.hoerwaechter;

import android.content.Context;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.io.Writer;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/** Lokales Verbindungs-Protokoll (nur auf dem Handy, keine Übertragung). */
public final class EventLog {
    private EventLog() {}

    public static final String DROP = "DROP";        // Hörgerät getrennt, obwohl Bluetooth an
    public static final String BACK = "BACK";        // wieder verbunden (mit Ausfallzeit)
    public static final String BT_OFF = "BT_OFF";
    public static final String BT_ON = "BT_ON";
    public static final String INFO = "INFO";
    public static final String RAW = "RAW";          // einzelne Profil-/ACL-Meldung
    public static final String HEAL = "HEAL";        // Eingriff (Bluetooth-Neustart, Anstoßen, Kopplung)

    private static final int KEEP = 3000;
    private static final Object LOCK = new Object();

    public static class Ev {
        public long t;
        public String type;
        public String addr;
        public String name;
        public String detail;
        public long dur;
    }

    private static File file(Context c) { return new File(c.getApplicationContext().getFilesDir(), "events.log"); }

    private static String clean(String s) {
        if (s == null) return "";
        return s.replace('|', '/').replace('\n', ' ');
    }

    public static void add(Context c, String type, String addr, String name, String detail, long dur) {
        String line = System.currentTimeMillis() + "|" + type + "|" + clean(addr) + "|" + clean(name) + "|" + clean(detail) + "|" + dur + "\n";
        synchronized (LOCK) {
            try (Writer w = new OutputStreamWriter(new FileOutputStream(file(c), true), StandardCharsets.UTF_8)) {
                w.write(line);
            } catch (Exception ignored) {}
            trimIfNeeded(c);
        }
    }

    public static void info(Context c, String text) { add(c, INFO, "", "", text, 0); }

    private static void trimIfNeeded(Context c) {
        File f = file(c);
        if (f.length() < 600_000) return;
        List<String> lines = readLines(c);
        int from = Math.max(0, lines.size() - KEEP);
        try (Writer w = new OutputStreamWriter(new FileOutputStream(f, false), StandardCharsets.UTF_8)) {
            for (int i = from; i < lines.size(); i++) w.write(lines.get(i) + "\n");
        } catch (Exception ignored) {}
    }

    private static List<String> readLines(Context c) {
        List<String> out = new ArrayList<>();
        File f = file(c);
        if (!f.exists()) return out;
        try (BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), StandardCharsets.UTF_8))) {
            String l;
            while ((l = r.readLine()) != null) if (!l.isEmpty()) out.add(l);
        } catch (Exception ignored) {}
        return out;
    }

    /** Alle Ereignisse, älteste zuerst. */
    private static List<Ev> cache;
    private static String cacheKey = "";

    /** Mit Cache: Datei wird nur neu gelesen, wenn sie sich geändert hat (spart CPU und RAM). */
    public static List<Ev> all(Context c) {
        String key = version(c);
        synchronized (LOCK) { if (cache != null && key.equals(cacheKey)) return cache; }
        List<Ev> fresh = readAll(c);
        synchronized (LOCK) { cache = java.util.Collections.unmodifiableList(fresh); cacheKey = key; }
        return cache;
    }

    private static List<Ev> readAll(Context c) {
        List<Ev> out = new ArrayList<>();
        synchronized (LOCK) {
            for (String l : readLines(c)) {
                String[] p = l.split("\\|", -1);
                if (p.length < 6) continue;
                try {
                    Ev e = new Ev();
                    e.t = Long.parseLong(p[0]);
                    e.type = p[1];
                    e.addr = p[2];
                    e.name = p[3];
                    e.detail = p[4];
                    e.dur = Long.parseLong(p[5]);
                    out.add(e);
                } catch (Exception ignored) {}
            }
        }
        return out;
    }

    public static void clear(Context c) {
        synchronized (LOCK) {
            //noinspection ResultOfMethodCallIgnored
            file(c).delete();
            cache = null;
        }
    }

    // ---- Auswertung ----
    public static class Stats {
        public int drops24h, drops7d, dropsAll;
        public long avgDown, maxDown;
        public int backCount;
    }

    public static Stats stats(List<Ev> evs) {
        Stats s = new Stats();
        long now = System.currentTimeMillis();
        long sum = 0;
        for (Ev e : evs) {
            if (DROP.equals(e.type)) {
                s.dropsAll++;
                if (now - e.t < 24L * 3600_000) s.drops24h++;
                if (now - e.t < 7L * 24 * 3600_000) s.drops7d++;
            } else if (BACK.equals(e.type) && e.dur > 0) {
                s.backCount++;
                sum += e.dur;
                if (e.dur > s.maxDown) s.maxDown = e.dur;
            }
        }
        s.avgDown = s.backCount > 0 ? sum / s.backCount : 0;
        return s;
    }

    /** Ändert sich bei jedem neuen Eintrag – für flüssiges Neuzeichnen nur bei Bedarf. */
    public static String version(Context c) { File f = file(c); return f.length() + ":" + f.lastModified(); }

    public static String fmtTime(long t) {
        return new SimpleDateFormat("dd.MM. HH:mm:ss", Locale.GERMANY).format(new Date(t));
    }

    public static String fmtDur(long ms) {
        if (ms <= 0) return "–";
        long s = ms / 1000;
        if (s < 60) return s + " s";
        long m = s / 60;
        if (m < 60) return m + " min " + (s % 60) + " s";
        return (m / 60) + " h " + (m % 60) + " min";
    }

    public static String label(String type) {
        switch (type) {
            case DROP: return "ABBRUCH";
            case BACK: return "VERBUNDEN";
            case BT_OFF: return "BT AUS";
            case BT_ON: return "BT AN";
            case RAW: return "MELDUNG";
            case HEAL: return "EINGRIFF";
            default: return "INFO";
        }
    }
}
