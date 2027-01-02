package de.h4y.hoerwaechter;

import android.content.Context;
import android.os.Build;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/** Beta: speichert unerwartete Abstürze lokal, damit Tester sie beim nächsten Start senden können. Nichts wird automatisch übertragen. */
public final class Crash {
    private static boolean installed;

    public static synchronized void install(Context ctx) {
        if (installed) return;
        installed = true;
        final Context c = ctx.getApplicationContext();
        final Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler((t, e) -> {
            try {
                StringWriter sw = new StringWriter();
                e.printStackTrace(new PrintWriter(sw));
                String s = "Zeit: " + EventLog.fmtTime(System.currentTimeMillis())
                        + "\nVersion: " + BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")"
                        + "\nHandy: " + Build.MANUFACTURER + " " + Build.MODEL + ", Android " + Build.VERSION.RELEASE
                        + "\nThread: " + t.getName() + "\n\n" + sw;
                try (FileOutputStream o = new FileOutputStream(file(c))) { o.write(s.getBytes(StandardCharsets.UTF_8)); }
            } catch (Throwable ignored) {}
            if (prev != null) prev.uncaughtException(t, e);
        });
    }

    private static File file(Context c) { return new File(c.getFilesDir(), "crash.txt"); }

    /** Gespeicherter Absturz oder null. */
    public static String pending(Context c) {
        File f = file(c);
        if (!f.exists() || f.length() == 0) return null;
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] b = new byte[(int) Math.min(f.length(), 64_000)];
            int n = in.read(b);
            return n > 0 ? new String(b, 0, n, StandardCharsets.UTF_8) : null;
        } catch (Exception e) { return null; }
    }

    public static void clear(Context c) { //noinspection ResultOfMethodCallIgnored
        file(c).delete();
    }

    /** Letzte Zeilen des eigenen App-Protokolls (Android erlaubt Apps, ihr eigenes Protokoll zu lesen). */
    public static String ownLog(int lines) {
        StringBuilder b = new StringBuilder();
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"logcat", "-d", "-t", String.valueOf(lines), "-v", "time"});
            try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
                String l;
                while ((l = r.readLine()) != null && b.length() < 60_000) b.append(l).append('\n');
            }
        } catch (Exception e) {
            b.append("(Protokoll nicht lesbar)");
        } finally {
            if (p != null) p.destroy();
        }
        return b.toString();
    }
}
