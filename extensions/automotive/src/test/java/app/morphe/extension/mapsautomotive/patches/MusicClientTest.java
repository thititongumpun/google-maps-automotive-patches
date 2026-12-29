package app.morphe.extension.mapsautomotive.patches;

import org.junit.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MusicClientTest {
    private final List<String> calls = new ArrayList<>();
    private final ArrayDeque<Runnable> background = new ArrayDeque<>();
    private final List<MusicClient.Song> shown = new ArrayList<>();
    private final List<Boolean> pressed = new ArrayList<>();
    private Map<String, Object> snapshot = song("s1", "Song A", "k1");
    private final Map<String, Object> covers = new HashMap<>();
    private final Map<String, Object> icons = new HashMap<>();
    private boolean accepted = true;
    private RuntimeException broken;
    /** What happens elsewhere while C5 App works on a call, once. */
    private final Map<String, Runnable> during = new HashMap<>();
    private boolean noProvider;
    private long now = 1000;
    private final MusicClient client = new MusicClient((method, arg, sessionId) -> {
        calls.add(method + " " + arg + " " + sessionId);
        if (broken != null) throw broken;
        Runnable meanwhile = during.remove(method);
        if (method.equals("snapshot") && meanwhile == null) return snapshot;
        if (meanwhile != null) {
            Map<String, Object> before = snapshot;
            meanwhile.run();
            if (method.equals("snapshot")) return before;
        }
        if (noProvider) return null;
        if (method.equals("snapshot")) return snapshot;
        if (method.equals("icon")) return icons.containsKey(sessionId) ? Collections.singletonMap("icon", icons.get(sessionId)) : Collections.emptyMap();
        if (method.equals("control")) return Collections.singletonMap("accepted", accepted);
        return covers.containsKey(arg) ? Collections.singletonMap("art", covers.get(arg)) : Collections.emptyMap();
    }, background::add, Runnable::run, () -> now, shown::add, pressed::add);

    private static Map<String, Object> song(String session, String title, String artKey) {
        Map<String, Object> row = new HashMap<>();
        row.put("sessionId", session);
        row.put("source", "Spotify");
        row.put("title", title);
        row.put("artist", "Artist");
        row.put("playing", true);
        row.put("positionMs", 1000L);
        row.put("durationMs", 200000L);
        row.put("actions", new String[]{"pause", "next"});
        row.put("artKey", artKey);
        return row;
    }

    private void drain() {
        while (!background.isEmpty()) background.poll().run();
    }

    private MusicClient.Song last() {
        return shown.get(shown.size() - 1);
    }

    @Test public void oneReadAtATimeAndNoneWhileStopped() {
        client.tick();
        assertEquals(0, background.size());
        client.start();
        client.tick();
        client.tick();
        assertEquals(1, background.size());
        drain();
        client.tick();
        assertEquals(1, background.size());
        drain();
        client.stop();
        client.tick();
        assertEquals(0, background.size());
    }

    @Test public void anotherAppsIconIsAskedOncePerSessionAndNeverForSpotifyOrYouTubeMusic() {
        client.start();
        client.tick();
        drain();
        assertEquals(-1, calls.toString().indexOf("icon")); // Spotify: Maps draws its icon itself
        assertNull(last().icon);
        snapshot = song("s2", "Song A", "");
        snapshot.put("source", "SoundCloud");
        icons.put("s2", "cloud icon");
        calls.clear();
        client.tick();
        drain();
        client.tick();
        drain();
        assertEquals(Arrays.asList("snapshot null null", "icon null s2", "snapshot null null"), calls);
        assertEquals("cloud icon", last().icon);
        snapshot = song("s3", "Song A", ""); // an older C5 App has no icon: the card shows without one, asked once
        snapshot.put("source", "Joox");
        calls.clear();
        client.tick();
        drain();
        client.tick();
        drain();
        assertEquals(Arrays.asList("snapshot null null", "icon null s3", "snapshot null null"), calls);
        assertEquals("Song A", last().title);
        assertNull(last().icon);
    }

    @Test public void aCoverIsAskedOncePerKeyAndNeverShownForAnotherSong() {
        covers.put("k1", "cover 1");
        client.start();
        client.tick();
        drain();
        assertEquals("cover 1", last().art);
        client.tick();
        drain();
        assertEquals(Arrays.asList("snapshot null null", "art k1 s1", "snapshot null null", "snapshot null null"), calls);
        snapshot = song("s1", "Song B", "k2"); // its cover did not come
        client.tick();
        drain();
        assertEquals("Song B", last().title);
        assertNull(last().art);
        snapshot = song("s1", "Song C", ""); // no cover: not asked
        calls.clear();
        client.tick();
        drain();
        assertEquals(Collections.singletonList("snapshot null null"), calls);
        assertNull(last().art);
    }

    @Test public void anAnswerFromBeforeMapsWasHiddenIsDropped() {
        client.start();
        client.tick();
        Runnable late = background.poll();
        client.stop();
        assertNull(last());
        client.start();
        late.run();
        assertEquals(1, shown.size());
        client.tick(); // the late one freed the only read
        drain();
        assertEquals("Song A", last().title);
    }

    @Test public void aHungOrLostC5AppClearsTheCard() {
        client.start();
        client.tick();
        drain();
        assertEquals("s1", last().sessionId);
        client.tick();
        now += MusicClient.HUNG_MS + 1;
        client.tick();
        assertNull(last());
        assertEquals("no second read behind a hung one", 1, background.size());
        drain();
        assertNull("the hung answer is old: the access or the player may be gone since", last());
        client.tick();
        drain();
        assertEquals("s1", last().sessionId);
        broken = new IllegalStateException("provider gone");
        client.tick();
        drain();
        assertNull(last());
    }

    @Test public void anAnswerThatTookTooLongIsNotShownAlsoWithoutATickMeanwhile() {
        client.start();
        client.tick();
        drain();
        client.tick();
        now += MusicClient.HUNG_MS + 1;
        drain();
        assertNull(last());
        snapshot = song("s2", "Song B", "");
        client.tick();
        drain();
        assertEquals("s2", last().sessionId);
    }

    @Test public void aReadStillQueuedWhenMapsIsHiddenIsNotMade() {
        client.start();
        client.tick();
        client.stop();
        drain();
        assertEquals(Collections.emptyList(), calls);
        client.start();
        client.tick();
        drain();
        assertEquals("Song A", last().title);
    }

    private void read() {
        client.tick();
        drain();
    }

    @Test public void hiddenOrTooSlowDuringTheSnapshotAsksNoCoverAndTheNextReadDoes() {
        covers.put("k1", "cover 1");
        for (Runnable meanwhile : Arrays.<Runnable>asList(() -> {
            client.stop();
            client.start();
        }, () -> now += MusicClient.HUNG_MS + 1)) {
            client.start();
            calls.clear();
            during.put("snapshot", meanwhile);
            read();
            assertEquals(Collections.singletonList("snapshot null null"), calls);
            assertNull(last());
            read();
            assertEquals("cover 1", last().art);
            assertEquals(Arrays.asList("snapshot null null", "snapshot null null", "art k1 s1", "snapshot null null"), calls);
            snapshot = song("s1", "No cover", ""); // forgets the cover
            read();
            snapshot = song("s1", "Song A", "k1");
        }
    }

    @Test public void hiddenOrTooSlowDuringTheCoverKeepsNothingOfIt() {
        covers.put("k1", "cover 1");
        for (Runnable meanwhile : Arrays.<Runnable>asList(() -> {
            client.stop();
            client.start();
        }, () -> now += MusicClient.HUNG_MS + 1)) {
            client.start();
            during.put("art", meanwhile);
            read();
            assertNull(last());
            calls.clear();
            read();
            assertEquals("asked again", Arrays.asList("snapshot null null", "art k1 s1", "snapshot null null"), calls);
            assertEquals("cover 1", last().art);
            snapshot = song("s1", "No cover", "");
            read();
            snapshot = song("s1", "Song A", "k1");
        }
    }

    @Test public void aSongWithoutItsCoverIsShownAndAskedOnce() {
        client.start();
        read();
        assertEquals("Song A", last().title);
        assertNull(last().art);
        assertEquals(Arrays.asList("snapshot null null", "art k1 s1", "snapshot null null"), calls);
        calls.clear();
        read();
        assertEquals("Song A", last().title);
        assertEquals(Collections.singletonList("snapshot null null"), calls);
    }

    @Test public void aSessionLostWhileItsCoverIsReadIsNotShown() {
        client.start();
        during.put("art", () -> snapshot = Collections.emptyMap()); // stopped, or the access taken away
        read();
        assertNull(last());
        covers.put("k1", "cover 1");
        snapshot = song("s2", "Song A", "k1"); // the same song again, a new session
        read();
        assertEquals("s2", last().sessionId);
        assertEquals("cover 1", last().art);
    }

    @Test public void aCoverThatStillComesDoesNotBringBackALostSession() {
        covers.put("k1", "cover 1");
        client.start();
        for (Map<String, Object> after : Arrays.<Map<String, Object>>asList(Collections.emptyMap(), song("s2", "Song B", ""))) {
            snapshot = song("s1", "Song A", "k1");
            during.put("art", () -> snapshot = after);
            read();
            assertNull(last());
        }
        snapshot = song("s1", "Song A", "k1");
        during.put("art", () -> snapshot = song("s1", "Song B", "k2")); // the next song never gets the last one's cover
        read();
        assertEquals("Song B", last().title);
        assertNull(last().art);
    }

    @Test public void anotherAppTakingOverWhileACoverIsReadIsShownByTheNextRead() {
        covers.put("k2", "cover 2");
        client.start();
        during.put("art", () -> snapshot = song("s2", "Song B", "k2"));
        read();
        assertNull(last());
        read();
        assertEquals("Song B", last().title);
        assertEquals("cover 2", last().art);
        assertFalse(calls.toString().contains("control"));
    }

    @Test public void theNextSongOfTheSameSessionIsShownAndItsCoverComesNext() {
        covers.put("k2", "cover 2");
        client.start();
        during.put("art", () -> snapshot = song("s1", "Song B", "k2"));
        read();
        assertEquals("Song B", last().title);
        assertNull(last().art);
        read();
        assertEquals("cover 2", last().art);
    }

    @Test public void theSecondLookIsGuardedToo() {
        client.start();
        during.put("art", () -> during.put("snapshot", () -> now += MusicClient.HUNG_MS + 1));
        read();
        assertNull(last());
        covers.put("k1", "cover 1");
        read();
        assertEquals("nothing was kept", "cover 1", last().art);
    }

    @Test public void c5AppGoneWhileACoverIsReadHidesTheCard() {
        client.start();
        noProvider = true;
        read();
        assertNull(last());
        assertEquals(Arrays.asList("snapshot null null", "art k1 s1"), calls);
    }

    @Test public void aCoverMissingInOneSessionIsAskedInTheNext() {
        client.start();
        read();
        assertNull(last().art);
        covers.put("k1", "cover 1");
        snapshot = song("s2", "Song A", "k1");
        read();
        assertEquals("cover 1", last().art);
    }

    @Test public void anEmptyAnswerOrAnOlderC5AppShowsNothing() {
        client.start();
        for (Map<String, Object> row : Arrays.<Map<String, Object>>asList(Collections.emptyMap(), null, Collections.singletonMap("title", "x"))) {
            snapshot = row;
            client.tick();
            drain();
            assertNull(last());
        }
        assertFalse(calls.toString().contains("art"));
    }

    @Test public void aPressGoesOnceToTheShownSession() {
        client.start();
        client.tick();
        drain();
        MusicClient.Song song = last();
        calls.clear();
        client.press(song, "next");
        client.press(song, "previous"); // the player does not offer it
        drain();
        assertEquals(Collections.singletonList("control next s1"), calls);
        assertEquals(Collections.singletonList(true), pressed);
        accepted = false; // another app took over
        client.press(song, "pause");
        drain();
        assertEquals(Arrays.asList("control next s1", "control pause s1"), calls); // not sent again
        assertEquals(Arrays.asList(true, false), pressed);
    }

    @Test public void aPressThatWaitedTooLongOrLostItsScreenIsNotSent() {
        client.start();
        client.tick();
        drain();
        MusicClient.Song song = last();
        calls.clear();
        client.press(song, "next");
        now += MusicClient.LATE_MS + 1;
        drain();
        client.press(song, "next");
        client.stop();
        drain();
        assertTrue(calls.toString(), calls.isEmpty());
        broken = new IllegalStateException("gone");
        client.start();
        client.press(song, "next");
        drain();
        assertEquals(Collections.singletonList("control next s1"), calls);
    }

    @Test public void missingFieldsStayUnknown() {
        Map<String, Object> bare = new HashMap<>();
        bare.put("sessionId", "s2");
        MusicClient.Song song = MusicClient.Song.from(bare, null);
        assertEquals("", song.title);
        assertEquals("", song.artist);
        assertEquals(-1, song.positionMs);
        assertEquals(0, song.durationMs);
        assertFalse(song.playing);
        assertTrue(song.actions.isEmpty());
        bare.put("title", 5);
        bare.put("positionMs", "x");
        assertEquals("", MusicClient.Song.from(bare, null).title);
    }
}
