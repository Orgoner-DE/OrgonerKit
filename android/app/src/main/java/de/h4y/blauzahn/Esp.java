package de.h4y.blauzahn;

import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbDeviceConnection;
import android.hardware.usb.UsbManager;
import android.net.ConnectivityManager;
import android.net.LinkAddress;
import android.net.LinkProperties;
import android.net.Network;
import android.os.Build;
import com.hoho.android.usbserial.driver.UsbSerialDriver;
import com.hoho.android.usbserial.driver.UsbSerialPort;
import com.hoho.android.usbserial.driver.UsbSerialProber;
import com.hoho.android.usbserial.util.SerialInputOutputManager;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** ESP32 als zweiter Empfaenger, per USB (OTG) oder ueber sein eigenes WLAN. */
final class Esp implements SerialInputOutputManager.Listener {
    interface Out { void send(JSONObject o); }
    private static final String ASK = "de.h4y.blauzahn.USB";
    private final Context cx; private final Out out; private final UsbManager um; private final ExecutorService ex = Executors.newSingleThreadExecutor();
    private UsbSerialPort port; private SerialInputOutputManager io; private final StringBuilder buf = new StringBuilder(); private volatile Network net; private volatile int run;

    Esp(Context c, Out o) {
        cx = c.getApplicationContext(); out = o; um = cx.getSystemService(UsbManager.class); IntentFilter f = new IntentFilter(ASK);
        if (Build.VERSION.SDK_INT >= 33) cx.registerReceiver(asked, f, Context.RECEIVER_NOT_EXPORTED); else cx.registerReceiver(asked, f);
        cx.registerReceiver(gone, new IntentFilter(UsbManager.ACTION_USB_DEVICE_DETACHED));
    }
    void destroy() { close(null); try { cx.unregisterReceiver(asked); cx.unregisterReceiver(gone); } catch (IllegalArgumentException ignored) { } ex.shutdown(); }

    void ports() {
        JSONArray a = new JSONArray(); if (um != null) for (UsbSerialDriver d : UsbSerialProber.getDefaultProber().findAllDrivers(um)) { UsbDevice u = d.getDevice(); String n = u.getProductName(); int v = u.getVendorId(); try { a.put(new JSONObject().put("id", u.getDeviceName()).put("name", n == null || n.trim().isEmpty() ? "USB-Gerät" : n.trim()).put("esp", v == 0x303a || v == 0x10c4 || v == 0x1a86)); } catch (JSONException ignored) { } }
        try { out.send(new JSONObject().put("ev", "ports").put("l", a)); } catch (JSONException ignored) { }
    }
    private UsbSerialDriver find(String id) { for (UsbSerialDriver d : UsbSerialProber.getDefaultProber().findAllDrivers(um)) if (d.getDevice().getDeviceName().equals(id)) return d; return null; }

    void open(String id) {
        UsbSerialDriver d = um == null ? null : find(id); if (d == null) { state("closed", "", "Das USB-Gerät ist nicht mehr da."); return; } state("connecting", "usb", null);
        if (um.hasPermission(d.getDevice())) { connect(d); return; }
        int fl = Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0; um.requestPermission(d.getDevice(), PendingIntent.getBroadcast(cx, 0, new Intent(ASK).setPackage(cx.getPackageName()), fl));
    }
    private final BroadcastReceiver asked = new BroadcastReceiver() { @SuppressWarnings("deprecation") @Override public void onReceive(Context c, Intent i) { UsbDevice u = i.getParcelableExtra(UsbManager.EXTRA_DEVICE); UsbSerialDriver d = u == null ? null : find(u.getDeviceName()); if (d != null && um.hasPermission(u)) connect(d); else state("closed", "", "Ohne USB-Erlaubnis geht es nicht. Tippe noch einmal auf das Gerät und bestätige."); } };
    private final BroadcastReceiver gone = new BroadcastReceiver() { @SuppressWarnings("deprecation") @Override public void onReceive(Context c, Intent i) { UsbDevice u = i.getParcelableExtra(UsbManager.EXTRA_DEVICE); if (port != null && u != null && u.getDeviceName().equals(port.getDevice().getDeviceName())) close("ESP32 abgezogen"); ports(); } };

