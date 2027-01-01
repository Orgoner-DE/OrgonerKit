package de.h4y.hoerwaechter;

import android.content.ComponentName;
import android.content.Context;
import android.content.ServiceConnection;
import android.content.pm.PackageManager;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;

import rikka.shizuku.Shizuku;

/**
 * System-Modus über Shizuku: verbindet den SysService (Shell-Rechte) und stellt Aufrufe bereit.
 * Alles ist optional – ohne Shizuku arbeitet der Simple Device Connect wie bisher.
 */
public final class Sys {
    private Sys() {}

    public static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    public static final int ASHA = 21, LE = 22;
    private static final int REQ = 777;

    public interface Result { void done(String text); }

    private static volatile ISysService svc;
    private static volatile String svcInfo = "";
    private static volatile boolean binding;
    private static volatile boolean listenersAdded;
    private static Context app;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static Runnable onChange;

    private static Shizuku.UserServiceArgs args() {
        return new Shizuku.UserServiceArgs(new ComponentName(BuildConfig.APPLICATION_ID, SysService.class.getName()))
                .daemon(false)
                .processNameSuffix("sys")
                .tag("hw-sys")
                .debuggable(BuildConfig.DEBUG)
                .version(BuildConfig.VERSION_CODE);
    }

    private static final ServiceConnection CONN = new ServiceConnection() {
        @Override public void onServiceConnected(ComponentName n, IBinder b) {
            binding = false;
            if (b != null && b.pingBinder()) {
                svc = ISysService.Stub.asInterface(b);
                new Thread(() -> {
                    try { svcInfo = svc.info(); } catch (Exception e) { svcInfo = "?"; }
                    if (app != null) EventLog.info(app, "System-Modus aktiv: " + svcInfo);
                    changed();
                }).start();
            }
            changed();
        }
        @Override public void onServiceDisconnected(ComponentName n) {
            svc = null;
            binding = false;
            changed();
        }
    };

    private static final Shizuku.OnBinderReceivedListener RECEIVED = () -> { tryBind(); changed(); };
    private static final Shizuku.OnBinderDeadListener DEAD = () -> { svc = null; binding = false; changed(); };
    private static final Shizuku.OnRequestPermissionResultListener PERM = (code, res) -> {
        if (res == PackageManager.PERMISSION_GRANTED) tryBind();
        changed();
    };

    private static void changed() {
        Runnable r = onChange;
        if (r != null) MAIN.post(r);
    }

    /** Einmal pro Prozess aufrufen (Activity und Wächter). */
    public static synchronized void init(Context c) {
        app = c.getApplicationContext();
        if (listenersAdded) return;
        listenersAdded = true;
        try {
            Shizuku.addBinderReceivedListenerSticky(RECEIVED);
            Shizuku.addBinderDeadListener(DEAD);
            Shizuku.addRequestPermissionResultListener(PERM);
        } catch (Throwable ignored) {}
    }

    public static void setOnChange(Runnable r) { onChange = r; }

    public static boolean installed(Context c) {
        try { c.getPackageManager().getPackageInfo(SHIZUKU_PKG, 0); return true; }
        catch (PackageManager.NameNotFoundException e) { return false; }
    }

    public static boolean running() {
        try { return Shizuku.pingBinder(); } catch (Throwable t) { return false; }
    }

    public static boolean granted() {
        try {
            return running() && !Shizuku.isPreV11() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable t) { return false; }
    }

    public static boolean ready() { return svc != null && granted(); }

    public static String info() { return svcInfo; }

    /** Fragt die Shizuku-Berechtigung an (Dialog von Shizuku). */
    public static String request() {
        try {
            if (!running()) return "Shizuku läuft nicht – erst in der Shizuku-App starten.";
            if (Shizuku.isPreV11()) return "Shizuku ist zu alt – bitte aktualisieren.";
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) { tryBind(); return "Berechtigung bereits erteilt."; }
            if (Shizuku.shouldShowRequestPermissionRationale())
                return "Berechtigung wurde dauerhaft abgelehnt – in der Shizuku-App unter „Autorisierte Apps“ freigeben.";
            Shizuku.requestPermission(REQ);
            return "";
        } catch (Throwable t) { return "Fehler: " + t.getMessage(); }
    }

    public static void tryBind() {
        if (svc != null || binding || !granted()) return;
        try {
            if (Shizuku.getVersion() < 10) return;
            binding = true;
            Shizuku.bindUserService(args(), CONN);
        } catch (Throwable t) {
            binding = false;
        }
    }

    // ---- Aufrufe (immer im Hintergrund-Thread) ----

    private static void async(Result r, Worker w) {
        new Thread(() -> {
            String out;
            ISysService s = svc;
            if (s == null) out = "System-Modus nicht verbunden";
            else {
                try { out = w.run(s); } catch (Throwable t) { out = "Fehler: " + t; }
            }
            final String fo = out;
            if (r != null) MAIN.post(() -> r.done(fo));
        }, "sys-call").start();
    }

    private interface Worker { String run(ISysService s) throws Exception; }

    public static void exec(String cmd, int timeoutSec, Result r) { async(r, s -> s.exec(cmd, timeoutSec)); }

    /** Blockierend – nur aus Hintergrund-Threads. */
    public static String execSync(String cmd, int timeoutSec) {
        ISysService s = svc;
        if (s == null) return null;
        try { return s.exec(cmd, timeoutSec); } catch (Throwable t) { return null; }
    }

    /** Aktion auf ASHA und LE Audio. */
    public static void profile(Context c, String addr, String name, String action, Result r) {
        async(res -> {
            EventLog.add(c, EventLog.HEAL, addr, name, "System: " + res.replace('\n', ' '), 0);
            if (r != null) r.done(res);
        }, s -> {
            // Profile passend zum Gerätetyp (Hörgeräte: ASHA/LE, Audio: A2DP/Headset, Eingabe: HID …)
            StringBuilder sb = new StringBuilder();
            for (int p : DevType.profiles(DevType.of(c, addr))) {
                String res = s.profileAction(addr, p, action);
                if (res.contains("nicht verfügbar") && !"state".equals(action)) continue;
                if (sb.length() > 0) sb.append('\n');
                sb.append(res);
            }
            return sb.length() == 0 ? "Kein passendes Profil auf diesem Handy" : sb.toString();
        });
    }

    /** Bluetooth-Neustart mit Systemrechten (kein Rückfragedialog von HyperOS). */
    public static String restartCommand() {
        return android.os.Build.VERSION.SDK_INT >= 33
                ? "cmd bluetooth_manager disable; sleep 3; cmd bluetooth_manager enable; sleep 1; cmd bluetooth_manager wait-for-state:STATE_ON 2>/dev/null; echo fertig"
                : "svc bluetooth disable; sleep 3; svc bluetooth enable; sleep 2; echo fertig";
    }
}
