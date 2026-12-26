package de.h4y.xraydroid.netmon;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.DhcpInfo;
import android.net.LinkProperties;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** WLAN-/Verbindungs-Infos und kleine Netz-Helfer. Reiner Empfang / eigenes Netz. */
public final class Net {
    private Net() {}

    public static final class Info {
        public boolean wifi;
        public String ssid = "—", bssid = "—", ip = "—", gateway = "—", dns = "—", netmask = "—";
        public String base = null;       // z.B. 192.168.178.
        public int linkMbps = -1, freq = -1, rssi = 0;
        public String band = "—", type = "—";
    }

    public static String ip(int i) {
        return (i & 0xFF) + "." + ((i >> 8) & 0xFF) + "." + ((i >> 16) & 0xFF) + "." + ((i >> 24) & 0xFF);
    }

    @SuppressWarnings("deprecation")
    public static Info info(Context ctx) {
        Info n = new Info();
        ConnectivityManager cm = (ConnectivityManager) ctx.getSystemService(Context.CONNECTIVITY_SERVICE);
        WifiManager wm = (WifiManager) ctx.getApplicationContext().getSystemService(Context.WIFI_SERVICE);
        try {
            if (cm != null) {
                Network net = cm.getActiveNetwork();
                NetworkCapabilities cap = net != null ? cm.getNetworkCapabilities(net) : null;
                if (cap != null) {
                    if (cap.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)) { n.wifi = true; n.type = "WLAN"; }
                    else if (cap.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)) n.type = "Mobilfunk";
                    else if (cap.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) n.type = "Ethernet";
                }
                if (net != null) {
                    LinkProperties lp = cm.getLinkProperties(net);
                    if (lp != null && lp.getDnsServers() != null && !lp.getDnsServers().isEmpty())
                        n.dns = lp.getDnsServers().get(0).getHostAddress();
                }
            }
            if (wm != null) {
                DhcpInfo d = wm.getDhcpInfo();
                if (d != null) {
                    if (d.gateway != 0) n.gateway = ip(d.gateway);
                    if (d.netmask != 0) n.netmask = ip(d.netmask);
                    if (d.ipAddress != 0) { n.ip = ip(d.ipAddress); n.base = n.ip.substring(0, n.ip.lastIndexOf('.') + 1); }
                    if (n.dns.equals("—") && d.dns1 != 0) n.dns = ip(d.dns1);
                }
                WifiInfo wi = wm.getConnectionInfo();
                if (wi != null && n.wifi) {
                    String s = wi.getSSID();
                    if (s != null) n.ssid = s.replace("\"", "");
                    if ("<unknown ssid>".equalsIgnoreCase(n.ssid)) n.ssid = "(Standortrecht nötig)";
                    n.bssid = wi.getBSSID() == null ? "—" : wi.getBSSID();
                    n.rssi = wi.getRssi();
                    n.linkMbps = wi.getLinkSpeed();
                    if (Build.VERSION.SDK_INT >= 21) {
                        n.freq = wi.getFrequency();
                        n.band = n.freq >= 5925 ? "6 GHz" : n.freq >= 4900 ? "5 GHz" : n.freq > 0 ? "2,4 GHz" : "—";
                    }
                }
            }
        } catch (Throwable ignored) {}
        return n;
    }

    /** RSSI (dBm) grob in Prozent. */
    public static int rssiPct(int dbm) {
        if (dbm == 0) return 0;
        int p = 2 * (dbm + 100);
        return Math.max(0, Math.min(100, p));
    }

    /** Latenz in ms über TCP-Connect (nähert Ping an; ICMP ist ohne Root unzuverlässig). */
    public static int latency(String host, int timeout) {
        int[] ports = {80, 443, 53, 7};
        for (int p : ports) {
            long t0 = System.nanoTime();
            try (Socket s = new Socket()) {
                s.connect(new InetSocketAddress(host, p), timeout);
                return (int) ((System.nanoTime() - t0) / 1_000_000);
            } catch (Throwable ignored) {}
        }
        // Fallback: isReachable
        try {
            long t0 = System.nanoTime();
            if (InetAddress.getByName(host).isReachable(timeout)) return (int) ((System.nanoTime() - t0) / 1_000_000);
        } catch (Throwable ignored) {}
        return -1;
    }

    public static boolean reachable(String host, int timeout) {
        try { if (InetAddress.getByName(host).isReachable(timeout)) return true; } catch (Throwable ignored) {}
        return latency(host, timeout) >= 0;
    }

    public static String publicIp() {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL("https://api.ipify.org").openConnection();
            c.setConnectTimeout(5000); c.setReadTimeout(5000); c.setRequestProperty("User-Agent", "NetMon");
            if (c.getResponseCode() != 200) return null;
            InputStream in = c.getInputStream(); ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[256]; int n; while ((n = in.read(buf)) != -1) b.write(buf, 0, n); in.close();
            return b.toString("UTF-8").trim();
        } catch (Throwable t) { return null; }
    }

    public static final int[] TOP20 = {21,22,23,25,53,80,110,139,143,443,445,993,995,1723,3306,3389,5900,8080,8443,62078};
    public static final int[] TOP100 = {7,20,21,22,23,25,53,80,110,111,135,139,143,161,443,445,465,514,515,548,554,587,631,993,995,1025,1080,1433,1521,1723,1883,2049,2082,2083,2086,2087,2095,2096,3000,3306,3389,3478,3689,4444,4567,5000,5060,5222,5353,5432,5555,5601,5900,5985,6379,6667,7070,7547,8000,8008,8009,8080,8081,8088,8123,8291,8443,8883,8888,9000,9090,9100,9200,9443,10000,11211,27017,32400,49152,51820,62078};

    public static int[] range(int a, int b) {
        if (a < 1) a = 1; if (b > 65535) b = 65535; if (b < a) { int t = a; a = b; b = t; }
        if (b - a > 5000) b = a + 5000;
        int[] r = new int[b - a + 1];
        for (int i = 0; i < r.length; i++) r[i] = a + i;
        return r;
    }

    /** Offenen Port samt (passivem) Banner prüfen. Rückgabe: null = zu, sonst Banner-Text ("" = offen ohne Banner). */
    public static String grab(String ip, int port, int timeout) {
        try (java.net.Socket s = new java.net.Socket()) {
            s.connect(new java.net.InetSocketAddress(ip, port), timeout);
            s.setSoTimeout(500);
            byte[] b = new byte[96];
            int n = -1;
            try { n = s.getInputStream().read(b); } catch (Exception ignored) {}
            return n > 0 ? clean(new String(b, 0, n, java.nio.charset.StandardCharsets.ISO_8859_1)) : "";
        } catch (Exception e) { return null; }
    }

    static String clean(String s) {
        if (s == null) return "";
        StringBuilder o = new StringBuilder();
        for (char c : s.toCharArray()) { if (c >= 0x20 && c <= 0x7e) o.append(c); else o.append(' '); if (o.length() >= 60) break; }
        return o.toString().trim();
    }

    public static List<Integer> portScan(String ip, int[] ports, int timeout) {
        List<Integer> open = new ArrayList<>();
        for (int p : ports) {
            try (Socket s = new Socket()) { s.connect(new InetSocketAddress(ip, p), timeout); open.add(p); }
            catch (Throwable ignored) {}
        }
        return open;
    }

    public static String portName(int p) {
        switch (p) {
            case 21: return "FTP"; case 22: return "SSH"; case 23: return "Telnet"; case 53: return "DNS";
            case 80: return "HTTP"; case 139: return "NetBIOS"; case 443: return "HTTPS"; case 445: return "SMB";
            case 554: return "RTSP"; case 631: return "IPP/Drucker"; case 1883: return "MQTT"; case 3389: return "RDP";
            case 5000: return "UPnP"; case 7547: return "TR-069"; case 8080: return "HTTP-Alt"; case 8443: return "HTTPS-Alt";
            case 9100: return "Drucker"; case 62078: return "iPhone"; default: return "Port";
        }
    }
}
