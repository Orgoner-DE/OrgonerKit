package de.h4y.hoerwaechter;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Liest den Verbindungsstatus der Hörgeräte – ausschließlich mit öffentlichen Android-APIs:
 * ASHA (BluetoothProfile.HEARING_AID), LE Audio (BluetoothProfile.LE_AUDIO, ab Android 13)
 * und die Bluetooth-Grundverbindung (ACL). Ohne Root kann keine App Verbindungen erzwingen.
 */
@android.annotation.SuppressLint("MissingPermission") // jede Stelle prüft die Berechtigung vorher oder fängt die Ausnahme ab
public final class BtState {
    private static BtState inst;

    private final Context app;
    private final BluetoothAdapter ad;
    private volatile BluetoothProfile asha;
    private volatile BluetoothProfile le;
    private volatile boolean ashaAnswered, leAnswered;
    private final Map<String, Boolean> aclMap = new ConcurrentHashMap<>();
    private Method isConnectedM;
    private boolean reflTried;

    public static synchronized BtState get(Context c) {
        if (inst == null) inst = new BtState(c.getApplicationContext());
        return inst;
    }

    private BtState(Context c) {
        app = c;
        BluetoothManager bm = (BluetoothManager) app.getSystemService(Context.BLUETOOTH_SERVICE);
        ad = bm != null ? bm.getAdapter() : null;
        connectProxies();
    }

    private final BluetoothProfile.ServiceListener listener = new BluetoothProfile.ServiceListener() {
        @Override public void onServiceConnected(int profile, BluetoothProfile proxy) {
            if (profile == BluetoothProfile.HEARING_AID) { asha = proxy; ashaAnswered = true; }
            else if (profile == 22 /* LE_AUDIO */) { le = proxy; leAnswered = true; }
        }
        @Override public void onServiceDisconnected(int profile) {
            if (profile == BluetoothProfile.HEARING_AID) asha = null;
            else if (profile == 22) le = null;
        }
    };

    public boolean hasAdapter() { return ad != null; }

