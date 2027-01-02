package de.h4y.blauzahn;

import android.annotation.SuppressLint;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothClass;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.bluetooth.le.BluetoothLeScanner;
import android.bluetooth.le.ScanCallback;
import android.bluetooth.le.ScanResult;
import android.bluetooth.le.ScanSettings;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Message;
import android.os.SystemClock;
import android.util.Log;
import java.util.ArrayDeque;
import java.util.LinkedHashMap;
import java.util.List;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** Sucht per Bluetooth LE und klassisch. Meldet gesammelt alle 250 ms, je Geraet nur den neuesten Stand. */
@SuppressLint("MissingPermission") // MainActivity prueft die Rechte vor jedem Start
final class Radio {
    interface Out { void send(JSONObject o); void pairDone(String addr, boolean ok); void adapterChanged(); }

    private static final char[] HEX = "0123456789abcdef".toCharArray();
    private final Context cx; private final Out out; private final BluetoothAdapter ad;
    private final HandlerThread th = new HandlerThread("funk"); private final Handler h;
    private final LinkedHashMap<String, JSONObject> batch = new LinkedHashMap<>();
    private final ArrayDeque<Long> starts = new ArrayDeque<>(); // Android sperrt ab 5 LE-Starts in 30 s
    private boolean on, le, br, leRuns; private String pairing;

    Radio(Context c, Out o) {
        cx = c.getApplicationContext(); out = o; BluetoothManager m = cx.getSystemService(BluetoothManager.class); ad = m == null ? null : m.getAdapter(); th.start(); h = new Handler(th.getLooper()) { @Override public void dispatchMessage(Message m) { try { super.dispatchMessage(m); } catch (RuntimeException e) { Log.w("Blauzahn", "Funk", e); trouble(); } } };
        IntentFilter f = new IntentFilter(BluetoothDevice.ACTION_FOUND); f.addAction(BluetoothDevice.ACTION_NAME_CHANGED); f.addAction(BluetoothAdapter.ACTION_DISCOVERY_FINISHED); f.addAction(BluetoothAdapter.ACTION_STATE_CHANGED); f.addAction(BluetoothDevice.ACTION_BOND_STATE_CHANGED);
        if (Build.VERSION.SDK_INT >= 33) cx.registerReceiver(rx, f, null, h, Context.RECEIVER_EXPORTED); else cx.registerReceiver(rx, f, null, h); // nur geschuetzte System-Meldungen
    }
    boolean has() { return ad != null; }
    boolean enabled() { return ad != null && ad.isEnabled(); }

    void start(boolean wantLe, boolean wantBr) { h.post(() -> { halt(); on = true; le = wantLe; br = wantBr; bonded(); if (le) startLe(); if (br) discover.run(); h.post(flush); state(null); }); }
    void stop() { h.post(() -> { boolean was = on; halt(); if (was) state(null); }); }
    void destroy() { try { cx.unregisterReceiver(rx); } catch (IllegalArgumentException ignored) { } h.post(() -> { halt(); th.quitSafely(); }); }

    private void halt() {
        on = false; h.removeCallbacks(discover); h.removeCallbacks(flush); h.removeCallbacks(startLe); h.removeCallbacks(renew);
        try { BluetoothLeScanner s = ad == null ? null : ad.getBluetoothLeScanner(); if (s != null && leRuns) s.stopScan(cb); } catch (RuntimeException ignored) { }
        leRuns = false; try { if (ad != null && ad.isDiscovering()) ad.cancelDiscovery(); } catch (RuntimeException ignored) { } batch.clear();
    }
    /** Bluetooth-Dienst gestoert: sauber anhalten und dem Nutzer sagen, was hilft */
    private void trouble() { boolean was = on; halt(); if (was) state("Bluetooth hat die Suche unterbrochen. Tippe noch einmal auf „Scan starten“."); }
    private void state(String err) { try { JSONObject o = new JSONObject().put("ev", "state").put("on", on); if (err != null) o.put("err", err); out.send(o); } catch (JSONException ignored) { } }

