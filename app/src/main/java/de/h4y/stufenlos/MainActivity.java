package de.h4y.stufenlos;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.Locale;

public class MainActivity extends Activity implements Engine.Listener {
    private Engine en;
    private FaderView fader;
    private TextView big, sub, mute, tone, upd, auto, sys;
    private final Tone tt = new Tone();
    private int newRun, pendingRun;

    private final BroadcastReceiver stopped = new BroadcastReceiver() {
        @Override public void onReceive(Context c, Intent i) { finishAndRemoveTask(); }
    };

    static String percent(float p) { return String.format(Locale.GERMANY, "%.1f %%", p * 100); }

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        setVolumeControlStream(AudioManager.STREAM_MUSIC);
        en = Engine.get(this);
        build();
        IntentFilter f = new IntentFilter(VolumeService.ACTION_STOPPED);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(stopped, f, RECEIVER_NOT_EXPORTED);
        else registerReceiver(stopped, f);
        if (Build.VERSION.SDK_INT >= 33 && b == null
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 1);
        check(false);
    }

    private void build() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        int m = Ui.dp(this, 18);
        root.setPadding(m, Ui.dp(this, 14), m, Ui.dp(this, 14));
        root.setBackgroundColor(Ui.BG);

        LinearLayout head = Ui.row(this);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.addView(Ui.mono(this, "STUFENLOS", 16, Ui.CYAN), new LinearLayout.LayoutParams(0, -2, 1));
        TextView end = Ui.button(this, "BEENDEN", Ui.DIM, v -> startService(
                new Intent(this, VolumeService.class).setAction(VolumeService.STOP)));
        end.setMinHeight(Ui.dp(this, 44));
        head.addView(end, new LinearLayout.LayoutParams(-2, -2));
        root.addView(head);

        big = Ui.mono(this, "", 52, Ui.TEXT);
        big.setLetterSpacing(0);
        big.setGravity(Gravity.CENTER);
        big.setPadding(0, Ui.dp(this, 10), 0, 0);
        root.addView(big, new LinearLayout.LayoutParams(-1, -2));
        sub = Ui.text(this, "", 14, Ui.DIM, false);
        sub.setGravity(Gravity.CENTER);
        sub.setMinLines(2);
        root.addView(sub, new LinearLayout.LayoutParams(-1, -2));

        fader = new FaderView(this);
        fader.setOnMove(p -> en.setPos(p));
        root.addView(fader, new LinearLayout.LayoutParams(-1, 0, 1));

        LinearLayout r1 = Ui.row(this);
        cell(r1, Ui.button(this, "− 0,1", Ui.CYAN, v -> en.step(-0.001f)));
        mute = Ui.button(this, "STUMM", Ui.MAGENTA, v -> en.toggleMute());
        cell(r1, mute);
        cell(r1, Ui.button(this, "+ 0,1", Ui.CYAN, v -> en.step(0.001f)));
        root.addView(r1);

        LinearLayout r2 = Ui.row(this);
        tone = Ui.button(this, "TESTTON", Ui.DIM, v -> { if (tt.playing()) tt.stop(); else tt.start(); toneLabel(); });
        cell(r2, tone);
        upd = Ui.button(this, "UPDATE SUCHEN", Ui.DIM, v -> { if (newRun > 0) offer(); else check(true); });
        cell(r2, upd);
        root.addView(r2);

        LinearLayout r4 = Ui.row(this);
        sys = Ui.button(this, "", Ui.DIM, v -> takeover());
        cell(r4, sys);
        root.addView(r4);

        LinearLayout r3 = Ui.row(this);
        auto = Ui.button(this, "", Ui.DIM, v -> autostart());
        cell(r3, auto);
        root.addView(r3);

        TextView ver = Ui.text(this, "Version " + BuildConfig.VERSION_NAME + "  ·  2HARD4YOU // Mittelthüringen 777", 12, Ui.DIM, false);
        ver.setGravity(Gravity.CENTER);
        ver.setPadding(0, Ui.dp(this, 10), 0, 0);
        root.addView(ver, new LinearLayout.LayoutParams(-1, -2));
        setContentView(root);
    }

    private void cell(LinearLayout row, TextView v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(this, 50), 1);
        int g = Ui.dp(this, 4);
        lp.setMargins(g, g, g, g);
        v.setPadding(g, 0, g, 0);
        row.addView(v, lp);
    }

    @Override protected void onStart() {
        super.onStart();
        VolumeService.start(this);
        en.start();
        en.add(this);
        onVolume();
    }

    @Override protected void onResume() {
        super.onResume();
        autoLabel();
        sysLabel();
        if (pendingRun > 0 && getPackageManager().canRequestPackageInstalls()) {
            Updater.download(this, pendingRun);
            pendingRun = 0;
        }
    }

    @Override protected void onStop() {
        en.remove(this);
        tt.stop();
        toneLabel();
        super.onStop();
    }

    @Override protected void onDestroy() {
        unregisterReceiver(stopped);
        super.onDestroy();
    }

    private void toneLabel() { tone.setText(tt.playing() ? "TON STOPPEN" : "TESTTON"); }

    @Override public void onVolume() {
        float p = en.pos();
        if (!fader.dragging()) fader.setPos(p);
        big.setText(p <= 0 ? "STUMM" : percent(p));
        mute.setText(p <= 0 ? "TON AN" : "STUMM");
        String s;
        if (en.limited()) s = "Android lässt es hier nicht lauter zu (Gehörschutz).";
        else if (en.fxKind() == Engine.FX_NONE) s = "Feinregelung wird auf diesem Gerät blockiert – es läuft nur in Android-Stufen.";
        else s = String.format(Locale.GERMANY, "Android-Stufe %d von %d, fein abgesenkt um %.1f dB",
                    en.index(), en.maxIndex(), Math.abs(en.gainDb()));
        sub.setText(s);
        sub.setTextColor(en.limited() || en.fxKind() == Engine.FX_NONE ? Ui.WARN : Ui.DIM);
    }

    /** Lautstärketasten regeln in der App fein (1 %) statt in groben Stufen. */
    @Override public boolean onKeyDown(int k, KeyEvent e) {
        if (k == KeyEvent.KEYCODE_VOLUME_UP) { en.step(0.01f); return true; }
        if (k == KeyEvent.KEYCODE_VOLUME_DOWN) { en.step(-0.01f); return true; }
        return super.onKeyDown(k, e);
    }

    @Override public boolean onKeyUp(int k, KeyEvent e) {
        return k == KeyEvent.KEYCODE_VOLUME_UP || k == KeyEvent.KEYCODE_VOLUME_DOWN || super.onKeyUp(k, e);
    }

    // ---- Systemweite Übernahme ----

    private void sysLabel() {
        boolean on = KeyService.enabled(this);
        int c = on ? Ui.OK : Ui.WARN;
        sys.setText(on ? "SYSTEM: ÜBERNOMMEN" : "SYSTEM ÜBERNEHMEN");
        sys.setTextColor(c);
        sys.setBackground(Ui.frame(this, (c & 0x00FFFFFF) | 0x18000000, c, 4));
    }

    private void takeover() {
        Intent page = new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS);
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle("System übernehmen");
        if (KeyService.enabled(this)) {
            d.setMessage("Die Lautstärketasten steuern jetzt überall Stufenlos, der Regler liegt über allen Apps. Bei Anrufen, Wecker und Kamera bleiben die Tasten normal.")
                    .setPositiveButton("OK", null)
                    .setNegativeButton("Ausschalten", (x, w) -> open(page));
        } else {
            d.setMessage("Schalte in der nächsten Liste „Stufenlos“ ein (bei Xiaomi unter „Heruntergeladene Apps“). Dann gehören die Lautstärketasten in allen Apps dem stufenlosen Regler.\n\n"
                            + "Die App sieht dabei nur die Lautstärketasten, keine Bildschirminhalte.\n\n"
                            + "Ist der Schalter grau? Dann in der App-Info oben rechts auf ⋮ und „Eingeschränkte Einstellungen zulassen“.")
                    .setPositiveButton("Einschalten", (x, w) -> open(page))
                    .setNeutralButton("App-Info", (x, w) -> open(new Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + getPackageName()))))
                    .setNegativeButton("Später", null);
        }
        d.show();
    }

    // ---- Autostart ----

    private static final String MIUI = "com.miui.securitycenter";

    private boolean batteryFree() {
        return getSystemService(android.os.PowerManager.class).isIgnoringBatteryOptimizations(getPackageName());
    }

    private Intent miuiPage() {
        Intent i = new Intent().setClassName(MIUI, "com.miui.permcenter.autostart.AutoStartManagementActivity");
        // Intent.resolveActivity() prüft bei festem Ziel nicht, ob es das Ziel gibt – der PackageManager schon
        return getPackageManager().resolveActivity(i, 0) == null ? null : i;
    }

    private android.content.SharedPreferences sp() { return getSharedPreferences("stufenlos", MODE_PRIVATE); }

    private boolean autoReady() {
        return batteryFree() && (miuiPage() == null || sp().getBoolean("miui", false));
    }

    private void autoLabel() {
        boolean on = VolumeService.autostart(this), ok = autoReady();
        auto.setText(!on ? "AUTOSTART: AUS" : ok ? "AUTOSTART: AN" : "AUTOSTART EINRICHTEN");
        int c = !on ? Ui.DIM : ok ? Ui.OK : Ui.WARN;
        auto.setTextColor(c);
        auto.setBackground(Ui.frame(this, (c & 0x00FFFFFF) | 0x18000000, c, 4));
    }

    private void autostart() {
        if (!VolumeService.autostart(this)) {
            sp().edit().putBoolean("auto", true).apply();
            autoLabel();
            if (autoReady()) return;
        }
        AlertDialog.Builder d = new AlertDialog.Builder(this).setTitle("Autostart");
        if (!batteryFree()) {
            d.setMessage("Damit Android die Regelung im Hintergrund nicht beendet, erlaube im nächsten Fenster den Betrieb ohne Akku-Beschränkung. Die App selbst verbraucht dabei so gut wie nichts.")
                    .setPositiveButton("Weiter", (x, w) -> open(new Intent(
                            Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + getPackageName()))));
        } else if (!autoReady()) {
            d.setMessage("Noch ein Schritt: Schalte in der nächsten Liste „Stufenlos“ ein. Ohne das blockiert HyperOS den Start nach dem Neustart.")
                    .setPositiveButton("Liste öffnen", (x, w) -> {
                        sp().edit().putBoolean("miui", true).apply();
                        open(miuiPage());
                    });
        } else {
            d.setMessage("Stufenlos startet nach jedem Handy-Neustart von selbst im Hintergrund und stellt deine Lautstärke wieder her.")
                    .setPositiveButton("OK", null);
            if (miuiPage() != null) d.setNeutralButton("HyperOS-Liste", (x, w) -> open(miuiPage()));
        }
        d.setNegativeButton("Ausschalten", (x, w) -> { sp().edit().putBoolean("auto", false).apply(); autoLabel(); }).show();
    }

    private void open(Intent i) {
        try { startActivity(i); } catch (Exception e) {
            Toast.makeText(this, "Diese Einstellung lässt sich hier nicht öffnen.", Toast.LENGTH_LONG).show();
        }
    }

    // ---- Update ----

    private void check(boolean loud) {
        if (loud) upd.setText("SUCHE …");
        new Thread(() -> {
            int run = 0;
            boolean fail = false;
            try { run = Updater.latest(); } catch (Exception e) { fail = true; }
            final int r = run;
            final boolean f = fail;
            runOnUiThread(() -> {
                if (isFinishing() || isDestroyed()) return;
                if (r > Updater.installed()) {
                    newRun = r;
                    upd.setText("UPDATE 1.0." + r);
                    upd.setTextColor(Ui.OK);
                    upd.setBackground(Ui.frame(this, 0x1839FF88, Ui.OK, 4));
                    if (loud) offer();
                } else {
                    upd.setText("UPDATE SUCHEN");
                    if (loud) Toast.makeText(this, f ? "Keine Verbindung zu GitHub." : "Du hast die neueste Version.", Toast.LENGTH_SHORT).show();
                }
            });
        }).start();
    }

    private void offer() {
        new AlertDialog.Builder(this)
                .setTitle("Neue Version 1.0." + newRun)
                .setMessage("Installiert ist " + BuildConfig.VERSION_NAME + ". Deine Einstellungen bleiben erhalten.")
                .setPositiveButton("Aktualisieren", (d, w) -> {
                    if (getPackageManager().canRequestPackageInstalls()) { Updater.download(this, newRun); return; }
                    pendingRun = newRun;
                    Toast.makeText(this, "Bitte einmal erlauben, dann zurück – der Download startet von selbst.", Toast.LENGTH_LONG).show();
                    try {
                        startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
                    } catch (Exception ignored) {}
                })
                .setNegativeButton("Später", null)
                .show();
    }
}
