package de.h4y.xraydroid.monitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.telephony.CellInfo;
import android.telephony.TelephonyManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import de.h4y.xraydroid.MonitorActivity;

/** Dauerhafter Vordergrund-Dienst: scannt WLAN + Mobilfunk und meldet Auffälligkeiten. */
public class RadioMonitorService extends Service {

    public static final String CH_RUN = "monitor_run";
    public static final String CH_ALERT = "monitor_alert";
    private static final int NID = 0x2A;
    private static final int NID_ALERT = 0x2B;
    public static final String EXTRA_INTERVAL = "interval";

    private final MonitorBus bus = MonitorBus.get();
    private HandlerThread thread;
    private Handler handler;
    private volatile boolean running = false;
    private int intervalMs = 25000;

    private Detector detector;
    private SharedPreferences prefs;
    private Set<String> lastBssids = new HashSet<>();
    private int seenAlerts = 0;
    private int tickCount = 0;
    private volatile boolean deviceScanBusy = false;

    private LocationManager lm;
    private volatile Location lastLoc;
    private LocationListener locListener;

    @Override
    public void onCreate() {
        super.onCreate();
        prefs = getSharedPreferences("xd", MODE_PRIVATE);
        detector = new Detector(prefs);
        createChannels();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if ("STOP".equals(intent != null ? intent.getAction() : null)) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (intent != null) intervalMs = Math.max(10000, intent.getIntExtra(EXTRA_INTERVAL, 25000));
        startForegroundSafe("Funk-Monitor aktiv", "WLAN- und Mobilfunk-Umgebung wird beobachtet.");
        if (running) return START_STICKY;
        running = true;
        bus.setRunning(true);
        bus.log("[*] Funk-Monitor gestartet (Intervall " + (intervalMs / 1000) + " s).");
        bus.log("[i] Heuristische Früh-Warnung ohne Root – keine Beweise, Fehlalarme möglich.");
        startLocation();
        thread = new HandlerThread("monitor-loop");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(loop);
        return START_STICKY;
    }

