package app.morphe.extension.mapsautomotive.patches;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.ColorFilter;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;
import android.os.Looper;
import android.os.Process;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Display;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.SoundEffectConstants;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.IntPredicate;
import java.util.function.Supplier;

/**
 * Omoda C5: Spotify or YouTube Music on the map, with its buttons (not in upstream). One card just above Maps' logo and
 * the speed and battery pill, under Maps' cards ({@link MapLayer}), in Maps' day or night colors; the arrow folds it. The
 * song and the presses go through C5 App ({@link MusicClient}).
 * <p>
 * Only on MapsActivity on the main display while it is in front, and only with a C5 App that has the song. Maps' cards,
 * menus and buttons come first: where the full card would touch one it is the small card, and where that would too there
 * is none. One card per activity, gone with it.
 */
final class MusicCard implements Application.ActivityLifecycleCallbacks {
    private static final String TAG = "MorpheMusicCard";
    static final int HIDDEN = 0, COMPACT = 1, FULL = 2;
    /** Between two reads, and after a press C5 App took: the player needs a moment. */
    private static final long TICK_MS = 1000, AFTER_PRESS_MS = 300;
    private static final int WIDTH_DP = 380, EDGE_DP = 16, GAP_DP = 8;
    /** Folded by the driver, for this process. */
    private static boolean folded;

    private final Activity activity;
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Runnable tick = this::tick;
    private final HandlerThread thread = new HandlerThread("MorpheMusic", Process.THREAD_PRIORITY_BACKGROUND);
    private final MusicClient client;
    private final Card card;
    private final int speedSign, logo;
    private MusicClient.Song song;
    private int shown = HIDDEN;

    /** From BatteryIcon's injection point at the start of MapsActivity's onCreate. */
    static void install(Activity activity) {
        try {
            if (MapChip.isMaps(activity) && !SafeMode.automatic()) activity.registerActivityLifecycleCallbacks(new MusicCard(activity));
        } catch (Throwable error) {
            ReportLog.w(TAG, "music card not installed", error);
        }
    }

    private MusicCard(Activity activity) {
        this.activity = activity;
        thread.start();
        Handler reads = new Handler(thread.getLooper());
        client = new MusicClient(MusicClient.provider(activity.getApplicationContext()), reads::post, main::post,
                SystemClock::elapsedRealtime, this::show, accepted -> {
            if (!accepted) ReportLog.i(TAG, "press not taken: another session now, or no answer");
            soon(accepted ? AFTER_PRESS_MS : 0);
        });
        card = new Card(activity, action -> {
            MusicClient.Song meant = song;
            return () -> {
                if (meant != null) client.press(meant, action);
            };
        }, () -> {
            folded = !folded;
            show(song);
        });
        speedSign = MapLayer.id(activity, "speed_limit_view");
        logo = MapLayer.id(activity, "watermark_view");
    }

    @Override
    public void onActivityResumed(Activity activity) {
        // Asked at each resume: installing another C5 App takes Maps out of front.
        if (!C5BatterySource.answers(activity, MusicClient.AUTHORITY)) return;
        soon(0);
    }

    @Override
    public void onActivityPaused(Activity activity) {
        main.removeCallbacks(tick);
        client.stop();
    }

    @Override
    public void onActivityDestroyed(Activity activity) {
        main.removeCallbacks(tick);
        client.stop();
        thread.quit();
        if (card.getParent() instanceof ViewGroup) ((ViewGroup) card.getParent()).removeView(card);
        activity.unregisterActivityLifecycleCallbacks(this);
    }

    @Override public void onActivityCreated(Activity activity, Bundle state) { }
    @Override public void onActivityStarted(Activity activity) { }
    @Override public void onActivityStopped(Activity activity) { }
    @Override public void onActivitySaveInstanceState(Activity activity, Bundle state) { }

    private void soon(long delay) {
        main.removeCallbacks(tick);
        main.postDelayed(tick, delay);
    }

    private void tick() {
        soon(TICK_MS);
        if (onCentre()) client.start();
        else client.stop();
        client.tick();
    }

    /** Not on the driver's display and not in a small window: no card there, so nothing is read either. */
    private boolean onCentre() {
        return activity.getWindowManager().getDefaultDisplay().getDisplayId() == Display.DEFAULT_DISPLAY && !activity.isInPictureInPictureMode();
    }

