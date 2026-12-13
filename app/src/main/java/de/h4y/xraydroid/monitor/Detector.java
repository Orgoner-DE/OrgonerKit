package de.h4y.xraydroid.monitor;

import android.content.SharedPreferences;
import android.net.wifi.ScanResult;
import android.os.Build;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellInfoWcdma;
import android.telephony.CellSignalStrengthNr;
import android.telephony.CellIdentityNr;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Heuristische Erkennung – bewusst ohne Root, daher Früh-Warnung statt Beweis.
 * WLAN: Evil-Twin / Rogue-AP (gleiche SSID, andere BSSID/Verschlüsselung), offene Klone,
 *       Beacon-Flut. Grundlage: Evil-Twin-Erkennung über SSID/BSSID/Security-Vergleich.
 * Mobilfunk: erzwungener 2G/3G-Downgrade, Zellwechsel ohne Ortswechsel, einzelne starke
 *       Zelle ohne Nachbarn, neue unbekannte Zelle. Grundlage: AIMSICD/SnoopSnitch-Ansätze.
 * Grenzen: Deauth und Cipher-Downgrade sind ohne Monitor-Mode/Root nicht direkt messbar;
 *       MAC-Randomisierung kann BSSID-Regeln aushebeln. Darum werden Mehrdeutigkeiten als
 *       WARN statt ALERT gemeldet.
 */
public class Detector {

    public static final int GEN_NONE = 0, GEN_2G = 2, GEN_3G = 3, GEN_4G = 4, GEN_5G = 5;

    private final MonitorBus bus = MonitorBus.get();
    private final SharedPreferences prefs;

    // bekannte, als gutartig beobachtete SSID -> Security-Label
    private final Map<String, String> knownSsidSec = new HashMap<>();
    private final Set<String> knownCells = new HashSet<>();

    // laufender Zustand
    private double avgNewBssid = -1;
    private String lastServingKey = null;
    private int lastGen = GEN_NONE;
    private int gsmStreak = 0;

    public Detector(SharedPreferences prefs) {
        this.prefs = prefs;
        try {
            JSONObject s = new JSONObject(prefs.getString("det_ssid", "{}"));
            for (java.util.Iterator<String> it = s.keys(); it.hasNext(); ) {
                String k = it.next();
                knownSsidSec.put(k, s.getString(k));
            }
            String cells = prefs.getString("det_cells", "");
            if (!cells.isEmpty()) for (String c : cells.split(",")) if (!c.isEmpty()) knownCells.add(c);
        } catch (Exception ignored) {}
    }

    private void persist() {
        try {
            JSONObject s = new JSONObject();
            for (Map.Entry<String, String> e : knownSsidSec.entrySet()) s.put(e.getKey(), e.getValue());
            StringBuilder cells = new StringBuilder();
            for (String c : knownCells) cells.append(c).append(',');
            prefs.edit().putString("det_ssid", s.toString())
                    .putString("det_cells", cells.toString()).apply();
        } catch (Exception ignored) {}
    }

    // ---------- WLAN ----------

    private static String security(String cap) {
        if (cap == null) return "OFFEN";
        String c = cap.toUpperCase();
        if (c.contains("WPA3") || c.contains("SAE")) return "WPA3";
        if (c.contains("RSN") || c.contains("WPA2")) return "WPA2";
        if (c.contains("WPA")) return "WPA";
        if (c.contains("WEP")) return "WEP";
        if (c.contains("OWE")) return "OWE";
        return "OFFEN";
    }

