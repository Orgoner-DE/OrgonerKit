package de.h4y.hoerwaechter;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.provider.Settings;

import java.util.ArrayList;
import java.util.List;

/**
 * Tune-up: richtet beim ersten Start alles automatisch ein und prüft, was Abbrüche begünstigt.
 * Ehrlich: Die Sendeleistung von Bluetooth/WLAN kann keine App erhöhen – das Tune-up beseitigt
 * die Ursachen für Abbrüche (Störungen im 2,4-GHz-Band, Akku-Sparen, langsames Wiederverbinden).
 */
public final class Tuner {
    private Tuner() {}

    public static final int OK = 0, WARN = 1, INFO = 2;
    public static final int FIX_NONE = 0, FIX_BATTERY = 1, FIX_AUTOSTART = 2, FIX_BT = 3, FIX_WIFI = 4, FIX_PERM = 5;

    public static class Item {
        public final int state, fix;
        public final String title, detail;
        Item(int state, String title, String detail, int fix) { this.state = state; this.title = title; this.detail = detail; this.fix = fix; }
    }

    private static boolean hyperOs() {
        String m = Build.MANUFACTURER == null ? "" : Build.MANUFACTURER.toLowerCase();
        return m.contains("xiaomi") || m.contains("redmi") || m.contains("poco");
    }

    /** Führt alle automatischen Schritte aus und liefert den Bericht. */
    public static List<Item> run(Activity a) {
        List<Item> out = new ArrayList<>();
        BtState bt = BtState.get(a);
        boolean perm = bt.hasConnectPerm();

        // 1) Automatik einschalten
        Prefs.setAutoHeal(a, true);
        Prefs.setRangeGuard(a, true);
        if (perm) {
            Prefs.setMonitorOn(a, true);
            if (!WatchService.running) WatchService.start(a);
            out.add(new Item(OK, "Automatik an", "Wächter, Reichweiten-Wächter und Auto-Reparatur laufen – getrennte Hörgeräte verbinden sich von selbst, sobald sie in Reichweite sind.", FIX_NONE));
        } else {
            out.add(new Item(WARN, "Berechtigung fehlt", "„Geräte in der Nähe“ erlauben – ohne sie kann nichts automatisch laufen.", FIX_PERM));
        }

        // 2) Hörgeräte erkennen
        int n = perm ? bt.snapshot().size() : 0;
        out.add(n > 0
                ? new Item(OK, n + " Hörgerät(e) zugeordnet", "Werden überwacht und automatisch wiederverbunden.", FIX_NONE)
                : new Item(INFO, "Noch kein Hörgerät zugeordnet", "Verbundene Hörgeräte werden automatisch erkannt – sonst in der Übersicht „Hörgerät hinzufügen“.", FIX_NONE));

        // 3) Akku
        boolean free = Actions.selfBatteryFree(a);
        out.add(free
                ? new Item(OK, "Akku-Optimierung aus", "Android beendet den Wächter nicht.", FIX_NONE)
                : new Item(WARN, "Akku-Optimierung an", "Android/HyperOS kann den Wächter beenden – mit einem Tipp freigeben.", FIX_BATTERY));
        if (hyperOs()) out.add(new Item(INFO, "Xiaomi/Poco: Autostart", "Autostart für den Simple Device Connect und die Hörgeräte-App erlauben (lässt sich nur von Hand setzen).", FIX_AUTOSTART));

        // 4) Unsichtbar (Stealth)
        out.add(stealth(a));

        // 5) Zu viele Kopplungen
        int bonded = perm ? bt.bonded().size() : 0;
        if (perm) out.add(bonded >= 10
                ? new Item(WARN, bonded + " gekoppelte Geräte", "Mehr als 10 Kopplungen können stören (Starkey-Empfehlung) – alte Geräte entfernen.", FIX_BT)
                : new Item(OK, bonded + " gekoppelte Geräte", "Unkritisch.", FIX_NONE));

        // 6) WLAN-Check
        out.add(wifi(a));
        out.add(scanThrottle(a));

        out.add(new Item(INFO, "Reichweite", "Die Sendeleistung von Bluetooth und WLAN kann keine App erhöhen. Mehr Reichweite bringen: Handy vorn am Körper statt in der Gesäßtasche, freie Sicht zum Ohr, 5-GHz-WLAN statt 2,4 GHz.", FIX_NONE));

        if (perm) Prefs.setTuneDone(a, true);
        return out;
    }

