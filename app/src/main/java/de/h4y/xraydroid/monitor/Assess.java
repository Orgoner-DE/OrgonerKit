package de.h4y.xraydroid.monitor;

import android.net.wifi.ScanResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Rein passive Angreifbarkeits-Bewertung eines sichtbaren WLANs.
 * Erklärt in Klartext, WARUM ein Netz schwach ist, und was der Besitzer ändern sollte.
 * Es wird nichts angegriffen, nichts verbunden, nichts durchprobiert – nur das bewertet,
 * was der WLAN-Scan ohnehin zeigt (SSID, BSSID, capabilities, Frequenz, Pegel).
 */
public class Assess {
    public String ssid, bssid, vendor, security, band, model;
    public int channel, level, score;
    public double distanceM;
    public String rating;              // GRÜN / GELB / ROT
    public final List<String> reasons = new ArrayList<>();  // warum angreifbar
    public final List<String> fixes = new ArrayList<>();    // Gegenmaßnahmen

    public static Assess of(ScanResult r, boolean evilTwin, boolean secChanged) {
        Assess a = new Assess();
        a.ssid = r.SSID == null || r.SSID.isEmpty() ? "(versteckt)" : r.SSID;
        a.bssid = r.BSSID == null ? "" : r.BSSID.toUpperCase();
        a.security = security(r.capabilities);
        a.level = r.level;
        int[] cb = channelBand(r.frequency);
        a.channel = cb[0];
        a.band = cb[1] == 24 ? "2,4 GHz" : cb[1] == 6 ? "6 GHz" : cb[1] == 5 ? "5 GHz" : "?";
        a.distanceM = distance(r.frequency, r.level);
        a.vendor = vendor(a.bssid);
        a.model = model(a.ssid);
        String cap = r.capabilities == null ? "" : r.capabilities.toUpperCase();

        int s = 0;
        if (evilTwin) { s += 80; a.reasons.add("Evil-Twin: gleiche SSID offen UND verschlüsselt sichtbar – wer sich mit der offenen Variante verbindet, wird mitgelesen."); a.fixes.add("Nicht verbinden; am echten Router prüfen, ob ein Gastnetz/Klon läuft."); }
        if (secChanged) { s += 60; a.reasons.add("Die Verschlüsselung dieses bekannten Netzes hat sich geändert – möglicher Fake-AP."); a.fixes.add("Router-Einstellungen prüfen, ob die Änderung von dir kam."); }

        switch (a.security) {
            case "OFFEN":
                s += 60; a.reasons.add("Offen, keine Verschlüsselung – der gesamte Funkverkehr ist für jeden in Reichweite mitlesbar.");
                a.fixes.add("WPA2/WPA3 mit starkem Passwort aktivieren."); break;
            case "WEP":
                s += 70; a.reasons.add("WEP ist seit Jahren gebrochen – in Sekunden bis Minuten mitlesbar.");
                a.fixes.add("Sofort auf WPA2 oder besser WPA3 umstellen."); break;
            case "WPA":
                s += 35; a.reasons.add("Nur WPA(1)/TKIP – veraltet und schwächer als WPA2.");
                a.fixes.add("Auf WPA2-AES oder WPA3 umstellen."); break;
            case "WPA2":
                s += 8; break;
            case "WPA3": case "OWE":
                s += 0; break;
            default:
                s += 10;
        }
        if (cap.contains("WPS")) {
            s += 40; a.reasons.add("WPS aktiv: die 8-stellige Router-PIN lässt sich zerlegen und durchprobieren (Pixie-Dust) – oft in Minuten, selbst bei starkem WLAN-Passwort.");
            a.fixes.add("WPS im Router abschalten.");
        }
        if (a.security.equals("WPA2") && cap.contains("TKIP")) {
            s += 10; a.reasons.add("WPA2 mit TKIP statt reinem AES/CCMP – schwächer.");
            a.fixes.add("Im Router auf \"WPA2 AES\" oder WPA3 stellen.");
        }
        if (a.model != null) {
            s += 12; a.reasons.add("Der WLAN-Name verrät das Router-Modell (" + a.model + ") – deutet auf Werkseinstellung hin. Angreifer kennen dann Standard-Admin-Login und bekannte Lücken.");
            a.fixes.add("WLAN-Namen (SSID) ändern und sicherstellen, dass das Werks-/Admin-Passwort geändert wurde.");
        }
        if (looksBait(a.ssid) && a.security.equals("OFFEN") && a.level > -55) {
            s += 15; a.reasons.add("Offener, sehr starker \"Gratis\"-Köder – typisch für Fallen mit Anmeldeseite.");
            a.fixes.add("Keine Daten/Passwörter über solche Netze eingeben.");
        }
        if (a.reasons.isEmpty()) { a.reasons.add("Keine offensichtliche Schwäche sichtbar (" + a.security + ")."); }

        a.score = Math.min(100, s);
        a.rating = a.score >= 50 ? "ROT" : a.score >= 20 ? "GELB" : "GRÜN";
        return a;
    }