    public boolean hasConnectPerm() {
        if (Build.VERSION.SDK_INT < 31) return true;
        return app.checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    /** Holt die Profil-Proxys (asynchron). Mehrfach aufrufbar. */
    public void connectProxies() {
        if (ad == null || !hasConnectPerm()) return;
        try {
            if (asha == null) ad.getProfileProxy(app, listener, BluetoothProfile.HEARING_AID);
        } catch (Exception ignored) {}
        try {
            if (le == null && Build.VERSION.SDK_INT >= 33) ad.getProfileProxy(app, listener, 22);
        } catch (Exception ignored) {}
    }

    public boolean btOn() {
        try { return ad != null && ad.isEnabled(); } catch (Exception e) { return false; }
    }

    /** null = noch unbekannt */
    public Boolean ashaAvailable() { return ashaAnswered ? Boolean.valueOf(asha != null) : null; }

    public String leAudioSupport() {
        if (Build.VERSION.SDK_INT < 33 || ad == null) return "nein (erst ab Android 13)";
        try {
            int r = ad.isLeAudioSupported();
            if (r == 10) return "ja";            // BluetoothStatusCodes.FEATURE_SUPPORTED
            if (r == 11) return "nein";          // FEATURE_NOT_SUPPORTED
            return "unbekannt (Code " + r + ")";
        } catch (Exception e) { return "unbekannt"; }
    }

    public void setAcl(String addr, boolean connected) { aclMap.put(addr, connected); }

    public Set<BluetoothDevice> bonded() {
        try {
            if (ad != null && hasConnectPerm()) {
                Set<BluetoothDevice> s = ad.getBondedDevices();
                if (s != null) return s;
            }
        } catch (Exception ignored) {}
        return Collections.emptySet();
    }

    public String name(BluetoothDevice d) {
        String n = null;
        try {
            if (Build.VERSION.SDK_INT >= 30) n = d.getAlias();
            if (n == null || n.isEmpty()) n = d.getName();
        } catch (Exception ignored) {}
        if (n == null || n.isEmpty()) n = Prefs.lastName(app, d.getAddress());
        if (n == null || n.isEmpty()) n = d.getAddress();
        else Prefs.setLastName(app, d.getAddress(), n);
        return n;
    }

    /** Passt der Name zu einem Hörgerät? Nur als Vorschlag beim Hinzufügen. */
    public static boolean looksLikeHearingAid(String name) {
        if (name == null) return false;
        String n = name.toLowerCase(Locale.ROOT);
        String[] keys = {"kind", "hear", "hör", "hoer", "oticon", "starkey", "audifon", "phonak", "signia",
                "resound", "widex", "unitron", "bernafon", "sonic", "philips", "rexton", "sky ", "hörgerät"};
        for (String k : keys) if (n.contains(k)) return true;
        return false;
    }

    private Boolean reflectConnected(BluetoothDevice d) {
        try {
            if (!reflTried) {
                reflTried = true;
                isConnectedM = BluetoothDevice.class.getMethod("isConnected");
            }
            if (isConnectedM == null) return null;
            Object r = isConnectedM.invoke(d);
            return (r instanceof Boolean) ? (Boolean) r : null;
        } catch (Throwable t) { return null; }
    }

    private static int stateOf(BluetoothProfile p, BluetoothDevice d) {
        if (p == null) return -1;
        try { return p.getConnectionState(d); } catch (Exception e) { return -1; }
    }

    public static class Dev {
        public String addr, name, side;
        public boolean acl, asha, le, profileDev;
        /** Hörgeräte mit Streaming-Profil gelten nur mit Profil als verbunden (eine reine Hilfsverbindung zählt nicht). */
        public boolean connected() { return profileDev ? (asha || le) : (acl || asha || le); }
    }

    /** Erkennt Hörgeräte, die gerade über ASHA/LE Audio verbunden sind, und nimmt sie in die Überwachung auf. */
    public void autoDetect() {
        if (!hasConnectPerm()) return;
        for (BluetoothProfile p : new BluetoothProfile[]{asha, le}) {
            if (p == null) continue;
            try {
                for (BluetoothDevice d : p.getConnectedDevices()) {
                    if (Prefs.addWatched(app, d.getAddress(), true)) {
                        EventLog.info(app, "Hörgerät automatisch erkannt: " + name(d));
                    }
                }
            } catch (Exception ignored) {}
        }
    }

    /** Aktueller Zustand aller überwachten Geräte. */
    public List<Dev> snapshot() {
        List<Dev> out = new ArrayList<>();
        if (ad == null) return out;
        autoDetect();
        for (String addr : Prefs.watched(app)) {
            Dev v = new Dev();
            v.addr = addr;
            v.side = Prefs.side(app, addr);
            try {
                BluetoothDevice d = ad.getRemoteDevice(addr);
                v.name = name(d);
                Prefs.setDevTypeGuess(app, addr, DevType.guess(d, v.name));
                if (hasConnectPerm()) {
                    Boolean r = reflectConnected(d);
                    v.acl = r != null ? r : Boolean.TRUE.equals(aclMap.get(addr));
                    v.asha = stateOf(asha, d) == BluetoothProfile.STATE_CONNECTED;
                    v.le = stateOf(le, d) == BluetoothProfile.STATE_CONNECTED;
                    if (v.asha || v.le) Prefs.setProfileDev(app, addr);
                }
                v.profileDev = Prefs.profileDev(app, addr);
            } catch (Exception e) {
                v.name = addr;
            }
            if (v.side.isEmpty()) {
                String g = guessSide(v.name);
                if (!g.isEmpty()) { v.side = g; Prefs.setSide(app, addr, g); }
            }
            out.add(v);
        }
        Collections.sort(out, (a, b) -> sideRank(a.side) - sideRank(b.side));
        return out;
    }

    private static int sideRank(String s) { return "L".equals(s) ? 0 : "R".equals(s) ? 1 : 2; }

    static String guessSide(String name) {
        if (name == null) return "";
        String n = " " + name.toLowerCase(Locale.ROOT).replace('-', ' ').replace('_', ' ').replace('(', ' ').replace(')', ' ') + " ";
        if (n.contains(" l ") || n.contains("left") || n.contains("links")) return "L";
        if (n.contains(" r ") || n.contains("right") || n.contains("rechts")) return "R";
        return "";
    }

    public static String sideName(String s) {
        return "L".equals(s) ? "Links" : "R".equals(s) ? "Rechts" : "Seite ?";
    }
}