    public void onWifi(List<ScanResult> results) {
        if (results == null) return;
        // SSID -> (BSSID -> bestes Ergebnis)
        Map<String, Map<String, ScanResult>> bySsid = new HashMap<>();
        int fresh = 0;
        int hidden = 0;
        // Aufteilung nach Verschlüsselung und Band für das Lagebild
        Map<String, Integer> secDist = new HashMap<>();
        int b24 = 0, b5 = 0, b6 = 0;
        for (ScanResult r : results) {
            String ssid = r.SSID == null ? "" : r.SSID.trim();
            String bssid = r.BSSID == null ? "" : r.BSSID.toUpperCase();
            if (bssid.isEmpty()) continue;
            String sec = security(r.capabilities);
            secDist.put(sec, (secDist.getOrDefault(sec, 0)) + 1);
            if (r.frequency >= 5925) b6++; else if (r.frequency >= 4900) b5++; else if (r.frequency > 0) b24++;
            if (ssid.isEmpty()) { hidden++; continue; } // versteckte Netze hier überspringen
            Map<String, ScanResult> m = bySsid.get(ssid);
            if (m == null) { m = new HashMap<>(); bySsid.put(ssid, m); }
            m.put(bssid, r);
        }

        List<Assess> assesslist = new ArrayList<>();
        for (Map.Entry<String, Map<String, ScanResult>> e : bySsid.entrySet()) {
            String ssid = e.getKey();
            Map<String, ScanResult> aps = e.getValue();

            // Sicherheitsarten unter einer SSID sammeln
            Set<String> secs = new HashSet<>();
            boolean wps = false;
            int best = -200;
            ScanResult bestR = null;
            for (ScanResult r : aps.values()) {
                secs.add(security(r.capabilities));
                if (r.capabilities != null && r.capabilities.toUpperCase().contains("WPS")) wps = true;
                if (r.level > best) { best = r.level; bestR = r; }
            }

            // Regel 1: gleiche SSID, aber gemischte Verschlüsselung (offen + gesichert) -> Evil Twin
            boolean hasOpen = secs.contains("OFFEN") || secs.contains("WEP");
            boolean hasSecure = secs.contains("WPA2") || secs.contains("WPA3") || secs.contains("WPA") || secs.contains("OWE");
            String prevSec = knownSsidSec.get(ssid);
            if (hasOpen && hasSecure) {
                bus.alert(MonitorBus.SEV_ALERT, "EVIL_TWIN",
                        "WLAN \"" + ssid + "\": gleiches Netz offen UND verschlüsselt sichtbar (" + secs + "). Klassischer Evil-Twin – nicht verbinden.");
            } else if (prevSec != null && !secs.contains(prevSec) && !secs.isEmpty()) {
                // bekannte SSID wechselt die Verschlüsselung
                bus.alert(MonitorBus.SEV_ALERT, "SEC_DOWNGRADE",
                        "WLAN \"" + ssid + "\": Verschlüsselung geändert (vorher " + prevSec + ", jetzt " + secs + "). Möglicher Fake-AP.");
            }

            // Regel 2: eine SSID von auffällig vielen BSSIDs -> WARN (kann Mesh/Enterprise sein)
            if (aps.size() >= 3) {
                bus.alert(MonitorBus.SEV_WARN, "MULTI_BSSID",
                        "WLAN \"" + ssid + "\": von " + aps.size() + " Access Points gleichzeitig. Bei Heimnetz verdächtig (Mesh/Firma: normal).");
            }

            // Regel 3: offener, starker „Gratis“-Köder
            if (hasOpen && !hasSecure && best > -55 && looksBait(ssid)) {
                bus.alert(MonitorBus.SEV_WARN, "OPEN_BAIT",
                        "WLAN \"" + ssid + "\": offen und sehr stark (" + best + " dBm), köder-typischer Name. Vorsicht bei Anmeldeseiten.");
            }

            if (wps) bus.log("[i] WLAN \"" + ssid + "\": WPS aktiv (angreifbar).");

            // Pro-Netz-Bewertung (für die Oberfläche: "warum angreifbar")
            boolean evil = hasOpen && hasSecure;
            boolean secChanged = prevSec != null && !secs.contains(prevSec) && !secs.isEmpty() && !evil;
            if (bestR != null) assesslist.add(Assess.of(bestR, evil, secChanged));

            // Baseline lernen: stabile, eindeutige, gesicherte Netze merken
            if (aps.size() == 1 && hasSecure && !hasOpen) {
                String only = secs.iterator().next();
                if (!only.equals(knownSsidSec.get(ssid))) knownSsidSec.put(ssid, only);
            }
            fresh += aps.size();
        }
        java.util.Collections.sort(assesslist, (x, y) -> Integer.compare(y.score, x.score));
        bus.setAssessments(assesslist);

        // Regel 4: Beacon-/Karma-Flut über gleitenden Durchschnitt
        if (avgNewBssid < 0) avgNewBssid = fresh;
        if (fresh > avgNewBssid * 2.2 && fresh - avgNewBssid > 8) {
            bus.alert(MonitorBus.SEV_WARN, "BEACON_FLOOD",
                    "Ungewöhnlich viele WLANs gleichzeitig (" + fresh + ", sonst ~" + Math.round(avgNewBssid) + "). Mögliche Beacon-Flut.");
        }
        avgNewBssid = avgNewBssid * 0.7 + fresh * 0.3;
        bus.log("[wifi] " + bySsid.size() + " Netze, " + fresh + " APs"
                + (hidden > 0 ? " (+" + hidden + " versteckt)" : "")
                + ".  Verschlüsselung " + secDist
                + ".  Band 2,4G/5G/6E: " + b24 + "/" + b5 + "/" + b6 + ".");
        // offene Netze als Anteil – reiner Lagebild-Hinweis
        int open = secDist.getOrDefault("OFFEN", 0) + secDist.getOrDefault("WEP", 0);
        if (fresh > 0 && open * 2 > fresh && open >= 3) {
            bus.log("[i] Auffällig viele offene/schwache Netze (" + open + " von " + fresh + ").");
        }
        persist();
    }

