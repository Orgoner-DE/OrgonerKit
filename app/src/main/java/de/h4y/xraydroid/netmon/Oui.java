package de.h4y.xraydroid.netmon;

/** Kleine OUI-Liste gängiger (v. a. deutscher) Hersteller + Zufalls-MAC-Erkennung. */
public final class Oui {
    private Oui() {}

    public static boolean random(String mac) {
        try { return (Integer.parseInt(mac.substring(0, 2), 16) & 0x02) != 0; } catch (Exception e) { return false; }
    }

    public static String vendor(String mac) {
        if (mac == null || mac.length() < 8) return "";
        if (random(mac)) return "zufällige MAC";
        String p = mac.substring(0, 8).toUpperCase();
        switch (p) {
            case "C0:25:06": case "38:10:D5": case "7C:FF:4D": case "E0:28:6D":
            case "5C:49:79": case "9C:C7:A6": case "3C:A6:2F": case "00:04:0E": return "AVM (FRITZ!Box)";
            case "50:C7:BF": case "98:DA:C4": case "14:CC:20": case "EC:08:6B":
            case "A4:2B:B0": case "60:32:B1": case "D8:0D:17": case "30:B5:C2": return "TP-Link";
            case "00:1A:2B": case "C8:0E:14": case "80:37:73": return "Sagemcom/Telekom";
            case "9C:80:DF": case "B0:39:56": case "A0:63:91": return "Netgear";
            case "14:D6:4D": case "C0:A0:BB": case "84:C9:B2": return "D-Link";
            case "48:3B:38": case "10:B1:F8": case "24:69:68": return "Huawei";
            case "64:09:80": case "50:8F:4C": case "F8:A4:5F": return "Xiaomi";
            case "DC:A6:32": case "B8:27:EB": case "E4:5F:01": return "Raspberry Pi";
            case "00:17:88": return "Philips Hue";
            case "FC:FB:FB": case "D0:03:4B": case "A8:51:AB": return "Apple";
            case "AC:63:BE": case "68:54:FD": return "Amazon";
            case "50:02:91": case "CC:50:E3": return "Espressif (IoT)";
            default: return "OUI " + p;
        }
    }
}
