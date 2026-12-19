package de.twohard4you.stickflash;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * Minimaler UDF-Leser (ECMA-167 / UDF 1.02-2.60) fuer Windows-ISO-Dateien.
 * Windows-ISOs enthalten nur ein ISO9660-Stub; die echten Dateien liegen im UDF-Teil.
 * Nur lesen, kein Schreiben.
 */
public final class Udf {

    /** Zufallszugriff auf das Abbild (Android: FileChannel aus ParcelFileDescriptor). */
    public interface Source {
        int read(long pos, byte[] buf, int off, int len) throws IOException;
        long size() throws IOException;
    }

    /** Ein Datenstueck einer Datei: absoluter Byte-Offset im Abbild oder Nullbereich. */
    public static final class Extent {
        public final long pos;     // -1 = nicht aufgezeichnet (Nullen)
        public final long len;
        Extent(long pos, long len) { this.pos = pos; this.len = len; }
    }

    public static final class Node {
        public final String name;
        public final String path;     // mit '/' getrennt, ohne fuehrenden '/'
        public final boolean dir;
        public final long size;
        public final List<Extent> extents;
        public final byte[] embedded;  // Daten direkt im File Entry
        public final List<Node> children = new ArrayList<>();
        Node(String name, String path, boolean dir, long size, List<Extent> ex, byte[] emb) {
            this.name = name; this.path = path; this.dir = dir; this.size = size; this.extents = ex; this.embedded = emb;
        }
    }

    private static final int SECTOR = 2048;
    private final Source src;
    private int blockSize = SECTOR;
    private long partStart;       // in Bloecken
    private int nodes;

    public Udf(Source src) { this.src = src; }

    private byte[] readBlock(long block, int count) throws IOException {
        byte[] b = new byte[blockSize * count];
        readFully((block) * (long) blockSize, b, 0, b.length);
        return b;
    }

    private void readFully(long pos, byte[] b, int off, int len) throws IOException {
        while (len > 0) {
            int n = src.read(pos, b, off, len);
            if (n <= 0) throw new IOException("Abbild zu kurz (Position " + pos + ")");
            pos += n; off += n; len -= n;
        }
    }

