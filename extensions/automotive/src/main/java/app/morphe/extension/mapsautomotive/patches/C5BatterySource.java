package app.morphe.extension.mapsautomotive.patches;

import android.content.Context;
import android.content.pm.ProviderInfo;
import android.database.Cursor;
import android.net.Uri;
import android.os.SystemClock;

import java.util.List;

/**
 * Omoda C5 EV battery for {@link BydBatteryPatch}'s C5 branch (not in upstream; added 2026-12-13).
 * <p>
 * The reading comes from C5 App (package app.ojapp), which reads the car on the head unit and answers
 * content://app.ojapp.battery/soc with one row: soc (percent) and elapsed (elapsedRealtime of its car read), and from
 * December 2026 outside_c (°C) and km_per_pct (km per 1% over its trips), both empty when unknown.
 * shortcut: that read is the car service's last value, so the age check catches a dead or hung C5 App, not a car
 * that stopped reporting; upgrade when the car's own event time is known.
 */
final class C5BatterySource implements BydBatterySource {
    // shortcut: provisional C5 EV values (61.05 kWh as C5 App's TripStore; mass, powers and road load from the spec
    // sheet and plain physics, not measured); calibrate against real trips before trusting the arrival percentage.
    static final int CAPACITY_WH = 61050, MASS_KG = 1785, PEAK_MOTOR_POWER_W = 150000, MAX_CHARGING_RATE_W = 110000;
    static final float ROLLING_N = 180f, LINEAR_N = 0f, DRAG_N = 0.47f;
    // 110 kW with the generic shape gives the maker's 28 min for 30-80%; not measured on this car.
    static final BydDcCurve.Plan DC_PLAN = new BydDcCurve.Plan(MAX_CHARGING_RATE_W, BydDcCurve.Plan.SET, null);
    /** Also in the manifest's queries element (BydBatteryPatch.kt), or Android 11 hides the provider. */
    static final String AUTHORITY = "app.ojapp.battery";
    private static final String OWNER = "app.ojapp";
    private static final String SOC = "content://" + AUTHORITY + "/soc", SPEED = "content://" + AUTHORITY + "/speed";
    /** A reading older than this is no reading (the model's own stale limit). */
    private static final long FRESH_MS = 30000;

    private Context context;
    /** From the last reading, for the dialog and the report only: whole °C, or UNAVAILABLE. */
    int outsideC = BydOutsideTemperature.UNAVAILABLE;
    /** Km driven per 1% of the battery, from C5 App's trips; NaN while it has too few. */
    double kmPerPercent = Double.NaN;

    /** Whether the C5 branch starts in this process: C5 App is installed and it, not another app, owns the authority. */
    static boolean wanted(Context context) {
        return answers(context, AUTHORITY);
    }

    /** Whether C5 App, not another app, owns [authority]; false with a C5 App from before it. */
    static boolean answers(Context context, String authority) {
        try {
            ProviderInfo provider = context.getPackageManager().resolveContentProvider(authority, 0);
            return provider != null && OWNER.equals(provider.packageName);
        } catch (RuntimeException error) {
            return false;
        }
    }

    @Override
    public String init(Context context) {
        this.context = context;
        return "C5 App provider " + AUTHORITY;
    }

    @Override
    public boolean ready() {
        return context != null;
    }

    static List<byte[]> dcCurves() {
        return BydDcCurve.curves(BydDcCurve.GENERIC, DC_PLAN, CAPACITY_WH, true);
    }

    /** The dashboard speed (km/h) C5 App holds during a trip; NaN without one, or from an older C5 App. */
    static double speedKmh(Context context) {
        try (Cursor cursor = context.getContentResolver().query(Uri.parse(SPEED), null, null, null, null)) {
            int column = cursor == null || !cursor.moveToFirst() ? -1 : cursor.getColumnIndex("kmh");
            return column < 0 || cursor.isNull(column) ? Double.NaN : plausibleKmh(cursor.getDouble(column));
        }
    }

    static double plausibleKmh(double kmh) {
        return kmh >= 0 && kmh <= 400 ? kmh : Double.NaN;
    }

    /** The reading, or null when C5 App has none, it is outside 0–100 or it is old: never a guessed percent. */
    @Override
    public BydEnergyReader.Sample read() {
        double soc;
        long elapsed;
        try (Cursor cursor = context.getContentResolver().query(Uri.parse(SOC), null, null, null, null)) {
            if (cursor == null || !cursor.moveToFirst()) return null;
            soc = cursor.getDouble(cursor.getColumnIndexOrThrow("soc"));
            elapsed = cursor.getLong(cursor.getColumnIndexOrThrow("elapsed"));
            readExtras(cursor);
        }
        long age = SystemClock.elapsedRealtime() - elapsed;
        if (!(soc >= 0 && soc <= 100) || age < 0 || age > FRESH_MS) return null;
        BydEnergyReader.Sample sample = new BydEnergyReader.Sample();
        sample.elapsed = elapsed;
        sample.wall = System.currentTimeMillis() - age;
        sample.soc = soc;
        sample.energy = CAPACITY_WH * soc / 100000.0;
        sample.raw = -1;
        sample.telemetryStatus = "source=c5_app";
        return sample;
    }

    /** The columns C5 App added later: one that is missing, empty (reads as 0) or out of range is unknown. */
    void readExtras(Cursor row) {
        double outside = optional(row, "outside_c"), km = optional(row, "km_per_pct");
        outsideC = outside >= -40 && outside <= 70 ? (int) Math.round(outside) : BydOutsideTemperature.UNAVAILABLE;
        kmPerPercent = km >= 0.5 && km <= 20 ? km : Double.NaN;
    }

    private static double optional(Cursor row, String column) {
        int index = row.getColumnIndex(column);
        return index >= 0 && !row.isNull(index) ? row.getDouble(index) : Double.NaN;
    }
}
