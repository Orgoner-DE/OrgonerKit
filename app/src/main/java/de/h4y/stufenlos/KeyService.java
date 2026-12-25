package de.h4y.stufenlos;

import android.accessibilityservice.AccessibilityService;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.hardware.camera2.CameraManager;
import android.media.AudioAttributes;
import android.media.AudioManager;
import android.media.AudioPlaybackConfiguration;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityEvent;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.HashSet;
import java.util.Set;

/**
 * Systemweite Übernahme: fängt die Lautstärketasten vor Android ab und zeigt den eigenen Regler über allen Apps.
 * Liest keine Bildschirminhalte. Läuft nur auf Tastendruck.
 */
public class KeyService extends AccessibilityService implements Engine.Listener {
    private final Handler h = new Handler(Looper.getMainLooper());
    private final Set<String> cams = new HashSet<>();
    private Engine en;
    private AudioManager am;
    private WindowManager wm;
    private LinearLayout panel;
    private FaderView fader;
    private TextView num, mute;
    private boolean shown;
    private int held, ticks;

    private final Runnable hide = this::hidePanel;
    private final Runnable repeat = new Runnable() {
        @Override public void run() {
            // Not-Halt nach 8 s, falls das Loslassen verloren geht
            if (held == 0 || ++ticks > 200) { held = 0; return; }
            step(ticks < 15 ? 0.005f : 0.01f);
            h.postDelayed(this, 40);
        }
    };
    private final CameraManager.AvailabilityCallback camCb = new CameraManager.AvailabilityCallback() {
        @Override public void onCameraUnavailable(String id) { cams.add(id); }
        @Override public void onCameraAvailable(String id) { cams.remove(id); }
    };

    static boolean enabled(Context c) {
        String s = Settings.Secure.getString(c.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        if (s == null) return false;
        ComponentName me = new ComponentName(c, KeyService.class);
        for (String x : s.split(":")) if (me.equals(ComponentName.unflattenFromString(x))) return true;
        return false;
    }

    @Override protected void onServiceConnected() {
        en = Engine.get(this);
        am = getSystemService(AudioManager.class);
        wm = getSystemService(WindowManager.class);
        try { getSystemService(CameraManager.class).registerAvailabilityCallback(camCb, h); } catch (Exception ignored) {}
        if (panel == null) buildPanel();
        if (VolumeService.wanted(this)) {
            en.start();
            try { VolumeService.start(this); } catch (Exception ignored) {}
        }
    }

    @Override protected boolean onKeyEvent(KeyEvent e) {
        int k = e.getKeyCode();
        if (k != KeyEvent.KEYCODE_VOLUME_UP && k != KeyEvent.KEYCODE_VOLUME_DOWN) return false;
        if (e.getAction() == KeyEvent.ACTION_UP) {
            if (held != k) return false;
            held = 0;
            h.removeCallbacks(repeat);
            return true;
        }
        if (en == null || !ours()) return false;
        boolean first = held != k;
        held = k;
        if (!first) return true;
        ticks = 0;
        h.removeCallbacks(repeat);
        step(0.01f);
        h.postDelayed(repeat, 350);
        return true;
    }

    /** Anruf, Klingeln, Wecker und Kamera (Auslöser) behalten ihre normalen Tasten. */
    private boolean ours() {
        if (!VolumeService.wanted(this) || am.getMode() != AudioManager.MODE_NORMAL || !cams.isEmpty()) return false;
        for (AudioPlaybackConfiguration c : am.getActivePlaybackConfigurations()) {
            int u = c.getAudioAttributes().getUsage();
            if (u == AudioAttributes.USAGE_ALARM || u == AudioAttributes.USAGE_NOTIFICATION_RINGTONE) return false;
        }
        return true;
    }

    private void step(float d) {
        en.step(held == KeyEvent.KEYCODE_VOLUME_DOWN ? -d : d);
        showPanel();
    }

    // ---- Regler über allem ----

    private void buildPanel() {
        panel = new LinearLayout(this) {
            @Override public boolean dispatchTouchEvent(MotionEvent e) {
                if (e.getActionMasked() == MotionEvent.ACTION_OUTSIDE) { if (held == 0) hidePanel(); return true; }
                boolean end = e.getActionMasked() == MotionEvent.ACTION_UP || e.getActionMasked() == MotionEvent.ACTION_CANCEL;
                h.removeCallbacks(hide);
                if (end) h.postDelayed(hide, 2500);
                return super.dispatchTouchEvent(e);
            }
        };
        panel.setOrientation(LinearLayout.VERTICAL);
        panel.setGravity(Gravity.CENTER_HORIZONTAL);
        int p = Ui.dp(this, 8);
        panel.setPadding(p, p, p, p);
        panel.setBackground(Ui.frame(this, 0xF207070D, 0x8800F0FF, 12));
        num = Ui.mono(this, "", 17, Ui.TEXT);
        num.setLetterSpacing(0);
        num.setGravity(Gravity.CENTER);
        panel.addView(num, new LinearLayout.LayoutParams(-1, -2));
        fader = new FaderView(this);
        fader.setCompact();
        fader.setOnMove(v -> en.setPos(v));
        panel.addView(fader, new LinearLayout.LayoutParams(-1, 0, 1));
        mute = small("", Ui.MAGENTA);
        mute.setOnClickListener(v -> en.toggleMute());
        TextView open = small("APP", Ui.CYAN);
        open.setOnClickListener(v -> {
            hidePanel();
            try { startActivity(new Intent(this, MainActivity.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); }
            catch (Exception ignored) {}
        });
    }

    private TextView small(String s, int col) {
        TextView t = Ui.button(this, s, col, null);
        t.setPadding(0, 0, 0, 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 44));
        lp.topMargin = Ui.dp(this, 6);
        panel.addView(t, lp);
        return t;
    }

    private void showPanel() {
        h.removeCallbacks(hide);
        h.postDelayed(hide, 2500);
        if (shown) return;
        int max = getResources().getDisplayMetrics().heightPixels - Ui.dp(this, 32);
        WindowManager.LayoutParams lp = new WindowManager.LayoutParams(
                Ui.dp(this, 92), Math.min(Ui.dp(this, 400), max),
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        lp.gravity = Gravity.END | Gravity.CENTER_VERTICAL;
        lp.x = Ui.dp(this, 10);
        lp.setTitle("Stufenlos-Regler");
        try { wm.addView(panel, lp); } catch (Exception e) { return; }
        shown = true;
        en.add(this);
        onVolume();
    }

    private void hidePanel() {
        h.removeCallbacks(hide);
        if (!shown) return;
        shown = false;
        en.remove(this);
        try { wm.removeViewImmediate(panel); } catch (Exception ignored) {}
    }

    @Override public void onVolume() {
        float p = en.pos();
        num.setText(p <= 0 ? "STUMM" : MainActivity.percent(p));
        num.setTextColor(en.limited() ? Ui.WARN : Ui.TEXT);
        mute.setText(p <= 0 ? "TON AN" : "STUMM");
        if (!fader.dragging()) fader.setPos(p);
    }

    private void end() {
        held = 0;
        h.removeCallbacks(repeat);
        hidePanel();
    }

    @Override public boolean onUnbind(Intent i) {
        end();
        try { getSystemService(CameraManager.class).unregisterAvailabilityCallback(camCb); } catch (Exception ignored) {}
        cams.clear();
        return super.onUnbind(i);
    }

    @Override public void onAccessibilityEvent(AccessibilityEvent e) {}
    @Override public void onInterrupt() { end(); }
}
