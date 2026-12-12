package de.h4y.xraydroid;

import android.content.SharedPreferences;
import android.os.Build;
import android.telephony.CellIdentityGsm;
import android.telephony.CellIdentityLte;
import android.telephony.CellIdentityNr;
import android.telephony.CellIdentityWcdma;
import android.telephony.CellInfo;
import android.telephony.CellInfoGsm;
import android.telephony.CellInfoLte;
import android.telephony.CellInfoNr;
import android.telephony.CellInfoWcdma;
import android.telephony.TelephonyManager;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Mobilfunk-/LTE-Analyse (rein passiv): wertet die sichtbaren Funkzellen aus und
 * sucht nach Mustern, die bei einem IMSI-Catcher (falscher Funkmast) auftreten.
 * Standard-Android gibt keinen Baseband-Zugriff, also sind das Heuristiken –
 * Hinweise, kein Beweis. Angelehnt an die offenen Projekte AIMSICD und SnoopSnitch.
 */
public class CellAnalyzer {

    public static class Result {
        public final List<Finding> findings = new ArrayList<>();
        public final List<String> cells = new ArrayList<>();
        public String serving = "–";
        public int generation; // 2,3,4,5
    }

    public static Result analyze(TelephonyManager tm, SharedPreferences prefs) {
        Result r = new Result();
        List<CellInfo> list;
        try {
            list = tm.getAllCellInfo();
        } catch (SecurityException e) {
            r.findings.add(new Finding(Finding.Level.WARN, "Keine Telefon-/Standortfreigabe",
                    "Funkzellen brauchen die Berechtigungen Telefon-Status und Standort."));
            return r;
        }
        if (list == null) list = new ArrayList<>();

        Set<String> known = split(prefs.getString("cell_known", ""));
        Set<String> newKnown = new HashSet<>(known);
        int registered = 0;
        int minGen = 9;

        for (CellInfo ci : list) {
            Cell c = extract(ci);
            if (c == null) continue;
            String line = (ci.isRegistered() ? "➤ " : "  ") + c.gen + "  " + c.id + "  " + c.dbm + " dBm";
            r.cells.add(line);
            if (ci.isRegistered()) {
                registered++;
                r.serving = c.gen + "  " + c.id + "  " + c.dbm + " dBm";
                r.generation = c.num;
                newKnown.add(c.id);

                if (c.num <= 2) {
                    r.findings.add(new Finding(Finding.Level.ALERT, "2G-Verbindung",
                            "Das Telefon hängt an einem 2G-Netz (" + c.gen + "). IMSI-Catcher erzwingen oft 2G, weil es keine gegenseitige Prüfung hat. Wenn du 4G/5G erwartest: verdächtig."));
                }
                if (!known.isEmpty() && !known.contains(c.id)) {
                    r.findings.add(new Finding(Finding.Level.WARN, "Neue Zelle",
                            "Serving-Zelle " + c.id + " war hier noch nicht bekannt. Beim ersten Besuch normal, sonst beobachten."));
                }
                if (c.dbm > -50) {
                    r.findings.add(new Finding(Finding.Level.WARN, "Sehr starkes Signal",
                            c.dbm + " dBm ist ungewöhnlich stark – ein Catcher steht oft sehr nah und überstrahlt echte Masten."));
                }
            }
            minGen = Math.min(minGen, c.num);
        }

        if (registered == 0) {
            r.findings.add(new Finding(Finding.Level.INFO, "Keine Serving-Zelle",
                    "Keine registrierte Zelle sichtbar (SIM aktiv? Flugmodus aus?)."));
        } else {
            long neighbors = r.cells.size() - registered;
            if (neighbors == 0 && r.generation >= 4) {
                r.findings.add(new Finding(Finding.Level.WARN, "Keine Nachbarzellen",
                        "Nur die eigene Zelle sichtbar, keine Nachbarn. Kann Funkloch sein – oder ein Catcher, der Nachbarn unterdrückt."));
            }
            r.findings.add(0, new Finding(Finding.Level.INFO, "Netz: " + genName(r.generation),
                    registered + " Serving, " + (r.cells.size() - registered) + " Nachbarn sichtbar."));
        }

        prefs.edit().putString("cell_known", join(newKnown, 300)).apply();
        return r;
    }

    private static class Cell { String id; String gen; int num; int dbm; }

    private static Cell extract(CellInfo ci) {
        Cell c = new Cell();
        try {
            if (ci instanceof CellInfoLte) {
                CellInfoLte x = (CellInfoLte) ci;
                CellIdentityLte id = x.getCellIdentity();
                c.num = 4; c.gen = "LTE(4G)";
                c.id = "CID " + safe(id.getCi()) + " TAC " + safe(id.getTac()) + " PCI " + safe(id.getPci());
                c.dbm = x.getCellSignalStrength().getDbm();
            } else if (Build.VERSION.SDK_INT >= 29 && ci instanceof CellInfoNr) {
                CellInfoNr x = (CellInfoNr) ci;
                CellIdentityNr id = (CellIdentityNr) x.getCellIdentity();
                c.num = 5; c.gen = "NR(5G)";
                c.id = "NCI " + id.getNci() + " TAC " + id.getTac() + " PCI " + id.getPci();
                c.dbm = x.getCellSignalStrength().getDbm();
            } else if (ci instanceof CellInfoWcdma) {
                CellInfoWcdma x = (CellInfoWcdma) ci;
                CellIdentityWcdma id = x.getCellIdentity();
                c.num = 3; c.gen = "WCDMA(3G)";
                c.id = "CID " + safe(id.getCid()) + " LAC " + safe(id.getLac());
                c.dbm = x.getCellSignalStrength().getDbm();
            } else if (ci instanceof CellInfoGsm) {
                CellInfoGsm x = (CellInfoGsm) ci;
                CellIdentityGsm id = x.getCellIdentity();
                c.num = 2; c.gen = "GSM(2G)";
                c.id = "CID " + safe(id.getCid()) + " LAC " + safe(id.getLac());
                c.dbm = x.getCellSignalStrength().getDbm();
            } else {
                return null;
            }
        } catch (Throwable t) {
            return null;
        }
        return c;
    }

    private static String genName(int n) {
        switch (n) { case 5: return "5G (NR)"; case 4: return "4G (LTE)"; case 3: return "3G"; case 2: return "2G"; default: return "?"; }
    }

    private static String safe(int v) {
        return (v == Integer.MAX_VALUE || v == -1) ? "?" : String.valueOf(v);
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
        for (String x : s) { if (i++ >= max) break; b.append(x).append('\n'); }
        return b.toString();
    }
}
