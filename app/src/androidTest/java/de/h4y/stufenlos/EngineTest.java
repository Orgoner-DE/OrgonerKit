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
}
