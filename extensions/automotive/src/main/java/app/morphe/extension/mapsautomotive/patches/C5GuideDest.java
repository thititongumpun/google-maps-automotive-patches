// C5 (not in upstream; added 2026-12-13): a copy of C5 App's tools/morphe-ojapp-patches/GuideDest.java for Maps Automotive, hooked by GuideDestPatch.kt.
// Plan 116 C2 (MAPS_GUIDE=1): hand C5 App the destination Maps really navigates to, and Maps' own route line.
// Called by the listener hook (guide.py state) with Maps' aggregated navigation state, on Maps' state thread: that call only
// drops the object in a slot; a single daemon thread walks it. Found by shape, never by obfuscated names (they change per version):
//   the List whose every element holds an object with two Thailand-range doubles (lat 5-21, lon 97-106) and a String:
//   the waypoints, last element = the destination (the place's own point, not the snapped road end);
//   under the same route object, an int[] (>= 100, pairs of 2^30 Mercator) whose first point is in Thailand and whose last
//   point is <= 500 m from the destination: Maps' route line, thinned to <= 200 points.
// Broadcast app.ojapp.MAPS_GUIDE (package app.ojapp) with dest_lat / dest_lon / dest_name / line (int[] pairs) / walk_ms / walk_nodes,
// once per new destination or new line. The reflective path of the last find is followed first, so an unchanged state costs a few
// field reads and no walk. Hard caps on nodes, depth and time; every error is swallowed; nothing found = nothing sent.
// shortcut: reads Maps' objects while Maps may mutate them (catch-all, a torn read fails the shape checks); dest_name is the first
// String field of the waypoint (shape cannot tell name from address), C5 App only logs that it is there.
package app.morphe.extension.mapsautomotive.patches;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicReference;

public final class C5GuideDest {
    static final int MAX_NODES = 8000, MAX_DEPTH = 12, MAX_LIST = 64, MAX_PTS = 200, LINE_DEPTH = 4;
    static final long MAX_NS = 300_000_000L, NEW_SESSION_MS = 15_000L, MISS_GAP_MS = 8_000L;
    static final double LINE_END_M = 500;

    private static final AtomicReference<Object> slot = new AtomicReference<>();
    private static volatile long lastAt;
    private static volatile boolean reset;
    private static final ExecutorService exec = Executors.newSingleThreadExecutor(new ThreadFactory() {
        public Thread newThread(Runnable r) { Thread t = new Thread(r, "guide-dest"); t.setDaemon(true); return t; }
    });
    // executor thread only
    static Object[] wpPath, linePath;
    private static Object lastLine;
    private static String lastKey;
    private static final Map<Class<?>, Field[]> fields = new HashMap<>();
    private static java.lang.reflect.Method getContext;
    static Class<?> msg; static boolean msgTried; // protobuf messages are leaves (the spike walked them as such: the waypoints are not protos)
    static long nextWalk; static int walks, lineNodes;

    /** Maps' state thread: hand over and return. */
    public static void onState(Object s) {
        try {
            if (s == null) return;
            long now = System.currentTimeMillis();
            if (now - lastAt > NEW_SESSION_MS) reset = true; // a new navigation session: C5 App dropped the old one, send it again
            lastAt = now;
            if (slot.getAndSet(s) == null) exec.execute(RUN); // else the queued run takes this newer state
        } catch (Throwable t) { }
    }

    private static final Runnable RUN = new Runnable() { public void run() { step(); } };

    static void step() {
        try {
            if (reset) { reset = false; wpPath = null; linePath = null; lastLine = null; lastKey = null; nextWalk = 0; }
            Object s = slot.getAndSet(null);
            if (s == null) return;
            Result r = check(s);
            if (r != null) send(r);
        } catch (Throwable t) { }
    }

