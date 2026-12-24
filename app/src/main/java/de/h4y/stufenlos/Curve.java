package de.h4y.stufenlos;

/** Reine Rechnung: Regler (0..1) <-> Dezibel <-> Android-Stufe + Feinabsenkung. */
public final class Curve {
    private Curve() {}
    static final double EXP = 1.4;

    /** Prüft die dB-Tabelle des Geräts. Unbrauchbar -> Ersatzkurve. Index 0 ist stumm. */
    public static float[] table(float[] raw, int max) {
        boolean ok = raw != null && raw.length == max + 1 && max >= 1;
        if (ok) {
            for (int i = 1; i <= max && ok; i++) {
                if (Float.isNaN(raw[i]) || raw[i] < -120 || raw[i] > 6) ok = false;
                if (i > 1 && raw[i] < raw[i - 1]) ok = false;
            }
            if (ok && max > 1 && raw[max] - raw[1] < 10) ok = false;
        }
        float[] t = new float[max + 1];
        t[0] = Float.NEGATIVE_INFINITY;
        for (int i = 1; i <= max; i++)
            t[i] = ok ? raw[i] : (float) (-55 * Math.pow(1 - i / (double) max, EXP));
        return t;
    }

    public static float toDb(float pos, float minDb, float maxDb) {
        return (float) (maxDb - (maxDb - minDb) * Math.pow(1 - pos, EXP));
    }

    public static float toPos(float db, float minDb, float maxDb) {
        if (db >= maxDb) return 1f;
        if (db <= minDb) return 0.001f;
        return (float) (1 - Math.pow((maxDb - db) / (maxDb - minDb), 1 / EXP));
    }

    /** Kleinste Stufe, die mindestens so laut ist wie gewünscht – der Rest wird abgesenkt, nie verstärkt. */
    public static int ceilIndex(float db, float[] t) {
        for (int i = 1; i < t.length; i++) if (t[i] >= db - 0.01f) return i;
        return t.length - 1;
    }

    /** Größte Stufe, die nicht lauter ist als gewünscht (mindestens 1). */
    public static int floorIndex(float db, float[] t) {
        int r = 1;
        for (int i = 1; i < t.length; i++) if (t[i] <= db + 0.01f) r = i;
        return r;
    }
}
