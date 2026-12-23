package app.morphe.extension.mapsautomotive.patches;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class C5RangeTest {
    @Test public void steadySpeedOnLevelRoadAtEightyPercentWithTenPercentReserve() {
        int wh = BydSpeedRange.availableWh(48840, C5BatterySource.CAPACITY_WH, 80, 10);
        assertEquals(42735, wh);
        int[] expectedKm = {306, 272, 241, 214, 190};
        assertEquals(expectedKm.length, BydSpeedRange.COLUMNS);
        BydSpeedRange range = new BydSpeedRange(false);
        for (int i = 0; i < expectedKm.length; i++) {
            assertEquals(80 + i * 10, BydSpeedRange.speed(i, false), 0);
            assertEquals(expectedKm[i], range.distance(wh, range.c5WhKm(i)));
        }
    }

    @Test public void milesWhenMapsShowsMiles() {
        BydSpeedRange range = new BydSpeedRange(true); // 50 to 70 mph: 50 mph is 80.5 km/h, about 304 km
        assertEquals(189, range.distance(42735, range.c5WhKm(0)));
    }

    @Test public void reserveUsesFullCapacityAndStopsAtDisplayedTarget() {
        int capacity = C5BatterySource.CAPACITY_WH;
        assertEquals(48840, BydSpeedRange.availableWh(48840, capacity, 80, 0));
        assertEquals(39682, BydSpeedRange.availableWh(48840, capacity, 80, 15));
        assertEquals(0, BydSpeedRange.availableWh(9200, capacity, 15, 15));
        assertEquals(0, BydSpeedRange.availableWh(6105, capacity, 10, 20));
    }
}