    private final Runnable startLe = this::startLe;
    private final Runnable renew = this::renewLe;
    private void renewLe() { if (!on || !le) return; try { ad.getBluetoothLeScanner().stopScan(cb); } catch (RuntimeException ignored) { } leRuns = false; startLe(); }
    private void startLe() {
        if (!on) return; long t = SystemClock.elapsedRealtime(); while (!starts.isEmpty() && t - starts.peekFirst() > 31000) starts.pollFirst();
        if (starts.size() >= 4) { h.postDelayed(startLe, 31500 - (t - starts.peekFirst())); return; }
        BluetoothLeScanner s = ad.getBluetoothLeScanner(); if (s == null) { on = false; state("Bluetooth ist aus."); return; }
        ScanSettings.Builder b = new ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_LATENCY).setReportDelay(0);
        if (ad.isLeExtendedAdvertisingSupported()) b.setLegacy(false).setPhy(ScanSettings.PHY_LE_ALL_SUPPORTED);
        try { s.startScan(null, b.build(), cb); leRuns = true; starts.addLast(t); h.postDelayed(renew, 20 * 60000L); } // Android drosselt Dauersuchen nach 30 min
        catch (SecurityException e) { on = false; state("Zum Suchen fehlt die Berechtigung für Geräte in der Nähe."); }
    }
    private final Runnable discover = new Runnable() { public void run() { h.removeCallbacks(this); if (!on || !br) return; try { if (!ad.isDiscovering() && !ad.startDiscovery()) h.postDelayed(this, 5000); } catch (SecurityException e) { state("Zum Suchen fehlt die Berechtigung für Geräte in der Nähe."); } } };

    private final ScanCallback cb = new ScanCallback() {
        @Override public void onScanResult(int type, ScanResult r) { h.post(() -> le(r)); }
        @Override public void onBatchScanResults(List<ScanResult> l) { h.post(() -> { for (ScanResult r : l) le(r); }); }
        @Override public void onScanFailed(int c) { h.post(() -> { if (!on || c == SCAN_FAILED_ALREADY_STARTED) return; leRuns = false; if (c == 6) { h.postDelayed(startLe, 31000); return; } state("Die LE-Suche startete nicht (Fehler " + c + "). Bluetooth kurz aus- und wieder einschalten hilft meist."); }); }
    };
    private void le(ScanResult r) {
        if (!on) return; BluetoothDevice d = r.getDevice();
        try {
            JSONObject o = new JSONObject().put("k", "le").put("a", d.getAddress()).put("r", r.getRssi()).put("cn", r.isConnectable());
            if (r.getScanRecord() != null) o.put("p", hex(r.getScanRecord().getBytes()));
            if (Build.VERSION.SDK_INT >= 35) { int t = d.getAddressType(); if (t == BluetoothDevice.ADDRESS_TYPE_PUBLIC) o.put("at", 0); else if (t == BluetoothDevice.ADDRESS_TYPE_RANDOM) o.put("at", 1); }
            batch.put("l" + d.getAddress(), o);
        } catch (JSONException | SecurityException ignored) { }
    }
    private void classic(BluetoothDevice d, Integer rssi, String name) {
        try {
            JSONObject o = new JSONObject().put("k", d.getType() == BluetoothDevice.DEVICE_TYPE_LE ? "le" : "br").put("a", d.getAddress()); if (rssi != null) o.put("r", rssi.intValue()); if (name == null) name = d.getName(); if (name != null) o.put("n", name);
            BluetoothClass c = d.getBluetoothClass(); if (c != null && c.getDeviceClass() != 0) o.put("c", c.getDeviceClass()); o.put("b", d.getBondState() == BluetoothDevice.BOND_BONDED); batch.put("c" + d.getAddress(), o);
        } catch (JSONException | SecurityException ignored) { }
    }
    private void bonded() { try { for (BluetoothDevice d : ad.getBondedDevices()) classic(d, null, null); } catch (SecurityException ignored) { } }
    private final Runnable flush = new Runnable() { public void run() { if (!on) return; h.postDelayed(this, 250); if (batch.isEmpty()) return; JSONArray a = new JSONArray(); for (JSONObject o : batch.values()) a.put(o); batch.clear(); try { out.send(new JSONObject().put("ev", "seen").put("d", a)); } catch (JSONException ignored) { } } };

    private final BroadcastReceiver rx = new BroadcastReceiver() {
        @SuppressWarnings("deprecation") @Override public void onReceive(Context c, Intent i) {
            String a = String.valueOf(i.getAction()); BluetoothDevice d = i.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            switch (a) {
                case BluetoothDevice.ACTION_FOUND: if (on && d != null) { short r = i.getShortExtra(BluetoothDevice.EXTRA_RSSI, Short.MIN_VALUE); classic(d, r == Short.MIN_VALUE ? null : (int) r, i.getStringExtra(BluetoothDevice.EXTRA_NAME)); } break;
                case BluetoothDevice.ACTION_NAME_CHANGED: if (on && d != null) classic(d, null, i.getStringExtra(BluetoothDevice.EXTRA_NAME)); break;
                case BluetoothAdapter.ACTION_DISCOVERY_FINISHED: if (on && br) h.postDelayed(discover, le ? 9000 : 1500); break; // Pause, damit LE wieder voll hoert
                case BluetoothAdapter.ACTION_STATE_CHANGED: { int s = i.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0); if (s == BluetoothAdapter.STATE_TURNING_OFF || s == BluetoothAdapter.STATE_OFF) { if (on) { halt(); state(null); } } if (s == BluetoothAdapter.STATE_ON || s == BluetoothAdapter.STATE_OFF) out.adapterChanged(); break; }
                case BluetoothDevice.ACTION_BOND_STATE_CHANGED: if (d != null && d.getAddress().equals(pairing)) { int s = i.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, 0); if (s != BluetoothDevice.BOND_BONDING) { pairing = null; out.pairDone(d.getAddress(), s == BluetoothDevice.BOND_BONDED); } } break;
                default:
            }
        }
    };
    void pair(String a) { h.post(() -> { try { if (!BluetoothAdapter.checkBluetoothAddress(a)) return; if (ad.isDiscovering()) ad.cancelDiscovery(); pairing = a; if (!ad.getRemoteDevice(a).createBond()) { pairing = null; out.pairDone(a, false); } } catch (RuntimeException e) { pairing = null; out.pairDone(a, false); } }); }

    private static String hex(byte[] b) { int n = b.length; if (n > 0) { int i = 0; while (i < n && b[i] != 0) { int l = b[i] & 255; if (i + 1 + l > n) break; i += 1 + l; } n = Math.min(i, n); } char[] c = new char[n * 2]; for (int i = 0; i < n; i++) { c[i * 2] = HEX[b[i] >> 4 & 15]; c[i * 2 + 1] = HEX[b[i] & 15]; } return new String(c); }
}