    /** One result to send, or null (nothing new, or nothing found). */
    static Result check(Object root) throws Exception {
        if (wpPath != null) { // cheap: the same destination (and the same line array, when one was found) as last time = no walk
            Object wl = follow(root, wpPath), ln = linePath == null ? null : follow(root, linePath);
            if (ln == lastLine && wl instanceof List) {
                Object[] d = dest((List<?>) wl);
                if (d != null && key(d).equals(lastKey)) return null;
            }
        }
        long now = System.currentTimeMillis();
        if (wpPath == null && now < nextWalk) return null; // after a miss, at most one walk per 8 s (Maps updates about once a second)
        Result r = find(root);
        if (r == null) { wpPath = null; linePath = null; nextWalk = now + MISS_GAP_MS; return null; }
        String k = key(new Object[] { r.lat, r.lon });
        boolean same = k.equals(lastKey) && r.lineRef == lastLine;
        wpPath = r.wpPath; linePath = r.linePath; lastLine = r.lineRef; lastKey = k;
        return same ? null : r;
    }

    static String key(Object[] d) { return Math.round((Double) d[0] * 1e5) + "," + Math.round((Double) d[1] * 1e5); }

    static final class Result {
        double lat, lon; String name; int[] line; Object lineRef; Object[] wpPath, linePath; long ms; int nodes;
    }

    private static final class Node {
        final Object o; final Node parent; final Object step; final int depth;
        Node(Object o, Node parent, Object step, int depth) { this.o = o; this.parent = parent; this.step = step; this.depth = depth; }
    }

    /** Breadth-first from the root to the first waypoint list; then Maps' line under the same route object. */
    static Result find(Object root) {
        long t0 = System.nanoTime();
        walks++;
        if (!msgTried) { msgTried = true; try { msg = Class.forName("com.google.protobuf.MessageLite", false, root.getClass().getClassLoader()); } catch (Throwable t) { } }
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        ArrayDeque<Node> q = new ArrayDeque<>();
        q.add(new Node(root, null, null, 0));
        int n = 0;
        while (!q.isEmpty()) {
            if (++n > MAX_NODES || System.nanoTime() - t0 > MAX_NS) return null;
            Node e = q.poll();
            Object o = e.o;
            try {
                if (o == null || seen.put(o, Boolean.TRUE) != null || leaf(o.getClass()) || msg != null && msg.isInstance(o)) continue;
                if (o instanceof List) {
                    List<?> l = (List<?>) o;
                    Object[] d = dest(l);
                    if (d != null) {
                        Result r = new Result();
                        r.lat = (Double) d[0]; r.lon = (Double) d[1]; r.name = (String) d[2];
                        r.wpPath = path(e);
                        Node line = e.parent == null ? null : line(e.parent, r.lat, r.lon, t0);
                        if (line != null) { r.lineRef = line.o; r.linePath = path(line); r.line = thin((int[]) line.o); }
                        r.ms = (System.nanoTime() - t0) / 1_000_000; r.nodes = n + lineNodes;
                        return r;
                    }
                    if (e.depth < MAX_DEPTH) for (int i = 0, m = Math.min(l.size(), MAX_LIST); i < m; i++) q.add(new Node(l.get(i), e, i, e.depth + 1));
                    continue;
                }
                if (o instanceof Object[]) {
                    Object[] a = (Object[]) o;
                    if (e.depth < MAX_DEPTH) for (int i = 0, m = Math.min(a.length, MAX_LIST); i < m; i++) q.add(new Node(a[i], e, i, e.depth + 1));
                    continue;
                }
                if (o.getClass().isArray() || skip(o.getClass()) || e.depth >= MAX_DEPTH) continue;
                for (Field f : fields(o.getClass())) {
                    if (f.getType().isPrimitive()) continue;
                    Object v = f.get(o);
                    if (v != null) q.add(new Node(v, e, f, e.depth + 1));
                }
            } catch (Throwable t) { }
        }
        return null;
    }

