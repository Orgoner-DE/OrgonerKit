package de.h4y.xraydroid;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.IBinder;
import android.telephony.TelephonyManager;

import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Läuft im Vordergrund und überwacht WLAN + Mobilfunk in einer Schleife.
 * Findet eine Analyse eine WARN/ALERT, kommt eine Meldung in die Statusleiste
 * und ein Eintrag ins Wächter-Protokoll (files/guard/guard-log.txt).
 */
public class RadioGuardService extends Service {

    public static final String CH_STATUS = "guard_status";
    public static final String CH_ALERT = "guard_alert";
    public static final String ACTION_STOP = "de.h4y.xraydroid.STOP_GUARD";
    public static volatile boolean running = false;

    private HandlerThread thread;
    private Handler handler;
    private WifiManager wm;
    private TelephonyManager tm;
    private SharedPreferences prefs;
    private int alertCount = 0;
    private int alertId = 1000;

    @Override
    public void onCreate() {
        super.onCreate();
        wm = (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        tm = (TelephonyManager) getSystemService(Context.TELEPHONY_SERVICE);
        prefs = getSharedPreferences("guard", MODE_PRIVATE);
        channels();
        thread = new HandlerThread("guard");
        thread.start();
        handler = new Handler(thread.getLooper());
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_STOP.equals(intent.getAction())) {
            stopSelf();
            return START_NOT_STICKY;
        }
        if (running) return START_STICKY;
        running = true;
        startForeground(1, status("Wächter aktiv – Überwachung läuft"));
        handler.post(loop);
        return START_STICKY;
    }

    private final Runnable loop = new Runnable() {
        @Override public void run() {
            try { scanOnce(); } catch (Throwable ignored) {}
            if (running) handler.postDelayed(this, 20000);
        }
    };

    private void scanOnce() {
        List<Finding> hits = new ArrayList<>();
        try {
            if (wm != null) { try { wm.startScan(); } catch (Throwable ignored) {} hits.addAll(WifiAnalyzer.analyze(wm, prefs).findings); }
        } catch (Throwable ignored) {}
        try {
            if (tm != null) hits.addAll(CellAnalyzer.analyze(tm, prefs).findings);
        } catch (Throwable ignored) {}

        for (Finding f : hits) {
            if (f.level == Finding.Level.INFO) continue;
            log(f);
            alertCount++;
            if (f.level == Finding.Level.ALERT) alert(f);
        }
        updateStatus("Wächter aktiv · " + alertCount + " Hinweise · letzter Scan "
                + new SimpleDateFormat("HH:mm:ss", Locale.GERMANY).format(new Date()));
    }

    // ---- Protokoll ----

    private void log(Finding f) {
        try {
            java.io.File d = new java.io.File(getFilesDir(), "guard");
            d.mkdirs();
            String ts = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.GERMANY).format(new Date(f.time));
            String line = ts + "  " + f.tag() + " " + f.title + " — " + f.detail + "\n";
            try (FileOutputStream o = new FileOutputStream(new java.io.File(d, "guard-log.txt"), true)) {
                o.write(line.getBytes("UTF-8"));
            }
        } catch (Exception ignored) {}
    }

    // ---- Benachrichtigungen ----

    private void channels() {
        if (Build.VERSION.SDK_INT < 26) return;
        NotificationManager nm = getSystemService(NotificationManager.class);
        NotificationChannel st = new NotificationChannel(CH_STATUS, "Wächter-Status", NotificationManager.IMPORTANCE_LOW);
        st.setShowBadge(false);
        NotificationChannel al = new NotificationChannel(CH_ALERT, "Wächter-Warnungen", NotificationManager.IMPORTANCE_HIGH);
        al.enableVibration(true);
        nm.createNotificationChannel(st);
        nm.createNotificationChannel(al);
    }

    private PendingIntent openApp() {
        Intent i = new Intent(this, GuardActivity.class);
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int fl = Build.VERSION.SDK_INT >= 23 ? PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_UPDATE_CURRENT;
        return PendingIntent.getActivity(this, 0, i, fl);
    }

    private Notification status(String text) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_STATUS) : new Notification.Builder(this);
        return b.setContentTitle("XRAY DROID · Funk-Wächter")
                .setContentText(text)
                .setSmallIcon(android.R.drawable.ic_menu_compass)
                .setOngoing(true)
                .setContentIntent(openApp())
                .build();
    }

    private void updateStatus(String text) {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        try { nm.notify(1, status(text)); } catch (Throwable ignored) {}
    }

    private void alert(Finding f) {
        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(this, CH_ALERT) : new Notification.Builder(this);
        Notification n = b.setContentTitle("⚠ " + f.title)
                .setContentText(f.detail)
                .setStyle(new Notification.BigTextStyle().bigText(f.detail))
                .setSmallIcon(android.R.drawable.stat_notify_error)
                .setContentIntent(openApp())
                .setAutoCancel(true)
                .build();
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        try { nm.notify(alertId++, n); } catch (Throwable ignored) {}
    }

    @Override
    public void onDestroy() {
        running = false;
        if (handler != null) handler.removeCallbacksAndMessages(null);
        if (thread != null) thread.quitSafely();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) { return null; }
}