    private static Item stealth(Context c) {
        try {
            if (Build.VERSION.SDK_INT >= 31 && c.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
                return new Item(INFO, "Unsichtbar-Modus", "Android ist nur sichtbar, solange das Bluetooth-Menü offen ist – sonst unsichtbar.", FIX_NONE);
            BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
            BluetoothAdapter ad = bm != null ? bm.getAdapter() : null;
            if (ad == null) return new Item(INFO, "Unsichtbar-Modus", "Kein Bluetooth.", FIX_NONE);
            int m = ad.getScanMode();
            if (m == BluetoothAdapter.SCAN_MODE_CONNECTABLE_DISCOVERABLE)
                return new Item(WARN, "Handy ist gerade sichtbar", "Bluetooth-Menü schließen – dann ist das Handy wieder unsichtbar. Gekoppelte Hörgeräte verbinden trotzdem.", FIX_BT);
            return new Item(OK, "Unsichtbar-Modus aktiv", "Fremde Geräte finden das Handy nicht; nur die gekoppelten Hörgeräte dürfen sich verbinden.", FIX_NONE);
        } catch (Exception e) {
            return new Item(INFO, "Unsichtbar-Modus", "Android ist standardmäßig unsichtbar.", FIX_NONE);
        }
    }

    @SuppressWarnings("deprecation")
    private static Item wifi(Context c) {
        try {
            WifiManager wm = (WifiManager) c.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            if (wm == null) return new Item(INFO, "WLAN", "Kein WLAN.", FIX_NONE);
            if (!wm.isWifiEnabled()) return new Item(OK, "WLAN aus", "Keine WLAN-Störungen für Bluetooth.", FIX_NONE);
            WifiInfo wi = wm.getConnectionInfo();
            int f = wi == null ? -1 : wi.getFrequency();
            if (f <= 0) return new Item(INFO, "WLAN nicht verbunden", "Kein Einfluss auf die Hörgeräte.", FIX_NONE);
            if (f < 3000)
                return new Item(WARN, "WLAN auf 2,4 GHz", "2,4-GHz-WLAN teilt sich das Funkband mit Bluetooth und stört die Hörgeräte. Am Router bzw. im Handy das 5-GHz-Netz wählen (oft Name mit „5G“).", FIX_WIFI);
            return new Item(OK, "WLAN auf " + (f < 5900 ? "5" : "6") + " GHz", "Stört Bluetooth nicht.", FIX_NONE);
        } catch (Exception e) {
            return new Item(INFO, "WLAN", "Nicht prüfbar.", FIX_NONE);
        }
    }

    /** WLAN-Suchläufe drosseln: jede Suche belegt kurz das gemeinsame 2,4-GHz-Funkteil. */
    private static Item scanThrottle(Context c) {
        if (!AutoStart.hasWss(c))
            return new Item(INFO, "WLAN-Suche drosseln", "Geht automatisch, sobald der System-Modus eingerichtet ist.", FIX_NONE);
        try {
            Settings.Global.putInt(c.getContentResolver(), "wifi_scan_throttle_enabled", 1);
            return new Item(OK, "WLAN-Suche gedrosselt", "Weniger Funk-Unterbrechungen für Bluetooth.", FIX_NONE);
        } catch (Exception e) {
            return new Item(INFO, "WLAN-Suche drosseln", "Nicht erlaubt: " + e.getClass().getSimpleName(), FIX_NONE);
        }
    }

    public static int okCount(List<Item> l) { int n = 0; for (Item i : l) if (i.state == OK) n++; return n; }
    public static int warnCount(List<Item> l) { int n = 0; for (Item i : l) if (i.state == WARN) n++; return n; }
}
