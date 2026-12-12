package de.h4y.xraydroid;

import android.content.SharedPreferences;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * WLAN-Analyse (rein passiv): sucht nach Mustern, die auf einen falschen
 * Access-Point oder eine Herabstufung hindeuten. Ein nicht gerootetes Android
 * kann keine Deauth-/Injection-Pakete sehen, deshalb ist das eine Heuristik auf
 * den sichtbaren Scan-Ergebnissen, keine Beweisführung.
 */
public class WifiAnalyzer {

    public static class Result {
        public final List<Finding> findings = new ArrayList<>();
        public final List<String> aps = new ArrayList<>();
        public int open, evilTwin, total;
    }

    @SuppressWarnings("deprecation")
    public static Result analyze(WifiManager wm, SharedPreferences prefs) {
        Result r = new Result();
        List<ScanResult> list;
        try {
            list = wm.getScanResults();
        } catch (SecurityException e) {
            r.findings.add(new Finding(Finding.Level.WARN, "Keine Standortfreigabe",
                    "WLAN-Scan braucht die Standortberechtigung und aktivierten Standort."));
            return r;
        }
        if (list == null) list = new ArrayList<>();
        r.total = list.size();

        // SSID -> Menge der BSSIDs (für Evil-Twin-Erkennung)
        Map<String, Set<String>> bssidsPerSsid = new HashMap<>();
        // bekannte offene SSIDs, die sonst verschlüsselt waren
        Set<String> knownSecured = split(prefs.getString("wifi_secured", ""));
        Set<String> seenBssid = split(prefs.getString("wifi_bssid", ""));
        Set<String> newSecured = new HashSet<>(knownSecured);
        Set<String> newBssidSet = new HashSet<>(seenBssid);

        for (ScanResult s : list) {
            String ssid = s.SSID == null ? "" : s.SSID;
            String cap = s.capabilities == null ? "" : s.capabilities;
            boolean open = isOpen(cap);
            String band = band(s.frequency);
            String disp = (ssid.isEmpty() ? "<versteckt>" : ssid) + "  "
                    + (open ? "OFFEN" : sec(cap)) + "  " + s.level + " dBm  " + band;
            r.aps.add(disp);

            if (!ssid.isEmpty()) {
                bssidsPerSsid.computeIfAbsent(ssid, k -> new HashSet<>()).add(s.BSSID);
                if (!open) newSecured.add(ssid);
            }
            newBssidSet.add(s.BSSID);

            if (open) {
                r.open++;
                if (!ssid.isEmpty() && knownSecured.contains(ssid)) {
                    r.findings.add(new Finding(Finding.Level.ALERT,
                            "Herabstufung: " + ssid,
                            "Dieses Netz war bisher verschlüsselt, jetzt offen. Typisch für einen untergeschobenen Access-Point. NICHT verbinden."));
                }
            }
            if (ssid.isEmpty() && s.level > -45) {
                r.findings.add(new Finding(Finding.Level.WARN, "Starkes verstecktes Netz",
                        "Verstecktes WLAN mit sehr starkem Signal (" + s.level + " dBm) in unmittelbarer Nähe."));
            }
        }

        // Evil-Twin: gleiche SSID, mehrere BSSIDs
        for (Map.Entry<String, Set<String>> e : bssidsPerSsid.entrySet()) {
            if (e.getValue().size() >= 2) {
                r.evilTwin++;
                r.findings.add(new Finding(Finding.Level.WARN,
                        "Doppelte SSID: " + e.getKey(),
                        e.getValue().size() + " Access-Points funken denselben Namen. Kann Mesh/Repeater sein – oder ein Zwilling, der Verbindungen abfängt."));
            }
        }

        if (r.total == 0) {
            r.findings.add(new Finding(Finding.Level.INFO, "Keine Netze sichtbar",
                    "Kein WLAN gefunden. WLAN an und Standort aktiv?"));
        } else {
            r.findings.add(0, new Finding(Finding.Level.INFO, r.total + " Netze",
                    r.open + " offen, " + r.evilTwin + " doppelte SSID."));
        }

        prefs.edit()
                .putString("wifi_secured", join(newSecured, 200))
                .putString("wifi_bssid", join(newBssidSet, 400))
                .apply();
        return r;
    }

    /** Privatsphäre: was das eigene Gerät über WLAN preisgibt. */
    @SuppressWarnings("deprecation")
    public static List<Finding> privacy(WifiManager wm) {
        List<Finding> out = new ArrayList<>();
        try {
            WifiInfo info = wm.getConnectionInfo();
            if (info != null && info.getNetworkId() != -1) {
                String mac = info.getMacAddress();
                boolean random = mac == null || mac.startsWith("02:00:00") || "02:00:00:00:00:00".equals(mac);
                out.add(new Finding(random ? Finding.Level.INFO : Finding.Level.WARN,
                        random ? "MAC wird zufällig vergeben" : "Echte MAC sichtbar",
                        random ? "Gut: dein Gerät zeigt dem Netz keine feste Hardware-Adresse."
                               : "Dieses Netz sieht deine feste MAC-Adresse (" + mac + "). In den WLAN-Einstellungen \"zufällige MAC\" aktivieren."));
            } else {
                out.add(new Finding(Finding.Level.INFO, "Nicht mit WLAN verbunden",
                        "Ohne aktive Verbindung verrät das Gerät keine MAC an ein Netz."));
            }
        } catch (Exception e) {
            out.add(new Finding(Finding.Level.INFO, "WLAN-Status", e.getMessage()));
        }
        out.add(new Finding(Finding.Level.INFO, "Netz-Suche (Probe Requests)",
                "Das Gerät funkt beim Suchen die Namen gespeicherter Netze. Weniger Spuren: gespeicherte offene Netze löschen und \"automatisch verbinden\" abschalten."));
        if (Build.VERSION.SDK_INT >= 29) {
            out.add(new Finding(Finding.Level.INFO, "Tipp",
                    "Pro Netz unter Einstellungen → WLAN → (Netz) → Datenschutz auf \"zufällige MAC\" stellen."));
        }
        return out;
    }

    private static boolean isOpen(String cap) {
        String c = cap.toUpperCase();
        return !(c.contains("WPA") || c.contains("WEP") || c.contains("RSN") || c.contains("SAE") || c.contains("PSK") || c.contains("EAP"));
    }

    private static String sec(String cap) {
        String c = cap.toUpperCase();
        if (c.contains("SAE")) return "WPA3";
        if (c.contains("WPA2") || c.contains("RSN")) return "WPA2";
        if (c.contains("WPA")) return "WPA";
        if (c.contains("WEP")) return "WEP(schwach)";
        return "gesichert";
    }

    private static String band(int f) {
        if (f >= 5925) return "6 GHz";
        if (f >= 4900) return "5 GHz";
        if (f >= 2400) return "2.4 GHz";
        return f + " MHz";
    }

    private static Set<String> split(String s) {
        Set<String> out = new HashSet<>();
        if (s == null) return out;
        for (String p : s.split("\n")) if (!p.trim().isEmpty()) out.add(p.trim());
        return out;
    }

    private static String join(Set<String> s, int max) {
        StringBuilder b = new StringBuilder();
        int i = 0;
        for (String x : s) {
            if (i++ >= max) break;
            b.append(x).append('\n');
        }
        return b.toString();
    }
}
