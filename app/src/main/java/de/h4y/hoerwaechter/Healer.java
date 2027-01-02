package de.h4y.hoerwaechter;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.lang.reflect.Method;

/**
 * Eingriffe in den Bluetooth-Status – ohne Root:
 *  - Bluetooth neu starten (aus/an). Geht, weil die App targetSdk 32 nutzt; ab targetSdk 33 sperrt Android das.
 *  - Verbindung anstoßen: kurze GATT-Verbindung, damit Android die Hörgeräte-Verbindung neu aufbaut.
 *  - Kopplung entfernen / neu koppeln.
 * Verbindungen auf Profil-Ebene (ASHA/LE Audio) direkt schalten kann keine normale App (BLUETOOTH_PRIVILEGED).
 */
@android.annotation.SuppressLint("MissingPermission") // jede Stelle prüft die Berechtigung vorher oder fängt die Ausnahme ab
public final class Healer {
    private Healer() {}

    public interface Done { void result(boolean ok, String msg); }

    private static volatile boolean busy;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    public static boolean busy() { return busy; }

    private static BluetoothAdapter adapter(Context c) {
        BluetoothManager bm = (BluetoothManager) c.getApplicationContext().getSystemService(Context.BLUETOOTH_SERVICE);
        return bm != null ? bm.getAdapter() : null;
    }

    private static void post(Done d, boolean ok, String msg) {
        if (d != null) MAIN.post(() -> d.result(ok, msg));
    }

    private static boolean waitState(BluetoothAdapter ad, int want, long ms) {
        long end = System.currentTimeMillis() + ms;
        while (System.currentTimeMillis() < end) {
            try { if (ad.getState() == want) return true; } catch (Exception ignored) {}
            try { Thread.sleep(200); } catch (InterruptedException e) { return false; }
        }
        return false;
    }

    /** Bluetooth aus und wieder an. Läuft im Hintergrund-Thread. */
    @SuppressWarnings("deprecation")
    /** Während eines Anrufs oder Videochats nie eingreifen – sonst bricht das Gespräch ab. */
    public static boolean inCall(Context c) {
        try {
            android.media.AudioManager am = c.getSystemService(android.media.AudioManager.class);
            if (am == null) return false;
            int m = am.getMode();
            return m == android.media.AudioManager.MODE_IN_CALL || m == android.media.AudioManager.MODE_IN_COMMUNICATION || m == android.media.AudioManager.MODE_RINGTONE;
        } catch (Exception e) { return false; }
    }

    public static void restartBluetooth(Context ctx, String reason, Done done) {
        Context c = ctx.getApplicationContext();
        if (busy) { post(done, false, "Läuft bereits"); return; }
        BluetoothAdapter ad = adapter(c);
        if (ad == null) { post(done, false, "Kein Bluetooth"); return; }
        if (!BtState.get(c).hasConnectPerm()) { post(done, false, "Bluetooth-Berechtigung fehlt"); return; }
        if (inCall(c)) { post(done, false, "Läuft gerade ein Telefonat – Neustart erst danach."); return; }
        busy = true;
        new Thread(() -> {
            try {
                EventLog.add(c, EventLog.HEAL, "", "", "Bluetooth-Neustart: " + reason, 0);
                long t0 = System.currentTimeMillis();
                if (Sys.ready()) {
                    // System-Modus: Neustart mit Shell-Rechten, ohne HyperOS-Rückfrage
                    String out = Sys.execSync(Sys.restartCommand(), 30);
                    boolean okSys = out != null && waitState(ad, BluetoothAdapter.STATE_ON, 12_000);
                    if (okSys) {
                        long dur = System.currentTimeMillis() - t0;
                        EventLog.add(c, EventLog.HEAL, "", "", "Bluetooth neu gestartet (System-Modus)", dur);
                        BtState.get(c).connectProxies();
                        post(done, true, "Bluetooth mit Systemrechten neu gestartet. Die Hörgeräte verbinden sich jetzt neu.");
                        return;
                    }
                    EventLog.add(c, EventLog.HEAL, "", "", "System-Neustart ohne Erfolg – normaler Weg: " + (out == null ? "keine Antwort" : out.trim()), 0);
                    if (!ad.isEnabled()) { ad.enable(); waitState(ad, BluetoothAdapter.STATE_ON, 8000); }
                }
                if (ad.isEnabled()) {
                    boolean off = ad.disable();
                    if (!off) {
                        EventLog.add(c, EventLog.HEAL, "", "", "Neustart vom System abgelehnt (Ausschalten nicht erlaubt)", 0);
                        post(done, false, "Android/HyperOS hat das Ausschalten abgelehnt – bitte von Hand aus/an schalten.");
                        return;
                    }
                    if (!waitState(ad, BluetoothAdapter.STATE_OFF, 10_000)) {
                        EventLog.add(c, EventLog.HEAL, "", "", "Bluetooth ging nicht aus (Zeitüberschreitung)", 0);
                    }
                    Thread.sleep(1500);
                }
                boolean on = ad.enable();
                boolean ok = on && waitState(ad, BluetoothAdapter.STATE_ON, 12_000);
                long dur = System.currentTimeMillis() - t0;
                if (ok) {
                    EventLog.add(c, EventLog.HEAL, "", "", "Bluetooth neu gestartet – Hörgeräte verbinden sich jetzt neu", dur);
                    BtState.get(c).connectProxies();
                    post(done, true, "Bluetooth neu gestartet. Die Hörgeräte verbinden sich in den nächsten Sekunden neu.");
                } else {
                    EventLog.add(c, EventLog.HEAL, "", "", "Bluetooth ließ sich nicht wieder einschalten", dur);
                    post(done, false, "Bluetooth ließ sich nicht automatisch einschalten – bitte von Hand einschalten.");
                }
            } catch (SecurityException se) {
                EventLog.add(c, EventLog.HEAL, "", "", "Neustart nicht erlaubt: " + se.getMessage(), 0);
                post(done, false, "Nicht erlaubt: " + se.getMessage());
            } catch (Exception e) {
                post(done, false, "Fehler: " + e.getMessage());
            } finally {
                busy = false;
            }
        }, "bt-restart").start();
    }

