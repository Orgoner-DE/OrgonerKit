package de.h4y.xraydroid;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * Kleiner lokaler HTTP/CONNECT-Proxy auf 127.0.0.1.
 * Grund: Das Linux-Go-Binary von xray findet auf Android keine /etc/resolv.conf
 * und kann deshalb keine Hostnamen auflösen. Läuft xray über diesen Proxy,
 * übernimmt Android (Java) die DNS-Auflösung und den Verbindungsaufbau.
 */
public class DnsBridge {
    public interface Log { void line(String s); }

    private final int port;
    private final Log log;
    private volatile ServerSocket server;

    public DnsBridge(int port, Log log) {
        this.port = port;
        this.log = log;
    }

    public int getPort() { return port; }

    public synchronized void start() throws IOException {
        if (server != null && !server.isClosed()) return;
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), port), 64);
        server = ss;
        Thread t = new Thread(() -> {
            while (!ss.isClosed()) {
                try {
                    Socket c = ss.accept();
                    Thread h = new Thread(() -> handle(c), "bridge-conn");
                    h.setDaemon(true);
                    h.start();
                } catch (IOException e) {
                    if (!ss.isClosed()) log.line("[bridge] accept: " + e.getMessage());
                }
            }
        }, "bridge-accept");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void stop() {
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        server = null;
    }

    private static String readLine(InputStream in) throws IOException {
        ByteArrayOutputStream b = new ByteArrayOutputStream(128);
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') b.write(c);
            if (b.size() > 16384) throw new IOException("Header zu lang");
        }
        if (c == -1 && b.size() == 0) return null;
        return b.toString("ISO-8859-1");
    }

    private void handle(Socket client) {
        Socket upstream = null;
        try {
            client.setSoTimeout(0);
            InputStream cin = client.getInputStream();
            OutputStream cout = client.getOutputStream();
            String first = readLine(cin);
            if (first == null) { client.close(); return; }
            String[] parts = first.split(" ");
            if (parts.length < 3) { client.close(); return; }
            String method = parts[0];
            String target = parts[1];
            String version = parts[2];

            StringBuilder headers = new StringBuilder();
            String line;
            while ((line = readLine(cin)) != null && !line.isEmpty()) {
                String low = line.toLowerCase();
                if (low.startsWith("proxy-connection:") || low.startsWith("proxy-authorization:")) continue;
                headers.append(line).append("\r\n");
            }

            if ("CONNECT".equalsIgnoreCase(method)) {
                int idx = target.lastIndexOf(':');
                String host = idx > 0 ? target.substring(0, idx) : target;
                int p = idx > 0 ? Integer.parseInt(target.substring(idx + 1)) : 443;
                if (host.startsWith("[") && host.endsWith("]")) host = host.substring(1, host.length() - 1);
                upstream = new Socket();
                upstream.connect(new InetSocketAddress(host, p), 15000);
                cout.write("HTTP/1.1 200 Connection established\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                cout.flush();
            } else {
                URI u = URI.create(target);
                String host = u.getHost();
                if (host == null) {
                    cout.write("HTTP/1.1 400 Bad Request\r\nContent-Length: 0\r\n\r\n".getBytes(StandardCharsets.ISO_8859_1));
                    client.close();
                    return;
                }
                int p = u.getPort() > 0 ? u.getPort() : 80;
                String path = u.getRawPath();
                if (path == null || path.isEmpty()) path = "/";
                if (u.getRawQuery() != null) path += "?" + u.getRawQuery();
                upstream = new Socket();
                upstream.connect(new InetSocketAddress(host, p), 15000);
                OutputStream uout = upstream.getOutputStream();
                String req = method + " " + path + " " + version + "\r\n" + headers + "\r\n";
                uout.write(req.getBytes(StandardCharsets.ISO_8859_1));
                uout.flush();
            }

            final Socket up = upstream;
            Thread a = new Thread(() -> pipe(cin, up, client), "bridge-c2u");
            a.setDaemon(true);
            a.start();
            pipe(up.getInputStream(), client, up);
        } catch (Exception e) {
            try {
                client.getOutputStream().write(("HTTP/1.1 502 Bad Gateway\r\nContent-Length: 0\r\n\r\n")
                        .getBytes(StandardCharsets.ISO_8859_1));
            } catch (Exception ignored) {}
            closeQuietly(client);
            closeQuietly(upstream);
        }
    }

    private static void pipe(InputStream in, Socket outSock, Socket other) {
        byte[] buf = new byte[16384];
        try {
            OutputStream out = outSock.getOutputStream();
            int n;
            while ((n = in.read(buf)) != -1) {
                out.write(buf, 0, n);
                out.flush();
            }
        } catch (IOException ignored) {
        } finally {
            closeQuietly(outSock);
            closeQuietly(other);
        }
    }

    private static void closeQuietly(Socket s) {
        try { if (s != null) s.close(); } catch (IOException ignored) {}
    }
}
