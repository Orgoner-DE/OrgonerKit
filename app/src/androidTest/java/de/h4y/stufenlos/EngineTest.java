package de.h4y.stufenlos;

import static org.junit.Assert.*;

import android.content.Context;
import android.media.AudioManager;
import android.media.audiofx.Visualizer;
import android.os.SystemClock;
import android.util.Log;

import androidx.test.ext.junit.runners.AndroidJUnit4;
import androidx.test.platform.app.InstrumentationRegistry;
import androidx.test.rule.GrantPermissionRule;

import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.runner.RunWith;

@RunWith(AndroidJUnit4.class)
public class EngineTest {
    @Rule public GrantPermissionRule perm = GrantPermissionRule.grant(android.Manifest.permission.RECORD_AUDIO);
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
        SystemClock.sleep(1500);
        assertTrue(en.pos() > 0.5f);
        assertEquals(0f, en.gainDb(), 0.01);
    }

    @Test public void stummUndZurueck() {
        ui(() -> { en.setPos(0.42f); en.toggleMute(); });
        assertEquals(0, en.index());
        ui(() -> en.toggleMute());
        assertEquals(0.42f, en.pos(), 0.001);
        assertTrue(en.index() > 0);
    }

    /** Echte Pegelmessung am Ausgang: wird das Signal wirklich leiser? */
    @Test public void pegelSinktWirklich() {
        ui(() -> { en.setPos(1f); tone.start(); });
        SystemClock.sleep(2500);
        Visualizer v = new Visualizer(0);
        try {
            v.setMeasurementMode(Visualizer.MEASUREMENT_MODE_PEAK_RMS);
            v.setEnabled(true);
            float ref = rms(v, 0);
            for (float g : new float[]{-0.5f, -3, -6, -12, -20}) {
                float d = rms(v, g) - ref;
                Log.i("STUFENLOS", "soll " + g + " dB, gemessen " + d + " dB (Referenz " + ref + ")");
                assertEquals("Absenkung " + g, g, d, 0.4 + Math.abs(g) * 0.05);
            }
        } finally { v.release(); }
    }

    private float rms(Visualizer v, float g) {
        ui(() -> en.setGain(g));
        SystemClock.sleep(900);
        Visualizer.MeasurementPeakRms m = new Visualizer.MeasurementPeakRms();
        assertEquals(Visualizer.SUCCESS, v.getMeasurementPeakRms(m));
        return m.mRms / 100f;
    }
}
