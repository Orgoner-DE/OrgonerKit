package de.twohard4you.stickflash;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.storage.StorageManager;
import android.os.storage.StorageVolume;
import android.provider.Settings;
import android.text.method.ScrollingMovementMethod;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.File;
import java.io.FileInputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity implements Jobs.Ui {

    static final int BG = 0xFF07070D, PANEL = 0xFF12121F, MAG = 0xFFFF2BD6, CYAN = 0xFF18E0FF, GREEN = 0xFF2BFF88, YEL = 0xFFFFD21F, RED = 0xFFFF3B5C, TXT = 0xFFD8D8F0, DIM = 0xFF7A7A99;
    static final int REQ_TREE = 1, REQ_ISO = 2;
    static final String MS_WIN10 = "https://www.microsoft.com/de-de/software-download/windows10ISO";
    static final String REL_URL = "https://github.com/" + Net.REPO + "/releases";

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler ui = new Handler(Looper.getMainLooper());
    private SharedPreferences prefs;
    private Saf saf;
    private LinearLayout content, tabs;
    private TextView logView, progLabel, banner;
    private ProgressBar prog;
    private Button cancelBtn;
    private volatile boolean busy, cancel;
    private String tab = "stick";
    private Jobs.IsoInfo iso;
    private int chosenIndex = -1;
    private String chosenName = "";

    // ================================================================== Aufbau
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        prefs = getSharedPreferences("stickflash", MODE_PRIVATE);
        try (java.io.InputStream in = getAssets().open("2H4Y-Dev.ps1")) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream(); byte[] bb = new byte[8192]; int r;
            while ((r = in.read(bb)) > 0) bo.write(bb, 0, r);
            Jobs.devScript = bo.toByteArray();
        } catch (java.io.IOException ignored) {}
        getWindow().setStatusBarColor(BG);
        getWindow().setNavigationBarColor(BG);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(12), dp(12), dp(12), dp(8));

        TextView title = text("2H4Y // STICKFLASH", 22, MAG, true);
        title.setLetterSpacing(0.08f);
        root.addView(title);
        root.addView(text("2HARD4YOU // MITTELTHÜRINGEN 777   v" + BuildConfig.VERSION_NAME, 11, CYAN, false));

        banner = text("", 13, YEL, true);
        banner.setVisibility(View.GONE);
        banner.setPadding(0, dp(6), 0, 0);
        banner.setOnClickListener(v -> showTab("hilfe"));
        root.addView(banner);

        HorizontalScrollView hs = new HorizontalScrollView(this);
        hs.setHorizontalScrollBarEnabled(false);
        tabs = new LinearLayout(this);
        hs.addView(tabs);
        LinearLayout.LayoutParams hp = new LinearLayout.LayoutParams(-1, -2);
        hp.topMargin = dp(10);
        root.addView(hs, hp);
        for (String[] t : new String[][]{{"stick", "STICK"}, {"sys", "2H4Y SYSTEM"}, {"doc", "STICKDOC"}, {"win", "WINDOWS 10"}, {"rep", "BERICHTE"}, {"hilfe", "HILFE & UPDATE"}}) {
            Button bt = button(t[1], CYAN);
            bt.setTag(t[0]);
            bt.setOnClickListener(v -> showTab((String) v.getTag()));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = dp(6);
            tabs.addView(bt, lp);
        }

        ScrollView sv = new ScrollView(this);
        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(0, dp(10), 0, dp(10));
        sv.addView(content);
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));

        // Arbeitsbereich unten
        LinearLayout work = new LinearLayout(this);
        work.setOrientation(LinearLayout.VERTICAL);
        work.setBackground(box(PANEL, MAG));
        work.setPadding(dp(10), dp(8), dp(10), dp(8));
        progLabel = text("bereit", 12, DIM, false);
        work.addView(progLabel);
        prog = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        prog.setMax(1000);
        prog.setProgressTintList(android.content.res.ColorStateList.valueOf(MAG));
        work.addView(prog);
        logView = text("", 11, TXT, false);
        logView.setTypeface(Typeface.MONOSPACE);
        logView.setMaxLines(7);
        logView.setMovementMethod(new ScrollingMovementMethod());
        work.addView(logView);
        cancelBtn = button("ABBRECHEN", RED);
        cancelBtn.setVisibility(View.GONE);
        cancelBtn.setOnClickListener(v -> { cancel = true; log("Abbruch angefordert ...", 2); });
        work.addView(cancelBtn);
        root.addView(work, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);

        String t = prefs.getString("tree", null);
        if (t != null) {
            try { saf = new Saf(getContentResolver(), Uri.parse(t)); saf.list(saf.rootId); }
            catch (Exception e) { saf = null; }
        }
        showTab(saf == null ? "stick" : "stick");
        checkAppUpdate(false);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (!busy && "stick".equals(tab)) showTab("stick");
    }

    // ================================================================== Hilfsfunktionen UI
    int dp(int v) { return Math.round(v * getResources().getDisplayMetrics().density); }

    TextView text(String s, int sp, int color, boolean bold) {
        TextView t = new TextView(this);
        t.setText(s); t.setTextSize(sp); t.setTextColor(color);
        if (bold) t.setTypeface(Typeface.DEFAULT_BOLD);
        return t;
    }

    GradientDrawable box(int fill, int stroke) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(fill); g.setCornerRadius(dp(10)); g.setStroke(dp(1), stroke);
        return g;
    }

    Button button(String s, int color) {
        Button b = new Button(this);
        b.setText(s); b.setTextColor(color); b.setAllCaps(false); b.setTextSize(13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(box(0xFF0D0D18, color));
        b.setPadding(dp(14), dp(8), dp(14), dp(8));
        return b;
    }

    Button bigButton(String s, int color, View.OnClickListener l) {
        Button b = button(s, color);
        b.setOnClickListener(l);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        b.setLayoutParams(lp);
        content.addView(b);
        return b;
    }

    LinearLayout card(String head, int color) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(box(PANEL, color));
        c.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        c.setLayoutParams(lp);
        if (head != null) c.addView(text(head, 15, color, true));
        content.addView(c);
        return c;
    }

    void para(ViewGroup g, String s, int color) {
        TextView t = text(s, 13, color, false);
        t.setPadding(0, dp(4), 0, 0);
        t.setLineSpacing(0, 1.15f);
        g.addView(t);
    }

    @Override
    public void log(String s, int level) {
        ui.post(() -> {
            int c = level == 1 ? GREEN : level == 2 ? YEL : level == 3 ? RED : TXT;
            String pre = level == 1 ? "[OK] " : level == 2 ? "[!!] " : level == 3 ? "[XX] " : "[..] ";
            android.text.SpannableString sp = new android.text.SpannableString(pre + s + "\n");
            sp.setSpan(new android.text.style.ForegroundColorSpan(c), 0, sp.length(), 0);
            logView.append(sp);
            int sc = logView.getLayout() == null ? 0 : logView.getLayout().getLineTop(logView.getLineCount()) - logView.getHeight();
            if (sc > 0) logView.scrollTo(0, sc);
        });
    }

    private long lastProg;
    @Override
    public void progress(long done, long total, String label) {
        long now = System.currentTimeMillis();
        if (now - lastProg < 120 && done < total) return;
        lastProg = now;
        ui.post(() -> {
            prog.setProgress(total > 0 ? (int) (done * 1000 / total) : 0);
            progLabel.setText(String.format(Locale.GERMANY, "%s   %.2f / %.2f GB", label, done / 1e9, total / 1e9));
        });
    }

    @Override
    public boolean cancelled() { return cancel; }

    interface Work { void run() throws Exception; }

    void run(String what, Work w, Runnable after) {
        if (busy) { log("Es laeuft noch etwas - bitte warten", 2); return; }
        busy = true; cancel = false;
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        cancelBtn.setVisibility(View.VISIBLE);
        progLabel.setText(what); prog.setProgress(0);
        log(what, 0);
        bg.execute(() -> {
            try { w.run(); }
            catch (Exception e) { log(e.getMessage() == null ? e.toString() : e.getMessage(), 3); }
            finally {
                ui.post(() -> {
                    busy = false;
                    getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
                    cancelBtn.setVisibility(View.GONE);
                    progLabel.setText("bereit");
                    if (after != null) after.run();
                });
            }
        });
    }

    boolean needStick() {
        if (saf != null) return true;
        log("Erst unter STICK einen Stick verbinden", 2);
        showTab("stick");
        return false;
    }

    // ================================================================== Reiter
    void showTab(String t) {
        tab = t;
        for (int i = 0; i < tabs.getChildCount(); i++) {
            Button b = (Button) tabs.getChildAt(i);
            boolean on = t.equals(b.getTag());
            b.setTextColor(on ? BG : CYAN);
            b.setBackground(on ? box(CYAN, CYAN) : box(0xFF0D0D18, CYAN));
        }
        content.removeAllViews();
        switch (t) {
            case "stick": tabStick(); break;
            case "sys": tabSystem(); break;
            case "doc": tabDoc(); break;
            case "win": tabWin(); break;
            case "rep": tabReports(); break;
            default: tabHelp(); break;
        }
    }

    // ---------------------------------------------------------------- STICK
    void tabStick() {
        LinearLayout c = card("USB-Stick", MAG);
        if (saf == null) para(c, "Noch kein Stick verbunden. Stick per OTG-Adapter anstecken und unten auswaehlen.", TXT);
        else {
            TextView st = text("lese Stick ...", 13, TXT, false);
            c.addView(st);
            final Saf s = saf;
            bg.execute(() -> {
                String fs = s.fileSystem(); long free = s.freeBytes();
                String doc = Jobs.stickDocVersion(s);
                boolean win = false, efi = false;
                try { win = s.find("autounattend.xml") != null && s.find("sources") != null; efi = s.find("EFI/BOOT") != null; } catch (Exception ignored) {}
                final boolean fWin = win, fEfi = efi, fWl = Jobs.hasWinLoader(s), fSys = Jobs.hasSystem(s);
                final String fSysV = fSys ? Jobs.systemVersion(s) : null;
                ui.post(() -> {
                    StringBuilder sb = new StringBuilder();
                    sb.append("Laufwerk: ").append(s.volumeName()).append('\n');
                    sb.append("Dateisystem: ").append(fs == null ? "unbekannt" : fsName(fs)).append('\n');
                    if (free >= 0) sb.append(String.format(Locale.GERMANY, "Frei: %.1f GB%n", free / 1e9));
                    sb.append("StickDoc: ").append(doc == null ? "nicht drauf" : "v" + doc).append('\n');
                    sb.append("Windows-10-Installation: ").append(fWin ? "ja" : "nein").append('\n');
                    sb.append("Bootfaehig (UEFI): ").append(fEfi ? "ja" : "nein");
                    if (fSys) sb.append("\n2H4Y System: v").append(fSysV == null ? "?" : fSysV);
                    else if (fWl) sb.append("\nWinLoader: drauf");
                    st.setText(sb.toString());
                    if (fs != null && !fs.contains("vfat") && !fs.contains("fat32") && !fs.equals("msdos")) {
                        para(c, "Achtung: Zum Starten am PC (UEFI) muss der Stick FAT32 sein. Mit der App 2H4Y USB Format auf FAT32 formatieren und danach hier neu verbinden.", YEL);
                    }
                });
            });
        }

        StorageManager sm = (StorageManager) getSystemService(STORAGE_SERVICE);
        boolean any = false;
        for (StorageVolume v : sm.getStorageVolumes()) {
            if (!v.isRemovable() || !"mounted".equals(v.getState())) continue;
            any = true;
            final StorageVolume vol = v;
            bigButton("Verbinden: " + v.getDescription(this) + (v.getUuid() != null ? "  (" + v.getUuid() + ")" : ""), MAG, x -> {
                Intent i = vol.createOpenDocumentTreeIntent();
                startActivityForResult(i, REQ_TREE);
            });
        }
        if (!any) para(card(null, DIM), "Kein USB-Stick erkannt. OTG-Adapter pruefen; manche Handys brauchen \"OTG\" in den Einstellungen. Notfalls unten den Ordner von Hand waehlen.", DIM);
        bigButton("Stick-Wurzel von Hand waehlen", DIM, x -> startActivityForResult(new Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), REQ_TREE));
        LinearLayout h = card("Was die App kann", CYAN);
        para(h, "• StickDoc (Windows-Werkzeugkasten) auf den Stick spielen und aktuell halten\n"
                + "• Windows-10-Installationsstick bauen - bootfaehig, mit Autoskript, auch fuer PCs mit Windows 11\n"
                + "• Berichte vom Stick lesen und weiterschicken, wenn du jemandem hilfst\n"
                + "• 2H4Y System: eigene Linux-Umgebung mit Menue auf den Stick\n"
                + "• Formatieren auf FAT32 macht die App 2H4Y USB Format", TXT);
    }

    static String fsName(String fs) {
        if (fs.contains("vfat") || fs.equals("msdos")) return "FAT32 ✓";
        if (fs.contains("exfat")) return "exFAT (fuer UEFI-Start ungeeignet)";
        if (fs.contains("ntfs")) return "NTFS (fuer UEFI-Start ungeeignet)";
        if (fs.contains("sdfat")) return "FAT/exFAT (Samsung)";
        return fs;
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (res != RESULT_OK || data == null || data.getData() == null) return;
        Uri u = data.getData();
        if (req == REQ_TREE) {
            try {
                getContentResolver().takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_GRANT_WRITE_URI_PERMISSION);
                Saf s = new Saf(getContentResolver(), u);
                if (s.rootId.contains(":") && !s.rootId.endsWith(":")) log("Hinweis: das ist ein Unterordner - am besten die Wurzel des Sticks waehlen", 2);
                saf = s;
                prefs.edit().putString("tree", u.toString()).apply();
                log("Stick verbunden: " + s.volumeName(), 1);
            } catch (Exception e) { log("Verbinden fehlgeschlagen: " + e.getMessage(), 3); }
            showTab("stick");
        } else if (req == REQ_ISO) {
            if (iso != null) { iso.close(); iso = null; }
            run("Lese ISO ...", () -> {
                Jobs.IsoInfo i = Jobs.analyzeIso(getContentResolver(), u);
                iso = i;
                log(String.format(Locale.GERMANY, "ISO ok: %d Dateien, %.2f GB, Abbild %s %.2f GB", i.files.size(), i.totalBytes / 1e9, i.esd ? "install.esd" : "install.wim", i.install.size / 1e9), 1);
                if (i.split) log(i.esd ? "install.esd > 4 GB: geht nur am PC (StickDoc)" : "install.wim > 4 GB: wird automatisch in Teile zerlegt", i.esd ? 3 : 0);
                for (String n : i.editions) if (n.contains("Windows 11")) { log("Das ist eine Windows-11-ISO - fuer Windows 10 bitte die Windows-10-ISO nehmen", 2); break; }
            }, () -> showTab("win"));
        }
    }

    // ---------------------------------------------------------------- 2H4Y SYSTEM
    void tabSystem() {
        LinearLayout c = card("2H4Y System - eigene Linux-Umgebung", MAG);
        para(c, "Ein komplettes Linux (Ubuntu-Basis) auf dem Stick, mit Menue im 2H4Y-Look. Startet an jedem PC vom Stick (UEFI, Secure Boot) und nach einmal \"BIOS-Start\" auch an alten PCs. Beim ersten Start richtet es sich Speicher ein - dann bleiben nachinstallierte Programme und WLAN-Passwoerter.\n\n"
                + "Menue: Windows 10 laden · Boot-Doktor (Fehler 1962) · Virenscan · Daten retten · Datentraeger/SMART · Netzwerk/WLAN · Dateimanager · Berichte · Update · Linux-Shell", TXT);
        bigButton("2H4Y System auf den Stick (ca. 570 MB)", MAG, v -> {
            if (!needStick()) return;
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("2H4Y System aufspielen?")
                    .setMessage("Laedt ca. 570 MB von GitHub (am besten im WLAN) und schreibt sie auf den Stick. StickDoc, Berichte und Windows-Dateien bleiben. Stick: FAT32, ab 4 GB (fuer Windows 10 ab 16 GB).")
                    .setPositiveButton("AUFSPIELEN", (d, w) -> run("2H4Y System aufspielen", () -> Jobs.installSystem(saf, getCacheDir(), this), () -> showTab("sys")))
                    .setNegativeButton("Abbrechen", null).show();
        });
        LinearLayout h = card("So startest du es", CYAN);
        para(h, "• Am PC: Stick rein, beim Einschalten F12 / F11 / Esc / F8 druecken, den Stick (UEFI) waehlen.\n"
                + "• Aus Windows heraus: StickDoc > 2H4Y System > \"Neustart ins Boot-System\".\n"
                + "• In Windows (ohne Neustart): StickDoc > 2H4Y System > \"In Windows installieren\" - dieselbe Oberflaeche laeuft dann als Fenster.\n"
                + "• Updates: im System Menue U, oder hier nochmal aufspielen.", TXT);
    }

    // ---------------------------------------------------------------- STICKDOC
    void tabDoc() {
        LinearLayout c = card("StickDoc - Werkzeugkasten fuer Windows", MAG);
        para(c, "Kategorien am PC: Allgemeine Fehlerbehebung · Start & Boot (Fehler 1962) · Windows 10 · Security mit Microsoft Defender (inkl. Offline-Scan vor dem Windows-Start) · Autostart · Update.\n\n"
                + "Am PC: Stick einstecken, START.cmd doppelklicken. KOMPLETT-CHECK.cmd prueft alles automatisch und legt einen Bericht auf den Stick.", TXT);
        bigButton("StickDoc aufspielen / aktualisieren", MAG, v -> {
            if (!needStick()) return;
            run("StickDoc aufspielen", () -> Jobs.installStickDoc(saf, getCacheDir(), this), () -> showTab("doc"));
        });
        LinearLayout h = card(null, DIM);
        para(h, "Holt immer die neueste Version von GitHub (" + Net.REPO + ", Tags stickdoc-…), prueft die SHA-256-Summe und schreibt sie auf den Stick. Deine StickDoc-Einstellungen (config.json) bleiben erhalten; Berichte und Windows-10-Dateien werden nicht angefasst.", DIM);
    }

    // ---------------------------------------------------------------- WINDOWS 10
    void tabWin() {
        LinearLayout c1 = card("1 · Windows-10-ISO besorgen", CYAN);
        para(c1, "Auf dem Handy bietet Microsoft die ISO direkt an: Edition \"Windows 10 (Multi-Edition-ISO)\", Sprache Deutsch, \"64-bit\". Ca. 6 GB - am besten im WLAN.", TXT);
        bigButton("Microsoft-Downloadseite oeffnen", CYAN, v -> startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(MS_WIN10))));

        LinearLayout c2 = card("2 · ISO auswaehlen", CYAN);
        if (iso == null) para(c2, "Noch keine ISO gewaehlt.", DIM);
        else {
            para(c2, String.format(Locale.GERMANY, "%d Dateien, %.2f GB%s", iso.files.size(), iso.totalBytes / 1e9,
                    iso.split ? (iso.esd ? " · install.esd > 4 GB → am PC bauen" : " · Abbild wird fuer FAT32 geteilt") : ""), iso.split && iso.esd ? RED : TXT);
            RadioGroup rg = new RadioGroup(this);
            int def = -1;
            for (int i = 0; i < iso.editions.size(); i++) {
                String n = iso.editions.get(i);
                if (n.isEmpty()) continue;
                RadioButton rb = new RadioButton(this);
                rb.setText(n); rb.setTextColor(TXT); rb.setId(1000 + i + 1);
                rb.setButtonTintList(android.content.res.ColorStateList.valueOf(MAG));
                rg.addView(rb);
                if (chosenIndex == i + 1 || (chosenIndex < 0 && def < 0 && n.equalsIgnoreCase("Windows 10 Pro"))) def = i + 1;
            }
            if (def < 0 && !iso.editions.isEmpty()) def = 1;
            if (def > 0) { rg.check(1000 + def); chosenIndex = def; chosenName = iso.editions.get(def - 1); }
            rg.setOnCheckedChangeListener((g, id) -> { chosenIndex = id - 1000; chosenName = iso.editions.get(chosenIndex - 1); });
            c2.addView(rg);
            para(c2, "Tipp: Die Edition nehmen, die der PC schon hatte (Home oder Pro) - dann aktiviert sich Windows von allein.", DIM);
        }
        bigButton(iso == null ? "ISO-Datei waehlen" : "Andere ISO waehlen", CYAN, v -> {
            Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            i.setType("*/*");
            i.putExtra(Intent.EXTRA_MIME_TYPES, new String[]{"application/x-iso9660-image", "application/octet-stream", "application/x-cd-image"});
            startActivityForResult(i, REQ_ISO);
        });

        LinearLayout c3 = card("3 · Auf den Stick schreiben", MAG);
        para(c3, "Macht den Stick bootfaehig (UEFI) und legt das Autoskript an: Sprache, Lizenzvertrag, Edition, Datenschutz und Konto laufen von allein. StickDoc und Berichte bleiben drauf, ein Boot-Doktor wird gesichert.", TXT);
        bigButton("Windows-10-Stick schreiben", MAG, v -> {
            if (!needStick()) return;
            if (iso == null) { log("Erst eine ISO waehlen", 2); return; }
            if (iso.split && iso.esd) { log("install.esd > 4 GB - bitte am PC mit StickDoc > Windows 10 bauen", 3); return; }
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Windows-10-Stick schreiben?")
                    .setMessage(chosenName + "\n\nDas dauert je nach Stick 10-40 Minuten. Stick nicht abziehen, Handy laden.\nAndere Dateien auf dem Stick bleiben, sofern genug Platz ist.")
                    .setPositiveButton("SCHREIBEN", (d, w) -> run("Schreibe Windows 10 ...", () -> {
                        long t0 = System.currentTimeMillis();
                        Jobs.writeWin10(saf, iso, chosenIndex, chosenName, prefs.getString("dev", ""), this);
                        log(String.format(Locale.GERMANY, "FERTIG in %d min. PC neu starten, Boot-Menue (F12/F11/Esc/F8), Stick (UEFI) waehlen.", (System.currentTimeMillis() - t0) / 60000), 1);
                    }, () -> showTab("win")))
                    .setNegativeButton("Abbrechen", null).show();
        });

        LinearLayout dvc = card("Extra: Visual Studio / VS Code", CYAN);
        para(dvc, "Nach der Windows-Installation beim ersten Anmelden automatisch direkt von Microsoft einrichten (Internet noetig, Visual Studio ca. 20 GB). Gilt fuer neue Sticks - und mit dem Knopf unten auch spaeter fuer einen fertigen Stick.", TXT);
        RadioGroup dg = new RadioGroup(this);
        String[][] dopt = {{"", "Aus"}, {"CODE", "nur VS Code"}, {"VS,CODE", "Visual Studio 2026 + VS Code"}};
        for (int i = 0; i < dopt.length; i++) {
            RadioButton rb = new RadioButton(this);
            rb.setText(dopt[i][1]); rb.setTextColor(TXT); rb.setTag(dopt[i][0]); rb.setId(2000 + i);
            rb.setButtonTintList(android.content.res.ColorStateList.valueOf(MAG));
            dg.addView(rb);
            if (dopt[i][0].equals(prefs.getString("dev", ""))) rb.setChecked(true);
        }
        dg.setOnCheckedChangeListener((g, id) -> { View rb = g.findViewById(id); if (rb != null) prefs.edit().putString("dev", (String) rb.getTag()).apply(); });
        dvc.addView(dg);
        if (saf != null) { String st = Jobs.devState(saf); para(dvc, "Auf dem Stick jetzt: " + (st.isEmpty() ? "aus" : st.replace("VS", "Visual Studio 2026").replace("CODE", "VS Code").replace(",", " + ")), DIM); }
        bigButton("Auf dem fertigen Stick umstellen", CYAN, v -> {
            if (!needStick()) return;
            String dv = prefs.getString("dev", "");
            run("Visual Studio umstellen", () -> Jobs.setDev(saf, dv, this), () -> showTab("win"));
        });

        LinearLayout wlc = card("Oder: WinLoader - der Stick laedt Windows beim Booten selbst", MAG);
        para(wlc, "Ohne ISO am Handy: Der Stick startet am PC, holt Windows 10 direkt bei Microsoft (LAN-Kabel oder dein Handy per USB-Tethering), macht sich zum Installationsstick und startet danach von allein ins Setup. Stick ab 16 GB, FAT32. Schreibt nur auf den Stick.", TXT);
        RadioGroup eg = new RadioGroup(this);
        eg.setOrientation(LinearLayout.HORIZONTAL);
        for (String e : new String[]{"Pro", "Home"}) {
            RadioButton rb = new RadioButton(this);
            rb.setText("Windows 10 " + e); rb.setTextColor(TXT); rb.setTag(e);
            rb.setButtonTintList(android.content.res.ColorStateList.valueOf(MAG));
            eg.addView(rb);
            if (e.equals(prefs.getString("wl_edition", "Pro"))) rb.setChecked(true);
        }
        eg.setOnCheckedChangeListener((g, id) -> { View rb = g.findViewById(id); if (rb != null) prefs.edit().putString("wl_edition", (String) rb.getTag()).apply(); });
        wlc.addView(eg);
        bigButton("WinLoader auf den Stick", MAG, v -> {
            if (!needStick()) return;
            String ed = prefs.getString("wl_edition", "Pro");
            run("WinLoader aufspielen", () -> { Jobs.installWinLoader(saf, getCacheDir(), this); Jobs.setWinLoaderEdition(saf, ed); log("Edition: Windows 10 " + ed, 1); }, () -> showTab("win"));
        });
        bigButton("Download-Link fuer den WinLoader eintragen", DIM, v -> {
            if (!needStick()) return;
            android.widget.EditText et = new android.widget.EditText(this);
            et.setHint("https://software.download.prss.microsoft.com/...");
            et.setTextColor(TXT); et.setHintTextColor(DIM);
            android.content.ClipboardManager cm = (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence t = cm.getPrimaryClip().getItemAt(0).getText();
                if (t != null && t.toString().startsWith("http")) et.setText(t);
            }
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Download-Link (64-bit)")
                    .setMessage("Nur noetig, wenn Microsoft den automatischen Download blockiert. Auf der Microsoft-Seite (Knopf oben) die Sprache waehlen, dann den Link \"64-bit Download\" lange druecken > Link kopieren und hier einfuegen. Gilt 24 Stunden. Leer = Link loeschen.")
                    .setView(et)
                    .setPositiveButton("SPEICHERN", (d, w) -> run("Link speichern", () -> { Jobs.setWinLoaderLink(saf, et.getText().toString()); log(et.getText().toString().trim().isEmpty() ? "Link geloescht - WinLoader fragt selbst bei Microsoft" : "Link auf dem Stick gespeichert (2H4Y/WINLOAD/url.txt)", 1); }, null))
                    .setNegativeButton("Abbrechen", null).show();
        });

        LinearLayout c4 = card("4 · Am PC installieren", CYAN);
        para(c4, "1. PC aus, Stick rein, einschalten und Boot-Menue druecken (F12, F11, Esc oder F8 - je nach Hersteller). Den Eintrag mit \"UEFI\" waehlen.\n"
                + "2. Das Setup laeuft von allein bis zur Partitionsauswahl. Dort die Partitionen der INTERNEN Platte loeschen (die grosse, nicht der Stick), \"Nicht zugewiesener Speicher\" markieren → Weiter. Dabei gehen alle Daten auf dieser Platte verloren!\n"
                + "3. Danach laeuft alles weiter automatisch. Nach der ersten Anmeldung oeffnet sich Windows Update: fuer die Erweiterten Sicherheitsupdates (ESU) anmelden.\n\n"
                + "Hat der PC erst vor kurzem auf Windows 11 aktualisiert, geht es auch ohne Neuinstallation: am PC StickDoc > Windows 10 > \"Zurueck zu Windows 10\".\n\n"
                + "Die Partitionsauswahl bleibt absichtlich von Hand: welche Nummer die interne Platte hat, haengt vom PC ab - ein Fehlgriff wuerde die falsche Platte loeschen.", TXT);

        bigButton("Windows-10-Teile vom Stick entfernen", DIM, v -> {
            if (!needStick()) return;
            new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                    .setTitle("Windows-10-Dateien entfernen?")
                    .setMessage("Loescht die Windows-Installationsdateien und das Autoskript vom Stick. StickDoc, Berichte und andere Dateien bleiben; ein gesicherter Boot-Doktor kommt zurueck.")
                    .setPositiveButton("ENTFERNEN", (d, w) -> run("Entferne Windows 10 ...", () -> Jobs.removeWin10(saf, this), () -> showTab("win")))
                    .setNegativeButton("Abbrechen", null).show();
        });
    }

    // ---------------------------------------------------------------- BERICHTE
    void tabReports() {
        if (saf == null) { para(card("Berichte", CYAN), "Erst einen Stick verbinden.", DIM); return; }
        LinearLayout c = card("Berichte vom Stick (2H4Y/REPORTS)", CYAN);
        TextView wait = text("lese ...", 13, DIM, false);
        c.addView(wait);
        final Saf s = saf;
        bg.execute(() -> {
            List<Saf.Entry> l;
            try { l = Jobs.reports(s); } catch (Exception e) { log(e.getMessage(), 3); return; }
            ui.post(() -> {
                c.removeView(wait);
                if (l.isEmpty()) para(c, "Noch keine Berichte. Am PC StickDoc oder KOMPLETT-CHECK.cmd laufen lassen - die Berichte landen hier.", DIM);
                for (Saf.Entry e : l) {
                    if (e.isDir()) continue;
                    LinearLayout row = new LinearLayout(this);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(0, dp(6), 0, 0);
                    TextView n = text(e.name + String.format(Locale.GERMANY, "\n%s · %.0f KB", android.text.format.DateFormat.format("dd.MM.yy HH:mm", e.modified), e.size / 1024.0), 12, TXT, false);
                    row.addView(n, new LinearLayout.LayoutParams(0, -2, 1f));
                    Button open = button("ANSEHEN", CYAN);
                    open.setOnClickListener(v -> openReport(e));
                    row.addView(open);
                    Button share = button("TEILEN", MAG);
                    share.setOnClickListener(v -> shareReport(e));
                    LinearLayout.LayoutParams sp = new LinearLayout.LayoutParams(-2, -2); sp.leftMargin = dp(6);
                    row.addView(share, sp);
                    c.addView(row);
                }
            });
        });
    }

    void openReport(Saf.Entry e) {
        bg.execute(() -> {
            String t;
            try { t = Jobs.readAll(saf, e, 4 << 20); } catch (Exception ex) { log(ex.getMessage(), 3); return; }
            ui.post(() -> {
                WebView wv = new WebView(this);
                wv.getSettings().setJavaScriptEnabled(false);
                wv.setBackgroundColor(BG);
                if (e.name.toLowerCase(Locale.ROOT).endsWith(".html")) wv.loadDataWithBaseURL(null, t, "text/html", "utf-8", null);
                else wv.loadDataWithBaseURL(null, "<pre style='color:#d8d8f0;background:#07070d;font-size:12px;white-space:pre-wrap'>" + android.text.TextUtils.htmlEncode(t) + "</pre>", "text/html", "utf-8", null);
                new AlertDialog.Builder(this, android.R.style.Theme_Material_NoActionBar_Fullscreen)
                        .setView(wv).setPositiveButton("ZURUECK", null).setNeutralButton("TEILEN", (d, w) -> shareReport(e)).show();
            });
        });
    }

    void shareReport(Saf.Entry e) {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType(e.name.toLowerCase(Locale.ROOT).endsWith(".html") ? "text/html" : "text/plain");
        i.putExtra(Intent.EXTRA_STREAM, saf.uri(e.id));
        i.putExtra(Intent.EXTRA_SUBJECT, "2H4Y StickDoc Bericht: " + e.name);
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        startActivity(Intent.createChooser(i, "Bericht teilen"));
    }

    // ---------------------------------------------------------------- HILFE & UPDATE
    void tabHelp() {
        para(card("2H4Y StickFlash", MAG), "Hergestellt von 2h4ycompany - alle Rechte vorbehalten.", DIM);
        LinearLayout c = card("Jemandem helfen - so geht's", MAG);
        para(c, "1. STICK: Stick per OTG verbinden (FAT32, mind. 8 GB; Formatieren mit 2H4Y USB Format).\n"
                + "2. STICKDOC: Werkzeugkasten aufspielen.\n"
                + "3. Optional WINDOWS 10: Installationsstick bauen (Extra: Visual Studio 2026 / VS Code nach der Installation - auch spaeter einschaltbar).\n"
                + "4. Am PC des anderen: START.cmd oder KOMPLETT-CHECK.cmd - der Bericht landet auf dem Stick.\n"
                + "5. Stick wieder ans Handy: unter BERICHTE ansehen oder weiterschicken.\n\n"
                + "Fehler 1962 (\"No operating system found\") beim PC-Start: StickDoc > Start & Boot > Bootreihenfolge pruefen.", TXT);
        bigButton("Anleitung + Links teilen", MAG, v -> {
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, "2H4Y StickDoc - Werkzeugkasten fuer Windows (Fehlerbehebung, Boot, Microsoft-Security, Windows 10)\n"
                    + "Download: " + REL_URL + " (neueste stickdoc-… ZIP auf den Stick entpacken, START.cmd doppelklicken)\n"
                    + "Handy-App 2H4Y StickFlash: " + REL_URL + " (stickflash-…)\n");
            startActivity(Intent.createChooser(i, "Teilen"));
        });
        LinearLayout u = card("App-Update", CYAN);
        para(u, "Installiert: v" + BuildConfig.VERSION_NAME + ". Updates kommen von GitHub (" + Net.REPO + ", Tags stickflash-…). Einstellungen und der verbundene Stick bleiben erhalten.", TXT);
        bigButton("Nach App-Update suchen", CYAN, v -> checkAppUpdate(true));
    }

    // ================================================================== App-Update
    void checkAppUpdate(boolean loud) {
        bg.execute(() -> {
            try {
                Net.Release r = Net.latest("stickflash-");
                int have = BuildConfig.VERSION_CODE;
                int nr = 0;
                if (r != null) try { nr = Integer.parseInt(r.version.replaceAll("[^0-9]", "")); } catch (NumberFormatException ignored) {}
                final int remoteCode = 100 + nr;
                final int fnr = nr;
                if (r == null || r.apkUrl == null || remoteCode <= have) {
                    if (loud) log("App ist aktuell (v" + BuildConfig.VERSION_NAME + ")", 1);
                    return;
                }
                ui.post(() -> {
                    banner.setText("▲ NEUE APP-VERSION 1.0." + fnr + " - tippen fuer Update");
                    banner.setVisibility(View.VISIBLE);
                    if (loud) new AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
                            .setTitle("Update auf 1.0." + fnr)
                            .setMessage(r.body == null ? "" : r.body)
                            .setPositiveButton("INSTALLIEREN", (d, w) -> installUpdate(r))
                            .setNegativeButton("Spaeter", null).show();
                });
            } catch (Exception e) { if (loud) log("Update-Pruefung: " + e.getMessage(), 2); }
        });
    }

    void installUpdate(Net.Release r) {
        if (!getPackageManager().canRequestPackageInstalls()) {
            log("Bitte \"Apps aus dieser Quelle zulassen\" erlauben, dann nochmal", 2);
            startActivity(new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + getPackageName())));
            return;
        }
        run("Lade App-Update ...", () -> {
            File apk = new File(getCacheDir(), "update.apk");
            Net.downloadVerified(r.apkUrl, r.shaUrl, apk, (d, t) -> { progress(d, t, "Lade Update"); return !cancel; });
            PackageInstaller pi = getPackageManager().getPackageInstaller();
            PackageInstaller.SessionParams sp = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
            sp.setAppPackageName(getPackageName());
            int id = pi.createSession(sp);
            try (PackageInstaller.Session s = pi.openSession(id)) {
                try (OutputStream os = s.openWrite("app.apk", 0, apk.length()); InputStream in = new FileInputStream(apk)) {
                    byte[] buf = new byte[65536]; int n;
                    while ((n = in.read(buf)) > 0) os.write(buf, 0, n);
                    s.fsync(os);
                }
                Intent cb = new Intent("de.twohard4you.stickflash.INSTALL").setPackage(getPackageName());
                PendingIntent p = PendingIntent.getBroadcast(this, id, cb, PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_MUTABLE);
                s.commit(p.getIntentSender());
            }
            log("Update wird installiert ...", 1);
        }, null);
    }

    private final BroadcastReceiver installRx = new BroadcastReceiver() {
        @Override
        public void onReceive(Context c, Intent i) {
            int st = i.getIntExtra(PackageInstaller.EXTRA_STATUS, -999);
            if (st == PackageInstaller.STATUS_PENDING_USER_ACTION) {
                Intent confirm = i.getParcelableExtra(Intent.EXTRA_INTENT);
                if (confirm != null) { confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK); startActivity(confirm); }
            } else if (st != PackageInstaller.STATUS_SUCCESS) {
                log("Update nicht installiert: " + i.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE), 3);
            }
        }
    };

    @Override
    protected void onStart() {
        super.onStart();
        IntentFilter f = new IntentFilter("de.twohard4you.stickflash.INSTALL");
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(installRx, f, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(installRx, f);
    }

    @Override
    protected void onStop() {
        super.onStop();
        try { unregisterReceiver(installRx); } catch (Exception ignored) {}
    }
}
