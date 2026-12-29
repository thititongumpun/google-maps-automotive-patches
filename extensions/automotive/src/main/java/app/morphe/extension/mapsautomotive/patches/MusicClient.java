package app.morphe.extension.mapsautomotive.patches;

import android.content.ContentProviderClient;
import android.content.Context;
import android.os.Bundle;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Omoda C5: the song C5 App chose, for {@link MusicCard} (not in upstream). C5 App reads the players and answers
 * content://app.ojapp.music: "snapshot", "art" (arg: the cover's key), "icon" and "control" (arg: the action), the last two for
 * one session id. A press names the session it was shown for, so C5 App drops it when another app took over.
 * <p>
 * One read at a time, off the main thread, only between {@link #start} and {@link #stop}. Whatever fails (no permission,
 * C5 App gone or hung) shows nothing rather than an old song. A press is sent once, never again.
 */
final class MusicClient {
    static final String AUTHORITY = "app.ojapp.music";
    static final long HUNG_MS = 3000, LATE_MS = 2000;

    /** One call to C5 App. */
    interface Port {
        Map<String, Object> call(String method, String arg, String sessionId) throws Exception;
    }

    /** What C5 App said, unchanged; what it did not say is empty, -1 (position) or 0 (duration). */
    static final class Song {
        final String sessionId, source, title, artist, artKey;
        final boolean playing;
        final long positionMs, durationMs;
        final Set<String> actions;
        /** The cover (a Bitmap), or null. */
        final Object art;
        /** The app's own icon (a Bitmap), or null: Spotify and YouTube Music are drawn by Maps, an older C5 App has none. */
        Object icon;

        private Song(String sessionId, Map<String, Object> row, Object art) {
            this.sessionId = sessionId;
            source = text(row, "source");
            title = text(row, "title");
            artist = text(row, "artist");
            artKey = text(row, "artKey");
            playing = Boolean.TRUE.equals(row.get("playing"));
            positionMs = number(row, "positionMs", -1);
            durationMs = number(row, "durationMs", 0);
            Object offered = row.get("actions");
            actions = offered instanceof String[] ? new HashSet<>(Arrays.asList((String[]) offered)) : Collections.emptySet();
            this.art = art;
        }

        /** Null when nothing plays: an empty answer, also to a Maps C5 App does not trust. */
        static Song from(Map<String, Object> row, Object art) {
            String session = row != null ? text(row, "sessionId") : "";
            return session.isEmpty() ? null : new Song(session, row, art);
        }

        private static String text(Map<String, Object> row, String key) {
            Object value = row.get(key);
            return value instanceof String ? (String) value : "";
        }

        private static long number(Map<String, Object> row, String key, long unknown) {
            Object value = row.get(key);
            return value instanceof Long ? (Long) value : unknown;
        }
    }

    private final Port port;
    private final Executor background, main;
    private final LongSupplier clock;
    private final Consumer<Song> show;
    private final Consumer<Boolean> pressed;
    /** Counts starts and stops: odd while running. An answer or a press from another run is dropped. */
    private volatile int run;
    // Main thread.
    private boolean reading;
    private long readingSince;
    // The background thread.
    /** The session and key [art] was asked for; art is null when there was none. */
    private String artOf = "";
    private Object art;
    /** The session [icon] was asked for. */
    private String iconOf = "";
    private Object icon;

    /** [show] gets each song or null, [pressed] whether C5 App took the press; both through [main]. */
    MusicClient(Port port, Executor background, Executor main, LongSupplier clock, Consumer<Song> show, Consumer<Boolean> pressed) {
        this.port = port;
        this.background = background;
        this.main = main;
        this.clock = clock;
        this.show = show;
        this.pressed = pressed;
    }

    private boolean running() {
        return run % 2 == 1;
    }

    void start() {
        if (!running()) run++;
    }

    void stop() {
        if (!running()) return;
        run++;
        show.accept(null);
    }