    public static String security(String cap) {
        if (cap == null) return "OFFEN";
        String c = cap.toUpperCase();
        if (c.contains("WPA3") || c.contains("SAE")) return "WPA3";
        if (c.contains("RSN") || c.contains("WPA2")) return "WPA2";
        if (c.contains("WPA")) return "WPA";
        if (c.contains("WEP")) return "WEP";
        if (c.contains("OWE")) return "OWE";
        return "OFFEN";
    }

    // Frequenz -> [Kanal, Bandkennung 24/5/6]
    static int[] channelBand(int f) {
        if (f <= 0) return new int[]{0, 0};
        if (f == 2484) return new int[]{14, 24};
        if (f >= 2412 && f <= 2472) return new int[]{(f - 2407) / 5, 24};
        if (f >= 5150 && f <= 5895) return new int[]{(f - 5000) / 5, 5};
        if (f >= 5955 && f <= 7115) return new int[]{(f - 5950) / 5, 6};
        if (f >= 4900 && f < 5150) return new int[]{(f - 5000) / 5, 5};
        return new int[]{0, f >= 5925 ? 6 : f >= 4900 ? 5 : 24};
    }

    // grobe Entfernung aus RSSI (Freiraum-Dämpfung), nur Richtwert
    static double distance(int freqMHz, int dbm) {
        if (freqMHz <= 0 || dbm == 0) return -1;
        double exp = (27.55 - (20 * Math.log10(freqMHz)) + Math.abs(dbm)) / 20.0;
        double d = Math.pow(10.0, exp);
        if (d < 0 || d > 2000) return -1;
        return d;
    }

    // Lokal verwaltete (zufällige) MAC erkennen: Bit 0x02 im ersten Oktett
    static boolean randomMac(String bssid) {
        try {
            int first = Integer.parseInt(bssid.substring(0, 2), 16);
            return (first & 0x02) != 0;
        } catch (Exception e) { return false; }
    }

    // kleine, gepflegte OUI-Liste gängiger (v. a. deutscher) Hersteller + SSID-Heuristik
    static String vendor(String bssid) {
        if (bssid == null || bssid.length() < 8) return "?";
        if (randomMac(bssid)) return "zufällige MAC";
        String p = bssid.substring(0, 8);
        switch (p) {
            case "C0:25:06": case "38:10:D5": case "7C:FF:4D": case "E0:28:6D":
            case "5C:49:79": case "9C:C7:A6": case "3C:A6:2F": return "AVM (FRITZ!Box)";
            case "50:C7:BF": case "98:DA:C4": case "14:CC:20": case "EC:08:6B":
            case "A4:2B:B0": case "60:32:B1": return "TP-Link";
            case "00:1A:2B": case "C8:0E:14": case "80:37:73": return "Sagemcom/Telekom";
            case "9C:80:DF": case "B0:39:56": case "A0:63:91": return "Netgear";
            case "14:D6:4D": case "C0:A0:BB": case "84:C9:B2": return "D-Link";
            case "48:3B:38": case "10:B1:F8": case "24:69:68": return "Huawei";
            case "64:09:80": case "50:8F:4C": case "F8:A4:5F": return "Xiaomi";
            case "D8:0D:17": case "30:B5:C2": return "TP-Link";
            case "00:04:0E": return "AVM";
            default: return "OUI " + p;
        }
    }

    static String model(String ssid) {
        if (ssid == null) return null;
        String s = ssid.toLowerCase();
        if (s.contains("fritz")) return "AVM FRITZ!Box (Standard-SSID)";
        if (s.startsWith("easybox")) return "Vodafone EasyBox (Standard-SSID)";
        if (s.contains("telekom") || s.startsWith("speedport")) return "Telekom Speedport (Standard-SSID)";
        if (s.startsWith("o2-") || s.contains("o2-wlan")) return "o2 HomeBox (Standard-SSID)";
        if (s.startsWith("vodafone")) return "Vodafone (Standard-SSID)";
        if (s.startsWith("magenta")) return "Telekom Magenta (Standard-SSID)";
        if (s.startsWith("tp-link_") || s.startsWith("tplink")) return "TP-Link (Standard-SSID)";
        if (s.startsWith("netgear")) return "Netgear (Standard-SSID)";
        if (s.startsWith("dlink") || s.startsWith("d-link")) return "D-Link (Standard-SSID)";
        return null;
    }

    static boolean looksBait(String ssid) {
        if (ssid == null) return false;
        String s = ssid.toLowerCase();
        String[] k = {"free", "gratis", "wifi", "wlan", "hotspot", "guest", "gast", "public", "openwifi"};
        for (String x : k) if (s.contains(x)) return true;
        return false;
    }
}