    // Main thread: each answer, also when only the room changed.
    private void show(MusicClient.Song now) {
        song = now;
        int size = HIDDEN;
        try {
            if (now != null) size = place(now);
        } catch (Throwable error) {
            ReportLog.w(TAG, "music card not shown", error);
        }
        card.setVisibility(size == HIDDEN ? View.GONE : View.VISIBLE);
        if (size != shown) ReportLog.i(TAG, "music card " + (size == FULL ? "full" : size == COMPACT ? "small" : now == null ? "hidden: no song" : "hidden: no room"));
        shown = size;
    }

    /** The driver's choice where it [fits], else the small card, else none; Maps comes first. */
    static int size(MusicClient.Song song, boolean folded, IntPredicate fits) {
        if (song == null) return HIDDEN;
        return !folded && fits.test(FULL) ? FULL : fits.test(COMPACT) ? COMPACT : HIDDEN;
    }

    /** Whether the box lies inside the map (from 0 and [ceiling] on) and touches none of [boxes] (left, top, right, bottom). */
    static boolean fits(int left, int top, int right, int bottom, int ceiling, List<int[]> boxes) {
        if (left < 0 || top < ceiling) return false;
        for (int[] box : boxes) {
            if (left < box[2] && right > box[0] && top < box[3] && bottom > box[1]) return false;
        }
        return true;
    }

    private int place(MusicClient.Song now) {
        View content = activity.findViewById(android.R.id.content);
        if (!onCentre() || !(content instanceof FrameLayout)) return HIDDEN;
        int width = card.dp(WIDTH_DP), gap = card.dp(GAP_DP);
        if (MapLayer.place(activity, card, (FrameLayout) content, new FrameLayout.LayoutParams(width, ViewGroup.LayoutParams.WRAP_CONTENT),
                card.dp(3)) == null) return HIDDEN;
        ViewGroup parent = (ViewGroup) card.getParent();
        int[] where = new int[2];
        parent.getLocationInWindow(where);
        boolean onRight = MapChip.onRight();

        // Above Maps' logo and speed limit sign, and above the pill (below it when the pill is at the top).
        int ceiling = gap, floor = parent.getHeight() - card.dp(EDGE_DP);
        WindowInsets insets = card.getRootWindowInsets();
        if (insets != null) {
            int under = card.getRootView().getHeight() - where[1] - parent.getHeight();
            ceiling += Math.max(0, insets.getSystemWindowInsetTop() - where[1]);
            floor -= Math.max(0, insets.getSystemWindowInsetBottom() - under);
        }
        int maps = MapChip.boxTop(activity, parent, where, onRight);
        if (maps == MapChip.NO_ID) floor = Math.min(floor, parent.getHeight() - card.dp(MapChip.FIXED_BOTTOM_DP));
        else if (maps != MapChip.NOT_THERE) floor = Math.min(floor, maps - gap);
        int[] pill = MapChip.inWindow(card);
        if (pill != null && (pill[0] + pill[1]) / 2 - where[1] > parent.getHeight() / 2) floor = Math.min(floor, pill[0] - where[1] - gap);
        else if (pill != null) ceiling = Math.max(ceiling, pill[1] - where[1] + gap);

        int side = card.dp(EDGE_DP);
        List<int[]> boxes = new ArrayList<>();
        for (int i = 0; i < parent.getChildCount(); i++) {
            View child = parent.getChildAt(i);
            if (child instanceof TripProgressBar) side += child.getVisibility() == View.VISIBLE ? child.getWidth() : 0;
            else if (child != card && !(child instanceof MapChip.Chip)) boxes(child, parent, where, boxes);
        }
        int left = onRight ? parent.getWidth() - side - width : side, right = left + width;
        if (right > parent.getWidth()) return HIDDEN;

        Look look = new Look(now);
        boolean night = MapChip.night(activity), thai = UiDensityPatch.isThai(activity);
        int bottom = floor, highest = ceiling;
        int size = size(now, folded, wanted -> fits(left, bottom - card.bind(now, look, wanted == FULL, night, thai, width), right,
                bottom, highest, boxes));

        FrameLayout.LayoutParams params = (FrameLayout.LayoutParams) card.getLayoutParams();
        int gravity = Gravity.BOTTOM | (onRight ? Gravity.RIGHT : Gravity.LEFT), below = parent.getHeight() - floor;
        if (params.gravity != gravity || params.bottomMargin != below || params.leftMargin != side || params.rightMargin != side || params.width != width) {
            params.gravity = gravity;
            params.width = width;
            params.setMargins(side, 0, side, below);
            card.setLayoutParams(params);
        }
        return size;
    }