    /** Maps' line under the route object [r]: an int[] of Mercator pairs starting in Thailand and ending <= 500 m from the destination. */
    static Node line(Node r, double lat, double lon, long t0) {
        IdentityHashMap<Object, Boolean> seen = new IdentityHashMap<>();
        ArrayDeque<Node> q = new ArrayDeque<>();
        q.add(new Node(r.o, r.parent, r.step, 0));
        int n = 0;
        lineNodes = 0;
        while (!q.isEmpty()) {
            if ((lineNodes = ++n) > MAX_NODES || System.nanoTime() - t0 > MAX_NS) break;
            Node e = q.poll();
            Object o = e.o;
            try {
                if (o == null || seen.put(o, Boolean.TRUE) != null) continue;
                if (o instanceof int[]) {
                    int[] a = (int[]) o;
                    if (a.length >= 100 && a.length % 2 == 0 && thai(lat(a[1]), lon(a[0]))
                        && metres(lat(a[a.length - 1]), lon(a[a.length - 2]), lat, lon) <= LINE_END_M) return e; // its parents lead back to the root

                    continue;
                }
                if (e.depth >= LINE_DEPTH || leaf(o.getClass()) || msg != null && msg.isInstance(o)) continue;
                if (o instanceof List) { List<?> l = (List<?>) o; for (int i = 0, m = Math.min(l.size(), MAX_LIST); i < m; i++) q.add(new Node(l.get(i), e, i, e.depth + 1)); continue; }
                if (o instanceof Object[]) { Object[] a = (Object[]) o; for (int i = 0, m = Math.min(a.length, MAX_LIST); i < m; i++) q.add(new Node(a[i], e, i, e.depth + 1)); continue; }
                if (o.getClass().isArray() || skip(o.getClass())) continue;
                for (Field f : fields(o.getClass())) {
                    if (f.getType().isPrimitive()) continue;
                    Object v = f.get(o);
                    if (v != null) q.add(new Node(v, e, f, e.depth + 1));
                }
            } catch (Throwable t) { }
        }
        return null;
    }

    /** {lat, lon, name} of the last waypoint when every element is a waypoint (point object + String), else null. */
    static Object[] dest(List<?> l) throws IllegalAccessException {
        int n = l.size();
        if (n < 2 || n > 20) return null;
        Object[] last = null;
        for (int i = 0; i < n; i++) {
            Object e = l.get(i);
            if (e == null || leaf(e.getClass()) || e.getClass().isArray() || e instanceof List || skip(e.getClass())) return null;
            Object[] w = waypoint(e);
            if (w == null) return null;
            last = w;
        }
        return last;
    }

    static Object[] waypoint(Object e) throws IllegalAccessException {
        double[] pt = null; String name = null;
        for (Field f : fields(e.getClass())) {
            if (f.getType() == String.class) { String s = (String) f.get(e); if (name == null && s != null && !s.isEmpty() && s.length() <= 120) name = s; continue; }
            if (pt != null || f.getType().isPrimitive() || f.getType().isArray()) continue;
            Object v = f.get(e);
            if (v != null && !leaf(v.getClass()) && !skip(v.getClass()) && !(v instanceof List)) pt = point(v);
        }
        return pt == null || name == null ? null : new Object[] { pt[0], pt[1], name };
    }

    /** Two double fields of one object that are a Thai coordinate, either order. */
    static double[] point(Object v) throws IllegalAccessException {
        double la = Double.NaN, lo = Double.NaN;
        for (Field f : fields(v.getClass())) {
            if (f.getType() != double.class) continue;
            double d = f.getDouble(v);
            if (d >= 5 && d <= 21 && Double.isNaN(la)) la = d;
            else if (d >= 97 && d <= 106 && Double.isNaN(lo)) lo = d;
        }
        return Double.isNaN(la) || Double.isNaN(lo) ? null : new double[] { la, lo };
    }

