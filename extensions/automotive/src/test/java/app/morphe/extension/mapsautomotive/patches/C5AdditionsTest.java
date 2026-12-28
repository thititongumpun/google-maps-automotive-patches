package app.morphe.extension.mapsautomotive.patches;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

public class C5AdditionsTest {
    private static double minutes(int from, int to) {
        double seconds = 0;
        for (int soc = from; soc < to; soc++) {
            seconds += C5BatterySource.CAPACITY_WH / 100.0 * 3600
                    / BydDcCurve.batteryWatts(BydDcCurve.GENERIC, C5BatterySource.DC_PLAN, soc + 0.5, 120000);
        }
        return seconds / 60;
    }

    /** The maker's figure: 30 to 80% in 28 minutes. */
    @Test public void chargingTimeIsTheMakersFigure() {
        assertEquals(28, minutes(30, 80), 1);
        assertTrue("slower near full", minutes(80, 100) > minutes(60, 80));
    }

    @Test public void theModelCarriesTheCurves() {
        assertTrue(C5BatterySource.dcCurves().size() > 5);
    }

    @Test public void speedOutsideTheDashboardsRangeIsUnknown() {
        assertEquals(0, C5BatterySource.plausibleKmh(0), 0);
        assertEquals(87, C5BatterySource.plausibleKmh(87), 0);
        assertEquals(Double.NaN, C5BatterySource.plausibleKmh(-1), 0);
        assertEquals(Double.NaN, C5BatterySource.plausibleKmh(401), 0);
        assertEquals(Double.NaN, C5BatterySource.plausibleKmh(Double.NaN), 0);
    }

    private static C5EvPins.Pin pin(String text, float left, float top, float right, float bottom) {
        C5EvPins.Pin p = new C5EvPins.Pin();
        p.lat = 13.75; p.lon = 100.5; p.text = text;
        p.left = left; p.top = top; p.right = right; p.bottom = bottom;
        return p;
    }

    @Test public void aTapFindsTheBadgeUnderIt() {
        C5EvPins.Pin a = pin("PEA 120", 100, 100, 200, 130), b = pin("EA", 300, 100, 360, 130);
        C5EvPins.Pin[] shown = {a, b, null};
        assertEquals(a, C5EvPins.Pin.hit(shown, 2, 150, 115));
        assertEquals(b, C5EvPins.Pin.hit(shown, 2, 300, 130));
        assertEquals(null, C5EvPins.Pin.hit(shown, 2, 250, 115));
        assertEquals("not drawn now", null, C5EvPins.Pin.hit(shown, 1, 330, 115));
    }

    @Test public void theLinkHasDecimalPointsInAnyLocale() {
        java.util.Locale before = java.util.Locale.getDefault();
        try {
            java.util.Locale.setDefault(java.util.Locale.GERMANY);
            assertEquals("https://www.google.com/maps/dir/?api=1&destination=13.750000,100.500000&travelmode=driving&dir_action=navigate", C5EvPins.Pin.link(pin("EA", 0, 0, 1, 1)));
        } finally {
            java.util.Locale.setDefault(before);
        }
    }

    /** "1/4" to "2/4" has the same length: the badge must still change. */
    @Test public void aChangedFigureChangesTheSum() {
        java.util.ArrayList<C5EvPins.Pin> one = new java.util.ArrayList<>(), two = new java.util.ArrayList<>();
        one.add(pin("PTT 120 1/4", 0, 0, 1, 1));
        two.add(pin("PTT 120 2/4", 0, 0, 1, 1));
        assertNotEquals(C5EvPins.Pin.sum(one), C5EvPins.Pin.sum(two), 0);
    }
}
