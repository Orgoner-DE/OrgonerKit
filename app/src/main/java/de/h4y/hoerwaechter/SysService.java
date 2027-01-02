package de.h4y.hoerwaechter;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.AttributionSource;
import android.content.Context;
import android.content.ContextWrapper;
import android.os.Build;
import android.os.Process;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Wird von Shizuku in einem eigenen Prozess mit Shell-Rechten (uid 2000) oder Root (uid 0) gestartet.
 * Die Shell besitzt BLUETOOTH_PRIVILEGED – damit lassen sich die Hörgeräte-Profile direkt schalten.
 */
@android.annotation.SuppressLint("MissingPermission") // jede Stelle prüft die Berechtigung vorher oder fängt die Ausnahme ab
public class SysService extends ISysService.Stub {

    private final Context base;

    public SysService() { this.base = null; }

    public SysService(Context context) { this.base = context; }

    @Override public void destroy() { System.exit(0); }

    private static String callerPackage() {
        int uid = Process.myUid();
        if (uid == 0) return "root";
        if (uid == 1000) return "android";
        return "com.android.shell";
    }

    @Override public String info() {
        int uid = Process.myUid();
        String who = uid == 0 ? "Root" : uid == 2000 ? "Shell (ADB)" : "uid " + uid;
        return who + " · Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ") · uid=" + uid;
    }

    @Override public String exec(String cmd, int timeoutSec) {
        try {
            java.lang.Process p = new ProcessBuilder("sh", "-c", cmd).redirectErrorStream(true).start();
            InputStream in = p.getInputStream();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            long end = System.currentTimeMillis() + Math.max(1, timeoutSec) * 1000L;
            while (System.currentTimeMillis() < end) {
                while (in.available() > 0) {
                    int n = in.read(buf);
                    if (n <= 0) break;
                    if (out.size() < 400_000) out.write(buf, 0, n);
                }
                if (!p.isAlive()) {
                    int n;
                    while ((n = in.read(buf)) > 0) if (out.size() < 400_000) out.write(buf, 0, n);
                    break;
                }
                Thread.sleep(50);
            }
            if (p.isAlive()) { p.destroy(); out.write("\n[Zeitüberschreitung]".getBytes("UTF-8")); }
            else if (p.exitValue() != 0) out.write(("\n[Exit-Code " + p.exitValue() + "]").getBytes("UTF-8"));
            return out.toString("UTF-8");
        } catch (Throwable t) {
            return "FEHLER: " + t;
        }
    }

    /** Context, der sich als Shell-Paket ausgibt – sonst lehnt der Bluetooth-Dienst die Herkunft ab. */
    @android.annotation.TargetApi(31)
    private Context shellContext() {
        final String pkg = callerPackage();
        return new ContextWrapper(base) {
            @Override public String getPackageName() { return pkg; }
            @Override public String getOpPackageName() { return pkg; }
            @Override public Context getApplicationContext() { return this; }
            @Override public AttributionSource getAttributionSource() { return shellAttribution(); }
        };
    }

    @android.annotation.TargetApi(31)
    private static AttributionSource shellAttribution() {
        return new AttributionSource.Builder(Process.myUid()).setPackageName(callerPackage()).build();
    }

    private BluetoothAdapter adapter() throws Exception {
        // Versteckte Fabrikmethode mit eigener Herkunft (Shell); Ersatz: Standard-Adapter
        if (Build.VERSION.SDK_INT >= 31) try {
            Method m = BluetoothAdapter.class.getDeclaredMethod("createAdapter", AttributionSource.class);
            m.setAccessible(true);
            Object a = m.invoke(null, shellAttribution());
            if (a instanceof BluetoothAdapter) return (BluetoothAdapter) a;
        } catch (Throwable ignored) {}
        @SuppressWarnings("deprecation")
        BluetoothAdapter a = BluetoothAdapter.getDefaultAdapter();
        if (a == null) throw new Exception("Kein Bluetooth-Adapter");
        return a;
    }

    private static Object call(Object target, String name, Class<?>[] types, Object... args) throws Exception {
        Class<?> c = target.getClass();
        while (c != null) {
            try {
                Method m = c.getDeclaredMethod(name, types);
                m.setAccessible(true);
                return m.invoke(target, args);
            } catch (NoSuchMethodException e) {
                c = c.getSuperclass();
            }
        }
        throw new NoSuchMethodException(name);
    }

    private static String profName(int p) {
        return p == 21 ? "ASHA" : p == 22 ? "LE Audio" : "Profil " + p;
    }

    @Override public String profileAction(String addr, int profile, String action) {
        final BluetoothAdapter ad;
        try { ad = adapter(); } catch (Throwable t) { return "FEHLER Adapter: " + t; }
        if (!ad.isEnabled()) return "Bluetooth ist aus";
        final BluetoothProfile[] proxy = new BluetoothProfile[1];
        final CountDownLatch latch = new CountDownLatch(1);
        BluetoothProfile.ServiceListener l = new BluetoothProfile.ServiceListener() {
            @Override public void onServiceConnected(int p, BluetoothProfile bp) { proxy[0] = bp; latch.countDown(); }
            @Override public void onServiceDisconnected(int p) {}
        };
        try {
            Context ctx = base == null ? null : (Build.VERSION.SDK_INT >= 31 ? shellContext() : base);
            boolean ok = ad.getProfileProxy(ctx, l, profile);
            if (!ok) return profName(profile) + ": auf diesem Handy nicht verfügbar";
            if (!latch.await(6, TimeUnit.SECONDS) || proxy[0] == null)
                return profName(profile) + ": Profil-Dienst antwortet nicht";
        } catch (Throwable t) {
            return profName(profile) + ": Proxy-Fehler " + t;
        }
        BluetoothProfile bp = proxy[0];
        try {
            BluetoothDevice dev = ad.getRemoteDevice(addr);
            Class<?>[] d1 = {BluetoothDevice.class};
            Class<?>[] d2 = {BluetoothDevice.class, int.class};
            String res;
            switch (action) {
                case "connect": {
                    try { call(bp, "setConnectionPolicy", d2, dev, 100); } catch (Throwable ignored) {}
                    Object r = call(bp, "connect", d1, dev);
                    res = "Verbinden angefordert: " + r;
                    break;
                }
                case "disconnect": {
                    Object r = call(bp, "disconnect", d1, dev);
                    res = "Trennen angefordert: " + r;
                    break;
                }
                case "allow": {
                    Object r = call(bp, "setConnectionPolicy", d2, dev, 100);
                    res = "Auto-Verbinden erlaubt: " + r;
                    break;
                }
                case "forbid": {
                    Object r = call(bp, "setConnectionPolicy", d2, dev, 0);
                    res = "Auto-Verbinden gesperrt: " + r;
                    break;
                }
                default: {
                    int st = bp.getConnectionState(dev);
                    String pol;
                    try { pol = String.valueOf(call(bp, "getConnectionPolicy", d1, dev)); } catch (Throwable t) { pol = "?"; }
                    String side = "";
                    try {
                        Object s = call(bp, "getDeviceSide", d1, dev);
                        if (s instanceof Integer) side = ((Integer) s) == 0 ? " · Seite: Links" : ((Integer) s) == 1 ? " · Seite: Rechts" : "";
                    } catch (Throwable ignored) {}
                    res = "Status " + (st == 2 ? "verbunden" : st == 1 ? "verbindet" : st == 3 ? "trennt" : "getrennt")
                            + " · Policy " + (pol.equals("100") ? "erlaubt" : pol.equals("0") ? "gesperrt" : pol) + side;
                }
            }
            return profName(profile) + ": " + res;
        } catch (java.lang.reflect.InvocationTargetException ite) {
            Throwable c = ite.getCause() != null ? ite.getCause() : ite;
            return profName(profile) + ": abgelehnt – " + c;
        } catch (Throwable t) {
            return profName(profile) + ": Fehler – " + t;
        } finally {
            try { ad.closeProfileProxy(profile, bp); } catch (Throwable ignored) {}
        }
    }
}