    private static ByteBuffer le(byte[] b) { return ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN); }
    private static int tagId(byte[] b, int off) { return (b[off] & 0xff) | ((b[off + 1] & 0xff) << 8); }
    private static int u16(byte[] b, int o) { return (b[o] & 0xff) | ((b[o + 1] & 0xff) << 8); }
    private static long u32(byte[] b, int o) { return le(b).getInt(o) & 0xffffffffL; }
    private static long u64(byte[] b, int o) { return le(b).getLong(o); }

    /** Liest das Inhaltsverzeichnis. Wirft IOException, wenn kein UDF gefunden wird. */
    public Node readTree() throws IOException {
        // Anchor Volume Descriptor Pointer bei Sektor 256 (2048-Byte-Sektoren)
        byte[] avdp = new byte[SECTOR];
        readFully(256L * SECTOR, avdp, 0, SECTOR);
        if (tagId(avdp, 0) != 2) throw new IOException("Kein UDF-Dateisystem (keine Windows-ISO?)");
        long vdsLen = u32(avdp, 16), vdsLoc = u32(avdp, 20);

        long fsdLbn = -1; int partNum = -1; long pStart = -1;
        long fsdPartRef = 0;
        for (long i = 0; i < Math.max(1, vdsLen / SECTOR) && i < 64; i++) {
            byte[] d = new byte[SECTOR];
            readFully((vdsLoc + i) * SECTOR, d, 0, SECTOR);
            int t = tagId(d, 0);
            if (t == 5) {                                  // Partition Descriptor
                partNum = u16(d, 22);
                pStart = u32(d, 188);
            } else if (t == 6) {                           // Logical Volume Descriptor
                blockSize = (int) u32(d, 212);
                fsdLbn = u32(d, 248 + 4);
                fsdPartRef = u16(d, 248 + 8);
            } else if (t == 8) break;                      // Terminator
        }
        if (pStart < 0 || fsdLbn < 0) throw new IOException("UDF unvollstaendig (Partition/Volume fehlt)");
        if (blockSize != SECTOR) throw new IOException("unerwartete UDF-Blockgroesse " + blockSize);
        partStart = pStart;

        byte[] fsd = readBlock(partStart + fsdLbn, 1);
        if (tagId(fsd, 0) != 256) throw new IOException("UDF File Set Descriptor fehlt");
        long rootLbn = u32(fsd, 400 + 4);
        Node root = readEntry("", "", rootLbn, true, 0);
        return root;
    }

    private Node readEntry(String name, String path, long lbn, boolean expectDir, int depth) throws IOException {
        if (depth > 32 || ++nodes > 200000) throw new IOException("UDF-Verzeichnisbaum zu tief/gross");
        byte[] fe = readBlock(partStart + lbn, 1);
        int t = tagId(fe, 0);
        int lEa, lAd, adStart;
        if (t == 261) { lEa = (int) u32(fe, 168); lAd = (int) u32(fe, 172); adStart = 176; }
        else if (t == 266) { lEa = (int) u32(fe, 208); lAd = (int) u32(fe, 212); adStart = 216; }
        else throw new IOException("unbekannter UDF-Eintrag (Tag " + t + ") bei " + path);
        int fileType = fe[16 + 11] & 0xff;
        int adType = u16(fe, 16 + 18) & 7;
        long infoLen = u64(fe, 56);
        boolean isDir = fileType == 4;

        List<Extent> ex = new ArrayList<>();
        byte[] emb = null;
        int p = adStart + lEa;
        if (adType == 3) {
            emb = new byte[(int) Math.min(lAd, infoLen)];
            System.arraycopy(fe, p, emb, 0, emb.length);
        } else {
            parseAds(fe, p, lAd, adType, ex);
        }
        Node n = new Node(name, path, isDir, infoLen, ex, emb);
        if (isDir) {
            byte[] data = readAll(n);
            int o = 0;
            while (o + 38 <= data.length) {
                if (tagId(data, o) != 257) break;
                int ch = data[o + 18] & 0xff;
                int lFi = data[o + 19] & 0xff;
                long icb = u32(data, o + 20 + 4);
                int lIu = u16(data, o + 36);
                int nameOff = o + 38 + lIu;
                int recLen = (38 + lIu + lFi + 3) & ~3;
                boolean parent = (ch & 8) != 0, deleted = (ch & 4) != 0, cdir = (ch & 2) != 0;
                if (!parent && !deleted && lFi > 0) {
                    String cn = dstring(data, nameOff, lFi);
                    String cp = path.isEmpty() ? cn : path + "/" + cn;
                    n.children.add(readEntry(cn, cp, icb, cdir, depth + 1));
                }
                o += recLen;
            }
        }
        return n;
    }

    private void parseAds(byte[] b, int p, int len, int adType, List<Extent> out) throws IOException {
        int adLen = adType == 0 ? 8 : 16;
        int end = p + len;
        while (p + adLen <= end) {
            long raw = u32(b, p);
            long elen = raw & 0x3fffffffL;
            int kind = (int) (raw >>> 30);
            long loc = u32(b, p + 4);
            if (elen == 0) break;
            if (kind == 3) {                       // Fortsetzung in einem Allocation Extent Descriptor
                byte[] aed = readBlock(partStart + loc, 1);
                if (tagId(aed, 0) != 258) throw new IOException("UDF: Allocation Extent Descriptor fehlt");
                int l = (int) u32(aed, 20);
                parseAds(aed, 24, Math.min(l, blockSize - 24), adType, out);
                return;
            }
            if (kind == 0) out.add(new Extent((partStart + loc) * (long) blockSize, elen));
            else out.add(new Extent(-1, elen));    // nicht aufgezeichnet -> Nullen
            p += adLen;
        }
    }

    private static String dstring(byte[] b, int off, int len) {
        int comp = b[off] & 0xff;
        if (comp == 16) return new String(b, off + 1, len - 1, StandardCharsets.UTF_16BE);
        return new String(b, off + 1, len - 1, StandardCharsets.ISO_8859_1);
    }

    /** Ganze (kleine) Datei lesen. */
    public byte[] readAll(Node n) throws IOException {
        if (n.size > 64L * 1024 * 1024) throw new IOException("zu gross fuer readAll: " + n.path);
        byte[] out = new byte[(int) n.size];
        if (n.embedded != null) { System.arraycopy(n.embedded, 0, out, 0, Math.min(out.length, n.embedded.length)); return out; }
        int o = 0;
        for (Extent e : n.extents) {
            int l = (int) Math.min(e.len, out.length - o);
            if (l <= 0) break;
            if (e.pos >= 0) readFully(e.pos, out, o, l);
            o += l;
        }
        return out;
    }

    /** Datei stueckweise an einen Empfaenger geben. */
    public interface Sink { void write(byte[] b, int off, int len) throws IOException; }

    public void copy(Node n, Sink sink, byte[] buf) throws IOException {
        if (n.embedded != null) { sink.write(n.embedded, 0, (int) Math.min(n.size, n.embedded.length)); return; }
        long left = n.size;
        for (Extent e : n.extents) {
            long l = Math.min(e.len, left);
            long pos = e.pos;
            while (l > 0) {
                int c = (int) Math.min(buf.length, l);
                if (pos >= 0) { readFully(pos, buf, 0, c); pos += c; }
                else java.util.Arrays.fill(buf, 0, c, (byte) 0);
                sink.write(buf, 0, c);
                l -= c; left -= c;
            }
            if (left <= 0) break;
        }
    }

    /** Liest ab Datei-Offset 'pos' bis zu len Bytes (fuer WIM-Teilung direkt aus der ISO). */
    public int readAt(Node n, long pos, byte[] b, int off, int len) throws IOException {
        if (pos >= n.size) return -1;
        len = (int) Math.min(len, n.size - pos);
        if (n.embedded != null) { System.arraycopy(n.embedded, (int) pos, b, off, len); return len; }
        long base = 0;
        for (Extent e : n.extents) {
            if (pos < base + e.len) {
                long inExt = pos - base;
                int c = (int) Math.min(len, e.len - inExt);
                if (e.pos >= 0) readFully(e.pos + inExt, b, off, c); else java.util.Arrays.fill(b, off, off + c, (byte) 0);
                return c;
            }
            base += e.len;
        }
        return -1;
    }

    public static void walk(Node n, List<Node> files) {
        for (Node c : n.children) { files.add(c); if (c.dir) walk(c, files); }
    }
}
