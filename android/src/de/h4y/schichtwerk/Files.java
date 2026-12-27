// SPDX-License-Identifier: AGPL-3.0-only
package de.h4y.schichtwerk;

import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.provider.OpenableColumns;
import java.io.*;

/** Gibt einzelne Dateien aus dem Ausgabeordner lesend an andere Apps weiter (Teilen, Update installieren). */
public final class Files extends ContentProvider {
  static final String AUTH = "de.h4y.schichtwerk.files";
  static File dir(Context c) { File d = new File(c.getCacheDir(), "out"); d.mkdirs(); return d; }
  static Uri uri(File f) { return new Uri.Builder().scheme("content").authority(AUTH).appendPath(f.getName()).build(); }
  private File file(Uri u) throws FileNotFoundException { try { File d = dir(getContext()).getCanonicalFile(), f = new File(d, String.valueOf(u.getLastPathSegment())).getCanonicalFile(); if (!d.equals(f.getParentFile()) || !f.isFile()) throw new FileNotFoundException(); return f; } catch (FileNotFoundException e) { throw e; } catch (IOException e) { throw new FileNotFoundException(); } }
  @Override public boolean onCreate() { return true; }
  @Override public ParcelFileDescriptor openFile(Uri u, String mode) throws FileNotFoundException { if (!"r".equals(mode)) throw new FileNotFoundException("nur lesen"); return ParcelFileDescriptor.open(file(u), ParcelFileDescriptor.MODE_READ_ONLY); }
  @Override public Cursor query(Uri u, String[] p, String s, String[] a, String o) { try { File f = file(u); MatrixCursor c = new MatrixCursor(new String[] { OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE }); c.addRow(new Object[] { f.getName(), f.length() }); return c; } catch (FileNotFoundException e) { return null; } }
  @Override public String getType(Uri u) { return u.getPath().endsWith(".apk") ? "application/vnd.android.package-archive" : "application/octet-stream"; }
  @Override public Uri insert(Uri u, ContentValues v) { return null; } @Override public int delete(Uri u, String s, String[] a) { return 0; } @Override public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
}