    private static boolean looksBait(String ssid) {
        String s = ssid.toLowerCase();
        String[] k = {"free", "gratis", "wifi", "wlan", "hotspot", "guest", "gast", "public", "openwifi", "telekom", "bahn", "mcdonald", "starbucks"};
        for (String x : k) if (s.contains(x)) return true;
        return false;
    }

    // ---------- Mobilfunk ----------

    static int genOf(CellInfo c) {
        if (c instanceof CellInfoLte) return GEN_4G;
        if (c instanceof CellInfoGsm) return GEN_2G;
        if (c instanceof CellInfoWcdma) return GEN_3G;
        if (Build.VERSION.SDK_INT >= 29 && c instanceof CellInfoNr) return GEN_5G;
        return GEN_NONE;
    }

    static String keyOf(CellInfo c) {
        try {
            if (c instanceof CellInfoLte) {
                android.telephony.CellIdentityLte id = ((CellInfoLte) c).getCellIdentity();
                return "LTE:" + id.getCi() + ":" + id.getTac() + ":" + id.getPci();
            }
            if (c instanceof CellInfoGsm) {
                android.telephony.CellIdentityGsm id = ((CellInfoGsm) c).getCellIdentity();
                return "GSM:" + id.getCid() + ":" + id.getLac();
            }
            if (c instanceof CellInfoWcdma) {
                android.telephony.CellIdentityWcdma id = ((CellInfoWcdma) c).getCellIdentity();
                return "WCDMA:" + id.getCid() + ":" + id.getLac();
            }
            if (Build.VERSION.SDK_INT >= 30 && c instanceof CellInfoNr) {
                CellIdentityNr id = (CellIdentityNr) ((CellInfoNr) c).getCellIdentity();
                return "NR:" + id.getNci() + ":" + id.getTac() + ":" + id.getPci();
            }
        } catch (Throwable ignored) {}
        return "?";
    }

