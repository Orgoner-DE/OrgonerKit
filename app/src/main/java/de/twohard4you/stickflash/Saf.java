package de.twohard4you.stickflash;

import android.content.ContentResolver;
import android.database.Cursor;
import android.net.Uri;
import android.provider.DocumentsContract;
import android.provider.DocumentsContract.Document;

import java.io.BufferedReader;
import java.io.FileReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/** Zugriff auf den USB-Stick ueber das Android-Speicherframework (SAF), ohne Root. */
public final class Saf {

    public static final class Entry {
        public final String id, name, mime; public final long size, modified;
        Entry(String id, String name, String mime, long size, long modified) { this.id = id; this.name = name; this.mime = mime; this.size = size; this.modified = modified; }
        public boolean isDir() { return Document.MIME_TYPE_DIR.equals(mime); }
    }

    private final ContentResolver cr;
    public final Uri tree;
    public final String rootId;
    private final Map<String, String> cache = new HashMap<>();
    private final java.util.Set<String> fresh = new java.util.HashSet<>();   // von uns neu angelegte (leere) Ordner

    public Saf(ContentResolver cr, Uri tree) {
        this.cr = cr; this.tree = tree;
        this.rootId = DocumentsContract.getTreeDocumentId(tree);
    }

    public Uri uri(String docId) { return DocumentsContract.buildDocumentUriUsingTree(tree, docId); }

    public List<Entry> list(String docId) throws IOException {
        List<Entry> out = new ArrayList<>();
        Uri u = DocumentsContract.buildChildDocumentsUriUsingTree(tree, docId);
        try (Cursor c = cr.query(u, new String[]{Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME, Document.COLUMN_MIME_TYPE, Document.COLUMN_SIZE, Document.COLUMN_LAST_MODIFIED}, null, null, null)) {
            if (c == null) throw new IOException("Stick nicht lesbar - neu verbinden");
            while (c.moveToNext()) out.add(new Entry(c.getString(0), c.getString(1), c.getString(2), c.isNull(3) ? 0 : c.getLong(3), c.isNull(4) ? 0 : c.getLong(4)));
        } catch (SecurityException e) { throw new IOException("Kein Zugriff mehr auf den Stick - neu verbinden"); }
        return out;
    }

    public Entry child(String parentId, String name) throws IOException {
        for (Entry e : list(parentId)) if (e.name.equalsIgnoreCase(name)) return e;
        return null;
    }

    /** Pfad wie "2H4Y/WIN/VERSION" aufloesen, null wenn nicht vorhanden. */
    public Entry find(String path) throws IOException {
        String id = rootId; Entry e = null;
        for (String p : path.split("/")) {
            if (p.isEmpty()) continue;
            e = child(id, p);
            if (e == null) return null;
            id = e.id;
        }
        return e;
    }

    public String dir(String path) throws IOException {
        String key = path.toLowerCase(Locale.ROOT);
        String c = cache.get(key);
        if (c != null) return c;
        String id = rootId;
        StringBuilder sofar = new StringBuilder();
        for (String p : path.split("/")) {
            if (p.isEmpty()) continue;
            if (sofar.length() > 0) sofar.append('/');
            sofar.append(p);
            String k = sofar.toString().toLowerCase(Locale.ROOT);
            String known = cache.get(k);
            if (known != null) { id = known; continue; }
            Entry e = child(id, p);
            if (e != null && !e.isDir()) throw new IOException(sofar + " ist eine Datei, kein Ordner");
            if (e == null) {
                Uri n = DocumentsContract.createDocument(cr, uri(id), Document.MIME_TYPE_DIR, p);
                if (n == null) throw new IOException("Ordner " + sofar + " nicht anlegbar");
                id = DocumentsContract.getDocumentId(n);
                fresh.add(id);
            } else id = e.id;
            cache.put(k, id);
        }
        return id;
    }

