package de.h4y.deskblick;

import android.content.Context;
import android.hardware.usb.*;
import org.json.*;

/** Was haengt am USB-C-Anschluss des Handys? Verteiler selbst zeigt Android Apps nicht an, nur die Geraete daran. */
final class Usb {
  static UsbManager man(Context c) { return (UsbManager) c.getSystemService(Context.USB_SERVICE); }
  static boolean video(UsbDevice d) { for (int i = 0; i < d.getInterfaceCount(); i++) if (d.getInterface(i).getInterfaceClass() == UsbConstants.USB_CLASS_VIDEO) return true; return false; }
  static UsbDevice find(Context c, String id) { UsbManager m = man(c); if (m == null) return null; UsbDevice first = null; for (UsbDevice d : m.getDeviceList().values()) if (video(d)) { if (d.getDeviceName().equals(id)) return d; if (first == null) first = d; } return id == null ? first : null; }
  static String name(UsbDevice d) { String n = d.getProductName(); if (n == null || n.trim().isEmpty()) n = d.getManufacturerName(); return n == null || n.trim().isEmpty() ? (video(d) ? "HDMI-Eingang" : "USB-Gerät") : n.trim(); }
  static JSONArray list(Context c) throws JSONException { JSONArray r = new JSONArray(); UsbManager m = man(c); if (m != null) for (UsbDevice d : m.getDeviceList().values()) r.put(new JSONObject().put("id", d.getDeviceName()).put("name", name(d)).put("video", video(d))); return r; }
  private Usb() {}
}
