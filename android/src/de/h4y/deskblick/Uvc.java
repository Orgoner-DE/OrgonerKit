package de.h4y.deskblick;

/** Bruecke zum C-Teil (libuvc/libusb). Alle Aufrufe ausserhalb des Oberflaechen-Fadens. */
final class Uvc {
  private static boolean ok; static { try { System.loadLibrary("usb1.0"); System.loadLibrary("dbuvc"); ok = true; } catch (Throwable t) { android.util.Log.e("DeskBlick", "USB-Video fehlt", t); } }
  static boolean ready() { return ok; }
  /** info: Fehler, Breite, Hoehe, Bilder pro Sekunde, MJPEG (1) oder YUY2 (0) */
  static native long open(int fd, int[] info); static native int next(long h, byte[] out, int ms); static native void close(long h);
  private Uvc() {}
}
