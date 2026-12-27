// SPDX-License-Identifier: AGPL-3.0-only
package de.h4y.schichtwerk;

import java.io.*;
import java.net.*;
import java.nio.charset.Charset;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.*;
import java.util.regex.*;
import javax.net.ssl.*;

/** Verbindung zum Bambu-Drucker im eigenen WLAN: suchen (UDP 2021), uebertragen (FTPS 990), starten (MQTT 8883). */
final class Lan {
  interface Pins { String get(String key); void set(String key, String fp); }
  interface Step { void at(String text, int pct); }
  static final class Job { String ip, serial, code, file, commandJson; boolean print; int ftpPort = 990, mqttPort = 8883, wait = 14000; }
  static final Charset U8 = Charset.forName("UTF-8");
  private final SSLContext ctx; private final Pins pins;

  Lan(Pins pins) throws Exception {
    this.pins = pins; ctx = SSLContext.getInstance("TLSv1.2");
    // Der Drucker hat ein eigenes, nicht oeffentlich beglaubigtes Zertifikat. Statt der ueblichen Pruefung wird
    // sein Fingerabdruck beim ersten Kontakt gemerkt und danach bei jeder Verbindung verglichen (connect()).
    ctx.init(null, new TrustManager[] { new X509TrustManager() {
      public void checkClientTrusted(X509Certificate[] c, String a) {} public void checkServerTrusted(X509Certificate[] c, String a) {} public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; } } }, new SecureRandom());
  }
  static String print(Certificate c) throws Exception { StringBuilder b = new StringBuilder(); for (byte x : MessageDigest.getInstance("SHA-256").digest(c.getEncoded())) b.append(b.length() > 0 ? ":" : "").append(String.format("%02X", x & 255)); return b.toString(); }
  static IOException friendly(IOException e, String ip) {
    if (e instanceof ConnectException && String.valueOf(e.getMessage()).contains("refused")) return new IOException("Der Drucker unter " + ip + " nimmt keine Verbindung an. Stimmt die IP-Adresse?");
    if (e instanceof SocketTimeoutException || e instanceof NoRouteToHostException || e instanceof ConnectException) return new IOException("Keine Antwort von " + ip + ". Sind Handy und Drucker im selben WLAN?"); return e;
  }
  /** Meldet nach dem Verbinden den Steuer-Port: Java und Android suchen die zu uebernehmende TLS-Sitzung nach Adresse und Port. */
  private static final class PortSocket extends Socket { int shown; @Override public int getPort() { return shown > 0 ? shown : super.getPort(); } }
  private static PortSocket plain(String ip, int port) throws IOException { PortSocket s = new PortSocket(); try { s.connect(new InetSocketAddress(ip, port), 12000); } catch (IOException e) { try { s.close(); } catch (IOException x) { /* schon zu */ } throw friendly(e, ip); } s.setSoTimeout(30000); return s; }
  private SSLSocket tls(Socket raw, String ip, int cachePort) throws IOException { SSLSocket s = (SSLSocket) ctx.getSocketFactory().createSocket(raw, ip, cachePort, true); s.setEnabledProtocols(new String[] { "TLSv1.2" }); s.startHandshake(); return s; }
  private SSLSocket connect(Job j, int port, String[] fp) throws Exception {
    SSLSocket s; try { s = tls(plain(j.ip, port), j.ip, port); } catch (SSLException e) { throw new IOException("Unter " + j.ip + " antwortet kein Bambu-Drucker."); }
    fp[0] = print(s.getSession().getPeerCertificates()[0]); String known = pins.get(key(j)); if (known != null && !known.equals(fp[0])) { s.close(); throw new IOException("Unter dieser Adresse meldet sich ein anderes Gerät als beim letzten Mal. Zur Sicherheit wurde nichts gesendet."); } return s;
  }
  private static String key(Job j) { return j.serial.isEmpty() ? j.ip : j.serial; }
  private static String line(InputStream in) throws IOException { for (;;) { ByteArrayOutputStream b = new ByteArrayOutputStream(); int c; while ((c = in.read()) >= 0 && c != '\n') if (c != '\r') b.write(c); if (c < 0 && b.size() == 0) throw new IOException("Der Drucker hat die Verbindung beendet."); String s = b.toString("UTF-8"); if (s.matches("\\d{3} .*")) return s; } }
  private static String cmd(OutputStream o, InputStream i, String s, String ok, String msg) throws IOException { o.write((s + "\r\n").getBytes(U8)); o.flush(); String r = line(i); for (String k : ok.split(",")) if (r.startsWith(k)) return r; throw new IOException(msg != null ? msg : "Der Drucker lehnt ab: " + r); }

  private void upload(Job j, File f, Step step) throws Exception {
    String[] fp = new String[1]; SSLSocket c = connect(j, j.ftpPort, fp);
    try {
      InputStream in = new BufferedInputStream(c.getInputStream()); OutputStream out = c.getOutputStream(); line(in); cmd(out, in, "USER bblp", "331,230", null); cmd(out, in, "PASS " + j.code, "230", "Der Zugangscode stimmt nicht."); pins.set(key(j), fp[0]); cmd(out, in, "TYPE I", "200", null); cmd(out, in, "PBSZ 0", "200", null); cmd(out, in, "PROT P", "200", null);
      Matcher m = Pattern.compile("\\((\\d+),(\\d+),(\\d+),(\\d+),(\\d+),(\\d+)\\)").matcher(cmd(out, in, "PASV", "227", null)); if (!m.find()) throw new IOException("Der Drucker öffnet keinen Datenkanal."); int port = Integer.parseInt(m.group(5)) * 256 + Integer.parseInt(m.group(6));
      out.write(("STOR " + j.file + "\r\n").getBytes(U8)); out.flush(); PortSocket raw = plain(j.ip, port); String r = line(in); if (!r.startsWith("150") && !r.startsWith("125")) { raw.close(); throw new IOException(r.matches("55[023].*") ? "Der Drucker kann nicht speichern. Steckt eine Speicherkarte mit freiem Platz drin?" : "Der Drucker lehnt die Datei ab: " + r); }
      // So wird die TLS-Sitzung des Steuerkanals uebernommen; ohne sie lehnt der Drucker den Datenkanal ab.
      raw.shown = j.ftpPort; SSLSocket d = tls(raw, j.ip, j.ftpPort); if (!print(d.getSession().getPeerCertificates()[0]).equals(fp[0])) { d.close(); throw new IOException("Der Datenkanal gehört zu einem anderen Gerät."); }
      long done = 0, all = f.length(); int last = -1; OutputStream o = d.getOutputStream(); InputStream src = new FileInputStream(f); try { byte[] b = new byte[32768]; int n; while ((n = src.read(b)) > 0) { o.write(b, 0, n); done += n; int p = (int) (done * 95 / Math.max(1, all)); if (p != last) step.at("Datei wird übertragen …", last = p); } o.flush(); } finally { src.close(); d.close(); }
      try { c.setSoTimeout(20000); r = line(in); if (!r.startsWith("226") && !r.startsWith("250")) throw new IOException("Die Übertragung wurde nicht bestätigt: " + r); } catch (SocketTimeoutException e) { String z = cmd(out, in, "SIZE " + j.file, "213", "Die Übertragung wurde nicht bestätigt."); if (Long.parseLong(z.substring(4).trim()) != all) throw new IOException("Die Datei ist unvollständig angekommen."); }
      try { out.write("QUIT\r\n".getBytes(U8)); out.flush(); } catch (IOException e) { /* egal */ }
    } finally { c.close(); }
  }
  // ---- MQTT 3.1.1, nur was gebraucht wird
  private static byte[] str(String s) { byte[] b = s.getBytes(U8), r = new byte[b.length + 2]; r[0] = (byte) (b.length >> 8); r[1] = (byte) b.length; System.arraycopy(b, 0, r, 2, b.length); return r; }
  private static void packet(OutputStream o, int type, byte[]... parts) throws IOException { int n = 0; for (byte[] p : parts) n += p.length; ByteArrayOutputStream b = new ByteArrayOutputStream(n + 5); b.write(type); do { int x = n % 128; n /= 128; b.write(n > 0 ? x | 128 : x); } while (n > 0); for (byte[] p : parts) b.write(p); o.write(b.toByteArray()); o.flush(); }
  /** null = angenommen; sonst Hinweistext. */
  private String start(Job j) throws Exception {
    String[] fp = new String[1]; SSLSocket c = connect(j, j.mqttPort, fp); String topic = "device/" + j.serial + "/"; long until = System.currentTimeMillis() + j.wait;
    try {
      DataInputStream in = new DataInputStream(new BufferedInputStream(c.getInputStream())); OutputStream o = c.getOutputStream(); packet(o, 0x10, str("MQTT"), new byte[] { 4, (byte) 0xc2, 0, 60 }, str("schichtwerk-" + Long.toString(System.nanoTime(), 36)), str("bblp"), str(j.code));
      for (;;) {
        long left = until - System.currentTimeMillis(); if (left <= 0) throw new SocketTimeoutException(); c.setSoTimeout((int) left); int t = in.readUnsignedByte(), n = 0, m = 1, x; do { x = in.readUnsignedByte(); n += (x & 127) * m; m *= 128; } while ((x & 128) != 0); if (n > 8000000) throw new IOException("Unerwartete Antwort vom Drucker."); byte[] b = new byte[n]; in.readFully(b);
        if (t >> 4 == 2) { if (b[1] != 0) throw new IOException(b[1] == 4 || b[1] == 5 ? "Der Zugangscode stimmt nicht." : "Der Drucker lehnt die Anmeldung ab (Code " + b[1] + ")."); packet(o, 0x82, new byte[] { 0, 1 }, str(topic + "report"), new byte[] { 0 }); }
        else if (t >> 4 == 9) { if ((b[2] & 255) == 0x80) throw new IOException("Die Seriennummer stimmt nicht."); packet(o, 0x30, str(topic + "request"), j.commandJson.getBytes(U8)); }
        else if (t >> 4 == 3) { int tl = ((b[0] & 255) << 8 | (b[1] & 255)) + 2 + ((t & 6) != 0 ? 2 : 0); String s = new String(b, tl, n - tl, U8); if (!s.contains("\"project_file\"")) continue; Matcher r = Pattern.compile("\"result\"\\s*:\\s*\"([^\"]*)\"").matcher(s); if (!r.find()) continue; if (r.group(1).equalsIgnoreCase("success")) return null; Matcher w = Pattern.compile("\"reason\"\\s*:\\s*\"([^\"]*)\"").matcher(s); throw new IOException("Der Drucker startet nicht: " + (w.find() && !w.group(1).isEmpty() ? w.group(1) : r.group(1))); }
      }
    } catch (SocketTimeoutException e) { return "Die Datei ist auf dem Drucker, er hat den Start aber nicht bestätigt. Prüfe am Drucker, ob „Nur LAN“ und der Entwicklermodus an sind, oder starte die Datei dort von Hand."; } finally { c.close(); }
  }
  /** [0] Text, [1] "1" bei Hinweis. */
  String[] send(Job j, File f, Step step) throws Exception {
    if (!j.ip.matches("\\d{1,3}(\\.\\d{1,3}){3}")) throw new IOException("Die IP-Adresse stimmt nicht."); if ((j.code + j.file + j.serial).matches("(?s).*[\\r\\n].*")) throw new IOException("Unerlaubte Zeichen in den Zugangsdaten."); if (!j.serial.isEmpty() && !j.serial.matches("[A-Za-z0-9]{6,32}")) throw new IOException("Die Seriennummer stimmt nicht.");
    upload(j, f, step); if (!j.print) return new String[] { "Übertragen. Du findest „" + j.file + "“ am Drucker unter den gespeicherten Dateien.", "" }; step.at("Druck wird gestartet …", 97); String w = start(j); return w == null ? new String[] { "Der Drucker hat den Auftrag angenommen und startet.", "" } : new String[] { w, "1" };
  }
  static List<Map<String, String>> discover(int ms, int port) throws IOException {
    Map<String, Map<String, String>> found = new LinkedHashMap<String, Map<String, String>>(); MulticastSocket s = new MulticastSocket(null); s.setReuseAddress(true); s.bind(new InetSocketAddress(port)); long until = System.currentTimeMillis() + ms;
    try { try { s.joinGroup(InetAddress.getByName("239.255.255.250")); } catch (IOException e) { /* Rundruf reicht */ }
      byte[] b = new byte[4096]; for (;;) { long left = until - System.currentTimeMillis(); if (left <= 0) break; s.setSoTimeout((int) left); DatagramPacket p = new DatagramPacket(b, b.length); try { s.receive(p); } catch (SocketTimeoutException e) { break; } Map<String, String> h = new HashMap<String, String>(); for (String l : new String(b, 0, p.getLength(), U8).split("\r?\n")) { int i = l.indexOf(':'); if (i > 0) h.put(l.substring(0, i).trim().toLowerCase(Locale.ROOT), l.substring(i + 1).trim()); }
        String usn = h.get("usn"), nt = h.get("nt") + h.get("st"), loc = h.get("location"); if (usn == null || !nt.toLowerCase(Locale.ROOT).contains("bambulab")) continue; Map<String, String> d = new LinkedHashMap<String, String>(); d.put("serial", usn); d.put("ip", loc != null && loc.matches("\\d{1,3}(\\.\\d{1,3}){3}") ? loc : p.getAddress().getHostAddress()); d.put("name", h.get("devname.bambu.com") == null ? "" : h.get("devname.bambu.com")); d.put("model", h.get("devmodel.bambu.com") == null ? "" : h.get("devmodel.bambu.com")); found.put(usn, d); }
    } finally { s.close(); } return new ArrayList<Map<String, String>>(found.values());
  }
}
