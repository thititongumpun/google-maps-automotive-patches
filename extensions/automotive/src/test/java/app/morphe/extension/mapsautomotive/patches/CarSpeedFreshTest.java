package app.morphe.extension.mapsautomotive.patches;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class CarSpeedFreshTest {
    @Test public void aSpeedCountsForTwoSecondsFromEitherSource() {
        long now = 100_000;
        assertFalse(WheelSpeed.fresh(false, 0, false, 0, now));
        assertTrue(WheelSpeed.fresh(true, now - 2_000, false, 0, now));
        assertFalse(WheelSpeed.fresh(true, now - 2_001, false, 0, now));
        assertFalse("a stopped feed", WheelSpeed.fresh(false, now, false, 0, now));
        assertTrue(WheelSpeed.fresh(false, 0, true, now - 2_000, now));
        assertFalse(WheelSpeed.fresh(false, 0, true, now - 2_001, now));
        assertFalse("switched off", WheelSpeed.fresh(false, 0, false, now, now));
    }

    @Test public void onlyAPlausibleSpeedCounts() {
        for (float mps : new float[]{0, 33.3f, -2}) assertTrue(WheelSpeed.plausible(mps));
        for (float mps : new float[]{Float.NaN, Float.POSITIVE_INFINITY, 101, -101}) assertFalse(WheelSpeed.plausible(mps));
    }

    @Test public void aStuckOrWrongUnitSpeedNeverPassesTheGpsCheck() {
        SpeedGate stuck = new SpeedGate(), kmhAsMps = new SpeedGate(), good = new SpeedGate();
        for (int i = 0; i < 60; i++) {
            double gps = 30 + i;
            stuck.pair(0, gps);
            kmhAsMps.pair(gps * 3.6, gps);
            good.pair(gps * 1.03, gps);
        }
        assertFalse(stuck.passed());
        assertFalse(kmhAsMps.passed());
        assertTrue(good.passed());
    }
}
