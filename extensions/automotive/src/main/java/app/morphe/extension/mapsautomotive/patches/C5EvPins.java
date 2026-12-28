package app.morphe.extension.mapsautomotive.patches;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Omoda C5: charging stations from C5 App drawn over the map as brand-coloured badges (not in upstream; 2026-12-13).
 * <p>
 * C5 App answers content://app.ojapp.battery/ev with its own station list (lat, lon, label, color, dc), empty while its
 * charging-station switch is off, so that switch is the show / hide control. The badges are plain views drawn directly
 * above the map view and placed with Maps' own camera projection. A tap on one asks Maps for the route there; every other
 * touch goes on to the map.
 * shortcut: the camera class and its projection methods are named as in Maps 26.11.300005.E (the only version this
 * bundle supports; EvPinsPatch checks each name); on any other shape nothing is drawn. Move to fingerprints when a second Maps version is supported.
 * The list is TomTom's stations around the car (C5 App, nearest first); at most MAX_DRAWN badges are drawn at once and
 * a badge that would cover a nearer one is left out, so a zoomed-out map stays readable.
 */
@SuppressWarnings("unused")
public final class C5EvPins {
    private static final String TAG = "MorpheC5Ev";
    private static final Uri EV = Uri.parse("content://" + C5BatterySource.AUTHORITY + "/ev");
    private static final String MAPS_ACTIVITY = "com.google.android.maps.MapsActivity";
    private static final long REFRESH_MS = 30000;
    private static final int MAX_PINS = 5000, MAX_DRAWN = 60;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Called from the shared renderer's camera constructor; the camera holds its map view. */
    public static void camera(Object cam) {
        camera(cam, null);
    }

    /** Called from the legacy renderer's camera constructor (a vehicle icon is chosen): it knows only its map's context. */
    public static void camera(final Object cam, final Context legacy) {
        try {
            MAIN.post(new Runnable() { public void run() { attach(cam, legacy, 0); } });
        } catch (Throwable t) {
            Log.w(TAG, "camera: " + t);
        }
    }

    private static View heldBy(Object cam) throws IllegalAccessException {
        for (Field f : cam.getClass().getDeclaredFields()) {
            if (!View.class.isAssignableFrom(f.getType())) continue;
            f.setAccessible(true);
            return (View) f.get(cam);
        }
        return null;
    }

