package de.h4y.hoerwaechter;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothDevice;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.ForegroundColorSpan;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.CheckBox;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

public class MainActivity extends Activity {

    private static final String[] TABS = {"Übersicht", "Verlauf", "Hilfe"};
    private boolean advanced;
    private String lastSig = "";
    private int tab = 0;
    private final TextView[] tabViews = new TextView[TABS.length];
    private ScrollView scroll;
    private LinearLayout body;
    private final Handler h = new Handler(Looper.getMainLooper());
    private boolean visible;
    private boolean updateChecked;

    private final Runnable tick = new Runnable() {
        @Override public void run() {
            if (!visible) return;
            if (tab == 0 || tab == 1) {
                String sig = signature();
                if (!sig.equals(lastSig)) render(false);
            }
            h.postDelayed(this, 2000);
        }
    };

    // ------------------------------------------------------------------ Lebenszyklus

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.init(this);
        // Farbverlauf bis hinter Status- und Navigationsleiste
        getWindow().setStatusBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().setNavigationBarColor(android.graphics.Color.TRANSPARENT);
        getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION);
        WatchService.createChannels(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackground(Ui.background());
        root.setFitsSystemWindows(true);

        // Kopf
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 16);
        int p20 = Ui.dp(this, 20);
        head.setPadding(p20, Ui.dp(this, 14), p20, Ui.dp(this, 10));
        head.addView(Ui.text(this, "Hör-Wächter", 30, Ui.TEXT, true));
        root.addView(head);

        // Reiter
        LinearLayout tabs = new LinearLayout(this);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.setMargins(Ui.dp(this, 14), Ui.dp(this, 6), Ui.dp(this, 14), Ui.dp(this, 14));
        tabs.setLayoutParams(tlp);
        int tp = Ui.dp(this, 5);
        tabs.setPadding(tp, tp, tp, tp);
        tabs.setBackground(Ui.glass(this, 26));
        for (int i = 0; i < TABS.length; i++) {
            final int idx = i;
            TextView t = Ui.text(this, TABS[i], 15, Ui.DIM, true);
            t.setSingleLine(true);
            t.setGravity(Gravity.CENTER);
            t.setPadding(0, Ui.dp(this, 12), 0, Ui.dp(this, 12));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1);
            t.setLayoutParams(lp);
            t.setOnClickListener(v -> { tab = idx; render(true); });
            tabViews[i] = t;
            tabs.addView(t);
        }
        scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 28));
        scroll.addView(body, new FrameLayout.LayoutParams(-1, -2));
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(tabs);

        setContentView(root);
        tab = Math.min(getIntent().getIntExtra("tab", 0), TABS.length - 1);
        askPermissions();
        BtState.get(this).connectProxies();
        Sys.init(this);
        Sys.setOnChange(() -> { if (visible && tab == 0) render(false); });
        Sys.tryBind();
        if (Prefs.firstStart(this)) { tuneShown = true; showIntro(); }
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (i.hasExtra("tab")) { tab = Math.min(i.getIntExtra("tab", tab), TABS.length - 1); render(true); }
    }

    @Override protected void onResume() {
        super.onResume();
        visible = true;
        BtState.get(this).connectProxies();
        render(true);
        h.removeCallbacks(tick);
        h.postDelayed(tick, 1200);
        if (!updateChecked && Prefs.autoUpdate(this)) { updateChecked = true; checkUpdate(false); }
        // Automatisches Tune-up nach der Installation (sobald die Einführung durch ist)
        if (!tuneShown && !Prefs.tuneDone(this) && !Prefs.firstStart(this) && BtState.get(this).hasConnectPerm()) {
            tuneShown = true;
            h.postDelayed(() -> runTuneUp(true), 900);
        }
    }

    private boolean tuneShown;
    private List<Tuner.Item> lastTune;

    /** Tune-up ausführen; beim ersten Mal als Dialog mit Ergebnis. */
    private void runTuneUp(boolean dialog) {
        if (isFinishing()) return;
        tuneShown = true;
        lastTune = Tuner.run(this);
        render(false);
        if (!dialog) { toastLong("Tune-up fertig: " + Tuner.okCount(lastTune) + " OK, " + Tuner.warnCount(lastTune) + " Hinweis(e)"); return; }
        StringBuilder b = new StringBuilder();
        for (Tuner.Item i : lastTune) b.append(i.state == Tuner.OK ? "✓ " : i.state == Tuner.WARN ? "⚠ " : "• ").append(i.title).append('\n');
        AlertDialog.Builder d = new AlertDialog.Builder(this)
                .setTitle("Tune-up erledigt")
                .setMessage("Automatisch eingerichtet – getrennte Hörgeräte verbinden sich von selbst wieder, sobald sie in Reichweite sind.\n\n" + b)
                .setPositiveButton("OK", null);
        if (!Actions.selfBatteryFree(this)) d.setNeutralButton("Akku freigeben", (x, y) -> Actions.requestSelfBatteryFree(this));
        d.show();
    }

    private void renderTune() {
        LinearLayout c = Ui.card(this, Ui.OK);
        boolean done = Prefs.tuneDone(this);
        boolean guardOn = Prefs.rangeGuard(this), heal = Prefs.autoHeal(this);
        title(c, done ? "✓ TUNE-UP AKTIV" : "TUNE-UP", done ? Ui.OK : Ui.CYAN);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        line(sb, "Auto-Wiederverbinden in Reichweite", guardOn ? "an" : "aus", guardOn ? Ui.OK : Ui.WARN);
        line(sb, "Auto-Reparatur", heal ? "an" : "aus", heal ? Ui.OK : Ui.WARN);
        line(sb, "Wächter", WatchService.running ? "läuft" : "aus", WatchService.running ? Ui.OK : Ui.WARN);
        TextView st = Ui.text(this, sb, 13, Ui.TEXT, false);
        st.setPadding(0, Ui.dp(this, 6), 0, 0);
        c.addView(st);
        if (lastTune != null && tab != 2) {
            for (Tuner.Item i : lastTune) {
                if (i.state == Tuner.OK) continue;
                int col = i.state == Tuner.WARN ? Ui.WARN : Ui.DIM;
                TextView t = Ui.mono(this, (i.state == Tuner.WARN ? "⚠ " : "• ") + i.title.toUpperCase(Locale.GERMANY), 11, col);
                t.setPadding(0, Ui.dp(this, 10), 0, 0);
                c.addView(t);
                dim(c, i.detail);
                switch (i.fix) {
                    case Tuner.FIX_BATTERY: fullButton(c, "AKKU FREIGEBEN", Ui.WARN, v -> Actions.requestSelfBatteryFree(this)); break;
                    case Tuner.FIX_AUTOSTART: fullButton(c, "AUTOSTART ÖFFNEN", Ui.CYAN, v -> Actions.autostart(this)); break;
                    case Tuner.FIX_BT: fullButton(c, "BLUETOOTH-EINSTELLUNGEN", Ui.CYAN, v -> Actions.bluetooth(this)); break;
                    case Tuner.FIX_WIFI: fullButton(c, "WLAN-EINSTELLUNGEN", Ui.CYAN, v -> {
                        try { startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)); } catch (Exception ignored) {}
                    }); break;
                    case Tuner.FIX_PERM: fullButton(c, "BERECHTIGUNG ERTEILEN", Ui.WARN, v -> askPermissions()); break;
                    default: break;
                }
            }
        } else {
            dim(c, "Verbindet getrennte Hörgeräte automatisch wieder, sobald sie in Reichweite sind – das Handy bleibt dabei unsichtbar. Prüft dazu Akku-Sparen, Kopplungen und WLAN-Störungen.");
        }
        LinearLayout r = Ui.row(this);
        r.addView(Ui.button(this, done ? "TUNE-UP PRÜFEN" : "TUNE-UP STARTEN", Ui.OK, v -> runTuneUp(!done)));
        r.addView(Ui.button(this, guardOn ? "REICHWEITE AUS" : "REICHWEITE AN", Ui.DIM, v -> { Prefs.setRangeGuard(this, !Prefs.rangeGuard(this)); render(false); }));
        c.addView(r);
        dim(c, "Reichweite: Die Sendeleistung legen Handy und Hörgeräte fest – das kann keine App erhöhen. Mehr nutzbare Reichweite kommt durch weniger Störfunk, genau das prüft das Tune-up.");
        add(c);
    }

    @Override protected void onPause() {
        super.onPause();
        visible = false;
        h.removeCallbacks(tick);
    }

    private void askPermissions() {
        List<String> need = new ArrayList<>();
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.BLUETOOTH_CONNECT);
        if (Build.VERSION.SDK_INT >= 31 && checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.BLUETOOTH_SCAN);
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            need.add(Manifest.permission.POST_NOTIFICATIONS);
        if (!need.isEmpty()) requestPermissions(need.toArray(new String[0]), 1);
    }

    @Override public void onRequestPermissionsResult(int rc, String[] perms, int[] res) {
        super.onRequestPermissionsResult(rc, perms, res);
        BtState.get(this).connectProxies();
        h.postDelayed(() -> render(true), 800);
    }

    // ------------------------------------------------------------------ Darstellung

    private void render(boolean resetScroll) {
        for (int i = 0; i < tabViews.length; i++) {
            boolean on = i == tab;
            tabViews[i].setTextColor(on ? (Ui.DARK ? Ui.TEXT : Ui.ON_PRIMARY) : Ui.DIM);
            tabViews[i].setBackground(on ? Ui.frame(this, Ui.DARK ? 0x33FFFFFF : 0xF2FFFFFF, 0, 20) : null);
        }
        int y = scroll.getScrollY();
        body.removeAllViews();
        lastSig = signature();
        switch (tab) {
            case 0: renderOverview(); break;
            case 1: renderLog(); break;
            default: renderHelp(); break;
        }
        if (resetScroll) scroll.scrollTo(0, 0);
        else scroll.post(() -> scroll.scrollTo(0, y));
    }

    private void add(View v) { body.addView(v); }

    /** Abschnitts-Überschrift im ruhigen „Overline“-Stil (klein, gesperrt, ohne Symbole). */
    private TextView title(LinearLayout card, String s, int color) {
        String clean = s.replaceAll("^[^\\p{L}\\p{N}]+", "").trim();
        TextView t = Ui.text(this, clean, 12, color == Ui.OK || color == Ui.WARN || color == Ui.BAD ? color : Ui.DIM, true);
        t.setLetterSpacing(0.08f);
        card.addView(t);
        return t;
    }

    private void para(LinearLayout card, CharSequence s) {
        TextView t = Ui.text(this, s, 14, Ui.TEXT, false);
        t.setPadding(0, Ui.dp(this, 6), 0, 0);
        card.addView(t);
    }

    private void dim(LinearLayout card, CharSequence s) {
        TextView t = Ui.text(this, s, 12, Ui.DIM, false);
        t.setPadding(0, Ui.dp(this, 4), 0, 0);
        card.addView(t);
    }

    private TextView fullButton(LinearLayout parent, String label, int color, View.OnClickListener on) {
        TextView b = Ui.button(this, label, color, on);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(this, 8), 0, 0);
        b.setLayoutParams(lp);
        parent.addView(b);
        return b;
    }

    // ------------------------------------------------------------------ STATUS

    private void renderStatus() {
        BtState bt = BtState.get(this);

        renderTune();

        renderIntervene();
        renderSystem();

        // Plattform
        int pf = Prefs.platform(this);
        LinearLayout pc = Ui.card(this, Ui.MAGENTA);
        title(pc, "STEUER-APP: " + Actions.P_NAME[pf].toUpperCase(Locale.GERMANY), Ui.MAGENTA);
        dim(pc, Actions.P_MAKER[pf]);
        para(pc, Actions.P_HINT[pf]);
        LinearLayout r = Ui.row(this);
        r.addView(Ui.button(this, "ÄNDERN", Ui.MAGENTA, v -> pickPlatform()));
        r.addView(Ui.button(this, "APP ÖFFNEN", Ui.CYAN, v -> Actions.launch(this, Prefs.platform(this))));
        pc.addView(r);
        add(pc);

        // Diagnose
        LinearLayout dc = Ui.card(this, Ui.DIM);
        title(dc, "DIAGNOSE HANDY", Ui.TEXT);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        line(sb, "Gerät", Build.MANUFACTURER + " " + Build.MODEL, Ui.TEXT);
        String os = "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")";
        String hyper = sysProp("ro.mi.os.version.name");
        if (hyper.isEmpty()) hyper = sysProp("ro.miui.ui.version.name");
        if (!hyper.isEmpty()) os += " · HyperOS/MIUI " + hyper;
        line(sb, "System", os, Ui.TEXT);
        line(sb, "Bluetooth", bt.hasAdapter() ? (bt.btOn() ? "an" : "AUS") : "nicht vorhanden", bt.btOn() ? Ui.OK : Ui.BAD);
        Boolean asha = bt.ashaAvailable();
        line(sb, "ASHA (Hörgeräte-Streaming)", asha == null ? "wird geprüft …" : asha ? "unterstützt" : "nicht verfügbar", asha == null ? Ui.DIM : asha ? Ui.OK : Ui.WARN);
        String le = bt.leAudioSupport();
        line(sb, "LE Audio", le, le.startsWith("ja") ? Ui.OK : Ui.DIM);
        boolean free = Actions.selfBatteryFree(this);
        line(sb, "Akku-Optimierung Hör-Wächter", free ? "aus (gut)" : "AN – Wächter kann beendet werden", free ? Ui.OK : Ui.WARN);
        TextView dt = Ui.text(this, sb, 13, Ui.TEXT, false);
        dt.setPadding(0, Ui.dp(this, 6), 0, 0);
        dc.addView(dt);
        if (!free) fullButton(dc, "AKKU-OPTIMIERUNG FÜR HÖR-WÄCHTER AUS", Ui.WARN, v -> Actions.requestSelfBatteryFree(this));
        dim(dc, "Eingriffe laufen über Bluetooth-Neustart, Anstoßen und Kopplung. Profile direkt schalten oder Hörgeräte steuern kann eine normale App unter Android nicht (dafür bräuchte sie Systemrechte).");
        add(dc);
    }

    // ------------------------------------------------------------------ ÜBERSICHT

    /** Kurzer Fingerabdruck des sichtbaren Zustands – neu zeichnen nur bei Änderung (flüssig, spart Akku). */
    private String signature() {
        StringBuilder sb = new StringBuilder();
        sb.append(tab).append(WatchService.running).append(BtState.get(this).btOn()).append(Healer.busy()).append(Sys.ready());
        if (tab == 0) { sb.append(System.currentTimeMillis() / 60000); for (BtState.Dev d : BtState.get(this).snapshot()) sb.append(d.addr).append(d.connected()).append(d.side); }
        if (tab == 1) sb.append(EventLog.version(this));
        return sb.toString();
    }

    private void renderOverview() {
        BtState bt = BtState.get(this);
        if (!bt.hasConnectPerm()) {
            LinearLayout c = Ui.card(this, Ui.WARN);
            c.addView(Ui.text(this, "Berechtigung benötigt", 17, Ui.TEXT, true));
            para(c, "Damit der Hör-Wächter die Verbindung sehen kann, braucht er „Geräte in der Nähe“.");
            c.addView(Ui.primary(this, "Erlauben", v -> askPermissions()));
            add(c);
            return;
        }
        List<BtState.Dev> devs = bt.snapshot();
        int con = 0;
        for (BtState.Dev d : devs) if (d.connected()) con++;

        // Status-Karte
        String head, sub;
        int col;
        if (!bt.btOn()) { head = "Bluetooth ist aus"; sub = Prefs.btKeepOn(this) ? "Wird automatisch wieder eingeschaltet …" : "Bitte Bluetooth einschalten."; col = Ui.BAD; }
        else if (Healer.busy()) { head = "Verbindet neu …"; sub = "Bluetooth wird neu gestartet."; col = Ui.ACCENT; }
        else if (devs.isEmpty()) { head = "Kein Hörgerät zugeordnet"; sub = "Verbundene Hörgeräte erscheinen automatisch."; col = Ui.DIM; }
        else if (con == devs.size()) { head = devs.size() == 1 ? "Verbunden" : "Beide verbunden"; sub = "Alles in Ordnung."; col = Ui.OK; }
        else if (con == 0) { head = "Nicht verbunden"; sub = Prefs.rangeGuard(this) ? "Verbindet automatisch, sobald die Hörgeräte in Reichweite sind." : "Hörgeräte einschalten oder neu verbinden."; col = Ui.BAD; }
        else { head = "Nur eine Seite verbunden"; sub = Prefs.autoHeal(this) ? "Automatische Wiederverbindung läuft." : "Jetzt neu verbinden."; col = Ui.WARN; }

        // Status-Karte (Entwurf 2B): Kreis + Zustand + seit wann
        LinearLayout hero = Ui.card(this, col);
        int hp = Ui.dp(this, 22);
        hero.setPadding(hp, hp, hp, hp);
        LinearLayout hr = Ui.row(this);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        String sym = col == Ui.OK ? "✓" : col == Ui.BAD ? "✕" : col == Ui.WARN ? "!" : "…";
        hr.addView(Ui.badge(this, sym, col == Ui.DIM ? Ui.TEXT : col, 64));
        LinearLayout ht = new LinearLayout(this);
        ht.setOrientation(LinearLayout.VERTICAL);
        ht.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        ht.addView(Ui.text(this, head, 24, Ui.TEXT, true));
        String since = con == devs.size() && !devs.isEmpty() ? connectedSince() : "";
        ht.addView(Ui.text(this, since.isEmpty() ? sub : since, 15, Ui.DIM, false));
        hr.addView(ht);
        hero.addView(hr);
        add(hero);

        // Links / Rechts als Liste
        if (!devs.isEmpty()) {
            LinearLayout lc = Ui.card(this, Ui.DIM);
            lc.setPadding(Ui.dp(this, 20), Ui.dp(this, 6), Ui.dp(this, 20), Ui.dp(this, 6));
            for (int i = 0; i < devs.size(); i++) {
                BtState.Dev d = devs.get(i);
                LinearLayout r = Ui.row(this);
                r.setGravity(Gravity.CENTER_VERTICAL);
                r.setPadding(0, Ui.dp(this, 14), 0, Ui.dp(this, 14));
                String side = "L".equals(d.side) ? "Links" : "R".equals(d.side) ? "Rechts" : d.name;
                TextView nm = Ui.text(this, side, 17, Ui.TEXT, false);
                nm.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
                r.addView(nm);
                int sc = d.connected() ? Ui.OK : Ui.BAD;
                r.addView(Ui.dot(this, sc, 10));
                r.addView(Ui.text(this, d.connected() ? "Verbunden" : "Getrennt", 17, sc, false));
                r.setOnClickListener(v -> deviceMenu(d));
                lc.addView(r);
                if (i < devs.size() - 1) {
                    View ln = new View(this);
                    ln.setBackgroundColor(Ui.LINE);
                    lc.addView(ln, new LinearLayout.LayoutParams(-1, Ui.dp(this, 1)));
                }
            }
            add(lc);
        }

        // Zwei Kacheln: Abbrüche heute · Automatik
        boolean auto = WatchService.running && Prefs.autoHeal(this) && Prefs.rangeGuard(this);
        LinearLayout tiles = Ui.row(this);
        LinearLayout.LayoutParams tl = new LinearLayout.LayoutParams(0, -2, 1);
        tl.setMargins(0, 0, Ui.dp(this, 6), Ui.dp(this, 12));
        LinearLayout.LayoutParams tr = new LinearLayout.LayoutParams(0, -2, 1);
        tr.setMargins(Ui.dp(this, 6), 0, 0, Ui.dp(this, 12));
        LinearLayout t1 = Ui.card(this, Ui.DIM);
        t1.setLayoutParams(tl);
        t1.addView(Ui.text(this, "Abbrüche heute", 14, Ui.DIM, false));
        t1.addView(Ui.text(this, String.valueOf(EventLog.stats(EventLog.all(this)).drops24h), 30, Ui.TEXT, true));
        t1.setOnClickListener(v -> { tab = 1; render(true); });
        LinearLayout t2 = Ui.card(this, Ui.DIM);
        t2.setLayoutParams(tr);
        t2.addView(Ui.text(this, "Automatik", 14, Ui.DIM, false));
        t2.addView(Ui.text(this, auto ? "An" : "Aus", 30, auto ? Ui.TEXT : Ui.WARN, true));
        t2.setOnClickListener(v -> {
            if (!auto) {
                Prefs.setAutoHeal(this, true);
                Prefs.setRangeGuard(this, true);
                if (!WatchService.running) toggleMonitor(); else render(false);
            } else { tab = 2; render(true); }
        });
        tiles.addView(t1);
        tiles.addView(t2);
        add(tiles);

        // Eine Hauptaktion
        if (devs.isEmpty()) add(Ui.primary(this, "Hörgerät hinzufügen", v -> pickDevices()));
        else if (bt.btOn()) add(Ui.primary(this, Healer.busy() ? "Verbindet …" : "Neu verbinden", v -> reconnectNow()));

        // Nur echte Hinweise, höchstens drei
        if (lastTune != null) {
            int n = 0;
            for (Tuner.Item i : lastTune) {
                if (i.state != Tuner.WARN || n >= 3) continue;
                n++;
                LinearLayout w = Ui.card(this, Ui.WARN);
                w.addView(Ui.text(this, i.title, 15, Ui.WARN, true));
                dim(w, i.detail);
                switch (i.fix) {
                    case Tuner.FIX_BATTERY: w.addView(Ui.button(this, "Freigeben", Ui.WARN, v -> Actions.requestSelfBatteryFree(this))); break;
                    case Tuner.FIX_AUTOSTART: w.addView(Ui.button(this, "Autostart öffnen", Ui.WARN, v -> Actions.autostart(this))); break;
                    case Tuner.FIX_BT: w.addView(Ui.button(this, "Bluetooth-Einstellungen", Ui.WARN, v -> Actions.bluetooth(this))); break;
                    case Tuner.FIX_WIFI: w.addView(Ui.button(this, "WLAN-Einstellungen", Ui.WARN, v -> {
                        try { startActivity(new Intent(android.provider.Settings.ACTION_WIFI_SETTINGS)); } catch (Exception ignored) {}
                    })); break;
                    case Tuner.FIX_PERM: w.addView(Ui.button(this, "Erlauben", Ui.WARN, v -> askPermissions())); break;
                    default: break;
                }
                add(w);
            }
        }
        if (!devs.isEmpty()) {
            TextView more = Ui.button(this, "Hörgerät hinzufügen oder ändern", Ui.ACCENT, v -> pickDevices());
            add(more);
        }
    }

    /** „seit 3 Std. 12 Min.“ – ab dem letzten Abbruch/Wiederverbinden bzw. Wächter-Start. */
    private String connectedSince() {
        long t = WatchService.running ? WatchService.startedAt : 0;
        List<EventLog.Ev> ev = EventLog.all(this);
        for (int i = ev.size() - 1; i >= 0; i--) {
            String ty = ev.get(i).type;
            if (EventLog.BACK.equals(ty) || EventLog.DROP.equals(ty) || EventLog.BT_ON.equals(ty)) { t = Math.max(t, ev.get(i).t); break; }
        }
        if (t <= 0) return "";
        long m = (System.currentTimeMillis() - t) / 60000;
        if (m < 1) return "gerade eben verbunden";
        if (m < 60) return "seit " + m + " Min.";
        return "seit " + (m / 60) + " Std. " + (m % 60) + " Min.";
    }

    private View simpleDeviceRow(BtState.Dev d) {
        LinearLayout r = Ui.row(this);
        r.setGravity(Gravity.CENTER_VERTICAL);
        int pv = Ui.dp(this, 12);
        r.setPadding(0, pv, 0, 0);
        LinearLayout t = new LinearLayout(this);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1));
        String side = "L".equals(d.side) ? "Links" : "R".equals(d.side) ? "Rechts" : "Hörgerät";
        t.addView(Ui.text(this, side, 15, Ui.TEXT, true));
        t.addView(Ui.text(this, d.name, 13, Ui.DIM, false));
        r.addView(t);
        r.addView(Ui.pill(this, d.connected() ? "Verbunden" : "Getrennt", d.connected() ? Ui.OK : Ui.BAD));
        r.setOnClickListener(v -> deviceMenu(d));
        return r;
    }

    private void reconnectNow() {
        if (Healer.busy()) return;
        Healer.restartBluetooth(this, "von Hand", (ok, msg) -> { toastLong(msg); render(false); });
        h.postDelayed(() -> render(false), 300);
    }

    private void line(SpannableStringBuilder sb, String k, String v, int color) {
        sb.append(k).append(": ");
        int s = sb.length();
        sb.append(v);
        sb.setSpan(new ForegroundColorSpan(color), s, sb.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sb.append("\n");
    }

    private View deviceRow(BtState.Dev d) {
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(this, 10);
        r.setPadding(p, p, p, p);
        int col = d.connected() ? Ui.OK : Ui.BAD;
        r.setBackground(Ui.frame(this, (col & 0x00FFFFFF) | 0x14000000, (col & 0x00FFFFFF) | 0x99000000, 6));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.setMargins(0, Ui.dp(this, 10), 0, 0);
        r.setLayoutParams(lp);

        String sideTag = "L".equals(d.side) ? "[L] " : "R".equals(d.side) ? "[R] " : "[?] ";
        r.addView(Ui.mono(this, sideTag + d.name, 14, col));
        r.addView(Ui.text(this, (d.connected() ? "VERBUNDEN" : "GETRENNT") + " · " + BtState.sideName(d.side) + " · …" + tail(d.addr), 12, Ui.DIM, false));
        LinearLayout chips = Ui.row(this);
        chips.addView(Ui.chip(this, "Bluetooth", d.acl));
        chips.addView(Ui.chip(this, "ASHA", d.asha));
        chips.addView(Ui.chip(this, "LE Audio", d.le));
        r.addView(chips);

        r.setOnClickListener(v -> {
            String next = "L".equals(d.side) ? "R" : "R".equals(d.side) ? "" : "L";
            Prefs.setSide(this, d.addr, next);
            render(false);
        });
        r.setOnLongClickListener(v -> { deviceMenu(d); return true; });
        return r;
    }

    private void deviceMenu(BtState.Dev d) {
        String[] base = {
                "Verbindung anstoßen",
                "Kopplung entfernen (Android vergisst das Gerät)",
                "Neu koppeln (Hörgerät vorher neu starten)",
                "Seite: Links",
                "Seite: Rechts",
                "Aus der Überwachung nehmen"};
        String[] sys = {
                "⚡ SYSTEM: Profil direkt verbinden",
                "⚡ SYSTEM: Profil direkt trennen",
                "⚡ SYSTEM: Auto-Verbinden erzwingen",
                "⚡ SYSTEM: Profil-Status & Policy"};
        boolean sr = Sys.ready();
        String[] items = new String[base.length + (sr ? sys.length : 0)];
        int k = 0;
        if (sr) for (String x : sys) items[k++] = x;
        for (String x : base) items[k++] = x;
        final int off = sr ? sys.length : 0;
        new AlertDialog.Builder(this)
                .setTitle(d.name)
                .setItems(items, (dlg, which0) -> {
                    if (which0 < off) {
                        String[] act = {"connect", "disconnect", "allow", "state"};
                        String a = act[which0];
                        toastLong("System-Befehl läuft …");
                        Sys.profile(this, d.addr, d.name, a, res -> showText("System: " + d.name, res, false));
                        return;
                    }
                    int which = which0 - off;
                    switch (which) {
                        case 0:
                            Toast.makeText(this, "Stoße " + d.name + " an …", Toast.LENGTH_SHORT).show();
                            Healer.nudge(this, d.addr, (ok, msg) -> { toastLong(msg); render(false); });
                            break;
                        case 1:
                            new AlertDialog.Builder(this)
                                    .setTitle("Kopplung entfernen?")
                                    .setMessage(d.name + " wird aus den Bluetooth-Kopplungen gelöscht. Danach muss das Hörgerät neu gekoppelt werden – am besten über die Hörgeräte-App (Stufe 7). Die Überwachung bleibt eingetragen.")
                                    .setPositiveButton("Entfernen", (x, y) -> {
                                        boolean ok = Healer.removeBond(this, d.addr);
                                        toastLong(ok ? "Kopplung entfernt. Jetzt Hörgerät neu starten und neu koppeln." : "Android hat das Entfernen abgelehnt – bitte in den Bluetooth-Einstellungen entfernen.");
                                        if (!ok) Actions.bluetooth(this);
                                        render(false);
                                    })
                                    .setNegativeButton("Abbrechen", null)
                                    .show();
                            break;
                        case 2:
                            new AlertDialog.Builder(this)
                                    .setTitle("Neu koppeln")
                                    .setMessage("1. Hörgerät neu starten (Batteriefach auf/zu oder kurz ins Ladegerät) – es ist dann ca. 3 Minuten koppelbereit.\n2. „Koppeln“ tippen und die Anfrage bestätigen (auch in den Benachrichtigungen nachsehen).\n\nEmpfohlen bleibt das Koppeln über die Hörgeräte-App.")
                                    .setPositiveButton("Koppeln", (x, y) -> {
                                        boolean ok = Healer.createBond(this, d.addr);
                                        toastLong(ok ? "Kopplung gestartet – Anfrage bestätigen." : "Koppeln konnte nicht starten. Hörgerät im Kopplungsmodus? Sonst über die Hörgeräte-App koppeln.");
                                    })
                                    .setNeutralButton("Hörgeräte-App", (x, y) -> Actions.launch(this, Prefs.platform(this)))
                                    .setNegativeButton("Abbrechen", null)
                                    .show();
                            break;
                        case 3: Prefs.setSide(this, d.addr, "L"); render(false); break;
                        case 4: Prefs.setSide(this, d.addr, "R"); render(false); break;
                        default:
                            new AlertDialog.Builder(this)
                                    .setTitle("Nicht mehr überwachen?")
                                    .setMessage(d.name + " wird aus der Überwachung genommen. Das Protokoll bleibt erhalten.")
                                    .setPositiveButton("Entfernen", (x, y) -> { Prefs.removeWatched(this, d.addr); render(false); })
                                    .setNegativeButton("Abbrechen", null)
                                    .show();
                    }
                })
                .show();
    }

    private void showText(String title, String text, boolean share) {
        TextView tv = Ui.text(this, text, 12, Ui.TEXT, false);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        int p = Ui.dp(this, 16);
        tv.setPadding(p, p, p, p);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        AlertDialog.Builder b = new AlertDialog.Builder(this).setTitle(title).setView(sv).setPositiveButton("OK", null);
        if (share) b.setNeutralButton("Teilen", (x, y) -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_SUBJECT, title);
            i.putExtra(Intent.EXTRA_TEXT, text);
            try { startActivity(Intent.createChooser(i, "Teilen")); } catch (Exception ignored) {}
        });
        b.show();
    }

    // ------------------------------------------------------------------ SYSTEM-MODUS (Shizuku)

    private void renderSystem() {
        boolean run = Sys.running(), inst = run || Sys.installed(this), gr = Sys.granted(), ready = Sys.ready();
        boolean wss = AutoStart.hasWss(this);
        LinearLayout c = Ui.card(this, ready ? Ui.OK : Ui.CYAN);
        title(c, ready ? "⚡ SYSTEM-MODUS AKTIV" : "⚡ SYSTEM-MODUS (SHIZUKU)", ready ? Ui.OK : Ui.CYAN);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        line(sb, "Shizuku installiert", inst ? "ja" : "nein", inst ? Ui.OK : Ui.WARN);
        line(sb, "Shizuku läuft", run ? "ja" : "nein", run ? Ui.OK : Ui.WARN);
        line(sb, "Berechtigung", gr ? "erteilt" : "fehlt", gr ? Ui.OK : Ui.WARN);
        line(sb, "System-Dienst", ready ? Sys.info() : "nicht verbunden", ready ? Ui.OK : Ui.DIM);
        line(sb, "Automatik", wss ? "eingerichtet" : "noch nicht eingerichtet", wss ? Ui.OK : Ui.DIM);
        line(sb, "Kabelloses Debugging", AutoStart.wirelessOn(this) ? "an" : "aus", AutoStart.wirelessOn(this) ? Ui.WARN : Ui.OK);
        TextView st = Ui.text(this, sb, 13, Ui.TEXT, false);
        st.setPadding(0, Ui.dp(this, 6), 0, 0);
        c.addView(st);
        if (ready) {
            dim(c, "Mit Systemrechten: Hörgeräte-Profile (ASHA/LE Audio) direkt verbinden und trennen, Auto-Verbinden erzwingen, Bluetooth ohne Rückfrage neu starten. Die Auto-Reparatur verbindet zuerst direkt neu und startet erst danach Bluetooth neu. Hörgerät lange drücken → ⚡-Befehle.");
            if (!wss) {
                fullButton(c, "EINMALIG: AUTOMATIK EINRICHTEN", Ui.MAGENTA, v -> {
                    toastLong("Richte Automatik ein …");
                    new Thread(() -> {
                        String r = AutoStart.grantSelf(this);
                        runOnUiThread(() -> {
                            toastLong(r.isEmpty() ? "Automatik eingerichtet. Ab jetzt startet der System-Modus nach jedem Neustart von selbst." : "Nicht geklappt: " + r + "\nXiaomi: „USB-Debugging (Sicherheitseinstellungen)“ einschalten.");
                            if (r.isEmpty()) { Prefs.setAutoSys(this, true); EventLog.info(this, "Automatik eingerichtet (WRITE_SECURE_SETTINGS)"); }
                            render(false);
                        });
                    }).start();
                });
                dim(c, "Danach musst du nichts mehr einrichten: Nach jedem Neustart schaltet der Hör-Wächter das Kabellose Debugging ein, Shizuku startet von selbst (Version mit „Start on boot“), und der Hör-Wächter schaltet das Debugging danach wieder aus.");
            } else {
                automationToggles(c);
            }
            fullButton(c, "SYSTEM-DIAGNOSE (BLUETOOTH-DUMP)", Ui.CYAN, v -> systemDump());
            fullButton(c, "ALLE HÖRGERÄTE: AUTO-VERBINDEN ERZWINGEN", Ui.OK, v -> {
                List<BtState.Dev> ds = BtState.get(this).snapshot();
                if (ds.isEmpty()) { toastLong("Erst Hörgeräte zuordnen"); return; }
                for (BtState.Dev d : ds) Sys.profile(this, d.addr, d.name, "allow", res -> toastLong(d.name + ": " + res.replace('\n', ' ')));
            });
        } else {
            dim(c, "Holt der App Systemrechte ohne Root und ohne Anmeldung – über die kostenlose App Shizuku und „Kabelloses Debugging“. Danach kann der Hör-Wächter die Hörgeräte-Verbindung direkt schalten.");
            if (!inst) {
                fullButton(c, "SHIZUKU INSTALLIEREN (PLAY STORE)", Ui.CYAN, v -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=" + Sys.SHIZUKU_PKG))); }
                    catch (Exception e) { Actions.web(this, "https://play.google.com/store/apps/details?id=" + Sys.SHIZUKU_PKG); }
                });
                fullButton(c, "SHIZUKU VON GITHUB", Ui.DIM, v -> Actions.web(this, "https://github.com/RikkaApps/Shizuku/releases"));
                fullButton(c, "SHIZUKU MIT AUTOSTART (GITHUB, EMPFOHLEN)", Ui.MAGENTA, v -> Actions.web(this, AutoStart.FORK_URL));
            } else if (!run) {
                fullButton(c, wss ? "SYSTEM-MODUS STARTEN" : "SHIZUKU ÖFFNEN UND STARTEN", Ui.CYAN, v -> {
                    if (wss) AutoStart.setWireless(this, true);
                    Intent i = getPackageManager().getLaunchIntentForPackage(Sys.SHIZUKU_PKG);
                    if (i != null) { try { startActivity(i); } catch (Exception ignored) {} }
                    toastLong(wss ? "Debugging ist an – in Shizuku „Starten“ tippen (mit Start-on-boot-Version passiert es von selbst)." : "In Shizuku über kabelloses Debugging starten");
                });
                if (wss) automationToggles(c);
            } else if (!gr) {
                fullButton(c, "SYSTEMRECHTE ANFORDERN", Ui.OK, v -> {
                    String m = Sys.request();
                    if (!m.isEmpty()) toastLong(m);
                });
            } else {
                fullButton(c, "SYSTEM-DIENST VERBINDEN", Ui.OK, v -> { Sys.tryBind(); toastLong("Verbinde …"); });
            }
            fullButton(c, "ANLEITUNG (XIAOMI/POCO)", Ui.MAGENTA, v -> showText("Systemrechte einrichten",
                    "Nur EINMAL nötig – danach läuft alles automatisch.\n\n"
                    + "1. Shizuku installieren – empfohlen die Version mit Autostart (GitHub thedjchi/Shizuku). In deren Einstellungen „Start on boot“ und „Watchdog“ einschalten.\n\n"
                    + "2. Entwickleroptionen freischalten: Einstellungen › Über das Telefon › 7× auf „OS-Version“ tippen.\n\n"
                    + "3. Einstellungen › Weitere Einstellungen › Entwickleroptionen:\n"
                    + "   • USB-Debugging AN\n"
                    + "   • Kabelloses Debugging AN (WLAN muss verbunden sein)\n"
                    + "   • „USB-Debugging (Sicherheitseinstellungen)“ auslassen – verlangt ein Mi-Konto und wird für den System-Modus nicht gebraucht.\n\n"
                    + "4. Shizuku öffnen › „Über kabelloses Debugging starten“ › Koppeln. Shizuku zeigt eine Benachrichtigung; in den Entwickleroptionen „Gerät über Kopplungscode koppeln“ öffnen und den Code in die Shizuku-Benachrichtigung eintippen. Danach in Shizuku „Starten“.\n\n"
                    + "5. Zurück im Hör-Wächter: „SYSTEMRECHTE ANFORDERN“ › in Shizuku „Zulassen“.\n\n"
                    + "6. Im Hör-Wächter „EINMALIG: AUTOMATIK EINRICHTEN“ tippen und die Überwachung einschalten.\n\n"
                    + "Ohne Anmeldung: Weder der Hör-Wächter noch Shizuku brauchen ein Konto. Das Koppeln in Schritt 4 ist eine einmalige Verbindung innerhalb deines Handys, kein Login.\n"
                    + "Ausnahme: Die optionale Automatik (Schritt 6) braucht auf Xiaomi/Poco zusätzlich „USB-Debugging (Sicherheitseinstellungen)“ – und das verlangt dort ein Mi-Konto. Ohne Automatik tippst du nach einem Handy-Neustart in Shizuku einfach einmal „Starten“.\n\n"
                    + "Ab dann: Nach jedem Neustart schaltet der Hör-Wächter das Kabellose Debugging ein, Shizuku startet von selbst und der Hör-Wächter schaltet das Debugging nach dem Start wieder aus. Mit der normalen Shizuku-Version musst du nach einem Neustart nur einmal „Starten“ tippen.\n\n"
                    + "Sicherheit: Shizuku gibt nur Apps Rechte, die du ausdrücklich zulässt. Kabelloses Debugging nur in vertrauenswürdigen WLANs eingeschaltet lassen.", false));
        }
        add(c);
    }

    private void automationToggles(LinearLayout c) {
        CheckBox a = new CheckBox(this);
        Ui.check(a);
        a.setText("Nach jedem Neustart automatisch starten");
        a.setTextColor(Ui.TEXT);
        a.setChecked(Prefs.autoSys(this));
        a.setOnCheckedChangeListener((b, v) -> Prefs.setAutoSys(this, v));
        c.addView(a);
        CheckBox d = new CheckBox(this);
        Ui.check(d);
        d.setText("Kabelloses Debugging nach dem Start wieder ausschalten (niemand im WLAN kann sich verbinden)");
        d.setTextColor(Ui.TEXT);
        d.setChecked(Prefs.debugOff(this));
        d.setOnCheckedChangeListener((b, v) -> Prefs.setDebugOff(this, v));
        c.addView(d);
        if (!WatchService.running) dim(c, "Die Automatik läuft über den Wächter – Überwachung oben einschalten.");
    }

    private void systemDump() {
        toastLong("Lese Bluetooth-Systemdaten …");
        Sys.exec("dumpsys bluetooth_manager", 25, out -> {
            StringBuilder f = new StringBuilder();
            String[] keys = {"hearing", "asha", "leaudio", "le audio", "hap", "bonded", "connection", "profile", "state", "adapter", "a2dp"};
            int n = 0;
            for (String l : out.split("\n")) {
                String lo = l.toLowerCase(Locale.ROOT);
                for (String key : keys) if (lo.contains(key)) { f.append(l).append('\n'); n++; break; }
                if (n > 600) break;
            }
            String head = "Gefiltert: " + n + " Zeilen mit Hörgeräte-/Verbindungsbezug (Teilen sendet den vollständigen Dump).\n\n";
            showDump(head + f, out);
        });
    }

    private void showDump(String shown, String full) {
        TextView tv = Ui.text(this, shown, 11, Ui.TEXT, false);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextIsSelectable(true);
        int p = Ui.dp(this, 12);
        tv.setPadding(p, p, p, p);
        ScrollView sv = new ScrollView(this);
        sv.addView(tv);
        new AlertDialog.Builder(this).setTitle("Bluetooth-Systemdiagnose").setView(sv)
                .setPositiveButton("OK", null)
                .setNeutralButton("Vollständig teilen", (x, y) -> {
                    Intent i = new Intent(Intent.ACTION_SEND);
                    i.setType("text/plain");
                    i.putExtra(Intent.EXTRA_SUBJECT, "Bluetooth-Systemdiagnose");
                    i.putExtra(Intent.EXTRA_TEXT, full.length() > 90_000 ? full.substring(0, 90_000) + "\n[gekürzt]" : full);
                    try { startActivity(Intent.createChooser(i, "Teilen")); } catch (Exception ignored) {}
                }).show();
    }

    private void toastLong(String s) { Toast.makeText(this, s, Toast.LENGTH_LONG).show(); }

    // ------------------------------------------------------------------ EINGREIFEN

    private static final int[] DELAYS = {10, 20, 30, 60};

    private void renderIntervene() {
        boolean auto = Prefs.autoHeal(this);
        LinearLayout c = Ui.card(this, Ui.MAGENTA);
        title(c, "⚡ EINGREIFEN – STATUS ÜBERSCHREIBEN", Ui.MAGENTA);
        dim(c, "Bluetooth-Neustart erzwingt, dass Android die Hörgeräte-Verbindung komplett neu aufbaut. Danach verbinden sich ASHA-/LE-Audio-Hörgeräte normalerweise von selbst.");
        fullButton(c, Healer.busy() ? "BLUETOOTH STARTET NEU …" : "BLUETOOTH JETZT NEU STARTEN", Ui.MAGENTA, v -> {
            if (Healer.busy()) return;
            toastLong("Bluetooth wird neu gestartet …");
            Healer.restartBluetooth(this, "von Hand", (ok, msg) -> { toastLong(msg); render(false); });
            h.postDelayed(() -> render(false), 400);
        });

        CheckBox ah = new CheckBox(this);

        Ui.check(ah);
        ah.setText("Auto-Reparatur: bei Abbruch Bluetooth automatisch neu starten");
        ah.setTextColor(auto ? Ui.OK : Ui.TEXT);
        ah.setChecked(auto);
        ah.setOnCheckedChangeListener((b, v) -> {
            Prefs.setAutoHeal(this, v);
            if (v && !WatchService.running) toastLong("Auto-Reparatur braucht den Wächter – bitte Überwachung starten.");
            render(false);
        });
        c.addView(ah);
        if (auto) {
            CheckBox one = new CheckBox(this);
            Ui.check(one);
            one.setText("Nur wenn eine Seite fehlt (empfohlen – Ladegerät löst dann keinen Neustart aus)");
            one.setTextColor(Ui.TEXT);
            one.setChecked(Prefs.healOneSide(this));
            one.setOnCheckedChangeListener((b, v) -> Prefs.setHealOneSide(this, v));
            c.addView(one);
            int cur = Prefs.healDelaySec(this);
            fullButton(c, "WARTEZEIT VOR NEUSTART: " + cur + " S (ÄNDERN)", Ui.CYAN, v -> {
                int i = 0;
                for (int k = 0; k < DELAYS.length; k++) if (DELAYS[k] == cur) i = k;
                Prefs.setHealDelaySec(this, DELAYS[(i + 1) % DELAYS.length]);
                render(false);
            });
            dim(c, "Höchstens 3 automatische Neustarts pro Stunde und ein Versuch pro Abbruch. Hinweis: HyperOS kann beim ersten Mal nachfragen, ob die App Bluetooth schalten darf – dann „Immer erlauben“.");
        }
        add(c);
    }

    private static String tail(String addr) {
        return addr != null && addr.length() > 5 ? addr.substring(addr.length() - 5) : String.valueOf(addr);
    }

    private void pickDevices() {
        BtState bt = BtState.get(this);
        if (!bt.hasConnectPerm()) { askPermissions(); return; }
        List<BluetoothDevice> list = new ArrayList<>(bt.bonded());
        if (list.isEmpty()) {
            Toast.makeText(this, "Keine gekoppelten Bluetooth-Geräte gefunden. Hörgeräte zuerst über die Hörgeräte-App koppeln.", Toast.LENGTH_LONG).show();
            return;
        }
        // Hörgeräte-ähnliche Namen nach oben
        Collections.sort(list, (a, b) -> {
            boolean ha = BtState.looksLikeHearingAid(bt.name(a)), hb = BtState.looksLikeHearingAid(bt.name(b));
            return ha == hb ? bt.name(a).compareToIgnoreCase(bt.name(b)) : (ha ? -1 : 1);
        });
        String[] names = new String[list.size()];
        boolean[] checked = new boolean[list.size()];
        for (int i = 0; i < list.size(); i++) {
            BluetoothDevice d = list.get(i);
            String n = bt.name(d);
            names[i] = (BtState.looksLikeHearingAid(n) ? "◆ " : "") + n + "  (…" + tail(d.getAddress()) + ")";
            checked[i] = Prefs.isWatched(this, d.getAddress());
        }
        new AlertDialog.Builder(this)
                .setTitle("Welche Geräte sind die Hörgeräte?")
                .setMultiChoiceItems(names, checked, (dlg, which, isChecked) -> checked[which] = isChecked)
                .setPositiveButton("Übernehmen", (dlg, w) -> {
                    for (int i = 0; i < list.size(); i++) {
                        String a = list.get(i).getAddress();
                        boolean was = Prefs.isWatched(this, a);
                        if (checked[i] && !was) Prefs.addWatched(this, a, false);
                        else if (!checked[i] && was) Prefs.removeWatched(this, a);
                    }
                    render(false);
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void pickPlatform() {
        new AlertDialog.Builder(this)
                .setTitle("Welche App steuert die Hörgeräte?")
                .setSingleChoiceItems(Actions.P_NAME, Prefs.platform(this), (dlg, which) -> {
                    Prefs.setPlatform(this, which);
                    dlg.dismiss();
                    render(false);
                    if (!Prefs.tuneDone(this)) h.postDelayed(() -> runTuneUp(true), 600);
                })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void toggleMonitor() {
        if (WatchService.running) {
            Prefs.setMonitorOn(this, false);
            WatchService.stop(this);
            h.postDelayed(() -> render(false), 500);
            return;
        }
        if (!BtState.get(this).hasConnectPerm()) {
            askPermissions();
            Toast.makeText(this, "Erst die Bluetooth-Berechtigung erteilen", Toast.LENGTH_LONG).show();
            return;
        }
        Prefs.setMonitorOn(this, true);
        WatchService.start(this);
        if (!Actions.selfBatteryFree(this)) {
            new AlertDialog.Builder(this)
                    .setTitle("Damit HyperOS den Wächter nicht beendet")
                    .setMessage("Bitte die Akku-Optimierung für den Hör-Wächter ausschalten. Auf Xiaomi/Poco zusätzlich Autostart erlauben.")
                    .setPositiveButton("Akku-Optimierung aus", (d, w) -> Actions.requestSelfBatteryFree(this))
                    .setNeutralButton("Autostart", (d, w) -> Actions.autostart(this))
                    .setNegativeButton("Später", null)
                    .show();
        }
        h.postDelayed(() -> render(false), 800);
    }

    // ------------------------------------------------------------------ PROTOKOLL

    private void renderLog() {
        List<EventLog.Ev> evs = EventLog.all(this);
        EventLog.Stats s = EventLog.stats(evs);

        LinearLayout sc = Ui.card(this, Ui.CYAN);
        title(sc, "AUSWERTUNG", Ui.CYAN);
        SpannableStringBuilder sb = new SpannableStringBuilder();
        line(sb, "Abbrüche letzte 24 h", String.valueOf(s.drops24h), s.drops24h > 0 ? Ui.WARN : Ui.OK);
        line(sb, "Abbrüche letzte 7 Tage", String.valueOf(s.drops7d), s.drops7d > 0 ? Ui.WARN : Ui.OK);
        line(sb, "Abbrüche gesamt", String.valueOf(s.dropsAll), Ui.TEXT);
        line(sb, "Ø Ausfallzeit", EventLog.fmtDur(s.avgDown), Ui.TEXT);
        line(sb, "Längster Ausfall", EventLog.fmtDur(s.maxDown), Ui.TEXT);
        TextView st = Ui.text(this, sb, 13, Ui.TEXT, false);
        st.setPadding(0, Ui.dp(this, 6), 0, 0);
        sc.addView(st);
        String verdict = verdict(evs);
        if (!verdict.isEmpty()) para(sc, verdict);
        LinearLayout r = Ui.row(this);
        r.addView(Ui.button(this, "BERICHT TEILEN", Ui.CYAN, v -> shareReport()));
        r.addView(Ui.button(this, "LEEREN", Ui.MAGENTA, v -> confirmClear()));
        sc.addView(r);
        add(sc);

        LinearLayout lc = Ui.card(this, Ui.DIM);
        boolean raw = Prefs.showRaw(this);
        CheckBox cb = new CheckBox(this);
        Ui.check(cb);
        cb.setText("Alle Einzelmeldungen anzeigen (ACL/ASHA/LE)");
        cb.setTextColor(Ui.DIM);
        cb.setChecked(raw);
        cb.setOnCheckedChangeListener((b, v) -> { Prefs.setShowRaw(this, v); render(false); });
        lc.addView(cb);
        int shown = 0;
        for (int i = evs.size() - 1; i >= 0 && shown < 300; i--) {
            EventLog.Ev e = evs.get(i);
            if (!raw && EventLog.RAW.equals(e.type)) continue;
            lc.addView(eventRow(e));
            shown++;
        }
        if (shown == 0) dim(lc, "Noch keine Einträge. Die Überwachung startet automatisch.");
        add(lc);
    }

    private View eventRow(EventLog.Ev e) {
        int col;
        switch (e.type) {
            case EventLog.DROP: col = Ui.BAD; break;
            case EventLog.BACK: col = Ui.OK; break;
            case EventLog.BT_OFF: case EventLog.BT_ON: col = Ui.WARN; break;
            case EventLog.RAW: col = Ui.DIM; break;
            case EventLog.HEAL: col = Ui.MAGENTA; break;
            default: col = Ui.CYAN;
        }
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));
        TextView a = Ui.mono(this, EventLog.fmtTime(e.t) + "  " + EventLog.label(e.type), 11, col);
        r.addView(a);
        String txt = e.detail;
        if (EventLog.BACK.equals(e.type) && e.dur > 0) txt += " · Ausfall " + EventLog.fmtDur(e.dur);
        if (EventLog.HEAL.equals(e.type) && e.dur > 0) txt += " · Dauer " + EventLog.fmtDur(e.dur);
        r.addView(Ui.text(this, txt, 13, EventLog.RAW.equals(e.type) ? Ui.DIM : Ui.TEXT, false));
        View line = new View(this);
        line.setBackgroundColor(0x228A8AA3);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.addView(r);
        wrap.addView(line, new LinearLayout.LayoutParams(-1, Ui.dp(this, 1)));
        return wrap;
    }

    /** Grobe Einschätzung: eine Seite vs. beide, gehäuft vs. selten. */
    private String verdict(List<EventLog.Ev> evs) {
        long now = System.currentTimeMillis();
        java.util.Map<String, Integer> per = new java.util.HashMap<>();
        java.util.Map<String, String> nm = new java.util.HashMap<>();
        for (EventLog.Ev e : evs) {
            if (!EventLog.DROP.equals(e.type) || now - e.t > 7L * 24 * 3600_000) continue;
            Integer n = per.get(e.addr);
            per.put(e.addr, n == null ? 1 : n + 1);
            nm.put(e.addr, e.name);
        }
        if (per.isEmpty()) return "";
        if (per.size() == 1) {
            String a = per.keySet().iterator().next();
            if (per.get(a) >= 3)
                return "Auffällig: Die Abbrüche betreffen nur „" + nm.get(a) + "“. Tritt das auch an einem zweiten Handy auf, spricht das für das Hörgerät (Firmware, Akku, Bluetooth-Modul) → zum KIND-Hörakustiker.";
        }
        int total = 0;
        for (int n : per.values()) total += n;
        if (total >= 5)
            return "Häufige Abbrüche auf mehreren Geräten: eher Handy-Seite (App-Daten, Akku-Optimierung, HyperOS). Unter „Hilfe“ die Schritte 3 bis 7 durchgehen.";
        return "";
    }

    private void confirmClear() {
        new AlertDialog.Builder(this)
                .setTitle("Protokoll leeren?")
                .setMessage("Alle Einträge werden gelöscht. Tipp: vorher „Bericht teilen“ für den Hörakustiker.")
                .setPositiveButton("Leeren", (d, w) -> { EventLog.clear(this); render(true); })
                .setNegativeButton("Abbrechen", null)
                .show();
    }

    private void shareReport() {
        List<EventLog.Ev> evs = EventLog.all(this);
        EventLog.Stats s = EventLog.stats(evs);
        StringBuilder b = new StringBuilder();
        b.append("HÖR-WÄCHTER – Verbindungsbericht\n");
        b.append("Erstellt: ").append(EventLog.fmtTime(System.currentTimeMillis())).append("\n\n");
        b.append("Handy: ").append(Build.MANUFACTURER).append(" ").append(Build.MODEL)
                .append(", Android ").append(Build.VERSION.RELEASE);
        String hyper = sysProp("ro.mi.os.version.name");
        if (!hyper.isEmpty()) b.append(", HyperOS ").append(hyper);
        b.append("\nSteuer-App: ").append(Actions.P_NAME[Prefs.platform(this)]).append("\n");
        b.append("ASHA: ").append(String.valueOf(BtState.get(this).ashaAvailable())).append(" · LE Audio: ").append(BtState.get(this).leAudioSupport()).append("\n\n");
        b.append("Hörgeräte:\n");
        for (BtState.Dev d : BtState.get(this).snapshot())
            b.append(" - ").append(d.name).append(" (").append(BtState.sideName(d.side)).append(") jetzt ")
                    .append(d.connected() ? "verbunden" : "getrennt").append("\n");
        b.append("\nAbbrüche 24 h / 7 Tage / gesamt: ").append(s.drops24h).append(" / ").append(s.drops7d).append(" / ").append(s.dropsAll);
        b.append("\nØ Ausfallzeit: ").append(EventLog.fmtDur(s.avgDown)).append(" · längster: ").append(EventLog.fmtDur(s.maxDown)).append("\n\n");
        b.append("Ereignisse (neueste zuerst):\n");
        int n = 0;
        for (int i = evs.size() - 1; i >= 0 && n < 400; i--) {
            EventLog.Ev e = evs.get(i);
            if (EventLog.RAW.equals(e.type) && !Prefs.showRaw(this)) continue;
            b.append(EventLog.fmtTime(e.t)).append("  ").append(EventLog.label(e.type)).append("  ").append(e.detail);
            if (e.dur > 0) b.append(" (Ausfall ").append(EventLog.fmtDur(e.dur)).append(")");
            b.append("\n");
            n++;
        }
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_SUBJECT, "Hörgeräte-Verbindungsbericht");
        i.putExtra(Intent.EXTRA_TEXT, b.toString());
        try { startActivity(Intent.createChooser(i, "Bericht teilen")); } catch (Exception ignored) {}
    }

    // ------------------------------------------------------------------ FIX (Checkliste)

    private static final String[][] STEPS = {
            {"1", "SCHNELL (2 MIN.)", "Hörgeräte-App ganz schließen → Hintergrund-Apps schließen → Bluetooth aus und an → Hörgeräte neu starten (Batteriefach auf/zu oder kurz ins Ladegerät) → Handy neu starten. Nach dem Neustart sind die Hörgeräte ca. 3 Minuten im Kopplungsmodus."},
            {"2", "UPDATES", "HyperOS, die Hörgeräte-App und die Hörgeräte-Firmware aktualisieren. Die Firmware spielt meist der Hörakustiker auf."},
            {"3", "BERECHTIGUNGEN & AKKU", "In der App-Info der Hörgeräte-App „Geräte in der Nähe“/Bluetooth und Standort erlauben. Akku-Optimierung auf „Keine Einschränkungen“. Auf Xiaomi/Poco zusätzlich Autostart einschalten."},
            {"4", "ALLES ENTKOPPELN", "In den Bluetooth-Einstellungen JEDEN Hörgeräte-Eintrag entfernen – pro Seite kann es mehrere geben. In der Hörgeräte-App „Hörgeräte vergessen/entkoppeln“."},
            {"5", "BLUETOOTH-CACHE LEEREN", "App-Info der Bluetooth-System-App: Beenden erzwingen → Speicher → Cache leeren."},
            {"6", "APP ZURÜCKSETZEN", "App-Daten der Hörgeräte-App löschen oder die App neu installieren – nur aus Google Play. Half bei HyperOS-Problemen nach App-Updates."},
            {"7", "NEU KOPPELN", "Handy neu starten → Hörgeräte neu starten → über die Hörgeräte-App koppeln (nicht über das normale Bluetooth-Menü) → Kopplungsanfrage für JEDE Seite bestätigen, auch in den Benachrichtigungen nachsehen."},
            {"8", "AUFRÄUMEN", "Hörgeräte nur mit einem Handy koppeln. Unnötige Bluetooth-Kopplungen löschen (Starkey: weniger als 10). Handy nicht in der Gesäßtasche tragen."},
            {"9", "GEGENPROBE & AKUSTIKER", "Hörgeräte an einem zweiten Handy testen. Klappt es dort, liegt es am Handy. Versagen sie überall oder immer auf derselben Seite → KIND-Hörakustiker. Das Protokoll aus dem Hör-Wächter mitnehmen."}
    };

    private String openStep = "1";

    private void renderFix() {
        int pf = Prefs.platform(this);
        LinearLayout head = Ui.card(this, Ui.MAGENTA);
        title(head, "FEHLERBEHEBUNG", Ui.MAGENTA);
        dim(head, "Von schnell zu gründlich. Erst zur nächsten Stufe, wenn die vorige nicht geholfen hat. Steuer-App: " + Actions.P_NAME[pf]);
        if (pf == 2) para(head, "⚠ KINDwings: unter Android gibt es grundsätzlich kein Audio-Streaming – das ist kein Fehler.");
        head.addView(Ui.button(this, "Haken zurücksetzen", Ui.DIM, v -> { Prefs.resetChecklist(this); render(false); }));
        add(head);

        for (String[] s : STEPS) {
            String key = s[0];
            boolean done = Prefs.checked(this, key);
            LinearLayout c = Ui.card(this, done ? Ui.OK : Ui.CYAN);
            CheckBox cb = new CheckBox(this);
            Ui.check(cb);
            cb.setText("Schritt " + s[0] + " · " + s[1].charAt(0) + s[1].substring(1).toLowerCase(Locale.GERMANY).replace("akustiker", "Akustiker").replace("bluetooth", "Bluetooth").replace("app", "App"));
            cb.setTextColor(done ? Ui.OK : Ui.CYAN);
            cb.setTypeface(android.graphics.Typeface.create("sans-serif-medium", android.graphics.Typeface.NORMAL));
            cb.setChecked(done);
            cb.setOnCheckedChangeListener((b, v) -> { Prefs.setChecked(this, key, v); render(false); });
            c.addView(cb);
            if (key.equals(openStep)) {
                para(c, s[2]);
                addStepActions(c, key, pf);
            } else {
                TextView more = Ui.text(this, "Antippen für Anleitung", 12, Ui.DIM, false);
                more.setPadding(Ui.dp(this, 32), 0, 0, 0);
                c.addView(more);
            }
            c.setOnClickListener(v -> { openStep = key.equals(openStep) ? null : key; render(false); });
            add(c);
        }
    }

    private void addStepActions(LinearLayout c, String key, int pf) {
        switch (key) {
            case "1":
                fullButton(c, "BLUETOOTH-EINSTELLUNGEN", Ui.CYAN, v -> Actions.bluetooth(this));
                break;
            case "2":
                fullButton(c, "SYSTEM-UPDATE", Ui.CYAN, v -> Actions.systemUpdate(this));
                fullButton(c, "HÖRGERÄTE-APP IM PLAY STORE", Ui.CYAN, v -> Actions.store(this, pf));
                break;
            case "3":
                fullButton(c, "APP-INFO HÖRGERÄTE-APP", Ui.CYAN, v -> Actions.appInfo(this, Actions.P_PKG[pf]));
                fullButton(c, "AKKU-OPTIMIERUNG", Ui.CYAN, v -> Actions.batteryList(this));
                fullButton(c, "AUTOSTART (XIAOMI/POCO)", Ui.CYAN, v -> Actions.autostart(this));
                break;
            case "4":
                fullButton(c, "BLUETOOTH-EINSTELLUNGEN", Ui.CYAN, v -> Actions.bluetooth(this));
                fullButton(c, "MENÜ „HÖRGERÄTE“", Ui.CYAN, v -> Actions.hearingDevices(this));
                break;
            case "5":
                fullButton(c, "BLUETOOTH-SYSTEM-APP", Ui.CYAN, v -> Actions.bluetoothSystemApp(this));
                break;
            case "6":
                fullButton(c, "APP-INFO HÖRGERÄTE-APP", Ui.CYAN, v -> Actions.appInfo(this, Actions.P_PKG[pf]));
                fullButton(c, "NEU INSTALLIEREN (PLAY STORE)", Ui.CYAN, v -> Actions.store(this, pf));
                break;
            case "7":
                fullButton(c, "HÖRGERÄTE-APP ÖFFNEN", Ui.CYAN, v -> Actions.launch(this, pf));
                fullButton(c, "MENÜ „HÖRGERÄTE“", Ui.CYAN, v -> Actions.hearingDevices(this));
                if (pf == 3) fullButton(c, "MYPHONAK JUNIOR (PLAY STORE)", Ui.MAGENTA, v -> Actions.store(this, 3));
                break;
            case "8":
                fullButton(c, "BLUETOOTH-EINSTELLUNGEN", Ui.CYAN, v -> Actions.bluetooth(this));
                break;
            case "9":
                fullButton(c, "BERICHT TEILEN", Ui.CYAN, v -> shareReport());
                fullButton(c, "KIND-HOTLINE 0800 6 999 333", Ui.MAGENTA, v -> Actions.dialKind(this));
                dim(c, "Hotline-Nummer stammt aus einer KIND-Anleitung von 2020/21 – für 2026 nicht nachgeprüft.");
                break;
            default:
                break;
        }
    }

    // ------------------------------------------------------------------ INFO / UPDATE

    // ------------------------------------------------------------------ HILFE (einfach) + Erweitert

    private void renderHelp() {

        LinearLayout s = Ui.card(this, Ui.DIM);
        title(s, "EINSTELLUNGEN", Ui.DIM);
        boolean auto = Prefs.autoHeal(this) && Prefs.rangeGuard(this);
        CheckBox a = new CheckBox(this);
        Ui.check(a);
        a.setText("Automatisch neu verbinden");
        a.setTextColor(Ui.TEXT);
        a.setChecked(auto);
        a.setOnCheckedChangeListener((b, v) -> { Prefs.setAutoHeal(this, v); Prefs.setRangeGuard(this, v); if (v && !WatchService.running) toggleMonitor(); });
        s.addView(a);
        CheckBox n = new CheckBox(this);
        Ui.check(n);
        n.setText("Benachrichtigen, wenn ein Hörgerät die Verbindung verliert");
        n.setTextColor(Ui.TEXT);
        n.setChecked(Prefs.alarmOn(this));
        n.setOnCheckedChangeListener((b, v) -> Prefs.setAlarmOn(this, v));
        s.addView(n);
        CheckBox u = new CheckBox(this);
        Ui.check(u);
        u.setText("Updates automatisch suchen");
        u.setTextColor(Ui.TEXT);
        u.setChecked(Prefs.autoUpdate(this));
        u.setOnCheckedChangeListener((b, v) -> Prefs.setAutoUpdate(this, v));
        s.addView(u);
        dim(s, "Version " + BuildConfig.VERSION_NAME);
        s.addView(Ui.button(this, "Nach Updates suchen", Ui.ACCENT, v -> checkUpdate(true)));
        add(s);

        renderFix();

        add(Ui.button(this, advanced ? "Erweitert ausblenden" : "Erweitert (Tune-up, Diagnose, Systemrechte …)", Ui.DIM, v -> { advanced = !advanced; render(false); }));
        if (advanced) { renderStatus(); renderInfo(); }
    }

    private void renderInfo() {
        LinearLayout u = Ui.card(this, Ui.CYAN);
        title(u, "VERSION & UPDATE", Ui.CYAN);
        para(u, "Hör-Wächter " + BuildConfig.VERSION_NAME + " (Code " + BuildConfig.VERSION_CODE + ")");
        fullButton(u, "JETZT NACH UPDATES SUCHEN", Ui.CYAN, v -> checkUpdate(true));
        CheckBox au = new CheckBox(this);
        Ui.check(au);
        au.setText("Beim Start automatisch nach Updates suchen");
        au.setTextColor(Ui.TEXT);
        au.setChecked(Prefs.autoUpdate(this));
        au.setOnCheckedChangeListener((b, v) -> Prefs.setAutoUpdate(this, v));
        u.addView(au);
        dim(u, "Updates kommen aus GitHub (Orgoner-DE/OrgonerKit, Releases „hoer-waechter-…“). Einstellungen und Protokoll bleiben beim Update erhalten.");
        fullButton(u, "RELEASE-SEITE ÖFFNEN", Ui.DIM, v -> Actions.web(this, "https://github.com/" + Updater.REPO + "/releases"));
        add(u);

        LinearLayout a = Ui.card(this, Ui.MAGENTA);
        title(a, "ALARM", Ui.MAGENTA);
        CheckBox al = new CheckBox(this);
        Ui.check(al);
        al.setText("Benachrichtigung bei Verbindungsabbruch");
        al.setTextColor(Ui.TEXT);
        al.setChecked(Prefs.alarmOn(this));
        al.setOnCheckedChangeListener((b, v) -> Prefs.setAlarmOn(this, v));
        a.addView(al);
        add(a);

        LinearLayout k = Ui.card(this, Ui.DIM);
        title(k, "WAS DIE APP KANN – UND WAS NICHT", Ui.TEXT);
        para(k, "✓ Status jedes Hörgeräts live anzeigen (Bluetooth, ASHA, LE Audio)\n✓ Abbrüche im Hintergrund erkennen, melden und mit Ausfallzeit protokollieren\n✓ Bericht für den Hörakustiker teilen\n✓ Direkt zu den richtigen Einstellungen springen (auch HyperOS-Autostart)\n✓ Eingreifen: Bluetooth neu starten (von Hand oder automatisch bei Abbruch), Verbindung anstoßen, Kopplung entfernen, neu koppeln\n✓ System-Modus (Shizuku): ASHA/LE-Audio direkt verbinden/trennen, Auto-Verbinden erzwingen, System-Diagnose");
        para(k, "✗ Ohne Shizuku: ASHA-/LE-Audio-Profil nicht direkt schalten (nur über Bluetooth-Neustart)\n✗ Keine Hörgeräte-Steuerung (Lautstärke, Programme) – die läuft über die verschlüsselten Hersteller-Protokolle der KIND-Apps.");
        dim(k, "Datenschutz: Keine Werbung, kein Tracking. Das Protokoll bleibt auf dem Handy. Internet wird nur für die Update-Suche genutzt.");
        add(k);

        LinearLayout x = Ui.card(this, Ui.DIM);
        title(x, "2HARD4YOU // MITTELTHÜRINGEN 777", Ui.MAGENTA);
        dim(x, "Kein offizielles Produkt von KIND, Oticon, Starkey, audifon oder Phonak.");
        add(x);
    }

    private void checkUpdate(boolean manual) {
        if (manual) Toast.makeText(this, "Suche nach Updates …", Toast.LENGTH_SHORT).show();
        new Thread(() -> {
            try {
                Updater.Info inf = Updater.fetchLatest();
                runOnUiThread(() -> {
                    if (isFinishing()) return;
                    if (inf != null && inf.code > BuildConfig.VERSION_CODE) Updater.offer(this, inf);
                    else if (manual) Toast.makeText(this, "Du hast die neueste Version (" + BuildConfig.VERSION_NAME + ").", Toast.LENGTH_LONG).show();
                });
            } catch (Exception e) {
                if (manual) runOnUiThread(() -> Toast.makeText(this, "Update-Suche fehlgeschlagen: " + e.getMessage(), Toast.LENGTH_LONG).show());
            }
        }).start();
    }

    private void showIntro() {
        Prefs.setSeenIntro(this);
        new AlertDialog.Builder(this)
                .setTitle("Willkommen beim Hör-Wächter")
                .setMessage("1. Bluetooth-Berechtigung erteilen.\n2. Steuer-App wählen (KINDconnect, KINDiLink, KINDwings …).\n3. Hörgeräte zuordnen – verbundene ASHA-/LE-Audio-Hörgeräte werden automatisch erkannt.\n4. Alles Weitere läuft automatisch.\n\nBei Problemen: „Hilfe“.")
                .setPositiveButton("Los", (d, w) -> pickPlatform())
                .show();
    }

    // ------------------------------------------------------------------ Hilfen

    private static String sysProp(String key) {
        try {
            Class<?> c = Class.forName("android.os.SystemProperties");
            Method m = c.getMethod("get", String.class, String.class);
            Object r = m.invoke(null, key, "");
            return r == null ? "" : r.toString();
        } catch (Throwable t) { return ""; }
    }
}
