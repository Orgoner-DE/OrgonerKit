import de.orgoner.explorer.FsCore;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;

/** Tests für den Datei-Kern. Alle schreibenden/löschenden Aufrufe nur innerhalb eines Temp-Ordners. */
public class FsCoreTest {
    static int fails = 0, n = 0;
    static File ROOT;
    static void ok(boolean c, String m) { n++; if (!c) { fails++; System.out.println("FAIL: " + m); } }
    static void w(File f, String s) throws IOException { f.getParentFile().mkdirs(); Files.write(f.toPath(), s.getBytes("UTF-8")); }
    /** Sicherheitsnetz: delete() bekommt nur Pfade innerhalb des Temp-Ordners. */
    static String del(List<String> paths, FsCore.Progress p) throws IOException {
        String r = ROOT.getCanonicalPath() + "/";
        for (String s : paths) if (!new File(s).getCanonicalPath().startsWith(r)) throw new IllegalStateException("Pfad außerhalb Testordner: " + s);
        return FsCore.delete(paths, p);
    }
    static class P implements FsCore.Progress {
        int updates = 0, found = 0; boolean cancel = false; int cancelAfter = -1;
        public void update(long a, long b, long c, long d, String s) { updates++; if (cancelAfter >= 0 && updates >= cancelAfter) cancel = true; }
        public boolean cancelled() { return cancel; }
        public void found(String j) { found++; }
    }
    public static void main(String[] a) throws Exception {
        ROOT = Files.createTempDirectory("fx").toFile();
        File A = new File(ROOT, "A"), B = new File(ROOT, "B");
        w(new File(A, "foto.jpg"), "jpg"); w(new File(A, "sub/text.txt"), "Hallo Ä ü \"x\"\n"); w(new File(A, ".versteckt"), "h");
        B.mkdirs();
        String l = FsCore.list(A.getPath(), false);
        ok(l.contains("foto.jpg") && !l.contains(".versteckt") && l.contains("\"c\":1"), "list ohne versteckte " + l);
        ok(FsCore.list(A.getPath(), true).contains(".versteckt"), "list mit versteckten");
        ok(FsCore.list(new File(ROOT, "nix").getPath(), false).contains("\"ok\":false"), "list nicht vorhanden");
        ok(FsCore.q("a\"b\\c\nd\u0001").equals("\"a\\\"b\\\\c\\nd\\u0001\""), "escape");
        ok(FsCore.mkdir(B.getPath(), "Neu").contains("\"ok\":true"), "mkdir");
        ok(FsCore.mkdir(B.getPath(), "Neu").contains("gibt es schon"), "mkdir doppelt");
        ok(FsCore.mkdir(B.getPath(), "a/b").contains("\"ok\":false"), "mkdir mit /");
        ok(FsCore.mkdir(B.getPath(), "  ").contains("leer"), "mkdir leer");
        ok(FsCore.mkfile(B.getPath(), "notiz.txt").contains("\"ok\":true"), "mkfile");
        ok(FsCore.rename(new File(B, "notiz.txt").getPath(), "Notiz.txt").contains("\"ok\":true") && new File(B, "Notiz.txt").exists(), "rename Groß/Klein");
        ok(FsCore.rename(new File(B, "Notiz.txt").getPath(), "Neu").contains("gibt es schon"), "rename Konflikt");
        String rt = FsCore.readText(new File(A, "sub/text.txt").getPath(), 1 << 20);
        ok(rt.contains("Hallo Ä ü \\\"x\\\"\\n"), "readText " + rt);
        ok(FsCore.writeText(new File(B, "Notiz.txt").getPath(), "neu\nzeile").contains("\"ok\":true")
            && new String(Files.readAllBytes(new File(B, "Notiz.txt").toPath()), "UTF-8").equals("neu\nzeile"), "writeText");
        Files.write(new File(B, "bin.dat").toPath(), new byte[]{1, 0, 2});
        ok(FsCore.readText(new File(B, "bin.dat").getPath(), 100).contains("Binär"), "binär erkannt");
        P p = new P();
        String cr = FsCore.transfer(Arrays.asList(A.getPath()), B.getPath(), false, p);
        ok(cr.contains("\"ok\":true") && new File(B, "A/sub/text.txt").exists() && new File(B, "A/.versteckt").exists(), "copy rekursiv " + cr);
        FsCore.transfer(Arrays.asList(A.getPath()), B.getPath(), false, null);
        ok(new File(B, "A (1)/foto.jpg").exists(), "copy Konfliktname");
        FsCore.transfer(Arrays.asList(new File(A, "foto.jpg").getPath()), A.getPath(), false, null);
        ok(new File(A, "foto (1).jpg").exists(), "copy in gleichen Ordner");
        cr = FsCore.transfer(Arrays.asList(A.getPath()), new File(A, "sub").getPath(), false, null);
        ok(cr.contains("in sich selbst"), "Ordner in sich selbst verhindert " + cr);
        cr = FsCore.transfer(Arrays.asList(new File(B, "A (1)").getPath()), new File(B, "Neu").getPath(), true, null);
        ok(new File(B, "Neu/A (1)/sub/text.txt").exists() && !new File(B, "A (1)").exists(), "move " + cr);
        FsCore.transfer(Arrays.asList(new File(B, "Notiz.txt").getPath()), B.getPath(), true, null);
        ok(new File(B, "Notiz.txt").exists() && !new File(B, "Notiz (1).txt").exists(), "move an gleichen Ort");
        String ds = FsCore.dirSize(A.getPath(), null);
        ok(ds.contains("\"files\":4") && ds.contains("\"dirs\":1"), "dirSize " + ds);
        p = new P();
        String sr = FsCore.search(ROOT.getPath(), "TEXT", false, 100, p);
        ok(p.found >= 2 && sr.contains("\"ok\":true"), "search " + sr + " found=" + p.found);
        p = new P(); FsCore.search(ROOT.getPath(), "foto jpg", false, 1, p);
        ok(p.found == 1, "search Limit");
        File z = new File(B, "pack.zip");
        String zr = FsCore.zip(Arrays.asList(A.getPath(), new File(B, "Notiz.txt").getPath()), z.getPath(), null);
        ok(zr.contains("\"ok\":true") && z.length() > 0, "zip " + zr);
        String ur = FsCore.unzip(z.getPath(), B.getPath(), null);
        ok(ur.contains("\"ok\":true") && new File(B, "pack/A/sub/text.txt").exists() && new File(B, "pack/Notiz.txt").exists(), "unzip " + ur);
        ok(new String(Files.readAllBytes(new File(B, "pack/A/sub/text.txt").toPath()), "UTF-8").startsWith("Hallo"), "unzip Inhalt");
        File evil = new File(B, "evil.zip");
        try (ZipOutputStream zo = new ZipOutputStream(new FileOutputStream(evil))) { zo.putNextEntry(new ZipEntry("../../boese.txt")); zo.write(1); zo.closeEntry(); }
        ur = FsCore.unzip(evil.getPath(), B.getPath(), null);
        ok(ur.contains("unsicherer Pfad") && !new File(ROOT, "boese.txt").exists() && !new File(B, "boese.txt").exists(), "Zip-Slip blockiert " + ur);
        Files.createSymbolicLink(new File(A, "schleife").toPath(), A.toPath());
        ok(FsCore.isLink(new File(A, "schleife")), "isLink");
        ok(FsCore.dirSize(A.getPath(), null).contains("\"ok\":true"), "dirSize mit Link-Schleife endet");
        cr = FsCore.transfer(Arrays.asList(A.getPath()), new File(B, "Neu").getPath(), false, null);
        ok(new File(B, "Neu/A/foto.jpg").exists(), "copy mit Link-Schleife endet " + cr);
        File big = new File(ROOT, "big"); for (int i = 0; i < 300; i++) w(new File(big, "f" + i + ".txt"), "x");
        p = new P(); p.cancelAfter = 5;
        cr = FsCore.transfer(Arrays.asList(big.getPath()), B.getPath(), false, p);
        ok(cr.contains("cancelled"), "copy Abbruch " + cr);
        String dr = del(Arrays.asList(new File(B, "Neu").getPath(), new File(B, "pack").getPath()), new P());
        ok(dr.contains("\"ok\":true") && !new File(B, "Neu").exists() && new File(A, "foto.jpg").exists(), "delete folgt Link nicht " + dr);
        ok(FsCore.isProtectedRoot(new File("/")) && FsCore.isProtectedRoot(new File("/storage/emulated/0")) && FsCore.isProtectedRoot(new File("/storage/1234-ABCD")), "Wurzelschutz");
        ok(!FsCore.isProtectedRoot(new File(B, "Notiz.txt")) && !FsCore.isProtectedRoot(new File("/storage/emulated/0/Download")), "kein Fehlalarm Wurzelschutz");
        ok(FsCore.uniqueTarget(A, "foto.jpg").getName().equals("foto (2).jpg"), "uniqueTarget");
        ok(FsCore.human(1536).equals("1,5 KB") && FsCore.human(5L << 30).equals("5,0 GB"), "human " + FsCore.human(1536));
        File many = new File(ROOT, "many"); many.mkdirs(); for (int i = 0; i < 5000; i++) new File(many, "datei_" + i + ".txt").createNewFile();
        long t = System.nanoTime(); String l5 = FsCore.list(many.getPath(), false); long ms = (System.nanoTime() - t) / 1000000;
        System.out.println("list 5000: " + ms + " ms, " + l5.length() / 1024 + " KB JSON");
        System.out.println(n + " Tests, " + fails + " Fehler  (Testordner: " + ROOT + ")");
        System.exit(fails == 0 ? 0 : 1);
    }
}
