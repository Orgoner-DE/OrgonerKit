package de.twohard4you.stickflash;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Teilt eine (nicht-solide) install.wim in install.swm, install2.swm, ... auf,
 * damit sie auf FAT32 passt (wie "DISM /Split-Image").
 * Die komprimierten Daten werden 1:1 kopiert, nichts wird neu komprimiert.
 * Aufbau nach wimlib (split.c / write.c): Metadaten nur in Teil 1, Blob-Tabelle je Teil,
 * XML in jedem Teil, Header-Flag SPANNED, gleiche GUID, kein Boot-Index.
 */
public final class WimSplit {

    public interface Source { int read(long pos, byte[] b, int off, int len) throws IOException; }
    public interface PartOut { OutputStream open(int partNumber, String fileName) throws IOException; }
    public interface Progress { boolean step(long done, long total, int part, int parts); } // false = abbrechen

    public static final long DEFAULT_PART = 3800L * 1024 * 1024;   // < 4 GiB (FAT32)

    static final int HDR = 208;
    static final int ENTRY = 50;
    static final int FLAG_METADATA = 0x02, FLAG_COMPRESSED = 0x04, FLAG_SOLID = 0x10;
    static final int HDR_SPANNED = 0x08, HDR_LZMS = 0x80000;

    static final class Blob {
        long size, offset, orig; int flags; int refcnt; byte[] sha1 = new byte[20];
        long newOffset;
    }

    private final Source src;
    private byte[] hdr;
    private final List<Blob> meta = new ArrayList<>();
    private final List<Blob> data = new ArrayList<>();
    private byte[] xml;
    private int blobTableFlags;

    public WimSplit(Source src) { this.src = src; }

    private void readFully(long pos, byte[] b, int off, int len) throws IOException {
        while (len > 0) {
            int n = src.read(pos, b, off, len);
            if (n <= 0) throw new IOException("WIM zu kurz");
            pos += n; off += n; len -= n;
        }
    }

    private static long size7(ByteBuffer b, int o) {
        long v = 0;
        for (int i = 6; i >= 0; i--) v = (v << 8) | (b.get(o + i) & 0xff);
        return v;
    }

    /** Liest Header und Tabellen. Wirft IOException mit verstaendlichem Text, wenn Teilen nicht geht. */
    public void open() throws IOException {
        hdr = new byte[HDR];
        readFully(0, hdr, 0, HDR);
        ByteBuffer h = ByteBuffer.wrap(hdr).order(ByteOrder.LITTLE_ENDIAN);
        if (h.getLong(0) != 0x0000004d4957534dL) throw new IOException("keine WIM-Datei");
        int flags = h.getInt(0x10);
        if ((flags & HDR_SPANNED) != 0 || (h.getShort(0x2a) & 0xffff) != 1) throw new IOException("WIM ist schon aufgeteilt");
        if ((flags & HDR_LZMS) != 0) throw new IOException("ESD/LZMS-Abbild (solide) - kann nicht geteilt werden");

        long btSize = size7(h, 0x30); int btFlags = hdr[0x30 + 7] & 0xff; long btOff = h.getLong(0x38);
        if ((btFlags & FLAG_COMPRESSED) != 0) throw new IOException("komprimierte Blob-Tabelle nicht unterstuetzt");
        blobTableFlags = btFlags;
        if (btSize % ENTRY != 0 || btSize > 512L * 1024 * 1024) throw new IOException("Blob-Tabelle ungueltig");
        byte[] bt = new byte[(int) btSize];
        readFully(btOff, bt, 0, bt.length);
        ByteBuffer t = ByteBuffer.wrap(bt).order(ByteOrder.LITTLE_ENDIAN);
        for (int o = 0; o < bt.length; o += ENTRY) {
            Blob b = new Blob();
            b.size = size7(t, o); b.flags = bt[o + 7] & 0xff; b.offset = t.getLong(o + 8); b.orig = t.getLong(o + 16);
            b.refcnt = t.getInt(o + 26);
            System.arraycopy(bt, o + 30, b.sha1, 0, 20);
            if ((b.flags & FLAG_SOLID) != 0) throw new IOException("Abbild enthaelt solide Ressourcen (ESD) - kann nicht geteilt werden");
            if ((b.flags & 0x01) != 0) continue;           // FREE
            if ((b.flags & FLAG_METADATA) != 0) meta.add(b); else data.add(b);
        }
        if (meta.isEmpty()) throw new IOException("WIM ohne Abbilder");
        int imageCount = h.getInt(0x2c);
        if (meta.size() != imageCount) throw new IOException("Metadaten passen nicht zur Abbildzahl");
        // Metadaten in Abbild-Reihenfolge = Reihenfolge der Tabelle; Daten nach Lage in der Datei
        data.sort((a, b) -> Long.compare(a.offset, b.offset));

        long xSize = size7(h, 0x48); long xOff = h.getLong(0x50);
        if (xSize > 64L * 1024 * 1024) throw new IOException("XML-Daten zu gross");
        xml = new byte[(int) xSize];
        readFully(xOff, xml, 0, xml.length);
    }

