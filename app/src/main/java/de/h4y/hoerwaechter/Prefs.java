package de.h4y.hoerwaechter;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Alle Einstellungen. Bleiben bei Updates erhalten (gleicher Paketname + gleicher Schlüssel). */
public final class Prefs {
    private Prefs() {}

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences("hw", Context.MODE_PRIVATE);
    }

    // ---- überwachte Geräte ----
    public static List<String> watched(Context c) {
        return new ArrayList<>(sp(c).getStringSet("watched", new HashSet<>()));
    }

    public static boolean isWatched(Context c, String addr) {
        return sp(c).getStringSet("watched", new HashSet<>()).contains(addr);
    }

    /** Fügt ein Gerät hinzu, außer der Nutzer hat es ausdrücklich entfernt (bei automatischer Erkennung). */
    public static boolean addWatched(Context c, String addr, boolean auto) {
        if (auto && sp(c).getBoolean("ignored_" + addr, false)) return false;
        Set<String> s = new HashSet<>(sp(c).getStringSet("watched", new HashSet<>()));
        boolean added = s.add(addr);
        sp(c).edit().putStringSet("watched", s).putBoolean("ignored_" + addr, false).apply();
        return added;
    }

    public static void removeWatched(Context c, String addr) {
        Set<String> s = new HashSet<>(sp(c).getStringSet("watched", new HashSet<>()));
        s.remove(addr);
        sp(c).edit().putStringSet("watched", s).putBoolean("ignored_" + addr, true).apply();
    }

    /** Seite: "L", "R" oder "" */
    public static String side(Context c, String addr) { return sp(c).getString("side_" + addr, ""); }
    public static void setSide(Context c, String addr, String side) { sp(c).edit().putString("side_" + addr, side).apply(); }

    public static String lastName(Context c, String addr) { return sp(c).getString("name_" + addr, null); }
    public static void setLastName(Context c, String addr, String n) {
        if (n == null || n.isEmpty()) return;
        if (n.equals(lastName(c, addr))) return;
        sp(c).edit().putString("name_" + addr, n).apply();
    }

    // ---- Plattform (welche KIND-App) ----
    public static int platform(Context c) { return sp(c).getInt("platform", 0); }
    public static void setPlatform(Context c, int p) { sp(c).edit().putInt("platform", p).apply(); }

    // ---- Schalter ----
    public static boolean monitorOn(Context c) { return sp(c).getBoolean("monitor_on", false); }
    public static void setMonitorOn(Context c, boolean on) { sp(c).edit().putBoolean("monitor_on", on).apply(); }

    public static boolean alarmOn(Context c) { return sp(c).getBoolean("alarm_on", true); }
    public static void setAlarmOn(Context c, boolean on) { sp(c).edit().putBoolean("alarm_on", on).apply(); }

    public static boolean autoUpdate(Context c) { return sp(c).getBoolean("auto_update", true); }
    public static void setAutoUpdate(Context c, boolean on) { sp(c).edit().putBoolean("auto_update", on).apply(); }

    public static boolean showRaw(Context c) { return sp(c).getBoolean("show_raw", false); }
    public static void setShowRaw(Context c, boolean on) { sp(c).edit().putBoolean("show_raw", on).apply(); }

    // ---- Auto-Reparatur (Status überschreiben) ----
    public static boolean autoHeal(Context c) { return sp(c).getBoolean("auto_heal", true); }
    public static void setAutoHeal(Context c, boolean on) { sp(c).edit().putBoolean("auto_heal", on).apply(); }

    /** Nur eingreifen, wenn eine Seite fehlt und die andere verbunden ist (Ladegerät löst dann nichts aus). */
    public static boolean healOneSide(Context c) { return sp(c).getBoolean("heal_one_side", true); }
    public static void setHealOneSide(Context c, boolean on) { sp(c).edit().putBoolean("heal_one_side", on).apply(); }

    public static int healDelaySec(Context c) { return sp(c).getInt("heal_delay", 20); }
    public static void setHealDelaySec(Context c, int s) { sp(c).edit().putInt("heal_delay", s).apply(); }

    /** Höchstens 3 automatische Neustarts pro Stunde. */
    public static boolean healAllowed(Context c) {
        long now = System.currentTimeMillis();
        String h = sp(c).getString("heal_times", "");
        int n = 0;
        for (String t : h.split(",")) {
            try { if (!t.isEmpty() && now - Long.parseLong(t) < 3600_000L) n++; } catch (NumberFormatException ignored) {}
        }
        return n < 3;
    }
    public static void noteHeal(Context c) {
        long now = System.currentTimeMillis();
        StringBuilder sb = new StringBuilder();
        for (String t : sp(c).getString("heal_times", "").split(",")) {
            try { if (!t.isEmpty() && now - Long.parseLong(t) < 3600_000L) sb.append(t).append(','); } catch (NumberFormatException ignored) {}
        }
        sb.append(now);
        sp(c).edit().putString("heal_times", sb.toString()).apply();
    }

    // ---- Automatik (Einmal-Einrichtung) ----
    /** Neustart-Automatik nur nach Einrichtung. Wer sie in 1.3 schon eingerichtet hat (Recht vorhanden), behält sie. */
    public static boolean autoSys(Context c) {
        if (!sp(c).contains("auto_sys")) return AutoStart.hasWss(c);
        return sp(c).getBoolean("auto_sys", false);
    }
    public static void setAutoSys(Context c, boolean on) { sp(c).edit().putBoolean("auto_sys", on).apply(); }

    /** Kabelloses Debugging nach dem Shizuku-Start wieder ausschalten. */
    public static boolean debugOff(Context c) { return sp(c).getBoolean("debug_off", true); }
    public static void setDebugOff(Context c, boolean on) { sp(c).edit().putBoolean("debug_off", on).apply(); }

    // ---- Reichweiten-Wächter & Tune-up ----
    /** Bluetooth bleibt an: wird es ausgeschaltet, schaltet der Wächter es nach 8 s wieder ein (nicht im Flugmodus). */
    /** Ab 1.7 entfernt (konnte gegen den Nutzer arbeiten) – immer aus. */
    public static boolean btKeepOn(Context c) { return false; }
    public static void setBtKeepOn(Context c, boolean on) { sp(c).edit().putBoolean("bt_keep_on", on).apply(); }

    /** WLAN-Boost: WLAN-Energiesparen aus (stabile, latenzarme Verbindung), solange der Wächter läuft. */
    /** Ab 1.7 entfernt (WLAN-Dauerlast stört eher den 2,4-GHz-Funk) – immer aus. */
    public static boolean wifiBoost(Context c) { return false; }
    public static void setWifiBoost(Context c, boolean on) { sp(c).edit().putBoolean("wifi_boost", on).apply(); }

    public static boolean rangeGuard(Context c) { return sp(c).getBoolean("range_guard", true); }
    public static void setRangeGuard(Context c, boolean on) { sp(c).edit().putBoolean("range_guard", on).apply(); }

    public static boolean tuneDone(Context c) { return sp(c).getBoolean("tune_done", false); }
    public static void setTuneDone(Context c, boolean on) { sp(c).edit().putBoolean("tune_done", on).apply(); }

    /** Gerät nutzt ein Hörgeräte-Profil (ASHA/LE Audio) – dann zählt nur das Profil als „verbunden“. */
    public static boolean profileDev(Context c, String addr) { return sp(c).getBoolean("prof_" + addr, false); }
    public static void setProfileDev(Context c, String addr) {
        if (!profileDev(c, addr)) sp(c).edit().putBoolean("prof_" + addr, true).apply();
    }

    // ---- Checkliste ----
    public static boolean checked(Context c, String key) { return sp(c).getBoolean("chk_" + key, false); }
    public static void setChecked(Context c, String key, boolean v) { sp(c).edit().putBoolean("chk_" + key, v).apply(); }
    public static void resetChecklist(Context c) {
        SharedPreferences.Editor e = sp(c).edit();
        for (String k : sp(c).getAll().keySet()) if (k.startsWith("chk_")) e.remove(k);
        e.apply();
    }

    public static boolean firstStart(Context c) { return !sp(c).getBoolean("seen_intro", false); }
    public static void setSeenIntro(Context c) { sp(c).edit().putBoolean("seen_intro", true).apply(); }
}
