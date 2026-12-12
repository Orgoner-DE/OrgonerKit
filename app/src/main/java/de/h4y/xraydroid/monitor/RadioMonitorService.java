package de.h4y.xraydroid.monitor;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.net.wifi.ScanResult;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.telephony.CellInfo;
import android.telephony.TelephonyManager;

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
    private Set<String> lastBssids = new HashSet<>();
    private int seenAlerts = 0;

    @Override
    public void onCreate() {
        super.onCreate();
        detector = new Detector(getSharedPreferences("xd", MODE_PRIVATE));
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
        thread = new HandlerThread("monitor-loop");
        thread.start();
        handler = new Handler(thread.getLooper());
        handler.post(loop);
        return START_STICKY;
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
        // --- WLAN ---
        WifiManager wifi = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        boolean wifiStable = true;
        if (wifi != null && hasPerm(android.Manifest.permission.ACCESS_FINE_LOCATION)) {
            try { wifi.startScan(); } catch (Throwable ignored) {}
            List<ScanResult> res = null;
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
                List<CellInfo> cells = tm.getAllCellInfo();
                detector.onCells(cells, wifiStable);
            } catch (SecurityException se) {
                bus.log("[cell] keine Berechtigung für Zelldaten.");
            } catch (Throwable t) {
                bus.log("[cell] " + t.getMessage());
            }
        }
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
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}
