package de.h4y.hoerwaechter;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Handler;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Reichweiten-Wächter: Für jedes getrennte Hörgerät liegt ein wartender Verbindungsauftrag
 * (GATT mit autoConnect) beim Bluetooth-Chip. Der Chip lauscht stromsparend und verbindet sofort,
 * sobald das Hörgerät wieder in Reichweite ist – Android baut danach das Hörgeräte-Profil auf.
 * Das Handy bleibt dabei unsichtbar (nicht auffindbar); es wird nur das bereits gekoppelte Gerät angenommen.
 */
@android.annotation.SuppressLint("MissingPermission") // jede Stelle prüft die Berechtigung vorher oder fängt die Ausnahme ab
public final class RangeGuard {

    public interface Listener { void inRange(String addr, String name); }

    private final Context c;
    private final Handler h;
    private final Listener listener;
    private final Map<String, BluetoothGatt> armed = new HashMap<>();
    private final Set<String> seen = new HashSet<>();

    public RangeGuard(Context c, Handler h, Listener l) {
        this.c = c.getApplicationContext();
        this.h = h;
        this.listener = l;
    }

    public synchronized boolean isArmed(String addr) { return armed.containsKey(addr); }
    public synchronized boolean seen(String addr) { return seen.contains(addr); }
    public synchronized int armedCount() { return armed.size(); }

    public synchronized void arm(String addr, String name) {
        if (armed.containsKey(addr)) return;
        BtState bt = BtState.get(c);
        if (!bt.btOn() || !bt.hasConnectPerm()) return;
        BluetoothManager bm = (BluetoothManager) c.getSystemService(Context.BLUETOOTH_SERVICE);
        BluetoothAdapter ad = bm != null ? bm.getAdapter() : null;
        if (ad == null) return;
        try {
            BluetoothDevice d = ad.getRemoteDevice(addr);
            seen.remove(addr);
            BluetoothGatt g = d.connectGatt(c, true, new Cb(addr, name), BluetoothDevice.TRANSPORT_LE);
            if (g != null) {
                armed.put(addr, g);
                EventLog.add(c, EventLog.RAW, addr, name, "Reichweiten-Wächter wartet auf " + name, 0);
            }
        } catch (Exception e) {
            EventLog.add(c, EventLog.RAW, addr, name, "Reichweiten-Wächter nicht möglich: " + e.getClass().getSimpleName(), 0);
        }
    }

    public synchronized void disarm(String addr) {
        BluetoothGatt g = armed.remove(addr);
        seen.remove(addr);
        if (g != null) {
            try { g.disconnect(); } catch (Exception ignored) {}
            try { g.close(); } catch (Exception ignored) {}
        }
    }

    public synchronized void disarmAll() {
        for (String a : new HashSet<>(armed.keySet())) disarm(a);
    }

    /** Nach Bluetooth-Neustart sind alte Aufträge ungültig. */
    public synchronized void forgetAll() {
        for (BluetoothGatt g : armed.values()) { try { g.close(); } catch (Exception ignored) {} }
        armed.clear();
        seen.clear();
    }

    private class Cb extends BluetoothGattCallback {
        final String addr, name;
        Cb(String addr, String name) { this.addr = addr; this.name = name; }

        @Override public void onConnectionStateChange(BluetoothGatt gatt, int status, int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                synchronized (RangeGuard.this) { seen.add(addr); }
                h.post(() -> {
                    EventLog.add(c, EventLog.HEAL, addr, name, name + " wieder in Reichweite – Verbindung wird aufgebaut", 0);
                    if (listener != null) listener.inRange(addr, name);
                });
                // Hörgeräte mit Streaming-Profil: Hilfsverbindung nach kurzer Zeit freigeben, das Profil übernimmt.
                // Geräte ohne Profil (z. B. KINDwings): Verbindung offen lassen – hält die Funkverbindung für die Hörgeräte-App.
                if (Prefs.profileDev(c, addr)) h.postDelayed(() -> disarm(addr), 10_000);
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED && status != BluetoothGatt.GATT_SUCCESS) {
                // Auftrag vom System beendet (z. B. Fehler 133) – beim nächsten Durchlauf neu anlegen
                h.post(() -> {
                    synchronized (RangeGuard.this) {
                        BluetoothGatt g = armed.get(addr);
                        if (g == gatt) { armed.remove(addr); try { gatt.close(); } catch (Exception ignored) {} }
                    }
                });
            }
        }
    }
}