    // Maps' shown views under [view], in the parent's coordinates. A view as large as the map only holds others. The logo
    // and the speed limit sign already set the card's height.
    private void boxes(View view, View parent, int[] where, List<int[]> found) {
        if (view.getVisibility() != View.VISIBLE || view.getAlpha() == 0 || view.getWidth() == 0 || view.getHeight() == 0) return;
        if (view.getId() != View.NO_ID && (view.getId() == speedSign || view.getId() == logo)) return;
        if (view instanceof ViewGroup && view.getWidth() >= parent.getWidth() && view.getHeight() >= parent.getHeight()) {
            ViewGroup group = (ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) boxes(group.getChildAt(i), parent, where, found);
            return;
        }
        int[] at = new int[2];
        view.getLocationInWindow(at);
        int left = at[0] - where[0], top = at[1] - where[1];
        found.add(new int[]{left, top, left + view.getWidth(), top + view.getHeight()});
    }

    /** What the card says about a song. */
    static final class Look {
        final String title, artist, toggle;
        /** Both null without a duration or a position: no bar. */
        final String elapsed, duration;
        final float progress;
        final boolean canToggle, canPrevious, canNext;

        Look(MusicClient.Song song) {
            title = song.title.isEmpty() ? song.source : song.title;
            artist = song.artist;
            toggle = song.playing ? "pause" : "play";
            boolean timed = song.durationMs > 0 && song.positionMs >= 0;
            elapsed = timed ? time(song.positionMs) : null;
            duration = timed ? time(song.durationMs) : null;
            progress = timed ? Math.min(1, (float) song.positionMs / song.durationMs) : 0;
            canToggle = song.actions.contains(toggle);
            canPrevious = song.actions.contains("previous");
            canNext = song.actions.contains("next");
        }

        private static String time(long ms) {
            long s = ms / 1000;
            return s < 3600 ? String.format(Locale.ROOT, "%d:%02d", s / 60, s % 60)
                    : String.format(Locale.ROOT, "%d:%02d:%02d", s / 3600, s / 60 % 60, s % 60);
        }
    }

    /** The approved mock's colors. */
    private enum Palette {
        DAY(0xFF192529, 0xFF536366, 0xFF006B62, 0xFFFFFFFF, 0xFFDCE6E5, 0xFFFFFFFF, 0xFFE3EFED, 0x35637980),
        NIGHT(0xFFF4F7FA, 0xFFB4C1CE, 0xFF8BDAD0, 0xFF003731, 0xFF465057, 0xFF20262C, 0xFF374249, 0x50697980);
        final int ink, sub, fill, on, trail, base, tap, line;

        Palette(int ink, int sub, int fill, int on, int trail, int base, int tap, int line) {
            this.ink = ink;
            this.sub = sub;
            this.fill = fill;
            this.on = on;
            this.trail = trail;
            this.base = base;
            this.tap = tap;
            this.line = line;
        }
    }

    /** One finger on one button: it does what the button offered when the finger went down, or nothing. */
    static final class Hold {
        private Runnable held;

        /** Whether the button is held. A second finger, a slide off the button or a cancel ends the press. */
        boolean touch(int action, boolean inside, Supplier<Runnable> offered) {
            Runnable act = inside ? held : null;
            if (action == MotionEvent.ACTION_DOWN) held = inside ? offered.get() : null;
            else if (action != MotionEvent.ACTION_MOVE || !inside) held = null;
            if (action == MotionEvent.ACTION_UP && act != null) act.run();
            return held != null;
        }
    }

    interface Press {
        /** What pressing [action] does for the song shown now. */
        Runnable of(String action);
    }

    /** A touch acts at once as it lifts (Android's own click comes later, after a next touch); a key or accessibility click means what shows now. */
    private static final class Button extends ImageView {
        private final Hold hold = new Hold();
        private final Supplier<Runnable> offered;

