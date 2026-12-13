package app.morphe.extension.mapsautomotive.patches;

import android.content.Context;
import android.content.Intent;
import android.os.SystemClock;
import android.util.Log;

import java.util.Arrays;

/**
 * C5 (not in upstream; added 2026-12-13). Maps' cluster navigation state (the "navstate2" bytes it builds for the
 * car's CarNavigationStatusManager: steps, distances, maneuvers, lanes) goes to C5 App, which shows the next step
 * and the lanes on the instrument cluster. Sent to app.ojapp only; nothing is sent when C5 App is not installed.
 */
@SuppressWarnings("unused")
public final class C5GuideNav {
    private static final String TAG = "MorpheC5Nav";
    private static final int MAX_BYTES = 32 * 1024; // C5 App's own limit
    private static final long MIN_GAP_MS = 500;
    private static byte[] last;
    private static long lastAt;
    private static int said;
    private static java.lang.reflect.Method getContext;

    private C5GuideNav() {
    }

    /** Injection point: Maps' permission check and its check before it builds the state. True on the C5, Maps' answer elsewhere. */
    public static boolean gate(boolean original) {
        try {
            if (said < 4) {
                said++;
                Log.i(TAG, "cluster navigation state check: " + original);
            }
            return original || BydBatteryPatch.isC5();
        } catch (Throwable t) {
            return original;
        }
    }

    /** Injection point: Maps' Car.getCarManager(name) for the navigation status manager. Null on the C5 (no permission there), the car's own elsewhere. */
    public static Object carManager(Object car, String name) throws Exception {
        if (BydBatteryPatch.isC5()) return null;
        return car.getClass().getMethod("getCarManager", String.class).invoke(car, name);
    }

    /** Injection point: the serialized state, on Maps' own background task. Never throws. */
    public static void onNavState(byte[] b) {
        try {
            if (b == null || b.length > MAX_BYTES || !BydBatteryPatch.isC5()) return;
            long now = SystemClock.elapsedRealtime();
            synchronized (C5GuideNav.class) {
                if (Arrays.equals(b, last) || now - lastAt < MIN_GAP_MS) return;
                last = b;
                lastAt = now;
            }
            if (getContext == null) getContext = Class.forName("app.morphe.extension.shared.Utils").getMethod("getContext");
            Context c = (Context) getContext.invoke(null);
            if (c == null) return;
            c.sendBroadcast(new Intent("app.ojapp.MAPS_GUIDE").setPackage("app.ojapp").putExtra("navstate", b));
        } catch (Throwable t) {
            Log.w(TAG, "navigation state not sent: " + t);
        }
    }
}