    /** The legacy renderer's map view (either kind implements vrh) under this view, or null. */
    private static View legacyMap(View v, Class<?> kind) {
        if (kind.isInstance(v)) return v;
        if (!(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View found = legacyMap(g.getChildAt(i), kind);
            if (found != null) return found;
        }
        return null;
    }

    static void attach(final Object cam, final Context legacy, final int tries) {
        try {
            View map;
            if (legacy == null) {
                map = heldBy(cam);
                if (map == null) return;
            } else {
                Activity activity = UiDensityPatch.findActivity(legacy); // the centre and the cluster map each have their own
                if (activity == null) { Log.w(TAG, "no activity for the map: " + legacy); return; }
                map = legacyMap(activity.getWindow().getDecorView(), Class.forName("vrh", true, cam.getClass().getClassLoader()));
            }
            if (map != null && !C5BatterySource.wanted(map.getContext())) return;
            if (map == null || !map.isAttachedToWindow() || !(map.getParent() instanceof ViewGroup)) {
                if (tries < 20) MAIN.postDelayed(new Runnable() { public void run() { attach(cam, legacy, tries + 1); } }, 1000);
                return;
            }
            ViewGroup parent = (ViewGroup) map.getParent();
            View old = parent.findViewWithTag(TAG);
            if (old != null) parent.removeView(old);
            Pins v = new Pins(map.getContext(), cam, map);
            v.setTag(TAG);
            // Directly above the map, so Maps' own cards and sheets stay on top of the badges.
            parent.addView(v, parent.indexOfChild(map) + 1, map.getLayoutParams());
            Log.i(TAG, legacy == null ? "attached" : "attached, legacy renderer");
        } catch (Throwable t) {
            Log.w(TAG, "attach: " + t);
        }
    }

    static final class Pin {
        double lat, lon;
        String text;
        int color;
        boolean dc;
        Object point;
        float w;
        /** Where it was last drawn: the badge and its dot. */
        float left, top, right, bottom;

        /** The badge at this point among the first [count] drawn, or null. */
        static Pin hit(Pin[] shown, int count, float x, float y) {
            for (int i = 0; i < count; i++) {
                Pin p = shown[i];
                if (x >= p.left && x <= p.right && y >= p.top && y <= p.bottom) return p;
            }
            return null;
        }

        /** Not google.navigation:q= (or ll=): Maps turned that point into the middle of its subdistrict, 850 m away by road. */
        static String link(Pin p) {
            return String.format(Locale.ROOT, "https://www.google.com/maps/dir/?api=1&destination=%.6f,%.6f&travelmode=driving&dir_action=navigate", p.lat, p.lon);
        }

        static double sum(ArrayList<Pin> l) { double t = 0; for (Pin p : l) t += p.lat * 3 + p.lon + p.text.hashCode(); return t; }
    }

    static final class Pins extends View implements Runnable {
        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG), edge = new Paint(Paint.ANTI_ALIAS_FLAG), ink = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final RectF box = new RectF();
        private final float dp;
        private final Object cam;
        private Method camera, projection, toPoint, toScreen;
        private Field x, y;
        private volatile Pin[] pins = new Pin[0];
        private volatile boolean live;
        private Object lastCamera;
        private Pin[] drawn;
        private final float[] px = new float[MAX_DRAWN], py = new float[MAX_DRAWN];
        private final Pin[] shown = new Pin[MAX_DRAWN];
        private int shownCount;
        private final View map;
        private final int slop;
        private Pin pressed;
        private float downX, downY;
        private int draws;
        private boolean broken;

        Pins(Context c, Object cam, View map) {
            super(c);
            this.map = map;
            slop = ViewConfiguration.get(c).getScaledTouchSlop();
            this.cam = cam;
            dp = c.getResources().getDisplayMetrics().density;
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(2 * dp);
            ink.setTextSize(17 * dp);
            ink.setTypeface(Typeface.DEFAULT_BOLD);
            ink.setTextAlign(Paint.Align.CENTER);
        }

        /** A touch that begins on a badge comes here, and all of it goes on to the map, except the end of a tap. */
        @Override public boolean onTouchEvent(MotionEvent e) {
            int action = e.getActionMasked();
            if (action == MotionEvent.ACTION_DOWN) {
                pressed = broken || pins.length == 0 ? null : Pin.hit(shown, shownCount, e.getX(), e.getY());
                if (pressed == null) return false;
                downX = e.getX();
                downY = e.getY();
            } else if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_CANCEL
                    || Math.hypot(e.getX() - downX, e.getY() - downY) > slop
                    || e.getEventTime() - e.getDownTime() >= ViewConfiguration.getLongPressTimeout()) {
                pressed = null;
            }
            if (action != MotionEvent.ACTION_UP || pressed == null) {
                map.dispatchTouchEvent(e);
                return true;
            }
            Pin tapped = pressed;
            pressed = null;
            MotionEvent cancel = MotionEvent.obtain(e);
            cancel.setAction(MotionEvent.ACTION_CANCEL); // or Maps would also open what lies under the badge
            map.dispatchTouchEvent(cancel);
            cancel.recycle();
            navigate(tapped);
            return true;
        }

