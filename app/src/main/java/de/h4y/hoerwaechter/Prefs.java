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
