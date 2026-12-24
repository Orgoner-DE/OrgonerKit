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
    private TextView big, sub, mute, tone, upd;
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