        Button(Context context, Supplier<Runnable> offered) {
            super(context);
            this.offered = () -> {
                Runnable act = offered.get();
                return () -> {
                    playSoundEffect(SoundEffectConstants.CLICK);
                    act.run();
                };
            };
            setOnClickListener(view -> offered.get().run());
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            float x = event.getX(), y = event.getY();
            int slop = ViewConfiguration.get(getContext()).getScaledTouchSlop();
            boolean inside = isEnabled() && x >= -slop && y >= -slop && x < getWidth() + slop && y < getHeight() + slop;
            drawableHotspotChanged(x, y);
            setPressed(hold.touch(event.getActionMasked(), inside, offered));
            return true;
        }
    }

    /** The views, built once per activity; {@link #bind} sets them. */
    private static final class Card extends LinearLayout {
        private final LinearLayout top, sourceRow, meter, controls;
        private final ImageView cover, sourceIcon, fold, topPlay, previous, play, next;
        private final TextView source, title, artist, elapsed, duration;
        private final Rail rail;
        private Palette colors;
        private String toggle = "play";

        Card(Context context, Press press, Runnable onFold) {
            super(context);
            // The C5 runs every app right to left (its SystemUI sets debug.force_rtl on a right-hand-drive car); a player reads left to right.
            setLayoutDirection(LAYOUT_DIRECTION_LTR);
            setMotionEventSplittingEnabled(false); // a second finger goes to the first one's button and ends its press
            setOrientation(VERTICAL);
            setVisibility(GONE);
            // The card takes the touches on it, not the map below.
            setClickable(true);

            cover = new ImageView(context);
            cover.setClipToOutline(true);
            cover.setScaleType(ImageView.ScaleType.CENTER_CROP);
            sourceIcon = new ImageView(context);
            source = line(context, 12);
            title = line(context, 21);
            artist = line(context, 16);
            sourceRow = row(context);
            sourceRow.addView(sourceIcon, new LayoutParams(dp(17), dp(17)));
            sourceRow.addView(source, margins(new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1), 6, 0, 0, 0));
            LinearLayout info = new LinearLayout(context);
            info.setOrientation(VERTICAL);
            info.addView(sourceRow);
            info.addView(title);
            info.addView(artist);
            topPlay = button(context, 48, 12, () -> press.of(toggle));
            fold = button(context, 48, 11, () -> onFold);
            top = row(context);
            top.addView(cover);
            top.addView(info, margins(new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1), 14, 0, 8, 0));
            top.addView(topPlay);
            top.addView(fold);
            addView(top);

