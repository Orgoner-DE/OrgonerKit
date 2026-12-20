package de.orgoner.explorer;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * Plattformneutraler Datei-Kern des 2H4Y Explorers (nur java.io / java.util).
 * Alle Ergebnisse werden als JSON-Text geliefert, damit die WebView-Oberfläche
 * sie direkt verarbeiten kann.
 */
public final class FsCore {
    private FsCore() {}

    /** Rückmeldung für lange Aufgaben. */
    public interface Progress {
        void update(long doneBytes, long totalBytes, long doneItems, long totalItems, String current);
        boolean cancelled();
        void found(String entryJson);
    }

    public static final class Cancelled extends IOException {
        Cancelled() { super("Abgebrochen"); }
    }

    private static final int BUF = 128 * 1024;

    // ---------------------------------------------------------------- JSON

    public static String q(String s) {
        if (s == null) return "null";
        StringBuilder b = new StringBuilder(s.length() + 8).append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': b.append("\\\""); break;
                case '\\': b.append("\\\\"); break;
                case '\n': b.append("\\n"); break;
                case '\r': b.append("\\r"); break;
                case '\t': b.append("\\t"); break;
                default:
                    if (c < 0x20 || c == 0x2028 || c == 0x2029) b.append(String.format(Locale.ROOT, "\\u%04x", (int) c));
                    else b.append(c);
            }
        }
        return b.append('"').toString();
    }

    public static String err(String msg) {
        return "{\"ok\":false,\"err\":" + q(msg) + "}";
    }

    public static String entry(File f) {
        boolean dir = f.isDirectory();
        StringBuilder b = new StringBuilder(160);
        b.append("{\"n\":").append(q(f.getName().isEmpty() ? f.getPath() : f.getName()))
         .append(",\"p\":").append(q(f.getAbsolutePath()))
         .append(",\"d\":").append(dir)
         .append(",\"s\":").append(dir ? 0 : f.length())
         .append(",\"m\":").append(f.lastModified())
         .append(",\"h\":").append(f.getName().startsWith("."))
         .append(",\"r\":").append(f.canRead())
         .append(",\"w\":").append(f.canWrite());
        if (dir) {
            String[] k = f.list();
            b.append(",\"c\":").append(k == null ? -1 : k.length);
        }
        if (isLink(f)) b.append(",\"l\":true");
        return b.append('}').toString();
    }

    // ---------------------------------------------------------------- Lesen

    public static String list(String path, boolean hidden) {
        File dir = new File(path);
        if (!dir.exists()) return err("Ordner existiert nicht: " + path);
        if (!dir.isDirectory()) return err("Kein Ordner: " + path);
        File[] kids = dir.listFiles();
        if (kids == null) return err("Kein Zugriff auf: " + path);
        StringBuilder b = new StringBuilder(kids.length * 170 + 200);
        b.append("{\"ok\":true,\"path\":").append(q(dir.getAbsolutePath()))
         .append(",\"parent\":").append(q(dir.getParent()))
         .append(",\"w\":").append(dir.canWrite())
         .append(",\"items\":[");
        boolean first = true;
        for (File k : kids) {
            if (!hidden && k.getName().startsWith(".")) continue;
            if (!first) b.append(',');
            b.append(entry(k));
            first = false;
        }
        return b.append("]}").toString();
    }

    public static String stat(String path) {
        File f = new File(path);
        if (!f.exists()) return err("Nicht gefunden: " + path);
        return "{\"ok\":true,\"e\":" + entry(f) + ",\"canon\":" + q(canon(f)) + "}";
    }

    public static String readText(String path, int maxBytes) {
        File f = new File(path);
        if (!f.isFile()) return err("Keine Datei");
        if (f.length() > maxBytes) return err("Datei zu groß für den Editor (" + human(f.length()) + ")");
        try (InputStream in = new FileInputStream(f)) {
            ByteArrayOutputStream o = new ByteArrayOutputStream((int) f.length());
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) o.write(buf, 0, n);
            byte[] data = o.toByteArray();
            for (byte x : data) if (x == 0) return err("Binärdatei – kann nicht als Text geöffnet werden");
            return "{\"ok\":true,\"text\":" + q(new String(data, StandardCharsets.UTF_8)) + "}";
        } catch (IOException e) {
            return err("Lesen fehlgeschlagen: " + e.getMessage());
        }
    }

    public static String writeText(String path, String text) {
        File f = new File(path);
        File tmp = new File(f.getParentFile(), "." + f.getName() + ".2h4y-tmp");
        try (OutputStream o = new FileOutputStream(tmp)) {
            o.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            tmp.delete();
            return err("Speichern fehlgeschlagen: " + e.getMessage());
        }
        if (f.exists() && !f.delete()) { tmp.delete(); return err("Datei ist schreibgeschützt"); }
        if (!tmp.renameTo(f)) return err("Speichern fehlgeschlagen");
        return "{\"ok\":true,\"e\":" + entry(f) + "}";
    }

    // ---------------------------------------------------------------- Ändern

    static String checkName(String name) {
        if (name == null) return "Kein Name";
        String n = name.trim();
        if (n.isEmpty()) return "Name darf nicht leer sein";
        if (n.equals(".") || n.equals("..")) return "Ungültiger Name";
        if (n.contains("/") || n.contains("\0")) return "Name darf kein „/“ enthalten";
        if (n.getBytes(StandardCharsets.UTF_8).length > 255) return "Name ist zu lang";
        return null;
    }

    public static String mkdir(String parent, String name) {
        String bad = checkName(name);
        if (bad != null) return err(bad);
        File d = new File(parent, name.trim());
        if (d.exists()) return err("„" + name.trim() + "“ gibt es schon");
        if (!d.mkdir()) return err("Ordner konnte nicht angelegt werden (Schreibschutz?)");
        return "{\"ok\":true,\"e\":" + entry(d) + "}";
    }

    public static String mkfile(String parent, String name) {
        String bad = checkName(name);
        if (bad != null) return err(bad);
        File f = new File(parent, name.trim());
        if (f.exists()) return err("„" + name.trim() + "“ gibt es schon");
        try {
            if (!f.createNewFile()) return err("Datei konnte nicht angelegt werden");
        } catch (IOException e) {
            return err("Datei konnte nicht angelegt werden: " + e.getMessage());
        }
        return "{\"ok\":true,\"e\":" + entry(f) + "}";
    }

    public static String rename(String path, String newName) {
        String bad = checkName(newName);
        if (bad != null) return err(bad);
        File f = new File(path);
        if (!f.exists()) return err("Nicht gefunden");
        File t = new File(f.getParentFile(), newName.trim());
        if (t.getName().equals(f.getName())) return "{\"ok\":true,\"e\":" + entry(f) + "}";
        boolean caseOnly = t.getName().equalsIgnoreCase(f.getName());
        if (t.exists() && !caseOnly) return err("„" + newName.trim() + "“ gibt es schon");
        boolean ok;
        if (caseOnly) {
            File mid = uniqueTarget(f.getParentFile(), f.getName() + ".ren");
            ok = f.renameTo(mid) && mid.renameTo(t);
        } else ok = f.renameTo(t);
        if (!ok) return err("Umbenennen fehlgeschlagen (Schreibschutz?)");
        return "{\"ok\":true,\"e\":" + entry(t) + "}";
    }

    /** Liefert einen freien Namen: „foto.jpg“ → „foto (1).jpg“. */
    public static File uniqueTarget(File dir, String name) {
        File t = new File(dir, name);
        if (!t.exists()) return t;
        String base = name, ext = "";
        int dot = name.lastIndexOf('.');
        if (dot > 0) { base = name.substring(0, dot); ext = name.substring(dot); }
        for (int i = 1; i < 100000; i++) {
            t = new File(dir, base + " (" + i + ")" + ext);
            if (!t.exists()) return t;
        }
        return new File(dir, base + " (" + System.currentTimeMillis() + ")" + ext);
    }

    // ---------------------------------------------------------------- Hilfen

    static String canon(File f) {
        try { return f.getCanonicalPath(); } catch (IOException e) { return f.getAbsolutePath(); }
    }

    /** Symbolischer Link? (Vergleich kanonischer Pfad mit kanonischem Elternordner + Name) */
    public static boolean isLink(File f) {
        try {
            File p = f.getParentFile();
            if (p == null) return false;
            File expected = new File(p.getCanonicalFile(), f.getName());
            return !expected.getCanonicalPath().equals(expected.getAbsolutePath());
        } catch (IOException e) {
            return false;
        }
    }

    static boolean isInside(File child, File parent) {
        String c = canon(child), p = canon(parent);
        return c.equals(p) || c.startsWith(p.endsWith("/") ? p : p + "/");
    }

    public static String human(long b) {
        if (b < 1024) return b + " B";
        String[] u = {"KB", "MB", "GB", "TB"};
        double v = b;
        int i = -1;
        do { v /= 1024; i++; } while (v >= 1024 && i < u.length - 1);
        return String.format(Locale.GERMANY, v < 10 ? "%.1f %s" : "%.0f %s", v, u[i]);
    }

    /** {Anzahl Dateien, Bytes, Anzahl Ordner} – folgt keinen Ordner-Links. */
    static long[] measure(List<File> roots, Progress p) throws Cancelled {
        long[] r = new long[3];
        ArrayList<File> stack = new ArrayList<>(roots);
        while (!stack.isEmpty()) {
            if (p != null && p.cancelled()) throw new Cancelled();
            File f = stack.remove(stack.size() - 1);
            if (f.isDirectory() && !isLink(f)) {
                r[2]++;
                File[] k = f.listFiles();
                if (k != null) stack.addAll(Arrays.asList(k));
            } else {
                r[0]++;
                r[1] += f.length();
            }
        }
        return r;
    }

    public static String dirSize(String path, Progress p) {
        try {
            File f = new File(path);
            long[] m = measure(java.util.Collections.singletonList(f), p);
            long dirs = f.isDirectory() ? m[2] - 1 : 0;
            return "{\"ok\":true,\"files\":" + m[0] + ",\"dirs\":" + dirs + ",\"bytes\":" + m[1] + "}";
        } catch (Cancelled c) {
            return err("Abgebrochen");
        }
    }

    // ---------------------------------------------------------------- Kopieren / Verschieben

    static final class Ctx {
        final Progress p;
        long doneB, totalB, doneI, totalI;
        final List<String> errors = new ArrayList<>();
        Ctx(Progress p) { this.p = p; }
        void tick(String cur) throws Cancelled {
            if (p == null) return;
            if (p.cancelled()) throw new Cancelled();
            p.update(doneB, totalB, doneI, totalI, cur);
        }
        void fail(File f, String why) {
            if (errors.size() < 50) errors.add(f.getName() + ": " + why);
        }
    }

    static String result(Ctx c, String extra) {
        StringBuilder b = new StringBuilder("{\"ok\":").append(c.errors.isEmpty())
            .append(",\"done\":").append(c.doneI).append(",\"total\":").append(c.totalI)
            .append(",\"bytes\":").append(c.doneB);
        if (extra != null) b.append(',').append(extra);
        b.append(",\"errors\":[");
        for (int i = 0; i < c.errors.size(); i++) b.append(i > 0 ? "," : "").append(q(c.errors.get(i)));
        return b.append("]}").toString();
    }

    public static String transfer(List<String> paths, String destDir, boolean move, Progress p) {
        File dest = new File(destDir);
        Ctx c = new Ctx(p);
        if (!dest.isDirectory()) return err("Zielordner existiert nicht");
        if (!dest.canWrite()) return err("Zielordner ist schreibgeschützt");
        List<File> src = new ArrayList<>();
        for (String s : paths) {
            File f = new File(s);
            if (!f.exists()) { c.fail(f, "nicht gefunden"); continue; }
            if (f.isDirectory() && isInside(dest, f)) { c.fail(f, "Ordner kann nicht in sich selbst kopiert werden"); continue; }
            src.add(f);
        }
        try {
            long[] m = measure(src, p);
            c.totalI = m[0] + m[2];
            c.totalB = m[1];
            for (File f : src) {
                File parentDest = dest;
                boolean sameDir = canon(f.getParentFile()).equals(canon(dest));
                if (move && sameDir) { c.doneI++; continue; } // Verschieben an denselben Ort: nichts zu tun
                File t = uniqueTarget(parentDest, f.getName());
                if (move && f.renameTo(t)) {               // gleiches Laufwerk: sofort
                    long[] mm = measure(java.util.Collections.singletonList(t), null);
                    c.doneI += mm[0] + mm[2];
                    c.doneB += mm[1];
                    c.tick(f.getName());
                    continue;
                }
                boolean ok = copyRec(f, t, c);
                if (move && ok) deleteRec(f, c, false);
            }
        } catch (Cancelled x) {
            return "{\"ok\":false,\"cancelled\":true,\"err\":\"Abgebrochen\",\"done\":" + c.doneI + "}";
        }
        return result(c, null);
    }

    static boolean copyRec(File f, File t, Ctx c) throws Cancelled {
        if (f.isDirectory() && !isLink(f)) {
            if (!t.exists() && !t.mkdirs()) { c.fail(f, "Ordner konnte nicht angelegt werden"); return false; }
            c.doneI++;
            c.tick(f.getName());
            File[] k = f.listFiles();
            if (k == null) { c.fail(f, "kein Lesezugriff"); return false; }
            boolean ok = true;
            for (File x : k) ok &= copyRec(x, new File(t, x.getName()), c);
            t.setLastModified(f.lastModified());
            return ok;
        }
        if (f.isDirectory()) { c.doneI++; c.fail(f, "Ordner-Verknüpfung übersprungen"); return false; }
        boolean ok = copyFile(f, t, c);
        c.doneI++;
        c.tick(f.getName());
        return ok;
    }

    static boolean copyFile(File f, File t, Ctx c) throws Cancelled {
        byte[] buf = new byte[BUF];
        long last = 0;
        try (InputStream in = new BufferedInputStream(new FileInputStream(f), BUF);
             OutputStream out = new BufferedOutputStream(new FileOutputStream(t), BUF)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
                c.doneB += n;
                if (c.doneB - last > 4 * 1024 * 1024) { last = c.doneB; c.tick(f.getName()); }
            }
        } catch (Cancelled x) {
            t.delete();
            throw x;
        } catch (IOException e) {
            t.delete();
            c.fail(f, e.getMessage() == null ? "Fehler beim Kopieren" : e.getMessage());
            return false;
        }
        t.setLastModified(f.lastModified());
        return true;
    }

    // ---------------------------------------------------------------- Löschen

    public static String delete(List<String> paths, Progress p) {
        Ctx c = new Ctx(p);
        List<File> src = new ArrayList<>();
        for (String s : paths) {
            File f = new File(s);
            if (isProtectedRoot(f)) {
                c.fail(f, "Laufwerks-Wurzel wird nicht gelöscht");
                continue;
            }
            src.add(f);
        }
        try {
            long[] m = measure(src, p);
            c.totalI = m[0] + m[2];
            for (File f : src) deleteRec(f, c, true);
        } catch (Cancelled x) {
            return "{\"ok\":false,\"cancelled\":true,\"err\":\"Abgebrochen\",\"done\":" + c.doneI + "}";
        }
        return result(c, null);
    }

    /** Wurzeln von System und Laufwerken (/, /storage, interner Speicher, SD-/USB-Wurzeln) sind tabu. */
    public static boolean isProtectedRoot(File f) {
        String cp = canon(f);
        if (cp.equals("/") || cp.equals("/storage") || cp.equals("/storage/emulated")
                || cp.equals("/storage/emulated/0") || cp.equals("/storage/self/primary") || cp.equals("/sdcard")
                || cp.equals("/mnt") || cp.equals("/data") || cp.equals("/system")) return true;
        File p = f.getAbsoluteFile().getParentFile();
        if (p == null) return true;
        String pc = canon(p);
        return pc.equals("/storage") || pc.equals("/mnt/media_rw");
    }

    static boolean deleteRec(File f, Ctx c, boolean count) throws Cancelled {
        boolean ok = true;
        if (f.isDirectory() && !isLink(f)) {
            File[] k = f.listFiles();
            if (k != null) for (File x : k) ok &= deleteRec(x, c, count);
        }
        if (!f.delete() && f.exists()) { c.fail(f, "konnte nicht gelöscht werden"); ok = false; }
        if (count) { c.doneI++; c.tick(f.getName()); }
        return ok;
    }

    // ---------------------------------------------------------------- ZIP

    public static String zip(List<String> paths, String zipPath, Progress p) {
        Ctx c = new Ctx(p);
        File zf = new File(zipPath);
        List<File> src = new ArrayList<>();
        for (String s : paths) src.add(new File(s));
        try {
            long[] m = measure(src, p);
            c.totalI = m[0] + m[2];
            c.totalB = m[1];
            try (ZipOutputStream z = new ZipOutputStream(new BufferedOutputStream(new FileOutputStream(zf), BUF))) {
                for (File f : src) zipRec(f, f.getName(), z, c, zf);
            }
        } catch (Cancelled x) {
            zf.delete();
            return "{\"ok\":false,\"cancelled\":true,\"err\":\"Abgebrochen\"}";
        } catch (IOException e) {
            zf.delete();
            return err("ZIP fehlgeschlagen: " + e.getMessage());
        }
        return result(c, "\"e\":" + entry(zf));
    }

    static void zipRec(File f, String name, ZipOutputStream z, Ctx c, File self) throws IOException {
        if (canon(f).equals(canon(self))) return;
        if (f.isDirectory() && !isLink(f)) {
            ZipEntry e = new ZipEntry(name + "/");
            e.setTime(f.lastModified());
            z.putNextEntry(e);
            z.closeEntry();
            c.doneI++;
            c.tick(name);
            File[] k = f.listFiles();
            if (k != null) for (File x : k) zipRec(x, name + "/" + x.getName(), z, c, self);
            return;
        }
        if (f.isDirectory()) return;
        ZipEntry e = new ZipEntry(name);
        e.setTime(f.lastModified());
        z.putNextEntry(e);
        byte[] buf = new byte[BUF];
        try (InputStream in = new FileInputStream(f)) {
            int n;
            while ((n = in.read(buf)) > 0) {
                z.write(buf, 0, n);
                c.doneB += n;
            }
        } catch (IOException ex) {
            c.fail(f, "nicht lesbar");
        }
        z.closeEntry();
        c.doneI++;
        c.tick(name);
    }

    public static String unzip(String zipPath, String destDir, Progress p) {
        Ctx c = new Ctx(p);
        File zf = new File(zipPath);
        File base = new File(destDir);
        String baseName = zf.getName().replaceAll("(?i)\\.zip$", "");
        File out = uniqueTarget(base, baseName);
        if (!out.mkdirs()) return err("Zielordner konnte nicht angelegt werden");
        String outCanon = canon(out);
        c.totalB = zf.length();
        try (ZipInputStream z = new ZipInputStream(new BufferedInputStream(new FileInputStream(zf), BUF))) {
            ZipEntry e;
            byte[] buf = new byte[BUF];
            while ((e = z.getNextEntry()) != null) {
                File t = new File(out, e.getName());
                String tc = canon(t);
                if (!tc.equals(outCanon) && !tc.startsWith(outCanon + "/")) { // Schutz vor „Zip Slip“
                    c.fail(new File(e.getName()), "unsicherer Pfad übersprungen");
                    continue;
                }
                if (e.isDirectory()) {
                    t.mkdirs();
                } else {
                    File par = t.getParentFile();
                    if (par != null) par.mkdirs();
                    try (OutputStream o = new BufferedOutputStream(new FileOutputStream(t), BUF)) {
                        int n;
                        while ((n = z.read(buf)) > 0) {
                            o.write(buf, 0, n);
                            c.doneB += n;
                        }
                    }
                    if (e.getTime() > 0) t.setLastModified(e.getTime());
                }
                c.doneI++;
                c.tick(e.getName());
            }
        } catch (Cancelled x) {
            return "{\"ok\":false,\"cancelled\":true,\"err\":\"Abgebrochen\"}";
        } catch (IOException ex) {
            return err("Entpacken fehlgeschlagen: " + ex.getMessage());
        }
        return result(c, "\"e\":" + entry(out));
    }

    // ---------------------------------------------------------------- Suche

    public static String search(String root, String query, boolean hidden, int limit, Progress p) {
        String[] terms = query.toLowerCase(Locale.ROOT).trim().split("\\s+");
        File r = new File(root);
        ArrayList<File> stack = new ArrayList<>();
        stack.add(r);
        int hits = 0;
        long scanned = 0;
        try {
            while (!stack.isEmpty()) {
                if (p != null && p.cancelled()) throw new Cancelled();
                File d = stack.remove(stack.size() - 1);
                File[] k = d.listFiles();
                if (k == null) continue;
                for (File f : k) {
                    String n = f.getName();
                    if (!hidden && n.startsWith(".")) continue;
                    scanned++;
                    String ln = n.toLowerCase(Locale.ROOT);
                    boolean all = true;
                    for (String t : terms) if (!t.isEmpty() && !ln.contains(t)) { all = false; break; }
                    if (all) {
                        hits++;
                        if (p != null) p.found(entry(f));
                        if (hits >= limit) return "{\"ok\":true,\"hits\":" + hits + ",\"scanned\":" + scanned + ",\"limit\":true}";
                    }
                    if (f.isDirectory() && !isLink(f)) stack.add(f);
                }
                if (p != null && scanned % 500 < k.length) p.update(0, 0, scanned, 0, d.getName());
            }
        } catch (Cancelled x) {
            return "{\"ok\":true,\"hits\":" + hits + ",\"scanned\":" + scanned + ",\"cancelled\":true}";
        }
        return "{\"ok\":true,\"hits\":" + hits + ",\"scanned\":" + scanned + "}";
    }

    /** Pfadliste aus der Oberfläche: eine Zeile pro Pfad. */
    public static List<String> lines(String s) {
        List<String> r = new ArrayList<>();
        if (s == null) return r;
        for (String x : s.split("\n")) if (!x.isEmpty()) r.add(x);
        return r;
    }
}