    /** Teilt auf; liefert die Anzahl Teile. */
    public int split(long maxPart, PartOut out, Progress prog) throws IOException {
        // Teile planen (wie wimlib add_blob_to_swm)
        List<List<Blob>> parts = new ArrayList<>();
        List<Blob> cur = new ArrayList<>(); parts.add(cur);
        long curSize = 0;
        for (Blob m : meta) curSize += m.size;
        for (Blob b : data) {
            if (b.size > maxPart) throw new IOException("eine Datei im Abbild ist groesser als ein Teil");
            if (curSize + b.size >= maxPart && curSize != 0) { cur = new ArrayList<>(); parts.add(cur); curSize = 0; }
            cur.add(b); curSize += b.size;
        }
        int total = parts.size();
        byte[] guid = new byte[16]; new SecureRandom().nextBytes(guid);
        long all = 0; for (Blob m : meta) all += m.size; for (Blob b : data) all += b.size;
        long done = 0;
        byte[] buf = new byte[4 << 20];

        for (int p = 1; p <= total; p++) {
            List<Blob> list = new ArrayList<>();
            if (p == 1) list.addAll(meta);
            list.addAll(parts.get(p - 1));
            long off = HDR;
            for (Blob b : list) { b.newOffset = off; off += b.size; }
            long btOff = off, btLen = (long) list.size() * ENTRY;
            long xmlOff = btOff + btLen;

            byte[] h = Arrays.copyOf(hdr, HDR);
            ByteBuffer hb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            hb.putInt(0x10, hb.getInt(0x10) | HDR_SPANNED);
            System.arraycopy(guid, 0, h, 0x18, 16);
            hb.putShort(0x28, (short) p);
            hb.putShort(0x2a, (short) total);
            putReshdr(hb, 0x30, btLen, blobTableFlags, btOff, btLen);
            putReshdr(hb, 0x48, xml.length, 0, xmlOff, xml.length);
            putReshdr(hb, 0x60, 0, 0, 0, 0);               // kein Boot-Abbild in geteilten WIMs
            hb.putInt(0x78, 0);
            putReshdr(hb, 0x7c, 0, 0, 0, 0);               // keine Integritaetstabelle

            String name = p == 1 ? "install.swm" : "install" + p + ".swm";
            try (OutputStream os = out.open(p, name)) {
                os.write(h);
                for (Blob b : list) {
                    long left = b.size, pos = b.offset;
                    while (left > 0) {
                        int c = (int) Math.min(buf.length, left);
                        readFully(pos, buf, 0, c);
                        os.write(buf, 0, c);
                        pos += c; left -= c; done += c;
                        if (prog != null && !prog.step(done, all, p, total)) throw new IOException("abgebrochen");
                    }
                }
                byte[] bt = new byte[(int) btLen];
                ByteBuffer tb = ByteBuffer.wrap(bt).order(ByteOrder.LITTLE_ENDIAN);
                int o = 0;
                for (Blob b : list) {
                    putReshdr(tb, o, b.size, b.flags, b.newOffset, b.orig);
                    tb.putShort(o + 24, (short) p);
                    tb.putInt(o + 26, b.refcnt);
                    System.arraycopy(b.sha1, 0, bt, o + 30, 20);
                    o += ENTRY;
                }
                os.write(bt);
                os.write(xml);
            }
        }
        return total;
    }

    private static void putReshdr(ByteBuffer b, int o, long size, int flags, long offset, long orig) {
        for (int i = 0; i < 7; i++) b.put(o + i, (byte) (size >>> (8 * i)));
        b.put(o + 7, (byte) flags);
        b.putLong(o + 8, offset);
        b.putLong(o + 16, orig);
    }

    /** Abbild-Namen nach Index (1, 2, ...) aus den XML-Daten. */
    public List<String> imageNames() { return parseNames(xml); }

    /** Nur Header + XML lesen: geht auch fuer ESD-Dateien. */
    public static List<String> readImageNames(Source s) throws IOException {
        byte[] h = new byte[HDR];
        int got = 0; while (got < HDR) { int n = s.read(got, h, got, HDR - got); if (n <= 0) throw new IOException("keine WIM/ESD"); got += n; }
        ByteBuffer hb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        if (hb.getLong(0) != 0x0000004d4957534dL) throw new IOException("keine WIM/ESD-Datei");
        long xSize = size7(hb, 0x48), xOff = hb.getLong(0x50);
        if (xSize <= 0 || xSize > 64L * 1024 * 1024) throw new IOException("XML-Daten ungueltig");
        byte[] x = new byte[(int) xSize];
        got = 0; while (got < x.length) { int n = s.read(xOff + got, x, got, x.length - got); if (n <= 0) throw new IOException("XML unvollstaendig"); got += n; }
        return parseNames(x);
    }

    static List<String> parseNames(byte[] x) {
        String s = new String(x, java.nio.charset.StandardCharsets.UTF_16LE);
        List<String> out = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile("<IMAGE INDEX=\"(\\d+)\">(.*?)</IMAGE>", java.util.regex.Pattern.DOTALL).matcher(s);
        while (m.find()) {
            int idx = Integer.parseInt(m.group(1));
            java.util.regex.Matcher n = java.util.regex.Pattern.compile("<NAME>(.*?)</NAME>").matcher(m.group(2));
            String name = n.find() ? n.group(1) : ("Abbild " + idx);
            while (out.size() < idx) out.add("");
            out.set(idx - 1, name);
        }
        return out;
    }

    public long totalSize() { long s = HDR; for (Blob m : meta) s += m.size; for (Blob b : data) s += b.size; return s; }
}