            elapsed = line(context, 13);
            duration = line(context, 13);
            rail = new Rail(context);
            meter = row(context);
            meter.addView(elapsed);
            meter.addView(rail, margins(new LayoutParams(0, dp(5), 1), 10, 0, 10, 0));
            meter.addView(duration);
            addView(meter, margins(new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT), 0, 8, 0, 4));

            previous = button(context, 59, 14, () -> press.of("previous"));
            play = button(context, 59, 14, () -> press.of(toggle));
            next = button(context, 59, 14, () -> press.of("next"));
            controls = row(context);
            controls.setGravity(Gravity.CENTER);
            controls.addView(previous);
            controls.addView(play, margins(new LayoutParams(dp(59), dp(59)), 18, 0, 18, 0));
            controls.addView(next);
            addView(controls, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        }

        int dp(float value) {
            return Math.round(TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, getResources().getDisplayMetrics()));
        }

        private static LinearLayout row(Context context) {
            LinearLayout row = new LinearLayout(context);
            row.setMotionEventSplittingEnabled(false);
            row.setGravity(Gravity.CENTER_VERTICAL);
            return row;
        }

        private static TextView line(Context context, int sp) {
            TextView line = M3.text(context, sp, Color.BLACK, sp != 16);
            line.setSingleLine(true);
            line.setEllipsize(TextUtils.TruncateAt.END);
            return line;
        }

        private ImageView button(Context context, int size, int padding, Supplier<Runnable> offered) {
            ImageView button = new Button(context, offered);
            button.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
            button.setLayoutParams(new LayoutParams(dp(size), dp(size)));
            return button;
        }

        private LayoutParams margins(LayoutParams params, int left, int top, int right, int bottom) {
            params.setMargins(dp(left), dp(top), dp(right), dp(bottom));
            return params;
        }

        /** Shows [song] full or small; the height it takes at [width]. */
        int bind(MusicClient.Song song, Look look, boolean full, boolean night, boolean thai, int width) {
            Palette now = night ? Palette.NIGHT : Palette.DAY;
            if (now != colors) paint(now);
            toggle = look.toggle;
            text(source, song.source);
            text(title, look.title);
            text(artist, look.artist);
            show(artist, !look.artist.isEmpty());
            sourceIcon.setImageDrawable(new Icon("Spotify".equals(song.source) ? Icon.SPOTIFY : Icon.YOUTUBE_MUSIC, 0));
            boolean art = song.art instanceof Bitmap;
            if (art) cover.setImageBitmap((Bitmap) song.art);
            else cover.setImageDrawable(new Icon(Icon.NOTE, colors.sub));
            int coverSize = dp(full ? 86 : 54), inset = art ? 0 : coverSize / 4;
            cover.setPadding(inset, inset, inset, inset);
            ViewGroup.LayoutParams size = cover.getLayoutParams();
            if (size.width != coverSize) {
                size.width = size.height = coverSize;
                cover.setLayoutParams(size);
            }

            boolean plays = look.toggle.equals("pause");
            String toggleName = plays ? thai ? "พักเพลง" : "Pause" : thai ? "เล่นต่อ" : "Play";
            for (ImageView button : new ImageView[]{play, topPlay}) {
                set(button, plays ? Icon.PAUSE : Icon.PLAY, colors.on, look.canToggle, toggleName);
            }
            set(previous, Icon.PREVIOUS, colors.ink, look.canPrevious, thai ? "เพลงก่อนหน้า" : "Previous song");
            set(next, Icon.NEXT, colors.ink, look.canNext, thai ? "เพลงถัดไป" : "Next song");
            set(fold, full ? Icon.DOWN : Icon.UP, colors.ink, true, full ? thai ? "ย่อการ์ด" : "Fold the card" : thai ? "ขยายการ์ด" : "Open the card");

            boolean timed = full && look.elapsed != null;
            if (timed) {
                text(elapsed, look.elapsed);
                text(duration, look.duration);
                rail.set(look.progress);
            }
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, full ? 21 : 17);
            artist.setTextSize(TypedValue.COMPLEX_UNIT_SP, full ? 16 : 14);
            show(sourceRow, full);
            show(meter, timed);
            show(controls, full);
            show(topPlay, !full);
            top.setGravity(full ? Gravity.TOP : Gravity.CENTER_VERTICAL);
            int side = dp(full ? 16 : 14), edge = dp(full ? 16 : 11);
            setPadding(side, edge, dp(8), edge);
            meter.setPadding(0, 0, dp(8), 0);
            controls.setPadding(0, dp(timed || !full ? 0 : 8), dp(8), 0);
            measure(MeasureSpec.makeMeasureSpec(width, MeasureSpec.EXACTLY), MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            return getMeasuredHeight();
        }

        private static void text(TextView view, String text) {
            if (!text.contentEquals(view.getText())) view.setText(text);
        }

        private static void show(View view, boolean shown) {
            view.setVisibility(shown ? VISIBLE : GONE);
        }

        private static void set(ImageView button, int icon, int color, boolean enabled, String name) {
            button.setImageDrawable(new Icon(icon, color));
            button.setEnabled(enabled);
            button.setAlpha(enabled ? 1 : .38f);
            button.setContentDescription(name);
        }

        private void paint(Palette now) {
            colors = now;
            GradientDrawable base = M3.shape(now.base, dp(20));
            base.setStroke(Math.max(1, dp(1)), now.line);
            setBackground(base);
            cover.setBackground(M3.shape(now.tap, dp(10)));
            source.setTextColor(now.sub);
            title.setTextColor(now.ink);
            artist.setTextColor(now.sub);
            elapsed.setTextColor(now.sub);
            duration.setTextColor(now.sub);
            rail.colors(now.trail, now.fill);
            for (ImageView button : new ImageView[]{previous, next, fold}) button.setBackground(round(now.tap, null));
            for (ImageView button : new ImageView[]{play, topPlay}) button.setBackground(round(now.tap, M3.shape(now.fill, dp(30))));
        }

        private Drawable round(int ripple, Drawable content) {
            return new RippleDrawable(ColorStateList.valueOf(ripple), content, M3.shape(Color.WHITE, dp(30)));
        }
    }

    /** The song's progress. */
    private static final class Rail extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private int trail, fill;
        private float progress;

        Rail(Context context) {
            super(context);
        }

        void colors(int trail, int fill) {
            this.trail = trail;
            this.fill = fill;
            invalidate();
        }

        void set(float progress) {
            this.progress = progress;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            float radius = getHeight() / 2f;
            paint.setColor(trail);
            canvas.drawRoundRect(0, 0, getWidth(), getHeight(), radius, radius, paint);
            paint.setColor(fill);
            canvas.drawRoundRect(0, 0, getWidth() * progress, getHeight(), radius, radius, paint);
        }
    }

    /** The approved mock's icons, drawn in a 24 x 24 box. */
    private static final class Icon extends Drawable {
        static final int DOWN = 0, UP = 1, PREVIOUS = 2, NEXT = 3, PLAY = 4, PAUSE = 5, NOTE = 6, SPOTIFY = 7, YOUTUBE_MUSIC = 8;
        private final int kind, color;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        Icon(int kind, int color) {
            this.kind = kind;
            this.color = color;
        }

        @Override
        public void draw(Canvas canvas) {
            canvas.save();
            canvas.translate(getBounds().left, getBounds().top);
            canvas.scale(getBounds().width() / 24f, getBounds().height() / 24f);
            Path path = new Path();
            fill(color);
            switch (kind) {
                case UP:
                case DOWN:
                    if (kind == UP) canvas.rotate(180, 12, 12);
                    path.moveTo(6, 9);
                    path.lineTo(12, 15);
                    path.lineTo(18, 9);
                    stroke(color, 2.4f);
                    canvas.drawPath(path, paint);
                    break;
                case PREVIOUS:
                case NEXT:
                    if (kind == NEXT) canvas.scale(-1, 1, 12, 12);
                    canvas.drawRoundRect(4, 5, 6.6f, 19, 1, 1, paint);
                    path.moveTo(19, 6);
                    path.quadTo(19, 4, 17, 5);
                    path.lineTo(8, 11);
                    path.quadTo(6.8f, 12, 8, 13);
                    path.lineTo(17, 19);
                    path.quadTo(19, 20, 19, 18);
                    path.close();
                    canvas.drawPath(path, paint);
                    break;
                case PLAY:
                    path.moveTo(6.7f, 4.8f);
                    path.quadTo(6.7f, 2.8f, 8.6f, 3.9f);
                    path.lineTo(20, 11);
                    path.quadTo(21.4f, 12, 20, 13);
                    path.lineTo(8.6f, 20.1f);
                    path.quadTo(6.7f, 21.2f, 6.7f, 19.2f);
                    path.close();
                    canvas.drawPath(path, paint);
                    break;
                case PAUSE:
                    canvas.drawRoundRect(5, 4, 10, 20, 1.3f, 1.3f, paint);
                    canvas.drawRoundRect(14, 4, 19, 20, 1.3f, 1.3f, paint);
                    break;
                case NOTE:
                    canvas.drawCircle(6.5f, 18, 3, paint);
                    canvas.drawCircle(17.5f, 16, 3, paint);
                    path.moveTo(8.6f, 18);
                    path.lineTo(8.6f, 6);
                    path.lineTo(19.6f, 4);
                    path.lineTo(19.6f, 16);
                    stroke(color, 1.8f);
                    canvas.drawPath(path, paint);
                    break;
                case SPOTIFY:
                    fill(0xFF1ED760);
                    canvas.drawCircle(12, 12, 12, paint);
                    path.moveTo(4.1f, 8);
                    path.quadTo(12, 5.4f, 20, 9);
                    path.moveTo(5.2f, 12);
                    path.quadTo(12, 10, 18.5f, 13);
                    path.moveTo(6.3f, 16);
                    path.quadTo(12, 14.3f, 17, 16.9f);
                    stroke(0xFF101916, 2);
                    canvas.drawPath(path, paint);
                    break;
                default:
                    fill(0xFFFF1737);
                    canvas.drawCircle(12, 12, 12, paint);
                    stroke(Color.WHITE, 1);
                    canvas.drawCircle(12, 12, 8.1f, paint);
                    path.moveTo(10, 7.5f);
                    path.lineTo(17, 12);
                    path.lineTo(10, 16.5f);
                    path.close();
                    fill(Color.WHITE);
                    canvas.drawPath(path, paint);
            }
            canvas.restore();
        }

        private void fill(int color) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.FILL);
        }

        private void stroke(int color, float width) {
            paint.setColor(color);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(width);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
        }

        @Override public void setAlpha(int alpha) { }
        @Override public void setColorFilter(ColorFilter filter) { }
        @Override public int getOpacity() { return PixelFormat.TRANSLUCENT; }
    }
}
