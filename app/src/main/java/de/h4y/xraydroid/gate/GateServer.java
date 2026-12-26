package de.h4y.xraydroid.gate;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;

/**
 * Winziger lokaler HTTP-Status-Server auf 0.0.0.0:8787.
 * Der Windows-PC (SECNET) fragt hier den Schutzstatus und die Sperrliste ab und setzt
 * daraus seine Windows-Firewall-Regeln. Das Handy meldet, der PC riegelt ab.
 * Nur lesend, nur im eigenen/geteilten Netz, kein Eingriff.
 */
public class GateServer {
    public static final int PORT = 8787;

    public interface State {
        String statusJson();   // vollständige Status-Antwort (JSON)
        String blocklist();    // Sperrliste, eine Zeile je Eintrag
    }

    private final State state;
    private volatile ServerSocket server;

    public GateServer(State s) { this.state = s; }

    public boolean running() { return server != null && !server.isClosed(); }

    public synchronized void start() throws IOException {
        if (running()) return;
        ServerSocket ss = new ServerSocket();
        ss.setReuseAddress(true);
        ss.bind(new InetSocketAddress("0.0.0.0", PORT), 32);
        server = ss;
        Thread t = new Thread(() -> {
            while (!ss.isClosed()) {
                try { Socket c = ss.accept(); Thread h = new Thread(() -> handle(c)); h.setDaemon(true); h.start(); }
                catch (IOException e) { if (!ss.isClosed()) break; }
            }
        }, "gate-accept");
        t.setDaemon(true);
        t.start();
    }

    public synchronized void stop() {
        try { if (server != null) server.close(); } catch (IOException ignored) {}
        server = null;
    }

    private void handle(Socket c) {
        try {
            c.setSoTimeout(8000);
            BufferedReader in = new BufferedReader(new InputStreamReader(c.getInputStream(), StandardCharsets.ISO_8859_1));
            String line = in.readLine();
            String path = "/";
            if (line != null) { String[] p = line.split(" "); if (p.length >= 2) path = p[1]; }
            while (true) { String h = in.readLine(); if (h == null || h.isEmpty()) break; }

            String body, ctype;
            if (path.startsWith("/blocklist")) { body = state.blocklist(); ctype = "text/plain; charset=utf-8"; }
            else if (path.startsWith("/status") || path.equals("/")) { body = state.statusJson(); ctype = "application/json; charset=utf-8"; }
            else { body = "not found"; ctype = "text/plain"; }

            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            OutputStream out = c.getOutputStream();
            String head = "HTTP/1.1 200 OK\r\nContent-Type: " + ctype + "\r\nContent-Length: " + b.length
                    + "\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n\r\n";
            out.write(head.getBytes(StandardCharsets.ISO_8859_1));
            out.write(b);
            out.flush();
        } catch (Exception ignored) {
        } finally { try { c.close(); } catch (IOException ignored) {} }
    }
}