    /** Re-reads the object at [path] from [root]; null when the shape changed. */
    static Object follow(Object root, Object[] path) {
        Object o = root;
        try {
            for (Object st : path) {
                if (o == null) return null;
                if (st instanceof Field) { Field f = (Field) st; if (!f.getDeclaringClass().isInstance(o)) return null; o = f.get(o); }
                else { int i = (Integer) st; if (o instanceof List) { List<?> l = (List<?>) o; o = i < l.size() ? l.get(i) : null; } else if (o instanceof Object[]) { Object[] a = (Object[]) o; o = i < a.length ? a[i] : null; } else return null; }
            }
            return o;
        } catch (Throwable t) { return null; }
    }

    static Object[] path(Node e) {
        ArrayList<Object> p = new ArrayList<>();
        for (Node k = e; k != null && k.parent != null; k = k.parent) p.add(0, k.step);
        return p.toArray();
    }

    /** Every [MAX_PTS]-th pair or so, first and last kept. */
    static int[] thin(int[] a) {
        int pairs = a.length / 2, stride = (pairs + MAX_PTS - 2) / (MAX_PTS - 1);
        if (stride <= 1) return a.clone();
        ArrayList<Integer> keep = new ArrayList<>();
        for (int i = 0; i < pairs - 1; i += stride) keep.add(i);
        keep.add(pairs - 1);
        int[] out = new int[keep.size() * 2];
        for (int k = 0; k < keep.size(); k++) { out[2 * k] = a[2 * keep.get(k)]; out[2 * k + 1] = a[2 * keep.get(k) + 1]; }
        return out;
    }

    static double lon(int a) { return (a / 1073741824.0 + 0.5) * 360 - 180; }
    static double lat(int b) { return Math.toDegrees(2 * Math.atan(Math.exp(b / 1073741824.0 * 2 * Math.PI)) - Math.PI / 2); }
    static boolean thai(double la, double lo) { return la >= 5 && la <= 21 && lo >= 97 && lo <= 106; }
    static double metres(double la1, double lo1, double la2, double lo2) {
        return Math.hypot((la2 - la1) * 110_540, (lo2 - lo1) * 111_320 * Math.cos(Math.toRadians((la1 + la2) / 2)));
    }

    static boolean leaf(Class<?> c) {
        return c == String.class || c.isPrimitive() || Number.class.isAssignableFrom(c) || c == Boolean.class || c == Character.class || c.isEnum() || c == Class.class;
    }

    static boolean skip(Class<?> c) {
        String n = c.getName();
        return n.startsWith("java.") || n.startsWith("javax.") || n.startsWith("android.") || n.startsWith("androidx.") || n.startsWith("dalvik.")
            || n.startsWith("libcore.") || n.startsWith("sun.") || n.startsWith("kotlin.") || n.startsWith("com.google.protobuf.");
    }

    /** Instance fields of [c] and its non-library superclasses, accessible, cached per class. */
    static Field[] fields(Class<?> c) {
        Field[] r = fields.get(c);
        if (r != null) return r;
        ArrayList<Field> out = new ArrayList<>();
        for (Class<?> k = c; k != null && !skip(k); k = k.getSuperclass())
            for (Field f : k.getDeclaredFields()) {
                if (Modifier.isStatic(f.getModifiers())) continue;
                try { f.setAccessible(true); out.add(f); } catch (Throwable t) { }
            }
        r = out.toArray(new Field[0]);
        fields.put(c, r);
        return r;
    }

    static void send(Result r) throws Exception {
        if (getContext == null) getContext = Class.forName("app.morphe.extension.shared.Utils").getMethod("getContext");
        android.content.Context c = (android.content.Context) getContext.invoke(null);
        if (c == null) return;
        android.content.Intent i = new android.content.Intent("app.ojapp.MAPS_GUIDE").setPackage("app.ojapp");
        i.putExtra("dest_lat", r.lat).putExtra("dest_lon", r.lon).putExtra("dest_name", r.name).putExtra("walk_ms", r.ms).putExtra("walk_nodes", r.nodes);
        if (r.line != null) i.putExtra("line", r.line);
        c.sendBroadcast(i);
    }
}
