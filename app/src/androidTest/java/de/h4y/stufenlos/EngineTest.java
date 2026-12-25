package de.h4y.stufenlos;

import static org.junit.Assert.*;

import android.content.Context;
import android.media.AudioManager;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class EngineTest {
    @org.junit.Rule public androidx.test.rule.GrantPermissionRule perm =
            androidx.test.rule.GrantPermissionRule.grant(android.Manifest.permission.RECORD_AUDIO);
    private Engine en;
    private AudioManager am;
    private final Tone tone = new Tone();

    private void ui(Runnable r) { InstrumentationRegistry.getInstrumentation().runOnMainSync(r); }

    @Before public void up() {
        Context c = InstrumentationRegistry.getInstrumentation().getTargetContext();
        am = c.getSystemService(AudioManager.class);
        ui(() -> { en = Engine.get(c); en.start(); });
    }

    @After public void down() { tone.stop(); ui(() -> en.stop()); }

    @Test public void reglerLaeuftDurch() {
        assertEquals("Effekt", Engine.FX_DYN, en.fxKind());
        int lastIdx = 0;
        java.util.TreeSet<Integer> gains = new java.util.TreeSet<>();
        for (int k = 0; k <= 200; k++) {
            final float p = k / 200f;
            ui(() -> en.setPos(p));
            int i = en.index();
            assertTrue(i >= lastIdx);
            assertTrue(en.gainDb() <= 0);
            gains.add(Math.round(en.gainDb() * 10));
            lastIdx = i;
        }
        assertEquals(en.maxIndex(), lastIdx);
        assertTrue("viele Zwischenwerte: " + gains.size(), gains.size() > 20);
        SystemClock.sleep(1500);
        assertEquals(1f, en.pos(), 0.001);
    }

    @Test public void tastenVonAussen() {
        ui(() -> en.setPos(0.5f));
        SystemClock.sleep(1500);
        assertEquals("bleibt stehen", 0.5f, en.pos(), 0.001);
        int idx = en.index() + 3;
        am.setStreamVolume(AudioManager.STREAM_MUSIC, idx, 0);
        for (int i = 0; i < 50 && en.pos() <= 0.5f; i++) SystemClock.sleep(200);
        assertTrue("pos " + en.pos() + " idx " + en.index(), en.pos() > 0.5f);
        assertEquals(0f, en.gainDb(), 0.01);
    }

    @Test public void stummUndZurueck() {
        ui(() -> { en.setPos(0.42f); en.toggleMute(); });
        assertEquals(0, en.index());
        ui(() -> en.toggleMute());
        assertEquals(0.42f, en.pos(), 0.001);
        assertTrue(en.index() > 0);
    }

    /**
     * Hörprobe für die Aufnahme hinter dem Emulator: hält feste Regler-Stellungen je 4 s.
     * .github/pegel.py vergleicht die Aufnahme mit den hier protokollierten Soll-Werten.
     */
    @Test public void hoerprobe() {
        ui(() -> { en.setPos(1f); tone.start(); });
        SystemClock.sleep(3000);
        for (float p : new float[]{1f, 0.99f, 0.95f, 0.9f, 0.8f, 0.7f, 0.6f, 0.5f, 0.75f, 1f}) {
            ui(() -> en.setPos(p));
            Log.i("STUFENLOS", String.format(java.util.Locale.US, "PEGEL pos=%.3f idx=%d gain=%.2f soll=%.2f",
                    p, en.index(), en.gainDb(), en.levelDb()));
            SystemClock.sleep(4000);
        }
        Log.i("STUFENLOS", "PEGEL ENDE");
    }

    /** Gleicher Effekt auf der Testton-Session, gemessen auf der Gesamtausgabe dahinter. */
    @Test public void effektSenktExakt() {
        ui(() -> { en.setPos(1f); tone.start(); });
        android.media.audiofx.DynamicsProcessing d = Engine.newDyn(tone.session());
        android.media.audiofx.Visualizer v = new android.media.audiofx.Visualizer(0);
        try {
            v.setMeasurementMode(android.media.audiofx.Visualizer.MEASUREMENT_MODE_PEAK_RMS);
            v.setEnabled(true);
            float ref = 0;
            for (float g : new float[]{0, -0.5f, -3, -6, -12, -20}) {
                d.setInputGainAllChannelsTo(g);
                SystemClock.sleep(1500);
                android.media.audiofx.Visualizer.MeasurementPeakRms m = new android.media.audiofx.Visualizer.MeasurementPeakRms();
                assertEquals(0, v.getMeasurementPeakRms(m));
                float x = m.mRms / 100f;
                if (g == 0) ref = x;
                Log.i("STUFENLOS", "EFFEKT soll " + g + " gemessen " + (x - ref) + " ref " + ref);
                assertEquals(g, x - ref, 0.3 + Math.abs(g) * 0.05);
            }
        } finally { v.release(); d.release(); }
    }

    /** Ohne Absenkung muss der Effekt abgeschaltet sein, mit Absenkung sofort wieder an. */
    @Test public void effektSchlaeft() {
        ui(() -> en.setPos(0.55f));
        assertTrue(en.gainDb() < 0);
        assertTrue(en.fxOn());
        ui(() -> en.setPos(1f));
        for (int k = 0; k < 50 && en.fxOn(); k++) SystemClock.sleep(200);
        assertFalse(en.fxOn());
        ui(() -> en.setPos(0.55f));
        assertTrue(en.fxOn());
    }

    /**
     * Misst die Verzögerung des Effekts in der Tonausgabe. Vergleichston (2. und 3. Teilton) ohne Effekt,
     * Messton (Grundton) mit Effekt; aus den Phasen folgt der Zeitversatz.
     */
    @Test public void verzoegerung() {
        int sr = Integer.parseInt(am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE));
        ui(() -> en.setPos(1f));
        android.media.AudioTrack a = loop(sr, 2, 3), b = loop(sr, 1, 0);
        a.play(); b.play();
        SystemClock.sleep(1500);
        int[][] c = {{0, 1}, {0, 2}, {0, 3}, {0, 4}, {0, 5}, {0, 6}, {0, 8}, {0, 10}, {0, 20}};
        android.media.audiofx.Visualizer v = new android.media.audiofx.Visualizer(0);
        try {
            v.setCaptureSize(1024);
            v.setEnabled(true);
            SystemClock.sleep(500);
            double base = offset(v);
            for (int[] x : c) {
                android.media.audiofx.DynamicsProcessing d = Engine.newDyn(b.getAudioSessionId(), x[0], x[1]);
                SystemClock.sleep(1200);
                double t = ((offset(v) - base) % 1024 + 1024) % 1024;
                Log.i("STUFENLOS", String.format(java.util.Locale.US, "LATENZ variante=%d wunsch=%dms gemessen=%.0f Samples = %.2f ms (sr %d)",
                        x[0], x[1], t, t * 1000 / sr, sr));
                d.release();
                SystemClock.sleep(500);
                Log.i("STUFENLOS", String.format(java.util.Locale.US, "LATENZ ohne Effekt %.0f Samples", offset(v) - base));
            }
        } finally { v.release(); a.release(); b.release(); }
    }

    private static android.media.AudioTrack loop(int sr, int k1, int k2) {
        short[] s = new short[1024 * 48];
        for (int i = 0; i < s.length; i++) {
            double w = 2 * Math.PI * i / 1024;
            s[i] = (short) (6000 * Math.cos(k1 * w) + (k2 > 0 ? 6000 * Math.cos(k2 * w) : 0));
        }
        android.media.AudioTrack t = new android.media.AudioTrack.Builder()
                .setAudioFormat(new android.media.AudioFormat.Builder().setSampleRate(sr)
                        .setEncoding(android.media.AudioFormat.ENCODING_PCM_16BIT)
                        .setChannelMask(android.media.AudioFormat.CHANNEL_OUT_MONO).build())
                .setBufferSizeInBytes(s.length * 2)
                .setTransferMode(android.media.AudioTrack.MODE_STATIC).build();
        t.write(s, 0, s.length);
        t.setLoopPoints(0, s.length, -1);
        return t;
    }

    private static double offset(android.media.audiofx.Visualizer v) {
        double sx = 0, sy = 0;
        byte[] w = new byte[1024];
        for (int n = 0; n < 12; n++) {
            v.getWaveForm(w);
            double[] ph = new double[4];
            for (int k = 1; k <= 3; k++) {
                double re = 0, im = 0;
                for (int i = 0; i < 1024; i++) {
                    double y = (w[i] & 255) - 128, o = 2 * Math.PI * k * i / 1024;
                    re += y * Math.cos(o); im -= y * Math.sin(o);
                }
                ph[k] = Math.atan2(im, re);
            }
            double d = (ph[3] - ph[2]) - ph[1]; // Vergleichszeit minus Messton
            sx += Math.cos(d); sy += Math.sin(d);
            SystemClock.sleep(60);
        }
        return Math.atan2(sy, sx) / (2 * Math.PI) * 1024;
    }

    @Test public void beendenMerktSichDenWert() {
        ui(() -> en.setPos(0.55f));
        assertTrue(en.gainDb() < 0);
        ui(() -> en.stop());
        SystemClock.sleep(1200);
        ui(() -> en.start());
        SystemClock.sleep(1500);
        assertEquals(0.55f, en.pos(), 0.001);
        // zwischendurch von außen verstellt: dann gilt der neue Wert
        ui(() -> en.stop());
        am.setStreamVolume(AudioManager.STREAM_MUSIC, 2, 0);
        SystemClock.sleep(1200);
        ui(() -> en.start());
        SystemClock.sleep(1500);
        assertEquals(2, en.index());
        assertEquals(0f, en.gainDb(), 0.01);
    }
}
