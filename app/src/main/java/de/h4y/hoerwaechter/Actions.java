package de.h4y.hoerwaechter;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.PowerManager;
import android.provider.Settings;
import android.widget.Toast;

/** Sprünge in die passenden System-Einstellungen und Apps (mit Ersatzwegen für HyperOS/MIUI). */
public final class Actions {
    private Actions() {}

    // Plattformen: welche App steuert die Hörgeräte
    public static final String[] P_NAME = {"KINDconnect", "KINDiLink2 / 3", "KINDwings", "Andere Marke / Kinder-Versorgung"};
    public static final String[] P_PKG = {"com.sbohearing.kind", "com.starkey.android.kind.release", "com.audifon.horus.kind", null};
    public static final String[] P_SEARCH = {"KINDconnect", "KINDiLink", "KINDwings", "myPhonak Junior"};
    public static final String[] P_MAKER = {
            "Plattform Demant/Oticon (SBO Hearing) – KINDvaiya, KINDsevan 3/4/5, KINDsevan IF, KINDduro",
            "Plattform Starkey – Modelle nennt die App nicht (vermutlich KINDvitalo-Linie, unbestätigt)",
            "Plattform audifon (Kölleda) – KINDwings 1200/1400/2200/2400",
            "Die App des jeweiligen Hörgeräte-Herstellers verwenden"};
    public static final String[] P_HINT = {
            "Über die KINDconnect-App koppeln, nicht über das normale Bluetooth-Menü – die App richtet das Streaming (ASHA) selbst ein (Oticon-Empfehlung). Android 13 oder neuer empfohlen. App aktuell halten: seit Version 1.5.0 verbindet sie schneller neu. Auracast auf KINDvaiya/KINDsevan.",
            "Streamt nur eine Seite? App ganz schließen → Hörgeräte neu starten → beide entkoppeln → Handy neu starten → Seiten einzeln neu koppeln (Starkey-Leitfaden). Unter 10 gekoppelte Bluetooth-Geräte halten, Hörgeräte nur mit einem Handy koppeln.",
            "Wichtig: KINDwings streamt unter Android grundsätzlich keinen Ton – nur die Steuerung über die App funktioniert. Fehlender Ton ist hier kein Defekt, sondern eine Grenze der Plattform (KIND-Anleitung 2020/21). Paketname der App unbestätigt.",
            "Bei Kinder-Versorgungen mit Phonak-Geräten: Koppeln über die App „myPhonak Junior“ probieren – half laut Erfahrungsbericht (Dez. 2025) auf Xiaomi-Handys, als nur eine Seite koppelte."};

    public static boolean installed(Activity a, String pkg) {
        if (pkg == null) return false;
        try { a.getPackageManager().getPackageInfo(pkg, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    private static boolean tryStart(Activity a, Intent i) {
        try {
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            a.startActivity(i);
            return true;
        } catch (Exception e) { return false; }
    }

    private static void toast(Activity a, String s) { Toast.makeText(a, s, Toast.LENGTH_LONG).show(); }

    public static void bluetooth(Activity a) {
        if (!tryStart(a, new Intent(Settings.ACTION_BLUETOOTH_SETTINGS))) toast(a, "Bluetooth-Einstellungen nicht gefunden");
    }

    /** Einstellungen › Bedienungshilfen › Hörgeräte (Android 13+), sonst Bedienungshilfen. */
    public static void hearingDevices(Activity a) {
        if (tryStart(a, new Intent("android.settings.HEARING_DEVICES_SETTINGS"))) return;
        if (tryStart(a, new Intent("com.android.settings.BLUETOOTH_HEARING_AIDS_SETTINGS"))) return;
        if (tryStart(a, new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))) {
            toast(a, "Dort „Hörgeräte“ bzw. „Hörhilfen“ öffnen");
            return;
        }
        bluetooth(a);
    }

    public static void appInfo(Activity a, String pkg) {
        if (pkg == null || !installed(a, pkg)) { toast(a, "App ist nicht installiert"); return; }
        tryStart(a, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + pkg)));
    }