    private void connect(UsbSerialDriver d) {
        shut(); UsbDeviceConnection c = um.openDevice(d.getDevice()); if (c == null) { state("closed", "", "Das USB-Gerät ließ sich nicht öffnen."); return; } UsbSerialPort p = d.getPorts().get(0);
        try { p.open(c); p.setParameters(115200, 8, UsbSerialPort.STOPBITS_1, UsbSerialPort.PARITY_NONE); try { p.setDTR(false); p.setRTS(false); } catch (IOException | UnsupportedOperationException ignored) { } port = p; synchronized (buf) { buf.setLength(0); } io = new SerialInputOutputManager(p, this); io.start(); state("open", "usb", null); }
        catch (IOException e) { try { p.close(); } catch (IOException ignored) { } port = null; state("closed", "", "Verbindung fehlgeschlagen: " + e.getMessage()); }
    }
    @Override public void onNewData(byte[] b) {
        JSONArray l = null; synchronized (buf) { buf.append(new String(b, StandardCharsets.ISO_8859_1)); int i; while ((i = buf.indexOf("\n")) >= 0) { String s = buf.substring(0, i).trim(); buf.delete(0, i + 1); if (s.startsWith("{")) { if (l == null) l = new JSONArray(); l.put(s); } } if (buf.length() > 8192) buf.setLength(0); }
        if (l != null) try { out.send(new JSONObject().put("ev", "espLines").put("l", l)); } catch (JSONException ignored) { }
    }
    @Override public void onRunError(Exception e) { if (port != null) close("USB-Verbindung getrennt"); }

    void send(String line) {
        if (line.length() > 400) return; UsbSerialPort p = port; Network n = net;
        ex.execute(() -> { try { if (p != null) p.write((line + "\n").getBytes(StandardCharsets.US_ASCII), 1000); else if (n != null) { String r = http(n, "/api/cmd", line); out.send(new JSONObject().put("ev", "espLines").put("l", new JSONArray().put(r))); } } catch (IOException | JSONException ignored) { } });
    }

    /** WLAN: gezielt ueber das Netz des ESP32, auch wenn Android sonst mobile Daten bevorzugt */
    void wifi() {
        shut(); state("connecting", "wifi", null); ConnectivityManager cm = cx.getSystemService(ConnectivityManager.class); Network f = null;
        for (Network n : cm.getAllNetworks()) { LinkProperties p = cm.getLinkProperties(n); if (p != null) for (LinkAddress a : p.getLinkAddresses()) if (String.valueOf(a.getAddress().getHostAddress()).startsWith("192.168.4.")) f = n; }
        if (f == null) { state("closed", "", "Du bist nicht im WLAN des ESP32. Wähle zuerst das Netz „BLAUZAHN-…“."); return; }
        final Network n = net = f; final int id = ++run;
        new Thread(() -> {
            long seq = 0, boot = -1; int fail = 0; boolean open = false;
            while (id == run) {
                try { JSONObject j = new JSONObject(http(n, "/api/poll?s=" + seq, null)); if (id != run) return; if (!open) { open = true; state("open", "wifi", null); } if (j.getLong("boot") != boot) { boot = j.getLong("boot"); seq = 0; } else seq = j.getLong("seq"); JSONArray l = j.getJSONArray("l"); if (l.length() > 0) out.send(new JSONObject().put("ev", "espLines").put("l", l)); fail = 0; }
                catch (IOException | JSONException e) { if (++fail >= (open ? 5 : 2)) { if (id == run) close(open ? "WLAN-Verbindung zum ESP32 verloren" : "Der ESP32 antwortet nicht."); return; } }
                try { Thread.sleep(fail > 0 ? 1200 : 500); } catch (InterruptedException e) { return; }
            }
        }, "esp-wlan").start();
    }
    private static String http(Network n, String path, String body) throws IOException {
        HttpURLConnection c = (HttpURLConnection) n.openConnection(new URL("http://192.168.4.1" + path)); c.setConnectTimeout(3000); c.setReadTimeout(4000);
        try { if (body != null) { c.setRequestMethod("POST"); c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json"); try (OutputStream o = c.getOutputStream()) { o.write(body.getBytes(StandardCharsets.US_ASCII)); } } if (c.getResponseCode() != 200) throw new IOException("HTTP " + c.getResponseCode()); ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int k; try (InputStream i = c.getInputStream()) { while ((k = i.read(b)) > 0 && o.size() < 1 << 20) o.write(b, 0, k); } return o.toString("UTF-8"); }
        finally { c.disconnect(); }
    }

    private void shut() { run++; net = null; SerialInputOutputManager m = io; UsbSerialPort p = port; io = null; port = null; if (m != null) { m.setListener(null); m.stop(); } if (p != null) try { p.close(); } catch (IOException ignored) { } }
    void close(String msg) { boolean was = port != null || net != null; shut(); if (was || msg != null) state("closed", "", msg); }
    private void state(String s, String via, String msg) { try { JSONObject o = new JSONObject().put("ev", "esp").put("state", s).put("via", via); if (msg != null) o.put("msg", msg); out.send(o); } catch (JSONException ignored) { } }
}
