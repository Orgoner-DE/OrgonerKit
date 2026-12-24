package de.h4y.stufenlos;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.graphics.drawable.Icon;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

/** Hält die Absenkung aktiv, wenn die App zu ist. Kein Takt, kein Wakelock – reagiert nur auf Änderungen. */
public class VolumeService extends Service implements Engine.Listener {
    static final String UP = "up", DOWN = "down", MUTE = "mute", STOP = "stop";
    static final String ACTION_STOPPED = "de.h4y.stufenlos.STOPPED";
    private static final String CH = "vol";
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Runnable post = this::repost;
    private Engine en;
    private String shown;

    static boolean wanted(Context c) {
        return c.getSharedPreferences("stufenlos", MODE_PRIVATE).getBoolean("on", false);
    }

    /** Nach dem Handy-Neustart von selbst starten (Schalter in der App, ab Werk an). */
    static boolean autostart(Context c) {
        return c.getSharedPreferences("stufenlos", MODE_PRIVATE).getBoolean("auto", true);
    }

    static void start(Context c) {
        c.getSharedPreferences("stufenlos", MODE_PRIVATE).edit().putBoolean("on", true).apply();
        c.startForegroundService(new Intent(c, VolumeService.class));
    }

    private void repost() {
        String t = MainActivity.percent(en.pos());
        if (t.equals(shown)) return;
        getSystemService(NotificationManager.class).notify(1, build());
    }

    @Override public void onCreate() {
        super.onCreate();
        NotificationChannel ch = new NotificationChannel(CH, "Lautstärke-Regler", NotificationManager.IMPORTANCE_LOW);
        ch.setShowBadge(false);
        getSystemService(NotificationManager.class).createNotificationChannel(ch);
        en = Engine.get(this);
        en.start();
        en.add(this);
    }

    @Override public int onStartCommand(Intent i, int flags, int id) {
        if (Build.VERSION.SDK_INT >= 34)
            startForeground(1, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        else startForeground(1, build());
        String a = i == null ? null : i.getAction();
        if (UP.equals(a)) en.step(0.01f);
        else if (DOWN.equals(a)) en.step(-0.01f);
        else if (MUTE.equals(a)) en.toggleMute();
        else if (STOP.equals(a)) {
            getSharedPreferences("stufenlos", MODE_PRIVATE).edit().putBoolean("on", false).apply();
            sendBroadcast(new Intent(ACTION_STOPPED).setPackage(getPackageName()));
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override public void onVolume() {
        h.removeCallbacks(post);
        h.postDelayed(post, 250);
    }

    private Notification.Action btn(String label, String a, int rc) {
        PendingIntent pi = PendingIntent.getService(this, rc, new Intent(this, VolumeService.class).setAction(a),
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        return new Notification.Action.Builder(Icon.createWithResource(this, R.drawable.ic_stat), label, pi).build();
    }

    private Notification build() {
        shown = MainActivity.percent(en.pos());
        PendingIntent open = PendingIntent.getActivity(this, 0,
                new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CH)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(Ui.CYAN)
                .setContentTitle("Lautstärke " + MainActivity.percent(en.pos()))
                .setContentText("Antippen für den Regler")
                .setContentIntent(open)
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_SERVICE)
                .addAction(btn("− Leiser", DOWN, 1))
                .addAction(btn("+ Lauter", UP, 2))
                .addAction(btn(en.pos() > 0 ? "Stumm" : "Ton an", MUTE, 3))
                .build();
    }

    @Override public void onDestroy() {
        h.removeCallbacks(post);
        en.remove(this);
        en.stop();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