    /** Datei (neu) anlegen und zum Schreiben oeffnen. Vorhandene wird ersetzt. */
    public OutputStream create(String path) throws IOException {
        int s = path.lastIndexOf('/');
        String parent = s < 0 ? "" : path.substring(0, s), name = path.substring(s + 1);
        String pid = parent.isEmpty() ? rootId : dir(parent);
        Entry old = fresh.contains(pid) ? null : child(pid, name);
        if (old != null) {
            if (old.isDir()) throw new IOException(path + " ist ein Ordner");
            DocumentsContract.deleteDocument(cr, uri(old.id));
        }
        Uri n = DocumentsContract.createDocument(cr, uri(pid), "application/octet-stream", name);
        if (n == null) throw new IOException(path + " nicht anlegbar (Stick voll oder schreibgeschuetzt?)");
        String got = null;
        try (Cursor c = cr.query(n, new String[]{Document.COLUMN_DISPLAY_NAME}, null, null, null)) { if (c != null && c.moveToFirst()) got = c.getString(0); }
        if (got != null && !got.equals(name)) {
            Uri r = DocumentsContract.renameDocument(cr, n, name);
            if (r != null) n = r;
        }
        OutputStream os = cr.openOutputStream(n, "w");
        if (os == null) throw new IOException(path + " nicht beschreibbar");
        return os;
    }

    public InputStream open(String docId) throws IOException {
        InputStream in = cr.openInputStream(uri(docId));
        if (in == null) throw new IOException("Datei nicht lesbar");
        return in;
    }

    public String readText(String path, int max) throws IOException {
        Entry e = find(path);
        if (e == null || e.isDir()) return null;
        try (InputStream in = open(e.id)) {
            byte[] b = new byte[(int) Math.min(max, Math.max(e.size, 64))];
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
            String s = new String(b, 0, n, java.nio.charset.StandardCharsets.UTF_8);
            if (s.startsWith("\uFEFF")) s = s.substring(1);
            return s;
        }
    }

    public void writeText(String path, String text, boolean crlf) throws IOException {
        if (crlf) text = text.replace("\r\n", "\n").replace("\n", "\r\n");
        try (OutputStream os = create(path)) { os.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
    }

    public void delete(String path) throws IOException {
        Entry e = find(path);
        if (e != null) DocumentsContract.deleteDocument(cr, uri(e.id));
        cache.clear(); fresh.clear();
    }

    /** Eintrag in einen anderen Ordner verschieben. */
    public void move(String path, String targetDir) throws IOException {
        Entry e = find(path);
        if (e == null) return;
        String parentPath = path.contains("/") ? path.substring(0, path.lastIndexOf('/')) : "";
        String pid = parentPath.isEmpty() ? rootId : dir(parentPath);
        String tid = dir(targetDir);
        Uri r;
        try { r = DocumentsContract.moveDocument(cr, uri(e.id), uri(pid), uri(tid)); }
        catch (Exception ex) { throw new IOException("Verschieben nicht moeglich: " + ex.getMessage()); }
        if (r == null) throw new IOException("Verschieben nicht moeglich");
        cache.clear(); fresh.clear();
    }

    /** Freier Platz auf dem Stick in Bytes, -1 wenn unbekannt. */
    public long freeBytes() {
        String vol = rootId.contains(":") ? rootId.substring(0, rootId.indexOf(':')) : rootId;
        try (Cursor c = cr.query(DocumentsContract.buildRootsUri(tree.getAuthority()), new String[]{DocumentsContract.Root.COLUMN_ROOT_ID, DocumentsContract.Root.COLUMN_AVAILABLE_BYTES}, null, null, null)) {
            if (c != null) while (c.moveToNext()) if (vol.equals(c.getString(0)) && !c.isNull(1)) return c.getLong(1);
        } catch (Exception ignored) {}
        return -1;
    }

    /** Dateisystem (vfat/exfat/...) aus /proc/mounts, null wenn unbekannt. */
    public String fileSystem() {
        String vol = rootId.contains(":") ? rootId.substring(0, rootId.indexOf(':')) : rootId;
        try (BufferedReader r = new BufferedReader(new FileReader("/proc/self/mounts"))) {
            String l;
            while ((l = r.readLine()) != null) {
                String[] t = l.split(" ");
                if (t.length > 2 && t[1].endsWith("/" + vol)) return t[2];
            }
        } catch (IOException ignored) {}
        return null;
    }

    public String volumeName() {
        return rootId.contains(":") ? rootId.substring(0, rootId.indexOf(':')) : rootId;
    }
}