        private void navigate(Pin p) {
            try {
                Context context = getContext();
                Activity activity = UiDensityPatch.findActivity(context);
                Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(Pin.link(p))).setClassName(context.getPackageName(), MAPS_ACTIVITY);
                if (activity == null) intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                (activity != null ? activity : context).startActivity(intent);
                Log.i(TAG, "badge tapped, route requested");
            } catch (Throwable t) {
                Log.w(TAG, "badge tapped, Maps not reached: " + t);
            }
        }

        @Override protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            live = true;
            final Context app = getContext().getApplicationContext();
            Thread t = new Thread(new Runnable() { public void run() {
                while (live) {
                    load(app);
                    try { Thread.sleep(REFRESH_MS); } catch (InterruptedException e) { return; }
                }
            } }, "c5-ev-pins");
            t.setDaemon(true);
            t.start();
            postOnAnimation(this);
        }

        @Override protected void onDetachedFromWindow() {
            live = false;
            removeCallbacks(this);
            super.onDetachedFromWindow();
        }

        private void load(Context app) {
            ArrayList<Pin> out = new ArrayList<>();
            try (Cursor c = app.getContentResolver().query(EV, null, null, null, null)) {
                while (c != null && c.moveToNext() && out.size() < MAX_PINS) {
                    Pin p = new Pin();
                    p.lat = c.getDouble(c.getColumnIndexOrThrow("lat"));
                    p.lon = c.getDouble(c.getColumnIndexOrThrow("lon"));
                    if (!(Math.abs(p.lat) <= 90 && Math.abs(p.lon) <= 180)) continue;
                    p.dc = c.getInt(c.getColumnIndexOrThrow("dc")) != 0;
                    p.text = c.getString(c.getColumnIndexOrThrow("label"));
                    p.color = 0xff000000 | c.getInt(c.getColumnIndexOrThrow("color"));
                    if (p.text == null || p.text.isEmpty() || p.text.length() > 16) continue;
                    out.add(p);
                }
            } catch (Throwable t) {
                Log.w(TAG, "load: " + t);
                return; // keep the last list: one failed read must not blank the map
            }
            Pin[] old = pins;
            // Same list as before (the order may differ after the car moved): keep it, with its cached map points. Only the
            // order-free sum decides: C5 App's TomTom list keeps its size (100) and often its nearest station when it moves.
            if (out.size() == old.length && Pin.sum(out) == sumOld) return;
            sumOld = Pin.sum(out);
            Log.i(TAG, "stations " + out.size());
            pins = out.toArray(new Pin[0]);
        }

        private double sumOld;

        /** Each frame: redraw only when the camera or the list changed. */
        @Override public void run() {
            if (!live) return;
            try {
                Pin[] now = pins;
                if (!broken && isShown() && now.length > 0) {
                    if (camera == null) camera = cam.getClass().getMethod("c");
                    Object c = camera.invoke(cam);
                    if (now != drawn || c == null || !c.equals(lastCamera)) {
                        lastCamera = c;
                        invalidate();
                    }
                } else if (drawn != null && drawn.length > 0 && now.length == 0) {
                    invalidate();
                }
            } catch (Throwable t) {
                stop("frame", t);
            }
            postOnAnimation(this);
        }

        private void stop(String where, Throwable t) {
            if (!broken) Log.w(TAG, where + ": " + t + " cause " + t.getCause());
            broken = true;
        }

        @Override protected void onDraw(Canvas canvas) {
            Pin[] now = pins;
            drawn = now;
            shownCount = 0;
            if (broken || now.length == 0) return;
            try {
                if (toScreen == null) {
                    projection = cam.getClass().getMethod("d");
                    Class<?> pt = Class.forName("uar", true, cam.getClass().getClassLoader());
                    toPoint = pt.getMethod("E", double.class, double.class);
                    toScreen = projection.getReturnType().getMethod("h", pt);
                    x = toScreen.getReturnType().getField("b");
                    y = toScreen.getReturnType().getField("c");
                }
                Object proj = projection.invoke(cam);
                float h = 26 * dp, pad = 9 * dp, lift = 10 * dp, w = getWidth(), ht = getHeight();
                int n = 0;
                long t0 = System.nanoTime();
                for (Pin p : now) {
                    if (n == MAX_DRAWN) break;
                    if (p.point == null) { p.point = toPoint.invoke(null, p.lat, p.lon); p.w = ink.measureText(p.text) + 2 * pad; }
                    Object s = toScreen.invoke(proj, p.point); // null behind the camera
                    if (s == null) continue;
                    float sx = x.getFloat(s), sy = y.getFloat(s);
                    if (!(sx > -p.w && sx < w + p.w && sy > 0 && sy < ht + h + lift)) continue;
                    boolean clash = false; // the list comes nearest first, so the nearer station keeps its place
                    for (int i = 0; i < n && !clash; i++) clash = Math.abs(px[i] - sx) < p.w * 0.8f && Math.abs(py[i] - sy) < h;
                    if (clash) continue;
                    p.left = sx - p.w / 2; p.top = sy - lift - h; p.right = sx + p.w / 2; p.bottom = sy + 5 * dp;
                    shown[n] = p;
                    px[n] = sx; py[n++] = sy;
                    shownCount = n;
                    box.set(sx - p.w / 2, sy - lift - h, sx + p.w / 2, sy - lift);
                    // DC filled in the brand colour, AC white with the brand colour as edge and text.
                    fill.setColor(p.dc ? p.color : 0xffffffff);
                    edge.setColor(p.dc ? 0xffffffff : p.color);
                    ink.setColor(p.dc ? 0xffffffff : p.color);
                    canvas.drawRoundRect(box, h / 2, h / 2, fill);
                    canvas.drawRoundRect(box, h / 2, h / 2, edge);
                    canvas.drawText(p.text, sx, box.centerY() - (ink.ascent() + ink.descent()) / 2, ink);
                    fill.setColor(p.color);
                    edge.setColor(0xffffffff);
                    canvas.drawCircle(sx, sy, 5 * dp, fill);
                    canvas.drawCircle(sx, sy, 5 * dp, edge);
                }
                if (++draws == 30) Log.i(TAG, "draw " + now.length + " stations, " + n + " badges, " + (System.nanoTime() - t0) / 1000 + " us");
            } catch (Throwable t) {
                stop("draw", t);
            }
        }
    }
}