    void tick() {
        if (!running()) return;
        if (reading) {
            if (clock.getAsLong() - readingSince > HUNG_MS) show.accept(null);
            return;
        }
        reading = true;
        long since = readingSince = clock.getAsLong();
        int mine = run;
        background.execute(() -> {
            Song song = withIcon(read(mine, since), mine, since);
            main.execute(() -> {
                reading = false;
                // A late answer is from before: the access or the player may be gone since.
                if (mine == run) show.accept(current(mine, since) ? song : null);
            });
        });
    }

    /** Also asked between the calls of one read: Maps may be hidden, or the time be over, while C5 App works on one. */
    private boolean current(int mine, long since) {
        return mine == run && clock.getAsLong() - since <= HUNG_MS;
    }

    private Song read(int mine, long since) {
        try {
            if (!current(mine, since)) return null;
            Map<String, Object> row = port.call("snapshot", null, null);
            if (!current(mine, since)) return null;
            Song song = Song.from(row, null);
            if (song == null || song.artKey.isEmpty()) return keep("", null, song);
            String wanted = song.sessionId + " " + song.artKey;
            if (wanted.equals(artOf)) return Song.from(row, art);

            Map<String, Object> answer = port.call("art", song.artKey, song.sessionId);
            if (!current(mine, since)) return null;
            if (answer == null) return keep("", null, null);

            // A cover takes time, and an empty answer also means the session is gone: look again before showing anything.
            row = port.call("snapshot", null, null);
            if (!current(mine, since)) return null;
            Song after = Song.from(row, null);
            if (after == null || !after.sessionId.equals(song.sessionId)) return keep("", null, null);
            Object cover = answer.get("art");
            return keep(wanted, cover, after.artKey.equals(song.artKey) ? Song.from(row, cover) : after);
        } catch (Exception gone) {
            return keep("", null, null);
        }
    }

    /** [song] with its app's icon, asked once for each session of an app Maps has no drawing of. */
    private Song withIcon(Song song, int mine, long since) {
        if (song == null || song.source.equals("Spotify") || song.source.equals("YouTube Music")) return song;
        if (!song.sessionId.equals(iconOf)) {
            try {
                Map<String, Object> answer = port.call("icon", null, song.sessionId);
                if (!current(mine, since)) return null;
                icon = answer != null ? answer.get("icon") : null;
                iconOf = song.sessionId;
            } catch (Exception gone) {
                return song; // asked again by the next read
            }
        }
        song.icon = icon;
        return song;
    }

    private Song keep(String artOf, Object art, Song song) {
        this.artOf = artOf;
        this.art = art;
        return song;
    }

    /** [action] for the session of [shown]; nothing when its player does not offer it. */
    void press(Song shown, String action) {
        if (!running() || !shown.actions.contains(action)) return;
        long at = clock.getAsLong();
        int mine = run;
        background.execute(() -> {
            // Behind a hung read: the driver has moved on.
            if (mine != run || clock.getAsLong() - at > LATE_MS) return;
            boolean accepted = false;
            try {
                accepted = Boolean.TRUE.equals(port.call("control", action, shown.sessionId).get("accepted"));
            } catch (Exception gone) {
                // Not sent again: the next read shows what is true now.
            }
            boolean taken = accepted;
            main.execute(() -> {
                if (mine == run) pressed.accept(taken);
            });
        });
    }

    /**
     * C5 App's provider. The unstable client: with the stable one of ContentResolver.call, Android ends Maps too when
     * C5 App dies during a call (its own update).
     */
    static Port provider(Context context) {
        return (method, arg, sessionId) -> {
            try (ContentProviderClient client = context.getContentResolver().acquireUnstableContentProviderClient(AUTHORITY)) {
                if (client == null) return null;
                Bundle extras = new Bundle();
                extras.putString("sessionId", sessionId);
                Bundle answer = client.call(method, arg, extras);
                Map<String, Object> row = new HashMap<>();
                if (answer != null) for (String key : answer.keySet()) row.put(key, answer.get(key));
                return row;
            }
        };
    }
}
