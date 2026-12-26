package de.h4y.xraydroid.netmon;

import android.content.Context;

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
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Geräte-Erkennung im EIGENEN WLAN (dem verbundenen Netz): Ping-Sweep + ARP-Cache,
 * optional Reverse-DNS und Portcheck. Rein lokal, kein Login, kein Eingriff.
 * Grenze: Android 10+ gibt fremde MAC-Adressen über /proc/net/arp oft nicht mehr frei.
 */
public final class Scan {
    private Scan() {}

    public static final class Host {
        public String ip, mac = "", vendor = "", name = "";
        public boolean gateway, self, reachable;
        public int latency = -1;
        public List<Integer> ports = new ArrayList<>();
        public String key() { return (mac != null && !mac.isEmpty() && !mac.equals("00:00:00:00:00:00")) ? mac.toUpperCase() : "ip:" + ip; }
    }

    public interface Progress { void step(int done, int total, int found); }

    public static List<Host> devices(Context ctx, int timeout, boolean resolveNames, Progress p) {
        List<Host> out = Collections.synchronizedList(new ArrayList<>());
        Net.Info n = Net.info(ctx);
        if (n.base == null) return out;
        final String base = n.base;
        final String selfIp = n.ip, gwIp = n.gateway;
        final int total = 254;
        final AtomicInteger done = new AtomicInteger(0);
        ExecutorService pool = Executors.newFixedThreadPool(48);
        final CountDownLatch latch = new CountDownLatch(total);
        for (int i = 1; i <= total; i++) {
            final String ip = base + i;
            pool.execute(() -> {
                try {
                    int lat = Net.latency(ip, timeout);
                    boolean up = lat >= 0;
                    if (!up) { try { up = InetAddress.getByName(ip).isReachable(timeout); } catch (Throwable ignored) {} }
                    if (up) {
                        Host h = new Host();
                        h.ip = ip; h.reachable = true; h.latency = lat;
                        h.self = ip.equals(selfIp); h.gateway = ip.equals(gwIp);
                        if (resolveNames) {
                            try { String hn = InetAddress.getByName(ip).getCanonicalHostName(); if (hn != null && !hn.equals(ip)) h.name = hn; } catch (Throwable ignored) {}
                        }
                        out.add(h);
                    }
                } catch (Throwable ignored) {
                } finally {
                    int d = done.incrementAndGet();
                    if (p != null && d % 6 == 0) p.step(d, total, out.size());
                    latch.countDown();
                }
            });
        }
        try { latch.await(30, TimeUnit.SECONDS); } catch (InterruptedException ignored) {}
        pool.shutdownNow();

        Map<String, String> arp = readArp();
        for (Host h : out) {
            String m = arp.get(h.ip);
            if (m != null) { h.mac = m.toUpperCase(); h.vendor = Oui.vendor(h.mac); }
        }
        if (p != null) p.step(total, total, out.size());
        Collections.sort(out, (a, b) -> cmpIp(a.ip, b.ip));
        return out;
    }

    private static Map<String, String> readArp() {
        Map<String, String> m = new HashMap<>();
        try (BufferedReader br = new BufferedReader(new FileReader("/proc/net/arp"))) {
            String l; br.readLine();
            while ((l = br.readLine()) != null) {
                String[] f = l.trim().split("\\s+");
                if (f.length >= 4 && f[3].matches("..:..:..:..:..:..") && !f[3].equals("00:00:00:00:00:00")) m.put(f[0], f[3]);
            }
        } catch (Throwable ignored) {}
        return m;
    }

    private static int cmpIp(String a, String b) {
        try { return Integer.compare(Integer.parseInt(a.substring(a.lastIndexOf('.') + 1)), Integer.parseInt(b.substring(b.lastIndexOf('.') + 1))); }
        catch (Exception e) { return a.compareTo(b); }
    }
}
