package de.h4y.hoerwaechter;

import android.Manifest;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanFilter;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.Context;
import android.content.pm.PackageManager;
import android.os.Build;

import java.util.Collections;

/**
 * Signalstärke (dBm) des gewählten Geräts – misst NUR, solange der Monitor sichtbar ist.
 * Der Filter auf die Geräteadresse läuft im Bluetooth-Chip (Hardware-Filter), die App wird nur bei Treffern geweckt.
 * Kein Dauer-Scan im Hintergrund.
 */
@android.annotation.SuppressLint("MissingPermission") // jede Stelle prüft die Berechtigung vorher oder fängt die Ausnahme ab
public final class SignalMeter {
    private SignalMeter() {}

    public static volatile int lastRssi = Integer.MIN_VALUE;
    public static volatile long lastAt;
    public static volatile String lastAddr;
    private static BluetoothLeScanner scanner;
    private static ScanCallback cb;
    private static String scanAddr;

    public static boolean supported(Context c) {
        if (Build.VERSION.SDK_INT < 31) return false; // davor verlangt Android dafür den Standort
        return c.checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) == PackageManager.PERMISSION_GRANTED;
    }

    /** Gültiger Wert der letzten 60 s oder MIN_VALUE. */
    public static int recent(String addr) {
        return addr != null && addr.equals(lastAddr) && System.currentTimeMillis() - lastAt < 60_000 ? lastRssi : Integer.MIN_VALUE;
    }

    public static synchronized void start(Context ctx, String addr) {
        // Android sperrt Apps, die öfter als 5× in 30 s eine Suche starten – läuft sie schon für dieses Gerät, nichts tun
        if (cb != null && addr != null && addr.equals(scanAddr)) return;
        stop();
        if (addr == null || !supported(ctx)) return;
        try {
            BluetoothManager bm = ctx.getApplicationContext().getSystemService(BluetoothManager.class);
            BluetoothAdapter ad = bm == null ? null : bm.getAdapter();
            if (ad == null || !ad.isEnabled()) return;
            scanner = ad.getBluetoothLeScanner();
            if (scanner == null) return;
            cb = new ScanCallback() {
                @Override public void onScanResult(int type, ScanResult r) {
                    if (r.getDevice() == null) return;
                    lastAddr = r.getDevice().getAddress();
                    lastRssi = r.getRssi();
                    lastAt = System.currentTimeMillis();
                }
            };
            ScanFilter f = new ScanFilter.Builder().setDeviceAddress(addr).build();
            ScanSettings s = new ScanSettings.Builder()
                    .setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY)   // nur solange der Nutzer hinschaut
                    .setCallbackType(ScanSettings.CALLBACK_TYPE_ALL_MATCHES)
                    .setReportDelay(0).build();
            scanner.startScan(Collections.singletonList(f), s, cb);
            scanAddr = addr;
        } catch (Exception e) { scanner = null; cb = null; }
    }

    public static synchronized void stop() {
        try { if (scanner != null && cb != null) scanner.stopScan(cb); } catch (Exception ignored) {}
        scanner = null;
        cb = null;
        scanAddr = null;
    }

    public static String quality(int rssi) {
        if (rssi == Integer.MIN_VALUE) return "nicht messbar";
        if (rssi >= -60) return "sehr gut";
        if (rssi >= -70) return "gut";
        if (rssi >= -80) return "mittel";
        return "schwach";
    }

    public static int bars(int rssi) {
        if (rssi == Integer.MIN_VALUE) return 0;
        if (rssi >= -55) return 5;
        if (rssi >= -65) return 4;
        if (rssi >= -75) return 3;
        if (rssi >= -85) return 2;
        return 1;
    }
}
