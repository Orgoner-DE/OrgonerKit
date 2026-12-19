import de.twohard4you.stickflash.Udf;
import de.twohard4you.stickflash.WimSplit;
import java.io.*;
import java.nio.*;
import java.nio.channels.*;
import java.nio.file.*;
import java.security.*;
import java.util.*;

/** Prueft die Kette der App ohne Android: ISO (UDF) lesen -> Dateien pruefen -> install.wim aus der ISO in .swm teilen. */
public class IsoSplitTest {
    public static void main(String[] a) throws Exception {
        String iso = a[0], outDir = a[1]; long part = Long.parseLong(a[2]);
        FileChannel ch = FileChannel.open(Paths.get(iso));
        Udf u = new Udf(new Udf.Source() {
            public int read(long p, byte[] b, int o, int l) throws IOException { return ch.read(ByteBuffer.wrap(b, o, l), p); }
            public long size() throws IOException { return ch.size(); }
        });
        Udf.Node root = u.readTree();
        List<Udf.Node> all = new ArrayList<>(); Udf.walk(root, all);
        Udf.Node wim = null; int files = 0;
        byte[] buf = new byte[1 << 20];
        for (Udf.Node n : all) {
            if (n.dir) continue; files++;
            if (n.path.equalsIgnoreCase("sources/install.wim")) wim = n;
            if (a.length > 3) {           // Vergleichsordner: jede Datei pruefen
                File f = new File(a[3], n.path);
                MessageDigest m1 = MessageDigest.getInstance("SHA-256"), m2 = MessageDigest.getInstance("SHA-256");
                u.copy(n, m1::update, buf);
                try (InputStream in = new FileInputStream(f)) { int r; while ((r = in.read(buf)) > 0) m2.update(buf, 0, r); }
                if (!Arrays.equals(m1.digest(), m2.digest())) throw new IllegalStateException("Inhalt falsch: " + n.path);
            }
        }
        System.out.println("UDF ok: " + files + " Dateien");
        if (wim == null) throw new IllegalStateException("sources/install.wim fehlt");
        final Udf.Node w = wim;
        WimSplit s = new WimSplit((p, b, o, l) -> u.readAt(w, p, b, o, l));
        s.open();
        System.out.println("Editionen: " + s.imageNames());
        int n = s.split(part, (p, name) -> new BufferedOutputStream(new FileOutputStream(new File(outDir, name))), (d, t, p, ps) -> true);
        System.out.println("Teile: " + n);
    }
}
