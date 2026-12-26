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