    private void startLocation() {
        try {
            lm = (LocationManager) getSystemService(LOCATION_SERVICE);
            if (lm == null) return;
            if (checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
                bus.log("[geo] kein Standortrecht – Karte bleibt leer.");
                return;
            }
            locListener = new LocationListener() {
                @Override public void onLocationChanged(Location l) { lastLoc = l; }
                @Override public void onProviderEnabled(String p) {}
                @Override public void onProviderDisabled(String p) {}
                @Override public void onStatusChanged(String p, int s, Bundle e) {}
            };
            for (String prov : new String[]{LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER}) {
                try {
                    if (lm.isProviderEnabled(prov)) {
                        lm.requestLocationUpdates(prov, 12000, 15, locListener);
                        Location last = lm.getLastKnownLocation(prov);
                        if (last != null && (lastLoc == null || last.getTime() > lastLoc.getTime())) lastLoc = last;
                    }
                } catch (Throwable ignored) {}
            }
        } catch (Throwable t) { bus.log("[geo] " + t.getMessage()); }
    }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            if (!running) return;
            try { tick(); } catch (Throwable t) { bus.log("[!] " + t); }
            int before = seenAlerts;
            int now = bus.snapshotAlerts().size();
            if (now > before) {
                seenAlerts = now;
                MonitorBus.Alert a = bus.snapshotAlerts().get(0);
                if (a.severity >= MonitorBus.SEV_WARN) notifyAlert(a);
            }
            if (running) handler.postDelayed(this, intervalMs);
        }
    };

    private void tick() {
        tickCount++;
        List<ScanResult> res = null;
        List<CellInfo> cells = null;

        // --- WLAN ---
        WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        boolean wifiStable = true;
        if (wifi != null && hasPerm(android.Manifest.permission.ACCESS_FINE_LOCATION)) {
            try { wifi.startScan(); } catch (Throwable ignored) {}
            try { res = wifi.getScanResults(); } catch (Throwable t) { bus.log("[!] WLAN: " + t.getMessage()); }
            if (res != null) {
                Set<String> cur = new HashSet<>();
                for (ScanResult r : res) if (r.BSSID != null) cur.add(r.BSSID);
                wifiStable = stable(lastBssids, cur);
                lastBssids = cur;
                detector.onWifi(res);
            }
        } else {
            bus.log("[cell] WLAN-Rechte fehlen.");
        }

        // --- Mobilfunk ---
        TelephonyManager tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        if (tm != null && hasPerm(android.Manifest.permission.ACCESS_FINE_LOCATION)) {
            try {
                cells = tm.getAllCellInfo();
                detector.onCells(cells, wifiStable);
            } catch (SecurityException se) {
                bus.log("[cell] keine Berechtigung für Zelldaten.");
            } catch (Throwable t) {
                bus.log("[cell] " + t.getMessage());
            }
        }

        // --- Lagekarte: eigene Position + Sichtungen mitschreiben ---
        recordGeo(cells, res);

        // --- Geräte-Wächter im eigenen WLAN (seltener, nebenläufig) ---
        if (prefs.getBoolean("devwatch", true) && (tickCount == 1 || tickCount % 8 == 0)) deviceWatch();
    }

    private void recordGeo(List<CellInfo> cells, List<ScanResult> aps) {
        Location loc = lastLoc;
        if (loc == null) return;
        double la = loc.getLatitude(), lo = loc.getLongitude();
        if (cells != null) {
            for (CellInfo c : cells) {
                boolean reg;
                try { reg = c.isRegistered(); } catch (Throwable t) { reg = false; }
                if (!reg) continue;
                String k = Detector.keyOf(c);
                int g = Detector.genOf(c);
                int d = Detector.dbmOf(c);
                if (!"?".equals(k) && d > -200) GeoStore.append(this, la, lo, GeoStore.CELL, k, g, d);
            }
        }
        if (aps != null && !aps.isEmpty()) {
            List<ScanResult> sorted = new ArrayList<>(aps);
            Collections.sort(sorted, (x, y) -> Integer.compare(y.level, x.level));
            int n = Math.min(8, sorted.size());
            for (int i = 0; i < n; i++) {
                ScanResult r = sorted.get(i);
                if (r.BSSID != null) GeoStore.append(this, la, lo, GeoStore.WIFI, r.BSSID.toUpperCase(), 0, r.level);
            }
        }
    }

    private void deviceWatch() {
        if (deviceScanBusy) return;
        deviceScanBusy = true;
        new Thread(() -> {
            try {
                List<NetScan.Host> hosts = NetScan.scan(this, null);
                if (hosts.isEmpty()) return;
                Set<String> known = new HashSet<>(prefs.getStringSet("known_dev", new HashSet<>()));
                boolean first = known.isEmpty();
                List<NetScan.Host> fresh = new ArrayList<>();
                for (NetScan.Host h : hosts) {
                    if (h.self) { known.add(h.key()); continue; }
                    if (!known.contains(h.key())) { fresh.add(h); known.add(h.key()); }
                }
                prefs.edit().putStringSet("known_dev", known).apply();
                bus.log("[net] " + hosts.size() + " Geräte im eigenen WLAN"
                        + (first ? " – als Normalzustand gelernt." : "."));
                if (!first) {
                    for (NetScan.Host h : fresh) {
                        String who = h.ip + (h.mac.isEmpty() ? "" : "  " + h.mac)
                                + (h.vendor.isEmpty() ? "" : "  " + h.vendor) + (h.gateway ? "  (Router)" : "");
                        bus.alert(MonitorBus.SEV_ALERT, "NEW_DEVICE",
                                "Neues, bisher unbekanntes Gerät in deinem WLAN: " + who);
                    }
                }
            } catch (Throwable t) {
                bus.log("[net] " + t.getMessage());
            } finally {
                deviceScanBusy = false;
            }
        }, "device-watch").start();
    }

    private static boolean stable(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return true;
        Set<String> inter = new HashSet<>(a);
        inter.retainAll(b);
        Set<String> uni = new HashSet<>(a);
        uni.addAll(b);
        return uni.isEmpty() || (double) inter.size() / uni.size() > 0.5;
    }

    private boolean hasPerm(String p) {
        return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED;
    }

    // ---------- Vordergrund / Benachrichtigungen ----------

    private void createChannels() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        NotificationChannel run = new NotificationChannel(CH_RUN, "Funk-Monitor läuft", NotificationManager.IMPORTANCE_LOW);
        run.setShowBadge(false);
        NotificationChannel al = new NotificationChannel(CH_ALERT, "Funk-Warnungen", NotificationManager.IMPORTANCE_HIGH);
        al.enableVibration(true);
        nm.createNotificationChannel(run);
        nm.createNotificationChannel(al);
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, MonitorActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int fl = PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE;
        return PendingIntent.getActivity(this, 0, i, fl);
    }

    private Notification runNotification(String title, String text) {
        Notification.Builder b = new Notification.Builder(this, CH_RUN)
                .setContentTitle(title)
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setOngoing(true)
                .setContentIntent(openApp());
        return b.build();
    }

    private void startForegroundSafe(String title, String text) {
        Notification n = runNotification(title, text);
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                startForeground(NID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION);
            } else {
                startForeground(NID, n);
            }
        } catch (Throwable t) {
            startForeground(NID, n);
        }
    }

    private void notifyAlert(MonitorBus.Alert a) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm == null) return;
        if (!hasPerm("android.permission.POST_NOTIFICATIONS") && Build.VERSION.SDK_INT >= 33) return;
        String t = a.severity >= MonitorBus.SEV_ALERT ? "⚠ Funk-Warnung" : "Funk-Hinweis";
        Notification n = new Notification.Builder(this, CH_ALERT)
                .setContentTitle(t)
                .setContentText(a.text)
                .setStyle(new Notification.BigTextStyle().bigText(a.text))
                .setSmallIcon(android.R.drawable.stat_sys_warning)
                .setAutoCancel(true)
                .setContentIntent(openApp())
                .build();
        nm.notify(NID_ALERT, n);
        try {
            Vibrator v = (Vibrator) getSystemService(VIBRATOR_SERVICE);
            if (v != null) v.vibrate(VibrationEffect.createOneShot(a.severity >= MonitorBus.SEV_ALERT ? 500 : 200, VibrationEffect.DEFAULT_AMPLITUDE));
        } catch (Throwable ignored) {}
    }

    @Override
    public void onDestroy() {
        running = false;
        bus.setRunning(false);
        bus.log("[=] Funk-Monitor gestoppt.");
        try { if (lm != null && locListener != null) lm.removeUpdates(locListener); } catch (Throwable ignored) {}
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
