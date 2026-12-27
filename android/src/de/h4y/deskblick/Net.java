package de.h4y.deskblick;

import android.util.Base64;
import java.io.*;
import java.net.*;
import java.util.*;
import org.json.*;

/** Verbindung zum HP. Nur Adressen aus dem eigenen Netz. */
final class Net {
  static final int DISCOVERY_PORT = 47801; static final String ASK = "DESKBLICK?1";
  static boolean local(String a) {
    if (a == null || !a.matches("\\d{1,3}(\\.\\d{1,3}){3}")) return false; String[] s = a.split("\\."); int[] p = new int[4]; for (int i = 0; i < 4; i++) { p[i] = Integer.parseInt(s[i]); if (p[i] > 255) return false; }
    return p[0] == 10 || p[0] == 127 || (p[0] == 192 && p[1] == 168) || (p[0] == 172 && p[1] >= 16 && p[1] <= 31) || (p[0] == 169 && p[1] == 254);
  }
  static JSONObject request(JSONObject a) throws Exception {
    String ip = a.getString("ip"), path = a.getString("path"), token = a.isNull("token") ? null : a.optString("token", null); int port = a.getInt("port"), ms = Math.min(20000, a.optInt("timeout", 8000)); if (!local(ip) || port < 1 || port > 65535 || !path.startsWith("/api/")) throw new IOException("Die Adresse gehört nicht zum eigenen Netz.");
    HttpURLConnection c = (HttpURLConnection) new URL("http", ip, port, path).openConnection(Proxy.NO_PROXY);
    try {
      c.setConnectTimeout(Math.min(ms, 5000)); c.setReadTimeout(ms); c.setInstanceFollowRedirects(false); c.setUseCaches(false); if (token != null) c.setRequestProperty("Authorization", "Bearer " + token);
      if ("POST".equals(a.optString("method"))) { byte[] b = (a.isNull("body") ? "{}" : a.get("body").toString()).getBytes("UTF-8"); c.setRequestMethod("POST"); c.setDoOutput(true); c.setRequestProperty("Content-Type", "application/json"); c.setFixedLengthStreamingMode(b.length); OutputStream o = c.getOutputStream(); o.write(b); o.close(); }
      int code = c.getResponseCode(); InputStream i = code >= 400 ? c.getErrorStream() : c.getInputStream(); byte[] d = i == null ? new byte[0] : all(i, 30 << 20); String type = String.valueOf(c.getContentType()); JSONObject r = new JSONObject().put("status", code);
      if (type.contains("json")) { String t = new String(d, "UTF-8"); try { r.put("json", new JSONTokener(t).nextValue()); } catch (JSONException e) { r.put("json", JSONObject.NULL); } } else r.put("bytes", Base64.encodeToString(d, Base64.NO_WRAP)); return r;
    } catch (SocketTimeoutException e) { throw new IOException("Der HP antwortet nicht."); } catch (ConnectException e) { throw new IOException("Der HP ist nicht erreichbar."); } catch (NoRouteToHostException e) { throw new IOException("Der HP ist nicht erreichbar."); } catch (SocketException e) { throw new IOException("Die Verbindung zum HP ist abgerissen."); } finally { c.disconnect(); }
  }
  static byte[] all(InputStream i, int max) throws IOException { ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[32768]; int n; try { while ((n = i.read(b)) > 0) { o.write(b, 0, n); if (o.size() > max) throw new IOException("Antwort zu groß."); } } finally { i.close(); } return o.toByteArray(); }
  static JSONArray discover() throws Exception {
    Map<String, JSONObject> found = new LinkedHashMap<String, JSONObject>(); DatagramSocket s = new DatagramSocket();
    try {
      s.setBroadcast(true); s.setSoTimeout(250); Set<InetAddress> to = new LinkedHashSet<InetAddress>(); to.add(InetAddress.getByName("255.255.255.255")); for (NetworkInterface n : Collections.list(NetworkInterface.getNetworkInterfaces())) if (n.isUp() && !n.isLoopback()) for (InterfaceAddress x : n.getInterfaceAddresses()) if (x.getBroadcast() != null) to.add(x.getBroadcast());
      byte[] q = ASK.getBytes("US-ASCII"), b = new byte[2048]; long t0 = System.currentTimeMillis(), asked = 0;
      while (System.currentTimeMillis() - t0 < 1800) {
        if (System.currentTimeMillis() - asked > 600) { asked = System.currentTimeMillis(); for (InetAddress x : to) try { s.send(new DatagramPacket(q, q.length, x, DISCOVERY_PORT)); } catch (IOException e) { /* Netz ohne Rundruf */ } }
        DatagramPacket p = new DatagramPacket(b, b.length); try { s.receive(p); } catch (SocketTimeoutException e) { continue; } String ip = p.getAddress().getHostAddress(); if (!local(ip)) continue;
        try { JSONObject o = new JSONObject(new String(b, 0, p.getLength(), "UTF-8")); if ("deskblick".equals(o.optString("app"))) found.put(o.getString("id"), new JSONObject().put("id", o.getString("id")).put("name", o.optString("name")).put("model", o.optString("model")).put("version", o.optString("version")).put("ip", ip).put("port", o.getInt("port"))); } catch (JSONException e) { /* fremde Antwort */ }
      }
    } finally { s.close(); } return new JSONArray(found.values());
  }
  private Net() {}
}
