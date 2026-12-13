package de.h4y.xraydroid.monitor;

import android.content.Context;
import android.net.wifi.WifiManager;

import java.io.BufferedReader;
import java.io.FileReader;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * Entdeckt Geräte im EIGENEN WLAN (dem, mit dem das Handy verbunden ist).
 * Rein passiv/lokal: Ping-Sweep des eigenen /24-Subnetzes + Lesen des ARP-Caches.
 * Kein Login, kein Passwort, kein Eingriff – nur "wer ist hier außer mir".
 * Grenze: Android 10+ gibt fremde MAC-Adressen über /proc/net/arp oft nicht mehr frei,
 * dann bleibt die MAC leer und es zählt die IP.
 */
public final class NetScan {

    public static final class Host {
        public String ip;
        public String mac = "";
        public String vendor = "";
        public boolean gateway;
        public boolean self;
        public String key() { return (mac != null && !mac.isEmpty() && !mac.equals("00:00:00:00:00:00")) ? mac.toUpperCase() : "ip:" + ip; }
    }

    public interface Progress { void step(int done, int total, int found); }

    private NetScan() {}

    public static List<Host> scan(Context ctx, Progress p) {
        List<Host> out = Collections.synchronizedList(new ArrayList<>());
        WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        if (wm == null) return out;
        int ipInt, gwInt, self;
        try {
            @SuppressWarnings("deprecation")
            android.net.DhcpInfo d = wm.getDhcpInfo();
            ipInt = d.ipAddress;
            gwInt = d.gateway;
        } catch (Throwable t) { return out; }
        if (ipInt == 0) return out;
        self = ipInt;
        final String base = (ipInt & 0xFF) + "." + ((ipInt >> 8) & 0xFF) + "." + ((ipInt >> 16) & 0xFF) + ".";
        final String selfIp = base + ((ipInt >> 24) & 0xFF);
        final String gwIp = gwInt == 0 ? null : (base + ((gwInt >> 24) & 0xFF));

        final int total = 254;
        final java.util.concurrent.atomic.AtomicInteger done = new java.util.concurrent.atomic.AtomicInteger(0);
        ExecutorService pool = Executors.newFixedThreadPool(48);
        final CountDownLatch latch = new CountDownLatch(total);
        for (int i = 1; i <= total; i++) {
            final String ip = base + i;
            pool.execute(() -> {
                try {
                    InetAddress a = InetAddress.getByName(ip);
                    boolean up = a.isReachable(600);
                    if (!up) {
                        // zweiter Versuch: häufige offene Ports (TCP) als Lebenszeichen
                        up = tcp(ip, 80) || tcp(ip, 443) || tcp(ip, 53);
                    }
                    if (up) {
                        Host h = new Host();
                        h.ip = ip;
                        h.self = ip.equals(selfIp);
                        h.gateway = ip.equals(gwIp);
                        out.add(h);
                    }
                } catch (Throwable ignored) {
                } finally {
                    int d2 = done.incrementAndGet();
                    if (p != null && d2 % 8 == 0) p.step(d2, total, out.size());
                    latch.countDown();
                }
            });
        }
        try { latch.await(25, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        pool.shutdownNow();

        // ARP-Cache für MAC-Adressen (soweit das System sie noch herausgibt)
        Map<String, String> arp = readArp();
        for (Host h : out) {
            String m = arp.get(h.ip);
            if (m != null) { h.mac = m; h.vendor = Assess.vendor(m.toUpperCase()); }
        }
        if (p != null) p.step(total, total, out.size());
        Collections.sort(out, (x, y) -> cmpIp(x.ip, y.ip));
        return out;
    }

    private static boolean tcp(String ip, int port) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress(ip, port), 300);
            return true;
        } catch (Throwable t) { return false; }
    }

    private static Map<String, String> readArp() {
        Map<String, String> m = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/arp"))) {
            String l;
            br.readLine(); // Kopfzeile
            while ((l = br.readLine()) != null) {
                String[] f = l.trim().split("\\s+");
                if (f.length >= 4 && f[3].matches("..:..:..:..:..:..") && !f[3].equals("00:00:00:00:00:00")) {
                    m.put(f[0], f[3]);
                }
            }
        } catch (Throwable ignored) {}
        return m;
    }

    private static int cmpIp(String a, String b) {
        try {
            int la = Integer.parseInt(a.substring(a.lastIndexOf('.') + 1));
            int lb = Integer.parseInt(b.substring(b.lastIndexOf('.') + 1));
            return Integer.compare(la, lb);
        } catch (Exception e) { return a.compareTo(b); }
    }
}
