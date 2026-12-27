package de.h4y.deskblick;

import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.hardware.usb.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.ByteArrayOutputStream;

/** Zeigt das Bild vom HDMI-Eingang (USB-Video) im Vollbild. Tippen blendet die Leiste ein. */
public final class UvcActivity extends Activity implements SurfaceHolder.Callback {
  static final String ALLOW = "de.h4y.deskblick.USB"; SurfaceView view; TextView msg; LinearLayout bar; Button again; volatile boolean run; volatile SurfaceHolder holder; Thread worker; final Handler ui = new Handler(Looper.getMainLooper()); int waited; boolean asked, shown;

  @Override protected void onCreate(Bundle b) {
    super.onCreate(b); getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON); FrameLayout f = new FrameLayout(this); f.setBackgroundColor(Color.BLACK); view = new SurfaceView(this); view.getHolder().addCallback(this); f.addView(view, new FrameLayout.LayoutParams(-1, -1, Gravity.CENTER)); int d = (int) getResources().getDisplayMetrics().density;
    msg = new TextView(this); msg.setTextColor(0xfff4f1ff); msg.setTextSize(18); msg.setGravity(Gravity.CENTER); msg.setPadding(32 * d, 16 * d, 32 * d, 16 * d); bar = new LinearLayout(this); bar.setOrientation(LinearLayout.VERTICAL); bar.setGravity(Gravity.CENTER); bar.setBackgroundColor(0xcc1a1536); bar.setPadding(16 * d, 16 * d, 16 * d, 16 * d); bar.addView(msg); LinearLayout row = new LinearLayout(this); row.setGravity(Gravity.CENTER);
    again = new Button(this); again.setText("Noch mal versuchen"); again.setAllCaps(false); again.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { stop(); asked = false; begin(); } }); Button back = new Button(this); back.setText("Zurück"); back.setAllCaps(false); back.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { finish(); } }); row.addView(again); row.addView(back); bar.addView(row); f.addView(bar, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));
    f.setOnClickListener(new View.OnClickListener() { public void onClick(View v) { if (shown) bar.setVisibility(bar.getVisibility() == View.VISIBLE ? View.GONE : View.VISIBLE); } }); setContentView(f);
  }
  @Override protected void onResume() { super.onResume(); getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION); begin(); }
  @Override protected void onStop() { super.onStop(); ui.removeCallbacksAndMessages(null); stop(); }
  void say(final String t) { ui.post(new Runnable() { public void run() { shown = false; msg.setText(t); bar.setVisibility(View.VISIBLE); } }); }

  /** Erst Kamera-Recht (verlangt Android fuer USB-Video), dann Zugriff auf das Geraet, dann los. */
  void begin() {
    if (run) return; if (!Uvc.ready()) { say("Der USB-Teil passt nicht zu diesem Handy."); return; } UsbDevice d = device(); if (d == null) { say("Der HDMI-Eingang ist nicht mehr angesteckt."); return; }
    if (checkSelfPermission("android.permission.CAMERA") != PackageManager.PERMISSION_GRANTED) { say("Android verlangt hier das Kamera-Recht, weil der Adapter als Kamera gilt."); if (!asked) { asked = true; requestPermissions(new String[] { "android.permission.CAMERA" }, 1); } return; }
    UsbManager m = Usb.man(this); if (m.hasPermission(d)) { start(d); return; } say("Bitte den Zugriff auf „" + Usb.name(d) + "“ erlauben."); m.requestPermission(d, PendingIntent.getBroadcast(this, 0, new Intent(ALLOW).setPackage(getPackageName()), Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0)); waited = 0; ui.postDelayed(poll, 300);
  }
  UsbDevice device() { UsbDevice d = Usb.find(this, getIntent().getStringExtra("id")); return d != null ? d : Usb.find(this, null); }
  final Runnable poll = new Runnable() { public void run() { UsbDevice d = device(); if (d == null) { say("Der HDMI-Eingang ist nicht mehr angesteckt."); return; } if (Usb.man(UvcActivity.this).hasPermission(d)) { start(d); return; } if (++waited < 200) ui.postDelayed(this, 300); } };
  @Override public void onRequestPermissionsResult(int c, String[] p, int[] r) { if (r.length > 0 && r[0] == PackageManager.PERMISSION_GRANTED) begin(); }

  synchronized void start(final UsbDevice d) { if (run) return; run = true; say("Bild wird geholt …"); worker = new Thread("hdmi") { public void run() { try { loop(d); } catch (Throwable t) { android.util.Log.e("DeskBlick", "HDMI", t); say("Das Bild ist abgebrochen. Adapter einmal ab- und wieder anstecken."); } finally { run = false; } } }; worker.start(); }
  void stop() { run = false; Thread w = worker; worker = null; if (w != null && w != Thread.currentThread()) try { w.join(3000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
  void loop(UsbDevice d) throws Exception {
    UsbDeviceConnection c = Usb.man(this).openDevice(d); if (c == null) { say("Android gibt den Adapter nicht frei. Einmal ab- und wieder anstecken."); return; } int[] info = new int[5]; long h = 0;
    try {
      h = Uvc.open(c.getFileDescriptor(), info); if (h == 0) { say(info[0] == 2 ? "Dieser Adapter liefert kein Format, das DeskBlick kennt." : info[0] == 3 ? "Der Adapter startet nicht. Einmal ab- und wieder anstecken." : "Kein Zugriff auf den Adapter. Einmal ab- und wieder anstecken."); return; }
      final int w = info[1], hh = info[2]; byte[] buf = new byte[Math.max(1 << 20, info[4] == 1 ? w * hh / 2 : w * hh * 2)]; BitmapFactory.Options o = new BitmapFactory.Options(); o.inMutable = true; o.inPreferredConfig = Bitmap.Config.ARGB_8888; Paint paint = new Paint(Paint.FILTER_BITMAP_FLAG); long last = SystemClock.uptimeMillis(); boolean first = true; ByteArrayOutputStream jp = new ByteArrayOutputStream(); Rect to = new Rect();
      while (run) {
        int n = Uvc.next(h, buf, 500); if (n < 0) { buf = new byte[-n + (-n >> 2)]; continue; } if (n == 0) { if (SystemClock.uptimeMillis() - last > 4000) { last = SystemClock.uptimeMillis(); first = true; if (device() == null) { say("Der HDMI-Eingang wurde abgezogen."); return; } say("Der Adapter ist da, liefert aber kein Bild. Ist der HP an und das HDMI-Kabel fest?"); } continue; } last = SystemClock.uptimeMillis();
        byte[] src = buf; int len = n; if (info[4] == 0) { jp.reset(); new YuvImage(buf, ImageFormat.YUY2, w, hh, null).compressToJpeg(new Rect(0, 0, w, hh), 90, jp); src = jp.toByteArray(); len = src.length; }
        Bitmap bm; try { bm = BitmapFactory.decodeByteArray(src, 0, len, o); } catch (IllegalArgumentException e) { o.inBitmap = null; bm = BitmapFactory.decodeByteArray(src, 0, len, o); } if (bm == null) continue; o.inBitmap = bm; SurfaceHolder sh = holder; if (sh == null) continue;
        Canvas cv = null; try { cv = sh.getSurface().lockHardwareCanvas(); } catch (RuntimeException e) { continue; } if (cv == null) continue;
        try { float k = Math.min(cv.getWidth() / (float) bm.getWidth(), cv.getHeight() / (float) bm.getHeight()); int bw = Math.round(bm.getWidth() * k), bh = Math.round(bm.getHeight() * k), x = (cv.getWidth() - bw) / 2, y = (cv.getHeight() - bh) / 2; to.set(x, y, x + bw, y + bh); cv.drawColor(Color.BLACK); cv.drawBitmap(bm, null, to, paint); } finally { try { sh.getSurface().unlockCanvasAndPost(cv); } catch (IllegalStateException e) { /* Fenster gerade zu */ } }
        if (first) { first = false; final String t = w + " × " + hh + ", " + info[3] + " Bilder pro Sekunde"; ui.post(new Runnable() { public void run() { msg.setText(t); bar.setVisibility(View.GONE); shown = true; } }); }
      }
    } finally { if (h != 0) Uvc.close(h); c.close(); }
  }
  @Override public void surfaceCreated(SurfaceHolder h) { holder = h; } @Override public void surfaceChanged(SurfaceHolder h, int f, int w, int hh) { holder = h; } @Override public void surfaceDestroyed(SurfaceHolder h) { holder = null; }
}