    /** Kurze LE-Verbindung, die den Verbindungsaufbau zum Hörgerät neu anstößt. */
    public static void nudge(Context ctx, String addr, Done done) {
        Context c = ctx.getApplicationContext();
        BluetoothAdapter ad = adapter(c);
        if (ad == null || !ad.isEnabled()) { post(done, false, "Bluetooth ist aus"); return; }
        if (!BtState.get(c).hasConnectPerm()) { post(done, false, "Bluetooth-Berechtigung fehlt"); return; }
        final BluetoothDevice dev;
        try { dev = ad.getRemoteDevice(addr); } catch (Exception e) { post(done, false, "Ungültiges Gerät"); return; }
        String name = BtState.get(c).name(dev);
        EventLog.add(c, EventLog.HEAL, addr, name, "Verbindung anstoßen: " + name, 0);
        final boolean[] finished = {false};
        final BluetoothGatt[] g = new BluetoothGatt[1];
        BluetoothGattCallback cb = new BluetoothGattCallback() {
            @Override public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
                if (newState == BluetoothProfile.STATE_CONNECTED && !finished[0]) {
                    finished[0] = true;
                    EventLog.add(c, EventLog.HEAL, addr, name, name + " hat auf das Anstoßen geantwortet", 0);
                    MAIN.postDelayed(() -> {
                        try { gatt.disconnect(); gatt.close(); } catch (Exception ignored) {}
                    }, 3000);
                    post(done, true, name + " hat geantwortet – Android baut die Verbindung neu auf.");
                }
            }
        };
        try {
            g[0] = dev.connectGatt(c, false, cb, BluetoothDevice.TRANSPORT_LE);
        } catch (Exception e) {
            post(done, false, "Anstoßen fehlgeschlagen: " + e.getMessage());
            return;
        }
        MAIN.postDelayed(() -> {
            if (!finished[0]) {
                finished[0] = true;
                try { if (g[0] != null) { g[0].disconnect(); g[0].close(); } } catch (Exception ignored) {}
                EventLog.add(c, EventLog.HEAL, addr, name, name + " antwortet nicht (aus, im Ladegerät oder außer Reichweite?)", 0);
                post(done, false, name + " antwortet nicht. Gerät aus- und wieder einschalten und erneut versuchen.");
            }
        }, 15_000);
    }

    /** Stilles Anstoßen für die Autoverbindung: kurze LE-Verbindung, nach 8 s wieder frei. */
    public static void nudgeQuiet(Context ctx, String addr) {
        Context c = ctx.getApplicationContext();
        BluetoothAdapter ad = adapter(c);
        if (ad == null || !ad.isEnabled() || !BtState.get(c).hasConnectPerm()) return;
        try {
            BluetoothDevice dev = ad.getRemoteDevice(addr);
            final BluetoothGatt g = dev.connectGatt(c, false, new BluetoothGattCallback() {}, BluetoothDevice.TRANSPORT_LE);
            if (g != null) MAIN.postDelayed(() -> { try { g.disconnect(); g.close(); } catch (Exception ignored) {} }, 8000);
        } catch (Exception ignored) {}
    }

    /** Kopplung entfernen (versteckte, aber für Apps mit BLUETOOTH_CONNECT freigegebene Methode). */
    public static boolean removeBond(Context ctx, String addr) {
        Context c = ctx.getApplicationContext();
        BluetoothAdapter ad = adapter(c);
        if (ad == null) return false;
        try {
            BluetoothDevice d = ad.getRemoteDevice(addr);
            String name = BtState.get(c).name(d);
            Method m = BluetoothDevice.class.getMethod("removeBond");
            Object r = m.invoke(d);
            boolean ok = r instanceof Boolean && (Boolean) r;
            EventLog.add(c, EventLog.HEAL, addr, name, ok ? "Kopplung entfernt: " + name : "Kopplung entfernen abgelehnt: " + name, 0);
            return ok;
        } catch (Throwable t) {
            EventLog.add(c, EventLog.HEAL, addr, "", "Kopplung entfernen nicht möglich: " + t.getClass().getSimpleName(), 0);
            return false;
        }
    }

    /** Neu koppeln – das Hörgerät muss im Kopplungsmodus sein (nach Neustart ca. 3 Minuten). */
    public static boolean createBond(Context ctx, String addr) {
        Context c = ctx.getApplicationContext();
        BluetoothAdapter ad = adapter(c);
        if (ad == null) return false;
        try {
            BluetoothDevice d = ad.getRemoteDevice(addr);
            String name = BtState.get(c).name(d);
            boolean ok = d.createBond();
            EventLog.add(c, EventLog.HEAL, addr, name, ok ? "Kopplung gestartet: " + name + " – Anfrage bestätigen" : "Kopplung konnte nicht starten: " + name, 0);
            return ok;
        } catch (Exception e) {
            EventLog.add(c, EventLog.HEAL, addr, "", "Koppeln nicht möglich: " + e.getMessage(), 0);
            return false;
        }
    }
}