    /** App-Info der Bluetooth-System-App (dort: Beenden erzwingen › Speicher › Cache leeren). */
    public static void bluetoothSystemApp(Activity a) {
        String[] c = {"com.android.bluetooth", "com.google.android.bluetooth", "com.xiaomi.bluetooth"};
        for (String p : c) {
            if (installed(a, p) && tryStart(a, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + p)))) {
                toast(a, "Beenden erzwingen → Speicher → Cache leeren");
                return;
            }
        }
        if (tryStart(a, new Intent(Settings.ACTION_APPLICATION_SETTINGS))) {
            toast(a, "⋮ → System-Apps anzeigen → Bluetooth → Beenden erzwingen → Speicher → Cache leeren");
        }
    }

    public static void batteryList(Activity a) {
        if (!tryStart(a, new Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))) {
            tryStart(a, new Intent(Settings.ACTION_BATTERY_SAVER_SETTINGS));
        }
        toast(a, "Geräte-App (und Simple Device Connect) auf „Keine Einschränkungen“ stellen");
    }

    public static boolean selfBatteryFree(Activity a) {
        PowerManager pm = a.getSystemService(PowerManager.class);
        return pm != null && pm.isIgnoringBatteryOptimizations(a.getPackageName());
    }

    public static void requestSelfBatteryFree(Activity a) {
        Intent i = new Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + a.getPackageName()));
        if (!tryStart(a, i)) batteryList(a);
    }

    /** HyperOS/MIUI: Autostart-Verwaltung. */
    public static void autostart(Activity a) {
        Intent i = new Intent();
        i.setComponent(new ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"));
        if (tryStart(a, i)) { toast(a, "Autostart für Simple Device Connect (und ggf. die Geräte-App) einschalten"); return; }
        Intent j = new Intent();
        j.setComponent(new ComponentName("com.miui.securitycenter", "com.miui.securityscan.MainActivity"));
        if (tryStart(a, j)) { toast(a, "Unter Apps › Autostart suchen"); return; }
        toast(a, "Kein HyperOS-Autostart-Menü gefunden – App-Info öffnen");
        tryStart(a, new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + a.getPackageName())));
    }

    public static void developer(Activity a) {
        if (!tryStart(a, new Intent(Settings.ACTION_APPLICATION_DEVELOPMENT_SETTINGS))) {
            toast(a, "Entwickleroptionen sind nicht aktiviert (Über das Telefon → 7× auf OS-Version tippen)");
        }
    }

    public static void systemUpdate(Activity a) {
        if (tryStart(a, new Intent("android.settings.SYSTEM_UPDATE_SETTINGS"))) return;
        if (!tryStart(a, new Intent(Settings.ACTION_DEVICE_INFO_SETTINGS))) toast(a, "Updates unter Einstellungen › Über das Telefon");
    }

    public static void launch(Activity a, int platform) {
        String pkg = P_PKG[platform];
        if (pkg != null && installed(a, pkg)) {
            Intent i = a.getPackageManager().getLaunchIntentForPackage(pkg);
            if (i != null && tryStart(a, i)) return;
        }
        toast(a, P_NAME[platform] + " nicht installiert – Play Store wird geöffnet");
        store(a, platform);
    }

    public static void store(Activity a, int platform) {
        String pkg = P_PKG[platform];
        String q = Uri.encode(P_SEARCH[platform]);
        Intent i = pkg != null
                ? new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + pkg))
                : new Intent(Intent.ACTION_VIEW, Uri.parse("market://search?q=" + q));
        if (tryStart(a, i)) return;
        String web = pkg != null ? "https://play.google.com/store/apps/details?id=" + pkg
                : "https://play.google.com/store/search?q=" + q + "&c=apps";
        tryStart(a, new Intent(Intent.ACTION_VIEW, Uri.parse(web)));
    }

    public static void dialKind(Activity a) {
        if (!tryStart(a, new Intent(Intent.ACTION_DIAL, Uri.parse("tel:08006999333")))) toast(a, "Telefon-App nicht gefunden");
    }

    public static void web(Activity a, String url) {
        tryStart(a, new Intent(Intent.ACTION_VIEW, Uri.parse(url)));
    }
}