    static int dbmOf(CellInfo c) {
        try {
            if (c instanceof CellInfoLte) return ((CellInfoLte) c).getCellSignalStrength().getDbm();
            if (c instanceof CellInfoGsm) return ((CellInfoGsm) c).getCellSignalStrength().getDbm();
            if (c instanceof CellInfoWcdma) return ((CellInfoWcdma) c).getCellSignalStrength().getDbm();
            if (Build.VERSION.SDK_INT >= 29 && c instanceof CellInfoNr) {
                CellSignalStrengthNr s = (CellSignalStrengthNr) ((CellInfoNr) c).getCellSignalStrength();
                return s.getDbm();
            }
        } catch (Throwable ignored) {}
        return -999;
    }

    /** @param wifiStable true, wenn sich die WLAN-Umgebung kaum geändert hat (Näherung für „nicht bewegt“). */
    public void onCells(List<CellInfo> cells, boolean wifiStable) {
        if (cells == null || cells.isEmpty()) {
            bus.log("[cell] keine Zelldaten (Rechte/Flugmodus?).");
            return;
        }
        CellInfo serving = null;
        int neighbors = 0;
        for (CellInfo c : cells) {
            boolean reg;
            try { reg = c.isRegistered(); } catch (Throwable t) { reg = false; }
            if (reg && serving == null) serving = c;
            else neighbors++;
        }
        if (serving == null) { serving = cells.get(0); neighbors = Math.max(0, cells.size() - 1); }

        int gen = genOf(serving);
        String key = keyOf(serving);
        int dbm = dbmOf(serving);
        String gName = genName(gen);
        bus.log("[cell] aktiv " + gName + " " + key + "  " + dbm + " dBm, " + neighbors + " Nachbarzellen.");

        // Regel A: erzwungener Downgrade (4G/5G -> 2G/3G)
        if (lastGen >= GEN_4G && gen > GEN_NONE && gen <= GEN_3G) {
            gsmStreak++;
            bus.alert(gen == GEN_2G ? MonitorBus.SEV_ALERT : MonitorBus.SEV_WARN, "CELL_DOWNGRADE",
                    "Mobilfunk von " + genName(lastGen) + " auf " + gName + " heruntergestuft. Erzwungener Downgrade ist ein IMSI-Catcher-Zeichen.");
        } else if (gen >= GEN_4G) {
            gsmStreak = 0;
        }

        // Regel B: einzelne sehr starke Zelle ohne Nachbarn
        if (neighbors == 0 && dbm > -70 && gen > GEN_NONE) {
            bus.alert(MonitorBus.SEV_WARN, "NO_NEIGHBORS",
                    "Nur eine, sehr starke Funkzelle (" + dbm + " dBm) ohne Nachbarn. Fake-Zellen unterdrücken oft die Nachbarliste.");
        }

        // Regel C: Zellwechsel, obwohl der Standort stabil wirkt
        if (lastServingKey != null && !lastServingKey.equals(key) && wifiStable) {
            bus.alert(MonitorBus.SEV_WARN, "CELL_SWITCH",
                    "Funkzelle gewechselt (" + lastServingKey + " → " + key + "), obwohl der Standort gleich wirkt.");
        }

        // Regel D: neue, bisher nie gesehene Zelle mit sehr starkem Signal
        if (!"?".equals(key) && !knownCells.contains(key) && dbm > -65 && lastServingKey != null) {
            bus.alert(MonitorBus.SEV_WARN, "NEW_STRONG_CELL",
                    "Neue, bisher unbekannte Funkzelle " + key + " mit sehr starkem Signal (" + dbm + " dBm).");
        }
        if (!"?".equals(key)) knownCells.add(key);

        lastServingKey = key;
        if (gen > GEN_NONE) lastGen = gen;
        persist();
    }

    private static String genName(int g) {
        switch (g) {
            case GEN_2G: return "2G";
            case GEN_3G: return "3G";
            case GEN_4G: return "4G/LTE";
            case GEN_5G: return "5G/NR";
            default: return "—";
        }
    }

    public void resetBaseline() {
        knownSsidSec.clear();
        knownCells.clear();
        lastServingKey = null;
        lastGen = GEN_NONE;
        avgNewBssid = -1;
        persist();
    }
}
