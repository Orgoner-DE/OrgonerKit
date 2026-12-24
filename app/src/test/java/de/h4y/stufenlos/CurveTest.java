package de.h4y.stufenlos;

import static org.junit.Assert.*;
import org.junit.Test;

public class CurveTest {
    @Test public void stufenlosUndMonoton() {
        for (int max : new int[]{1, 15, 25, 150}) {
            float[] t = Curve.table(null, max);
            float min = t[1] - 24, top = t[max], last = -999;
            for (int k = 1; k <= 1000; k++) {
                float p = k / 1000f, db = Curve.toDb(p, min, top);
                int i = Curve.ceilIndex(db, t);
                float g = Math.min(0, db - t[i]), sum = t[i] + g;
                assertTrue("monoton bei " + p, sum >= last);
                if (last > -900) assertTrue("Sprung " + (sum - last), sum - last < 0.25);
                assertEquals(p, Curve.toPos(db, min, top), 0.002);
                assertTrue(t[Curve.floorIndex(db, t)] <= Math.max(db + 0.02, t[1]));
                last = sum;
            }
            assertEquals(top, last, 0.01);
        }
    }

    @Test public void kaputteTabelleBekommtErsatz() {
        float[] flat = new float[16];
        assertTrue(Curve.table(flat, 15)[1] < -40);
        assertEquals(0, Curve.table(flat, 15)[15], 0.01);
    }
}
