package de.h4y.xraydroid;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.widget.AdapterView;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.InetAddress;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

public class MainActivity extends Activity {

    private static final int GREEN = Color.rgb(0, 255, 120);
    private static final int RED = Color.rgb(255, 40, 90);
    private static final int DIM = Color.rgb(0, 110, 60);
    private static final int BG = Color.rgb(3, 8, 5);
    private static final int BRIDGE_PORT = 18777;
    private static final Pattern ANSI = Pattern.compile("\u001B\\[[;\\d?]*[A-Za-z]");

    private static final String[] MODES = {
            "Web-Scan mit Crawler",
            "Web-Scan einzelne URL",
            "Passiv-Proxy 127.0.0.1:7777",
            "Service-Scan host:port"
    };

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final StringBuilder logBuf = new StringBuilder();
    private final StringBuilder pending = new StringBuilder();
    private boolean flushQueued = false;

    private SharedPreferences prefs;
    private EditText target, plugins;
    private Spinner mode;
    private CheckBox auth, bridgeBox;
    private TextView logView, status;
    private ScrollView logScroll;
    private Button startBtn, stopBtn;

    private volatile Process proc;
    private DnsBridge bridge;
    private PowerManager.WakeLock wake;
    private String lastReport;

    // ---------- Lebenszyklus ----------

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("xd", MODE_PRIVATE);
        buildUi();
        bridge = new DnsBridge(BRIDGE_PORT, this::log);
        log("2H4Y // SECNET " + BuildConfig.VERSION_NAME + "  |  xray " + xrayTag());
        log("Engine: chaitin/xray – https://github.com/chaitin/xray");
        log("Nur Ziele scannen, für die du eine Erlaubnis hast.\n");
        new Thread(this::setupIfNeeded).start();
        autoUpdateCheck();
    }

    @Override
    protected void onPause() {
        super.onPause();
        prefs.edit()
                .putString("target", target.getText().toString())
                .putString("plugins", plugins.getText().toString())
                .putInt("mode", mode.getSelectedItemPosition())
                .putBoolean("bridge", bridgeBox.isChecked())
                .apply();
    }

    @Override
    protected void onDestroy() {
        stopScan();
        bridge.stop();
        super.onDestroy();
    }

    // ---------- Oberfläche ----------

    private int dp(int v) {
        return (int) TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics());
    }

    private GradientDrawable box(int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Color.BLACK);
        g.setStroke(dp(1), stroke);
        g.setCornerRadius(dp(6));
        return g;
    }

    private Button btn(String t, int color) {
        Button bt = new Button(this);
        bt.setText(t);
        bt.setAllCaps(true);
        bt.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        bt.setTextColor(color);
        bt.setTextSize(13);
        bt.setBackground(box(color));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(44), 1f);
        lp.setMargins(dp(3), dp(3), dp(3), dp(3));
        bt.setLayoutParams(lp);
        return bt;
    }

    private EditText field(String hint, String val) {
        EditText e = new EditText(this);
        e.setHint(hint);
        e.setText(val);
        e.setSingleLine(true);
        e.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_URI);
        e.setTypeface(Typeface.MONOSPACE);
        e.setTextColor(GREEN);
        e.setHintTextColor(DIM);
        e.setTextSize(14);
        e.setBackground(box(DIM));
        e.setPadding(dp(10), dp(8), dp(10), dp(8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(dp(3), dp(4), dp(3), dp(4));
        e.setLayoutParams(lp);
        return e;
    }

    private void buildUi() {
        getWindow().setStatusBarColor(Color.BLACK);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(10), dp(12), dp(10), dp(10));

        TextView title = new TextView(this);
        title.setText("2H4Y // SECNET");
        title.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        title.setTextColor(GREEN);
        title.setTextSize(22);
        title.setShadowLayer(12, 0, 0, GREEN);
        root.addView(title);

        status = new TextView(this);
        status.setTypeface(Typeface.MONOSPACE);
        status.setTextColor(DIM);
        status.setTextSize(11);
        status.setText("MITTELTHÜRINGEN 777 · v" + BuildConfig.VERSION_NAME + " · xray " + xrayTag() + " · BEREIT");
        root.addView(status);

        mode = new Spinner(this);
        ArrayAdapter<String> ad = new ArrayAdapter<String>(this, android.R.layout.simple_spinner_item, MODES) {
            @Override public View getView(int p, View v, ViewGroup g) { return style(super.getView(p, v, g)); }
            @Override public View getDropDownView(int p, View v, ViewGroup g) {
                View x = style(super.getDropDownView(p, v, g));
                x.setBackgroundColor(Color.BLACK);
                return x;
            }
            private View style(View v) {
                TextView t = (TextView) v;
                t.setTextColor(GREEN);
                t.setTypeface(Typeface.MONOSPACE);
                t.setPadding(dp(10), dp(10), dp(10), dp(10));
                return t;
            }
        };
        mode.setAdapter(ad);
        mode.setBackground(box(DIM));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        mlp.setMargins(dp(3), dp(10), dp(3), dp(4));
        mode.setLayoutParams(mlp);
        root.addView(mode);

        target = field("Ziel: https://example.local  ·  bei Service: host:port", prefs.getString("target", ""));
        root.addView(target);
        plugins = field("Plugins (optional): xss,sqldet,dirscan · Service: Modul z. B. tomcat", prefs.getString("plugins", ""));
        root.addView(plugins);

        mode.setSelection(Math.min(prefs.getInt("mode", 0), MODES.length - 1));
        mode.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener() {
            @Override public void onItemSelected(AdapterView<?> p, View v, int pos, long id) {
                target.setEnabled(pos != 2);
                target.setAlpha(pos == 2 ? 0.4f : 1f);
            }
            @Override public void onNothingSelected(AdapterView<?> p) {}
        });

        auth = new CheckBox(this);
        auth.setText("Ich bin berechtigt, dieses Ziel zu testen");
        auth.setTextColor(GREEN);
        auth.setTypeface(Typeface.MONOSPACE);
        auth.setTextSize(12);
        auth.setButtonTintList(android.content.res.ColorStateList.valueOf(GREEN));
        root.addView(auth);

        bridgeBox = new CheckBox(this);
        bridgeBox.setText("DNS-Brücke (Android löst Hostnamen auf)");
        bridgeBox.setChecked(prefs.getBoolean("bridge", true));
        bridgeBox.setTextColor(DIM);
        bridgeBox.setTypeface(Typeface.MONOSPACE);
        bridgeBox.setTextSize(12);
        bridgeBox.setButtonTintList(android.content.res.ColorStateList.valueOf(DIM));
        root.addView(bridgeBox);

        LinearLayout row1 = new LinearLayout(this);
        startBtn = btn("▶ Start", GREEN);
        stopBtn = btn("■ Stop", RED);
        stopBtn.setEnabled(false);
        stopBtn.setAlpha(0.4f);
        row1.addView(startBtn);
        row1.addView(stopBtn);
        root.addView(row1);

        LinearLayout rowG = new LinearLayout(this);
        Button monBtn = btn("⌁ Funk-Wächter (WLAN/LTE)", GREEN);
        rowG.addView(monBtn);
        root.addView(rowG);

        LinearLayout rowN = new LinearLayout(this);
        Button netBtn = btn("⇄ Netzwerkmonitor (NETMON)", GREEN);
        rowN.addView(netBtn);
        root.addView(rowN);

        LinearLayout rowS = new LinearLayout(this);
        Button gateBtn = btn("🛡 Schutz-Gateway (PC-Firewall-Brücke)", GREEN);
        rowS.addView(gateBtn);
        root.addView(rowS);

        LinearLayout row2 = new LinearLayout(this);
        Button rep = btn("Berichte", GREEN);
        Button upd = btn("Update", GREEN);
        Button menu = btn("Menü", GREEN);
        row2.addView(rep);
        row2.addView(upd);
        row2.addView(menu);
        root.addView(row2);

        logScroll = new ScrollView(this);
        logScroll.setBackground(box(DIM));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        slp.setMargins(dp(3), dp(6), dp(3), 0);
        logScroll.setLayoutParams(slp);
        logView = new TextView(this);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setTextColor(GREEN);
        logView.setTextSize(10.5f);
        logView.setTextIsSelectable(true);
        logView.setPadding(dp(8), dp(8), dp(8), dp(8));
        logScroll.addView(logView);
        root.addView(logScroll);

        setContentView(root);

        startBtn.setOnClickListener(v -> startScan());
        stopBtn.setOnClickListener(v -> stopScan());
        monBtn.setOnClickListener(v -> startActivity(new Intent(this, MonitorActivity.class)));
        netBtn.setOnClickListener(v -> startActivity(new Intent(this, de.h4y.xraydroid.netmon.NetMonActivity.class)));
        gateBtn.setOnClickListener(v -> startActivity(new Intent(this, de.h4y.xraydroid.gate.GateActivity.class)));
        rep.setOnClickListener(v -> showReports());
        upd.setOnClickListener(v -> checkUpdate(true));
        menu.setOnClickListener(v -> showMenu());
    }

    // ---------- Log ----------

    private void log(String s) {
        synchronized (pending) {
            pending.append(ANSI.matcher(s).replaceAll("")).append('\n');
            if (flushQueued) return;
            flushQueued = true;
        }
        ui.postDelayed(this::flushLog, 120);
    }

    private void flushLog() {
        String add;
        synchronized (pending) {
            add = pending.toString();
            pending.setLength(0);
            flushQueued = false;
        }
        logBuf.append(add);
        if (logBuf.length() > 120000) logBuf.delete(0, logBuf.length() - 90000);
        logView.setText(logBuf);
        logScroll.post(() -> logScroll.fullScroll(View.FOCUS_DOWN));
    }

    private void setStatus(String s) {
        ui.post(() -> status.setText("MITTELTHÜRINGEN 777 · v" + BuildConfig.VERSION_NAME + " · xray " + xrayTag() + " · " + s));
    }

    // ---------- xray ----------

    private String xrayTag() {
        try (InputStream in = getAssets().open("xray_version.txt")) {
            byte[] b = new byte[64];
            int n = in.read(b);
            return n > 0 ? new String(b, 0, n, StandardCharsets.UTF_8).trim() : "?";
        } catch (Exception e) {
            return "?";
        }
    }

    private File bin() { return new File(getApplicationInfo().nativeLibraryDir, "libxray.so"); }

    /**
     * Arbeitsordner (cwd) von xray: files/xray/w.
     * Das Binary ist beim Build so gepatcht, dass es xray.yaml im Elternordner
     * des Arbeitsordners sucht (files/xray/xray.yaml) statt neben dem Programm.
     */
    private File work() {
        File d = new File(new File(getFilesDir(), "xray"), "w");
        d.mkdirs();
        return d;
    }

    /** Hauptconfig dorthin kopieren, wo xray sie sucht. */
    private void syncMainConfig() {
        File src = new File(work(), "xray.yaml");
        File dst = new File(work().getParentFile(), "xray.yaml");
        if (!src.exists()) return;
        try (InputStream in = new FileInputStream(src); OutputStream o = new FileOutputStream(dst)) {
            byte[] b = new byte[8192];
            int n;
            while ((n = in.read(b)) != -1) o.write(b, 0, n);
        } catch (Exception e) {
            log("[!] xray.yaml kopieren: " + e.getMessage());
        }
    }

    private File reports() {
        File d = new File(getFilesDir(), "reports");
        d.mkdirs();
        return d;
    }

    private File loader() { return new File(getApplicationInfo().nativeLibraryDir, "libld.so"); }

    private volatile File glibcDir;

    /**
     * xray ist gegen glibc gelinkt. Die Bibliotheken liegen als lib*.so im APK;
     * hier bekommen sie per Symlink ihre echten Namen (libc.so.6 …) für den Loader.
     */
    private synchronized File glibcDir() {
        if (glibcDir != null) return glibcDir;
        File d = new File(getFilesDir(), "glibc");
        File[] old = d.listFiles();
        if (old != null) for (File f : old) f.delete();
        d.mkdirs();
        String nat = getApplicationInfo().nativeLibraryDir;
        try (BufferedReader br = new BufferedReader(new InputStreamReader(getAssets().open("glibc_map.txt"), StandardCharsets.UTF_8))) {
            String l;
            while ((l = br.readLine()) != null) {
                String[] p = l.trim().split("\\s+");
                if (p.length != 2) continue;
                try {
                    android.system.Os.symlink(nat + "/" + p[0], new File(d, p[1]).getAbsolutePath());
                } catch (Exception e) {
                    log("[!] symlink " + p[1] + ": " + e.getMessage());
                }
            }
        } catch (Exception e) {
            log("[!] glibc_map: " + e.getMessage());
        }
        glibcDir = d;
        return d;
    }

    private ProcessBuilder pb(List<String> args) {
        List<String> cmd = new ArrayList<>();
        if (loader().exists()) {
            cmd.add(loader().getAbsolutePath());
            cmd.add("--library-path");
            cmd.add(glibcDir().getAbsolutePath());
        }
        cmd.add(bin().getAbsolutePath());
        cmd.addAll(args);
        ProcessBuilder p = new ProcessBuilder(cmd);
        p.directory(work());
        p.redirectErrorStream(true);
        Map<String, String> env = p.environment();
        File tmp = new File(getCacheDir(), "tmp");
        tmp.mkdirs();
        env.put("TMPDIR", tmp.getAbsolutePath());
        env.put("HOME", work().getAbsolutePath());
        env.put("NO_COLOR", "1");
        // rseq-Registrierung aus: wird vom Android-Seccomp-Filter nicht überall erlaubt
        env.put("GLIBC_TUNABLES", "glibc.pthread.rseq=0");
        return p;
    }

    /** Kurzen Befehl ausführen und Ausgabe ins Log schreiben (Hintergrund-Thread). */
    private int runShort(List<String> args, long timeoutMs) {
        try {
            Process p = pb(args).start();
            Thread r = new Thread(() -> pump(p.getInputStream()));
            r.start();
            long end = System.currentTimeMillis() + timeoutMs;
            while (p.isAlive() && System.currentTimeMillis() < end) Thread.sleep(150);
            if (p.isAlive()) { p.destroy(); Thread.sleep(500); p.destroyForcibly(); }
            r.join(1000);
            return p.exitValue();
        } catch (Exception e) {
            log("[!] " + e.getMessage());
            return -1;
        }
    }

    private void pump(InputStream in) {
        try (BufferedReader br = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String l;
            while ((l = br.readLine()) != null) log(l);
        } catch (Exception ignored) {}
    }

    private boolean hasConfig() {
        return new File(work(), "xray.yaml").exists() && new File(work().getParentFile(), "xray.yaml").exists();
    }

    private void setupIfNeeded() {
        if (!bin().exists()) {
            log("[!] xray-Binary fehlt im APK (" + bin() + ").");
            setStatus("FEHLER");
            return;
        }
        String key = "setup_" + BuildConfig.VERSION_CODE;
        if (prefs.getBoolean(key, false) && hasConfig()) {
            patchProxy();
            return;
        }
        setStatus("SETUP");
        log("[*] Erststart: xray-Konfiguration erzeugen …");
        runShort(Arrays.asList("version"), 30000);
        syncMainConfig();
        if (!new File(work(), "ca.crt").exists()) {
            runShort(Arrays.asList("genca"), 30000);
        }
        if (hasConfig()) {
            patchProxy();
            prefs.edit().putBoolean(key, true).apply();
            log("[+] Setup fertig.\n");
        } else {
            log("[!] Keine config.yaml erzeugt – wird beim ersten Scan nachgeholt.\n");
        }
        setStatus("BEREIT");
    }

    /** Setzt in den xray-YAML-Dateien Client.proxy (1.9.x) bzw. http.proxy (ältere) auf die DNS-Brücke (oder leert ihn). */
    private void patchProxy() {
        boolean on = bridgeBox == null || bridgeBox.isChecked();
        String val = on ? "http://127.0.0.1:" + BRIDGE_PORT : "";
        File[] files = work().listFiles((d, n) -> n.endsWith(".yaml"));
        if (files == null) return;
        for (File f : files) {
            try {
                String txt = readFile(f);
                String[] lines = txt.split("\n", -1);
                boolean inHttp = false, changed = false;
                for (int i = 0; i < lines.length; i++) {
                    String ln = lines[i];
                    String tr = ln.trim();
                    if (tr.startsWith("#") || tr.isEmpty()) continue;
                    boolean top = !Character.isWhitespace(ln.charAt(0));
                    if (top) { inHttp = tr.startsWith("http:") || tr.startsWith("Client:"); continue; }
                    if (inHttp && tr.startsWith("proxy:")) {
                        String indent = ln.substring(0, ln.indexOf("proxy:"));
                        String nl = indent + "proxy: \"" + val + "\"";
                        if (!nl.equals(ln)) { lines[i] = nl; changed = true; }
                        inHttp = false;
                    }
                }
                if (changed) {
                    try (FileOutputStream o = new FileOutputStream(f)) {
                        o.write(String.join("\n", lines).getBytes(StandardCharsets.UTF_8));
                    }
                    log("[*] " + f.getName() + ": http.proxy = \"" + val + "\"");
                }
            } catch (Exception e) {
                log("[!] Patch " + f.getName() + ": " + e.getMessage());
            }
        }
    }

    private static String readFile(File f) throws Exception {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) f.length()];
            int off = 0, n;
            while (off < b.length && (n = in.read(b, off, b.length - off)) > 0) off += n;
            return new String(b, 0, off, StandardCharsets.UTF_8);
        }
    }

    private void startScan() {
        if (proc != null) { toast("Läuft bereits."); return; }
        int m = mode.getSelectedItemPosition();
        String t = target.getText().toString().trim();
        String pl = plugins.getText().toString().trim().replace(" ", "");
        if (!auth.isChecked()) { toast("Bestätige zuerst die Testerlaubnis."); return; }
        if (m != 2 && t.isEmpty()) { toast("Ziel fehlt."); return; }
        if ((m == 0 || m == 1) && !t.startsWith("http://") && !t.startsWith("https://")) t = "http://" + t;

        final String tgt = t;
        String stamp = new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.GERMANY).format(new Date());
        final File out = new File(reports(), "xray-" + stamp + ".html");
        final boolean useBridge = bridgeBox.isChecked();

        setRunning(true);
        new Thread(() -> {
            try {
                if (!hasConfig()) setupIfNeeded();
                syncMainConfig();
                patchProxy();
                if (useBridge) {
                    bridge.start();
                    log("[*] DNS-Brücke aktiv auf 127.0.0.1:" + BRIDGE_PORT);
                }
                List<String> a = new ArrayList<>();
                switch (m) {
                    case 0: case 1: case 2:
                        a.add("webscan");
                        if (!pl.isEmpty()) { a.add("--plugins"); a.add(pl); }
                        if (m == 0) { a.add("--basic-crawler"); a.add(tgt); }
                        else if (m == 1) { a.add("--url"); a.add(tgt); }
                        else { a.add("--listen"); a.add("127.0.0.1:7777"); }
                        break;
                    default: {
                        String hp = tgt.replaceFirst("^[a-zA-Z]+://", "");
                        int slash = hp.indexOf('/');
                        if (slash > 0) hp = hp.substring(0, slash);
                        int c = hp.lastIndexOf(':');
                        String host = c > 0 ? hp.substring(0, c) : hp;
                        String port = c > 0 ? hp.substring(c + 1) : "80";
                        String ip = InetAddress.getByName(host).getHostAddress();
                        log("[*] " + host + " → " + ip);
                        a.add("servicescan");
                        if (!pl.isEmpty()) { a.add("--module"); a.add(pl); }
                        a.add("--target");
                        a.add(ip + ":" + port);
                    }
                }
                a.add("--html-output");
                a.add(out.getAbsolutePath());
                log("\n$ xray " + String.join(" ", a));
                if (m == 2) {
                    log("[i] Browser/App-Proxy auf 127.0.0.1:7777 stellen. Für HTTPS: Menü → CA-Zertifikat exportieren.");
                }
                setStatus("SCAN LÄUFT");
                Process p = pb(a).start();
                proc = p;
                pump(p.getInputStream());
                int rc = p.waitFor();
                log("\n[=] xray beendet (Code " + rc + ")");
                if (out.exists()) {
                    lastReport = out.getAbsolutePath();
                    log("[+] Bericht: " + out.getName() + "  → Berichte");
                } else {
                    log("[i] Kein Bericht erzeugt (keine Funde oder Abbruch).");
                }
            } catch (Exception e) {
                log("[!] " + e.getMessage());
            } finally {
                proc = null;
                bridge.stop();
                ui.post(() -> setRunning(false));
                setStatus("BEREIT");
            }
        }, "xray-run").start();
    }

    private void stopScan() {
        Process p = proc;
        if (p == null) return;
        log("[*] Stoppe …");
        p.destroy();
        ui.postDelayed(() -> { if (p.isAlive()) p.destroyForcibly(); }, 2500);
    }

    private void setRunning(boolean r) {
        startBtn.setEnabled(!r);
        startBtn.setAlpha(r ? 0.4f : 1f);
        stopBtn.setEnabled(r);
        stopBtn.setAlpha(r ? 1f : 0.4f);
        if (r) {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            PowerManager pm = (PowerManager) getSystemService(Context.POWER_SERVICE);
            wake = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "xraydroid:scan");
            wake.acquire(6 * 60 * 60 * 1000L);
        } else {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            if (wake != null && wake.isHeld()) wake.release();
            wake = null;
        }
    }

    // ---------- Berichte & Export ----------

    private File[] reportFiles() {
        File[] f = reports().listFiles((d, n) -> n.endsWith(".html"));
        if (f == null) return new File[0];
        Arrays.sort(f, (x, y) -> Long.compare(y.lastModified(), x.lastModified()));
        return f;
    }

    private void showReports() {
        File[] f = reportFiles();
        if (f.length == 0) { toast("Noch keine Berichte."); return; }
        String[] names = new String[f.length];
        for (int i = 0; i < f.length; i++) names[i] = f[i].getName() + "  (" + (f[i].length() / 1024) + " KB)";
        new AlertDialog.Builder(this)
                .setTitle("Berichte")
                .setItems(names, (d, i) -> reportAction(f[i]))
                .setNegativeButton("Schließen", null)
                .show();
    }

    private void reportAction(File f) {
        new AlertDialog.Builder(this)
                .setTitle(f.getName())
                .setItems(new String[]{"Öffnen", "Nach Download/XrayDroid exportieren", "Löschen"}, (d, i) -> {
                    if (i == 0) {
                        startActivity(new Intent(this, ReportActivity.class).putExtra("path", f.getAbsolutePath()));
                    } else if (i == 1) {
                        exportFile(f, "text/html");
                    } else {
                        new AlertDialog.Builder(this)
                                .setMessage(f.getName() + " löschen?")
                                .setPositiveButton("Löschen", (dd, w) -> { f.delete(); toast("Gelöscht."); })
                                .setNegativeButton("Abbrechen", null)
                                .show();
                    }
                })
                .show();
    }

    private void exportFile(File f, String mime) {
        try {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.MediaColumns.DISPLAY_NAME, f.getName());
            cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
            cv.put(MediaStore.MediaColumns.RELATIVE_PATH, "Download/XrayDroid");
            Uri u = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (u == null) throw new Exception("MediaStore verweigert");
            try (InputStream in = new FileInputStream(f); OutputStream o = getContentResolver().openOutputStream(u)) {
                byte[] b = new byte[16384];
                int n;
                while ((n = in.read(b)) != -1) o.write(b, 0, n);
            }
            toast("Gespeichert: Download/XrayDroid/" + f.getName());
        } catch (Exception e) {
            toast("Export fehlgeschlagen: " + e.getMessage());
        }
    }

    // ---------- Menü ----------

    private void showMenu() {
        String[] items = {
                "CA-Zertifikat exportieren (Passiv-Proxy HTTPS)",
                "Setup neu ausführen",
                "xray-Version / Hilfe anzeigen",
                "Log leeren",
                "Über & Lizenz"
        };
        new AlertDialog.Builder(this)
                .setTitle("Menü")
                .setItems(items, (d, i) -> {
                    switch (i) {
                        case 0: {
                            File ca = new File(work(), "ca.crt");
                            if (!ca.exists()) new Thread(() -> {
                                runShort(Arrays.asList("genca"), 30000);
                                ui.post(() -> { if (ca.exists()) exportFile(ca, "application/x-x509-ca-cert"); else toast("Kein CA erzeugt."); });
                            }).start();
                            else exportFile(ca, "application/x-x509-ca-cert");
                            break;
                        }
                        case 1:
                            prefs.edit().remove("setup_" + BuildConfig.VERSION_CODE).apply();
                            new Thread(this::setupIfNeeded).start();
                            break;
                        case 2:
                            new Thread(() -> runShort(Arrays.asList("--help"), 20000)).start();
                            break;
                        case 3:
                            logBuf.setLength(0);
                            logView.setText("");
                            break;
                        default:
                            about();
                    }
                })
                .show();
    }

    private void about() {
        TextView t = new TextView(this);
        t.setTypeface(Typeface.MONOSPACE);
        t.setTextColor(GREEN);
        t.setTextSize(12);
        t.setPadding(dp(18), dp(14), dp(18), dp(6));
        t.setGravity(Gravity.START);
        t.setText("2H4Y // SECNET " + BuildConfig.VERSION_NAME + "\n"
                + "2HARD4YOU · Mittelthüringen 777\n\n"
                + "Integriert: xray (" + xrayTag() + ") von Chaitin Tech\n"
                + "https://github.com/chaitin/xray\n\n"
                + "Nutzung nur gemäß xray-Haftungsausschluss (Disclaimer.md) und nur gegen Systeme, "
                + "für die eine ausdrückliche Testerlaubnis vorliegt.\n\n"
                + "Updates: github.com/" + Updater.REPO + " (Releases " + Updater.TAG_PREFIX + "*)");
        new AlertDialog.Builder(this)
                .setTitle("Über")
                .setView(t)
                .setPositiveButton("OK", null)
                .setNeutralButton("xray auf GitHub", (d, w) -> {
                    try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/chaitin/xray"))); } catch (Exception ignored) {}
                })
                .show();
    }

    // ---------- Updates ----------

    private void autoUpdateCheck() {
        if (prefs.getBoolean("stealth", false)) return; // Stealth/Lokal-Modus: keine Netz-Abfragen
        long last = prefs.getLong("upd_last", 0);
        if (System.currentTimeMillis() - last < 12L * 3600 * 1000) return;
        prefs.edit().putLong("upd_last", System.currentTimeMillis()).apply();
        checkUpdate(false);
    }

    private void checkUpdate(boolean manual) {
        if (manual) toast("Suche Updates …");
        new Thread(() -> {
            try {
                Updater.Info inf = Updater.fetchLatest();
                ui.post(() -> {
                    if (isFinishing()) return;
                    if (inf != null && inf.code > BuildConfig.VERSION_CODE) {
                        Updater.offer(this, inf);
                    } else if (manual) {
                        toast("Aktuell: " + BuildConfig.VERSION_NAME);
                    }
                });
            } catch (Exception e) {
                if (manual) ui.post(() -> toast("Update-Prüfung fehlgeschlagen: " + e.getMessage()));
            }
        }).start();
    }

    private void toast(String s) {
        Toast.makeText(this, s, Toast.LENGTH_LONG).show();
    }
}
