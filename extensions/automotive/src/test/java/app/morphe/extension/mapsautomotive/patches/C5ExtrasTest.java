package app.morphe.extension.mapsautomotive.patches;

import android.database.Cursor;

import org.junit.Test;

import java.lang.reflect.Proxy;
import java.util.Arrays;
import java.util.List;

import static org.junit.Assert.assertEquals;

/** The optional columns of C5 App's battery row: an older C5 App lacks them, and an empty cell is unknown, not 0. */
public class C5ExtrasTest {
    private static final int UNKNOWN_C = BydOutsideTemperature.UNAVAILABLE;

    private static Cursor row(List<String> columns, Object... cells) {
        return (Cursor) Proxy.newProxyInstance(C5ExtrasTest.class.getClassLoader(), new Class<?>[]{Cursor.class}, (p, m, a) -> {
            switch (m.getName()) {
                case "getColumnIndex": return columns.indexOf((String) a[0]);
                case "isNull": return cells[(Integer) a[0]] == null;
                case "getDouble": return cells[(Integer) a[0]] == null ? 0.0 : cells[(Integer) a[0]]; // as Android's cursor
                default: throw new UnsupportedOperationException(m.getName());
            }
        });
    }

    private static Cursor extras(Object outsideC, Object kmPerPct) {
        return row(Arrays.asList("soc", "elapsed", "outside_c", "km_per_pct"), 80.0, 1L, outsideC, kmPerPct);
    }

    private static void check(C5BatterySource source, Cursor row, int outsideC, double km) {
        source.readExtras(row);
        assertEquals(outsideC, source.outsideC);
        assertEquals(km, source.kmPerPercent, 1e-9);
    }

    @Test public void bothValues() {
        check(new C5BatterySource(), extras(31.5, 4.26), 32, 4.26);
        check(new C5BatterySource(), extras(0.0, 4.26), 0, 4.26);
        check(new C5BatterySource(), extras(-40.0, 0.5), -40, 0.5);
        check(new C5BatterySource(), extras(70.0, 20.0), 70, 20);
    }

    @Test public void emptyCellIsUnknownAndClearsTheOldValue() {
        C5BatterySource source = new C5BatterySource();
        check(source, extras(31.0, 4.2), 31, 4.2);
        check(source, extras(null, 4.2), UNKNOWN_C, 4.2);
        check(source, extras(31.0, null), 31, Double.NaN);
        check(source, extras(null, null), UNKNOWN_C, Double.NaN);
    }

    @Test public void olderC5AppWithoutTheColumns() {
        check(new C5BatterySource(), row(Arrays.asList("soc", "elapsed"), 80.0, 1L), UNKNOWN_C, Double.NaN);
    }

    @Test public void outOfRangeIsUnknown() {
        check(new C5BatterySource(), extras(-40.5, 0.4), UNKNOWN_C, Double.NaN);
        check(new C5BatterySource(), extras(70.5, 20.1), UNKNOWN_C, Double.NaN);
        check(new C5BatterySource(), extras(Double.NaN, Double.NaN), UNKNOWN_C, Double.NaN);
    }
}
