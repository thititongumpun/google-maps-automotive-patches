package app.morphe.extension.mapsautomotive.patches;

import android.content.Context;
import android.database.Cursor;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.ArrayList;

/**
 * Omoda C5: charging stations from C5 App drawn over the map as brand-coloured badges (not in upstream; 2026-12-13).
 * <p>
 * C5 App answers content://app.ojapp.battery/ev with its own station list (lat, lon, label, color, dc), empty while its
 * charging-station switch is off, so that switch is the show / hide control. The badges are plain views drawn directly
 * above the map view and placed with Maps' own camera projection; touches pass through to the map.
 * shortcut: the camera class and its projection methods are named as in Maps 26.10.120003.E (the only version this
 * bundle supports); on any other shape nothing is drawn. Move to fingerprints when a second Maps version is supported.
 * The list is nationwide (a few thousand rows, nearest to the car first); at most MAX_DRAWN badges are drawn at once and
 * a badge that would cover a nearer one is left out, so a zoomed-out map stays readable.
 */
@SuppressWarnings("unused")
public final class C5EvPins {
    private static final String TAG = "MorpheC5Ev";
    private static final Uri EV = Uri.parse("content://" + C5BatterySource.AUTHORITY + "/ev");
    private static final long REFRESH_MS = 30000;
    private static final int MAX_PINS = 5000, MAX_DRAWN = 60;
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /** Called at the end of the map camera's constructor. */
    public static void camera(final Object cam) {
        try {
            MAIN.post(new Runnable() { public void run() { attach(cam, 0); } });
        } catch (Throwable t) {
            Log.w(TAG, "camera: " + t);
        }
    }

    static void attach(final Object cam, final int tries) {
        try {
            View map = null;
            for (Field f : cam.getClass().getDeclaredFields()) {
                if (!View.class.isAssignableFrom(f.getType())) continue;
                f.setAccessible(true);
                map = (View) f.get(cam);
            }
            if (map == null || !C5BatterySource.wanted(map.getContext())) return;
            if (!map.isAttachedToWindow() || !(map.getParent() instanceof ViewGroup)) {
                if (tries < 20) MAIN.postDelayed(new Runnable() { public void run() { attach(cam, tries + 1); } }, 1000);
                return;
            }
            ViewGroup parent = (ViewGroup) map.getParent();
            View old = parent.findViewWithTag(TAG);
            if (old != null) parent.removeView(old);
            Pins v = new Pins(map.getContext(), cam);
            v.setTag(TAG);
            // Directly above the map, so Maps' own cards and sheets stay on top of the badges.
            parent.addView(v, parent.indexOfChild(map) + 1, map.getLayoutParams());
            Log.i(TAG, "attached");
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
        private int draws;
        private boolean broken;

        Pins(Context c, Object cam) {
            super(c);
            this.cam = cam;
            dp = c.getResources().getDisplayMetrics().density;
            edge.setStyle(Paint.Style.STROKE);
            edge.setStrokeWidth(2 * dp);
            ink.setTextSize(17 * dp);
            ink.setTypeface(Typeface.DEFAULT_BOLD);
            ink.setTextAlign(Paint.Align.CENTER);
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
            // Same list as before (the order may differ after the car moved): keep it, with its cached map points.
            if (out.size() == old.length && (old.length == 0 || same(out.get(0), old[0]) || sum(out) == sumOld)) return;
            sumOld = sum(out);
            Log.i(TAG, "stations " + out.size());
            pins = out.toArray(new Pin[0]);
        }

        private double sumOld;

        private static boolean same(Pin a, Pin b) { return a.lat == b.lat && a.lon == b.lon && a.text.equals(b.text); }

        private static double sum(ArrayList<Pin> l) { double t = 0; for (Pin p : l) t += p.lat * 3 + p.lon + p.text.length(); return t; }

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
            if (broken || now.length == 0) return;
            try {
                if (toScreen == null) {
                    projection = cam.getClass().getMethod("d");
                    Class<?> pt = Class.forName("uhn", true, cam.getClass().getClassLoader());
                    toPoint = pt.getMethod("C", double.class, double.class);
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
                    px[n] = sx; py[n++] = sy;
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
