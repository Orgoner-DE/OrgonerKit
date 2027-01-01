package de.h4y.hoerwaechter;

import android.Manifest;
import android.content.Context;
import android.content.pm.PackageManager;
import android.provider.Settings;

/**
 * Einmal-Einrichtung: Nach der ersten Shizuku-Freigabe erhält der Simple Device Connect WRITE_SECURE_SETTINGS.
 * Damit schaltet er „Kabelloses Debugging“ selbst ein (Neustart → Shizuku startet automatisch)
 * und nach dem Start wieder aus (niemand im WLAN kann sich verbinden).
 */
public final class AutoStart {
    private AutoStart() {}

    public static final String FORK_URL = "https://github.com/thedjchi/Shizuku/releases";
    private static final String ADB_WIFI = "adb_wifi_enabled";

    public static boolean hasWss(Context c) {
        return c.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) == PackageManager.PERMISSION_GRANTED;
    }

    /** Über den System-Modus einmalig die Berechtigung erteilen. Blockierend – Hintergrund-Thread. */
    public static String grantSelf(Context c) {
        String out = Sys.execSync("pm grant " + c.getPackageName() + " " + Manifest.permission.WRITE_SECURE_SETTINGS + " && echo OK", 15);
        if (out == null) return "System-Modus nicht verbunden";
        return out.contains("OK") ? "" : out.trim();
    }

    public static boolean wirelessOn(Context c) {
        try { return Settings.Global.getInt(c.getContentResolver(), ADB_WIFI, 0) == 1; } catch (Exception e) { return false; }
    }

    public static boolean setWireless(Context c, boolean on) {
        if (!hasWss(c)) return false;
        try {
            if (on) Settings.Global.putInt(c.getContentResolver(), Settings.Global.DEVELOPMENT_SETTINGS_ENABLED, 1);
            return Settings.Global.putInt(c.getContentResolver(), ADB_WIFI, on ? 1 : 0);
        } catch (Exception e) {
            return false;
        }
    }
}
