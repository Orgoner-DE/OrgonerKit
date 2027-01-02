package de.twohard4you.stickflash;

import android.content.ContentResolver;
import android.net.Uri;
import android.os.ParcelFileDescriptor;

import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

/** Die eigentliche Arbeit: StickDoc aufspielen, Windows-10-Installation schreiben, entfernen. */
public final class Jobs {

    public interface Ui {
        void log(String s, int level);                  // 0 info, 1 ok, 2 warn, 3 fehler
        void progress(long done, long total, String label);
        boolean cancelled();
    }

    static final long FAT32_MAX = 4294967295L;
    static final String[] WIN_ITEMS = {"boot", "efi", "sources", "support", "bootmgr", "bootmgr.efi", "setup.exe", "autounattend.xml"};

    // ------------------------------------------------------------------ StickDoc
    public static String stickDocVersion(Saf s) {
        try { String v = s.readText("2H4Y/WIN/VERSION", 64); return v == null ? null : v.trim(); } catch (IOException e) { return null; }
    }

    public static String installStickDoc(Saf s, File cacheDir, Ui ui) throws Exception {
        ui.log("Suche neueste StickDoc-Version auf GitHub ...", 0);
        Net.Release r = Net.latest("stickdoc-");
        if (r == null || r.zipUrl == null) throw new IOException("keine StickDoc-Version auf GitHub gefunden");
        String have = stickDocVersion(s);
        ui.log("GitHub: v" + r.version + (have != null ? "   |   Stick: v" + have : "   |   Stick: noch kein StickDoc"), 0);
        File zip = new File(cacheDir, "stickdoc.zip");
        Net.downloadVerified(r.zipUrl, r.shaUrl, zip, (d, t) -> { ui.progress(d, t, "Lade StickDoc"); return !ui.cancelled(); });
        ui.log("Download geprueft (SHA-256)", 1);
        boolean hasConfig = s.find("2H4Y/WIN/config.json") != null;
        int n = 0;
        long total = zip.length(), done = 0;
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e; byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                String name = e.getName().replace('\\', '/');
                if (e.isDirectory() || name.contains("..")) continue;
                if (hasConfig && name.equalsIgnoreCase("2H4Y/WIN/config.json")) { ui.log("Einstellungen (config.json) bleiben erhalten", 0); continue; }
                try (OutputStream os = new BufferedOutputStream(s.create(name), 1 << 16)) {
                    int c; while ((c = z.read(buf)) > 0) { os.write(buf, 0, c); done += c; }
                }
                n++;
                ui.progress(Math.min(done, total), total, "Schreibe " + name);
                if (ui.cancelled()) throw new IOException("abgebrochen");
            }
        }
        zip.delete();
        ui.log("StickDoc v" + r.version + " auf dem Stick (" + n + " Dateien)", 1);
        return r.version;
    }


    // ------------------------------------------------------------------ WinLoader (Boot-Stick laedt Windows selbst)
    public static boolean hasWinLoader(Saf s) {
        try { return s.find("2H4Y/BOOT/winloader.id") != null; } catch (IOException e) { return false; }
    }

    public static String installWinLoader(Saf s, File cacheDir, Ui ui) throws Exception {
        return installBundle(s, cacheDir, ui, "winloader-", "WinLoader", 0);
    }

    public static boolean hasSystem(Saf s) {
        try { return s.find("2H4Y/SYSTEM/system.sfs") != null; } catch (IOException e) { return false; }
    }

    public static String systemVersion(Saf s) {
        try { String v = s.readText("2H4Y/BOOT/system.version", 64); return v == null ? null : v.trim(); } catch (IOException e) { return null; }
    }

    /** 2H4Y System (eigene Linux-Umgebung) auf den Stick. */
    public static String installSystem(Saf s, File cacheDir, Ui ui) throws Exception {
        return installBundle(s, cacheDir, ui, "system-", "2H4Y System", 1100L * 1024 * 1024);
    }

    static String installBundle(Saf s, File cacheDir, Ui ui, String prefix, String label, long extraFree) throws Exception {
        ui.log("Suche neueste " + label + "-Version auf GitHub ...", 0);
        Net.Release r = Net.latest(prefix);
        if (r == null || r.zipUrl == null) throw new IOException("kein " + label + " auf GitHub gefunden");
        long free = s.freeBytes();
        if (extraFree > 0 && free >= 0 && free < extraFree + 600L * 1024 * 1024)
            throw new IOException(String.format(Locale.GERMANY, "zu wenig Platz auf dem Stick: %.1f GB frei (mind. %.1f GB)", free / 1e9, (extraFree + 600L * 1024 * 1024) / 1e9));
        File zip = new File(cacheDir, prefix + "bundle.zip");
        Net.downloadVerified(r.zipUrl, r.shaUrl, zip, (d, t) -> { ui.progress(d, t, "Lade " + label); return !ui.cancelled(); });
        ui.log("Download geprueft (SHA-256)", 1);
        boolean had = hasWinLoader(s);
        boolean winOnStick = s.find("autounattend.xml") != null && s.find("sources") != null;
        // fremden Bootloader sichern (z. B. Boot-Doktor); Windows-Setup-Start umhaengen
        if (!had && s.find("EFI/BOOT") != null) {
            if (winOnStick && s.find("EFI/BOOT/bootx64.efi") != null) {
                copyFile(s, "EFI/BOOT/bootx64.efi", "EFI/2H4Y/winsetup.efi");
                s.writeText("2H4Y/WINLOAD/ready", "vom Handy gebaut\n", true);
                ui.log("Windows-Setup auf dem Stick bleibt startbar (EFI/2H4Y/winsetup.efi)", 1);
            } else {
                String bk = "2H4Y/BOOT-BACKUP-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
                s.move("EFI", bk);
                ui.log("Vorheriger Bootloader gesichert: " + bk, 1);
            }
        }
        boolean hasConf = s.find("2H4Y/WINLOAD/winload.conf") != null;
        String oldSys = prefix.equals("system-") ? systemVersion(s) : null;
        long total = zip.length(), done = 0; int n = 0;
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(zip))) {
            ZipEntry e; byte[] buf = new byte[65536];
            while ((e = z.getNextEntry()) != null) {
                String name = e.getName().replace('\\', '/');
                if (e.isDirectory() || name.contains("..")) continue;
                if (hasConf && name.equalsIgnoreCase("2H4Y/WINLOAD/winload.conf")) continue;
                try (OutputStream os = new BufferedOutputStream(s.create(name), 1 << 16)) {
                    int c; while ((c = z.read(buf)) > 0) { os.write(buf, 0, c); done += c; }
                }
                n++;
                ui.progress(Math.min(done, total), total, "Schreibe " + name);
                if (ui.cancelled()) throw new IOException("abgebrochen");
            }
        }
        zip.delete();
        if (oldSys != null && !oldSys.equals(r.version) && s.find("2H4Y/SYSTEM/persist.img") != null) {
            s.writeText("2H4Y/SYSTEM/persist.reset", "Update von " + oldSys + " auf " + r.version + "\n", true);
            ui.log("Gespeicherte Aenderungen (nachinstallierte Programme, WLAN) werden beim naechsten Start zurueckgesetzt - sie passen nicht zur neuen Version", 2);
        }
        ui.log(label + " v" + r.version + " auf dem Stick (" + n + " Dateien). PC vom Stick starten (F12/F11/Esc/F8).", 1);
        return r.version;
    }

    static void copyFile(Saf s, String from, String to) throws IOException {
        Saf.Entry e = s.find(from);
        if (e == null) throw new IOException(from + " fehlt");
        try (InputStream in = s.open(e.id); OutputStream os = s.create(to)) {
            byte[] b = new byte[65536]; int r;
            while ((r = in.read(b)) > 0) os.write(b, 0, r);
        }
    }

    public static void setWinLoaderLink(Saf s, String url) throws IOException {
        if (url == null || url.trim().isEmpty()) { s.delete("2H4Y/WINLOAD/url.txt"); return; }
        s.writeText("2H4Y/WINLOAD/url.txt", url.trim() + "\n", true);
    }

    public static void setWinLoaderEdition(Saf s, String edition) throws IOException {
        String conf = s.readText("2H4Y/WINLOAD/winload.conf", 8192);
        if (conf == null) conf = "EDITION=Pro\nLANGNAME=German\nLOCALE=de-DE\nPRODUCT=2618\n";
        conf = conf.replaceAll("(?m)^EDITION=.*$", "EDITION=" + edition);
        if (!conf.contains("EDITION=")) conf = "EDITION=" + edition + "\n" + conf;
        s.writeText("2H4Y/WINLOAD/winload.conf", conf, true);
    }

    // ------------------------------------------------------------------ ISO
    public static final class IsoInfo {
        public Udf udf; public Udf.Node root; public List<Udf.Node> files = new ArrayList<>();
        public Udf.Node install; public boolean esd; public boolean split; public long totalBytes;
        public List<String> editions = new ArrayList<>();
        public ParcelFileDescriptor pfd; public FileChannel ch;
        public void close() { try { if (ch != null) ch.close(); } catch (IOException ignored) {} try { if (pfd != null) pfd.close(); } catch (IOException ignored) {} }
    }

    public static IsoInfo analyzeIso(ContentResolver cr, Uri iso) throws Exception {
        IsoInfo i = new IsoInfo();
        i.pfd = cr.openFileDescriptor(iso, "r");
        if (i.pfd == null) throw new IOException("ISO nicht lesbar");
        i.ch = new FileInputStream(i.pfd.getFileDescriptor()).getChannel();
        final FileChannel ch = i.ch;
        i.udf = new Udf(new Udf.Source() {
            public int read(long p, byte[] b, int o, int l) throws IOException { return ch.read(ByteBuffer.wrap(b, o, l), p); }
            public long size() throws IOException { return ch.size(); }
        });
        i.root = i.udf.readTree();
        List<Udf.Node> all = new ArrayList<>();
        Udf.walk(i.root, all);
        for (Udf.Node n : all) {
            if (n.dir) continue;
            if (n.path.equalsIgnoreCase("autorun.inf")) continue;
            i.files.add(n); i.totalBytes += n.size;
            if (n.path.equalsIgnoreCase("sources/install.wim")) i.install = n;
            if (n.path.equalsIgnoreCase("sources/install.esd") && i.install == null) { i.install = n; i.esd = true; }
        }
        if (i.install == null) throw new IOException("Keine Windows-Installations-ISO (sources/install.wim/.esd fehlt)");
        final Udf u = i.udf; final Udf.Node w = i.install;
        i.editions = WimSplit.readImageNames((p, b, o, l) -> u.readAt(w, p, b, o, l));
        i.split = w.size > FAT32_MAX;
        return i;
    }

    // ------------------------------------------------------------------ Windows 10
    public static void writeWin10(Saf s, IsoInfo iso, int imageIndex, String editionName, String dev, Ui ui) throws Exception {
        if (iso.split && iso.esd) throw new IOException("install.esd ist groesser als 4 GB und kann auf dem Handy nicht geteilt werden. "
                + "Nimm die ISO direkt von der Microsoft-Seite (mit install.wim) oder bau den Stick am PC mit StickDoc > Windows 10.");
        long free = s.freeBytes();
        long need = iso.totalBytes + 64L * 1024 * 1024;
        if (free >= 0 && free < need) throw new IOException(String.format(Locale.GERMANY, "zu wenig Platz: %.1f GB frei, %.1f GB noetig", free / 1e9, need / 1e9));

        // vorhandenes aufraeumen bzw. Boot-Doktor sichern
        boolean wl = hasWinLoader(s);
        boolean oldWin = s.find("autounattend.xml") != null && s.find("sources") != null;
        if (oldWin) {
            ui.log("Alte Windows-Installation auf dem Stick wird ersetzt", 0);
            for (String it : WIN_ITEMS) if (!(wl && it.equals("efi"))) s.delete(it);
            if (wl) { s.delete("EFI/Microsoft"); s.delete("EFI/2H4Y"); }
        } else if (wl) {
            ui.log("WinLoader auf dem Stick: sein Startmenue bleibt, Windows-Setup wird dort eingehaengt", 0);
        } else {
            String bk = "2H4Y/BOOT-BACKUP-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.ROOT).format(new Date());
            boolean any = false;
            for (String it : new String[]{"EFI", "boot", "syslinux", "bootmgr", "bootmgr.efi", "sources", "support", "setup.exe"}) {
                if (s.find(it) != null) { s.move(it, bk); any = true; }
            }
            if (any) ui.log("Vorheriger Bootloader (z. B. Boot-Doktor) gesichert: " + bk, 1);
        }

        long total = iso.totalBytes, done = 0;
        byte[] buf = new byte[4 << 20];
        int n = 0;
        for (Udf.Node f : iso.files) {
            if (ui.cancelled()) throw new IOException("abgebrochen");
            if (f == iso.install && iso.split) continue;
            final long base = done;
            String target = f.path;
            if (wl && f.path.equalsIgnoreCase("efi/boot/bootx64.efi")) target = "EFI/2H4Y/winsetup.efi";
            try (OutputStream os = new BufferedOutputStream(s.create(target), 1 << 20)) {
                final long[] d = {0};
                iso.udf.copy(f, (b, o, l) -> {
                    os.write(b, o, l); d[0] += l;
                    ui.progress(base + d[0], total, f.path);
                    if (ui.cancelled()) throw new IOException("abgebrochen");
                }, buf);
            }
            done += f.size; n++;
        }
        ui.log(n + " Dateien kopiert", 1);

        if (iso.split) {
            ui.log("install.wim ist groesser als 4 GB - wird fuer FAT32 in Teile zerlegt (wie DISM /Split-Image)", 0);
            final Udf u = iso.udf; final Udf.Node w = iso.install;
            WimSplit ws = new WimSplit((p, b, o, l) -> u.readAt(w, p, b, o, l));
            ws.open();
            final long base = done;
            int parts = ws.split(WimSplit.DEFAULT_PART,
                    (p, name) -> new BufferedOutputStream(s.create("sources/" + name), 1 << 20),
                    (d, t, p, ps) -> { ui.progress(base + d, total, "install.swm Teil " + p + "/" + ps); return !ui.cancelled(); });
            ui.log("Windows-Abbild in " + parts + " Teile zerlegt", 1);
        }

        s.writeText("autounattend.xml", unattend(imageIndex, editionName), true);
        s.writeText("2H4Y/WIN10/NachInstallation.cmd",
                "@echo off\nrem 2H4Y // STICKDOC - laeuft einmal nach der ersten Anmeldung im neuen Windows 10\n"
                        + "start \"\" ms-settings:windowsupdate\n"
                        + "if exist \"%1:\\2H4Y\\WIN\\StickDoc.ps1\" powershell.exe -NoProfile -ExecutionPolicy Bypass -File \"%1:\\2H4Y\\WIN\\StickDoc.ps1\" -Run Check\n", true);
        s.writeText("2H4Y/WIN10/stick.json", "{\n  \"Edition\": \"" + editionName.replace("\"", "") + "\",\n  \"Index\": " + imageIndex
                + ",\n  \"Built\": \"" + new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.ROOT).format(new Date()) + "\",\n  \"By\": \"2H4Y StickFlash (Handy)\"\n}\n", true);
        ui.log("Autoskript autounattend.xml geschrieben (" + editionName + ")", 1);
        setDev(s, dev, ui);
        if (wl) { s.writeText("2H4Y/WINLOAD/ready", "vom Handy gebaut\n", true); ui.log("WinLoader-Startmenue startet jetzt automatisch das Windows-Setup", 1); }
        verifyWin10(s, iso, wl, ui);
    }

    // Endpruefung: jede Datei mit der ISO vergleichen (vorhanden + gleiche Groesse), Abbild-Teile < 4 GB, Startdateien da
    static void verifyWin10(Saf s, IsoInfo iso, boolean wl, Ui ui) throws IOException {
        ui.log("Pruefe den Stick gegen die ISO ...", 0);
        int bad = 0, n = 0;
        for (Udf.Node f : iso.files) {
            if (f == iso.install && iso.split) continue;
            String target = f.path;
            if (wl && f.path.equalsIgnoreCase("efi/boot/bootx64.efi")) target = "EFI/2H4Y/winsetup.efi";
            Saf.Entry e = s.find(target);
            if (e == null || e.size != f.size) { bad++; if (bad <= 5) ui.log("falsch/fehlt: " + f.path, 3); }
            n++;
            if ((n & 63) == 0) ui.progress(n, iso.files.size(), "Pruefung");
        }
        if (iso.split) {
            Saf.Entry src = s.find("sources");
            int parts = 0;
            if (src != null) for (Saf.Entry e : s.list(src.id)) {
                if (e.name.toLowerCase(Locale.ROOT).matches("install\\d*\\.swm")) {
                    parts++;
                    if (e.size >= FAT32_MAX) { bad++; ui.log(e.name + " ist groesser als 4 GB", 3); }
                    if (e.size <= 0) { bad++; ui.log(e.name + " ist leer", 3); }
                }
            }
            if (parts == 0) { bad++; ui.log("Windows-Abbild (install.swm) fehlt", 3); }
        }
        if (s.find("autounattend.xml") == null) { bad++; ui.log("autounattend.xml fehlt", 3); }
        if (s.find("sources/boot.wim") == null) { bad++; ui.log("sources/boot.wim fehlt", 3); }
        if (bad > 0) throw new IOException(bad + " Fehler auf dem Stick - Stick oder OTG-Adapter defekt? Bitte anderen Stick/Adapter nehmen und neu bauen.");
        ui.log("Alles geprueft: " + n + " Dateien stimmen mit der ISO ueberein - Stick ist startklar", 1);
    }

    public static String removeWin10(Saf s, Ui ui) throws IOException {
        if (hasWinLoader(s)) {
            for (String it : WIN_ITEMS) if (!it.equals("efi")) s.delete(it);
            s.delete("EFI/Microsoft"); s.delete("EFI/2H4Y"); s.delete("2H4Y/WINLOAD/ready"); s.delete("2H4Y/WIN10");
            ui.log("Windows 10 entfernt - der WinLoader bleibt und laedt beim naechsten Start neu", 1);
            return null;
        }
        for (String it : WIN_ITEMS) s.delete(it);
        s.delete("2H4Y/WIN10");
        Saf.Entry h = s.find("2H4Y");
        String restored = null;
        if (h != null) {
            Saf.Entry best = null;
            for (Saf.Entry e : s.list(h.id)) if (e.isDir() && e.name.startsWith("BOOT-BACKUP-") && (best == null || e.name.compareTo(best.name) > 0)) best = e;
            if (best != null) {
                for (Saf.Entry c : s.list(best.id)) s.move("2H4Y/" + best.name + "/" + c.name, "");
                s.delete("2H4Y/" + best.name);
                restored = best.name;
            }
        }
        ui.log(restored != null ? "Windows 10 entfernt, Bootloader aus " + restored + " zurueck" : "Windows 10 entfernt", 1);
        return restored;
    }

    public static String unattend(int index, String edition) {
        String cmp = "processorArchitecture=\"amd64\" publicKeyToken=\"31bf3856ad364e35\" language=\"neutral\" versionScope=\"nonSxS\" xmlns:wcm=\"http://schemas.microsoft.com/WMIConfig/2002/State\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\"";
        String intl = "      <InputLocale>0407:00000407</InputLocale>\n      <SystemLocale>de-DE</SystemLocale>\n      <UILanguage>de-DE</UILanguage>\n      <UserLocale>de-DE</UserLocale>\n";
        String key = edition.matches("(?i).*\\bHome\\b.*") ? "YTMG3-N6DKC-DKB77-7M9GH-8HVX7" : "VK7JG-NPHTM-C97JM-9MPGT-3V66T";
        boolean knownKey = edition.matches("(?i)Windows 10 (Home|Pro)");
        String pk = knownKey ? "        <ProductKey><Key>" + key + "</Key><WillShowUI>OnError</WillShowUI></ProductKey>\n" : "";
        String ed = edition.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
        return "<?xml version=\"1.0\" encoding=\"utf-8\"?>\n"
                + "<!-- 2H4Y // STICKFLASH - " + ed + " Autoskript. Datentraeger-Auswahl bleibt bewusst manuell (Schutz gegen Loeschen der falschen Platte). -->\n"
                + "<unattend xmlns=\"urn:schemas-microsoft-com:unattend\">\n"
                + "  <settings pass=\"windowsPE\">\n"
                + "    <component name=\"Microsoft-Windows-International-Core-WinPE\" " + cmp + ">\n"
                + "      <SetupUILanguage><UILanguage>de-DE</UILanguage></SetupUILanguage>\n" + intl
                + "    </component>\n"
                + "    <component name=\"Microsoft-Windows-Setup\" " + cmp + ">\n"
                + "      <UserData>\n        <AcceptEula>true</AcceptEula>\n" + pk + "      </UserData>\n"
                + "      <ImageInstall>\n        <OSImage>\n"
                + "          <InstallFrom><MetaData wcm:action=\"add\"><Key>/IMAGE/INDEX</Key><Value>" + index + "</Value></MetaData></InstallFrom>\n"
                + "          <WillShowUI>OnError</WillShowUI>\n        </OSImage>\n      </ImageInstall>\n"
                + "      <DiskConfiguration><WillShowUI>Always</WillShowUI></DiskConfiguration>\n"
                + "    </component>\n  </settings>\n"
                + "  <settings pass=\"specialize\">\n"
                + "    <component name=\"Microsoft-Windows-Shell-Setup\" " + cmp + ">\n      <TimeZone>W. Europe Standard Time</TimeZone>\n    </component>\n  </settings>\n"
                + "  <settings pass=\"oobeSystem\">\n"
                + "    <component name=\"Microsoft-Windows-International-Core\" " + cmp + ">\n" + intl + "    </component>\n"
                + "    <component name=\"Microsoft-Windows-Shell-Setup\" " + cmp + ">\n"
                + "      <OOBE>\n        <HideEULAPage>true</HideEULAPage>\n        <HideOEMRegistrationScreen>true</HideOEMRegistrationScreen>\n"
                + "        <HideOnlineAccountScreens>true</HideOnlineAccountScreens>\n        <ProtectYourPC>3</ProtectYourPC>\n      </OOBE>\n"
                + "      <FirstLogonCommands>\n        <SynchronousCommand wcm:action=\"add\">\n          <Order>1</Order>\n"
                + "          <Description>2H4Y StickDoc nach der Installation</Description>\n"
                + "          <CommandLine>cmd /c \"for %d in (D E F G H I J K L M N O P Q R S T U V W X Y Z) do @if exist %d:\\2H4Y\\WIN10\\NachInstallation.cmd call %d:\\2H4Y\\WIN10\\NachInstallation.cmd %d\"</CommandLine>\n"
                + "        </SynchronousCommand>\n" + DEV_LOGON + "      </FirstLogonCommands>\n"
                + "    </component>\n  </settings>\n</unattend>\n";
    }

    // ------------------------------------------------------------------ Visual Studio / VS Code (2H4Y-Dev.ps1, gleiche Datei wie am PC)
    public static byte[] devScript;      // aus assets/2H4Y-Dev.ps1 (MainActivity)
    static final String DEV_OEM = "sources/$OEM$/$$/Setup/Scripts";
    static final String DEV_LOGON = "        <SynchronousCommand wcm:action=\"add\">\n          <Order>2</Order>\n"
            + "          <Description>2H4Y Dev: Visual Studio einrichten, falls eingeschaltet</Description>\n"
            + "          <CommandLine>cmd /c if exist %WINDIR%\\Setup\\Scripts\\2H4Y-Dev.txt start \"2H4Y Dev\" powershell.exe -NoProfile -ExecutionPolicy Bypass -File %WINDIR%\\Setup\\Scripts\\2H4Y-Dev.ps1 -Auto</CommandLine>\n"
            + "        </SynchronousCommand>\n";

    public static String devState(Saf s) {
        try { String t = s.readText(DEV_OEM + "/2H4Y-Dev.txt", 100); if (t == null || t.trim().isEmpty()) return ""; return t.trim().replaceAll("\\s+", ","); } catch (IOException e) { return ""; }
    }

    /** dev: "" = aus, "CODE" oder "VS,CODE". Schreibt das Skript immer mit (spaeter einschaltbar). */
    public static void setDev(Saf s, String dev, Ui ui) throws IOException {
        if (devScript == null) { ui.log("2H4Y-Dev.ps1 fehlt in der App", 3); return; }
        if (s.find("autounattend.xml") == null) { ui.log("Auf dem Stick ist noch kein Windows-10-Setup - erst den Stick schreiben", 2); return; }
        for (String p : new String[]{"2H4Y/DEV/2H4Y-Dev.ps1", DEV_OEM + "/2H4Y-Dev.ps1"})
            try (OutputStream os = s.create(p)) { os.write(devScript); }
        String ua = s.readText("autounattend.xml", 1 << 20);
        if (ua != null && !ua.contains("2H4Y-Dev.ps1")) {
            String patched = ua.contains("</FirstLogonCommands>") ? ua.replaceFirst("(\\s*)</FirstLogonCommands>", "\n" + java.util.regex.Matcher.quoteReplacement(DEV_LOGON.replace("<Order>2</Order>", "<Order>9</Order>")) + "      </FirstLogonCommands>") : null;
            if (patched != null) { s.writeText("autounattend.xml", patched, true); ui.log("Autoskript um Visual-Studio-Schritt ergaenzt", 1); }
            else ui.log("Autoskript ohne Anmeldeschritte - Stick bitte neu schreiben", 2);
        }
        if (dev == null || dev.isEmpty()) { s.delete(DEV_OEM + "/2H4Y-Dev.txt"); ui.log("Visual Studio fuer neue Installationen: AUS (spaeter einschaltbar)", 1); }
        else { s.writeText(DEV_OEM + "/2H4Y-Dev.txt", dev.replace(",", "\n") + "\n", true); ui.log("Visual Studio fuer neue Installationen: EIN (" + dev.replace("VS", "Visual Studio 2026").replace("CODE", "VS Code").replace(",", " + ") + ") - laeuft beim ersten Anmelden, braucht Internet", 1); }
    }

    /** Berichte auf dem Stick (neueste zuerst). */
    public static List<Saf.Entry> reports(Saf s) throws IOException {
        Saf.Entry d = s.find("2H4Y/REPORTS");
        List<Saf.Entry> out = new ArrayList<>();
        if (d == null) return out;
        out.addAll(s.list(d.id));
        out.sort((a, b) -> Long.compare(b.modified, a.modified));
        return out;
    }

    public static String readAll(Saf s, Saf.Entry e, int max) throws IOException {
        try (InputStream in = s.open(e.id)) {
            byte[] b = new byte[(int) Math.min(max, Math.max(e.size, 1024))];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            String t = new String(b, 0, n, java.nio.charset.StandardCharsets.UTF_8);
            return t.startsWith("\uFEFF") ? t.substring(1) : t;
        }
    }
}
