package app.morphe.extension.mapsautomotive.patches;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import android.view.MotionEvent;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class MusicCardTest {
    private static MusicClient.Song song(boolean playing, long position, long duration, String... actions) {
        Map<String, Object> row = new HashMap<>();
        row.put("sessionId", "s");
        row.put("source", "YouTube Music");
        row.put("title", "ก่อนฟ้าสาง");
        row.put("artist", "ลมเหนือ");
        row.put("playing", playing);
        row.put("positionMs", position);
        row.put("durationMs", duration);
        row.put("actions", actions);
        return MusicClient.Song.from(row, null);
    }

    @Test public void fullCard() {
        MusicCard.Look look = new MusicCard.Look(song(true, 94_900, 246_000, "pause", "previous", "next"));
        assertEquals("ก่อนฟ้าสาง", look.title);
        assertEquals("ลมเหนือ", look.artist);
        assertEquals("1:34", look.elapsed);
        assertEquals("4:06", look.duration);
        assertEquals(94_900f / 246_000, look.progress, 1e-6);
        assertEquals("pause", look.toggle);
        assertTrue(look.canToggle && look.canPrevious && look.canNext);
        assertEquals("1:02:03", new MusicCard.Look(song(true, 3_723_000, 7_200_000)).elapsed);
    }

    @Test public void pausedOffersPlay() {
        MusicCard.Look look = new MusicCard.Look(song(false, 94_000, 246_000, "play"));
        assertEquals("play", look.toggle);
        assertTrue(look.canToggle);
        assertEquals("1:34", look.elapsed);
    }

    @Test public void unsupportedButtonsAreOff() {
        MusicCard.Look look = new MusicCard.Look(song(true, 0, 246_000, "play"));
        assertEquals("pause", look.toggle);
        assertFalse(look.canToggle || look.canPrevious || look.canNext);
    }

    @Test public void withoutATimeThereIsNoBar() {
        assertNull(new MusicCard.Look(song(true, 5_000, 0)).elapsed);
        assertNull(new MusicCard.Look(song(true, -1, 246_000)).elapsed);
    }

    @Test public void withoutATitleTheSourceNamesTheCard() {
        Map<String, Object> row = new HashMap<>();
        row.put("sessionId", "s");
        row.put("source", "Spotify");
        MusicCard.Look look = new MusicCard.Look(MusicClient.Song.from(row, null));
        assertEquals("Spotify", look.title);
        assertEquals("", look.artist);
    }

    private final List<String> done = new ArrayList<>();
    private String offered = "Spotify pause";

    private boolean touch(MusicCard.Hold button, int action, boolean inside) {
        return button.touch(action, inside, () -> {
            String now = offered;
            return () -> done.add(now);
        });
    }

    @Test public void aFingerDoesWhatTheButtonOfferedWhenItWentDown() {
        MusicCard.Hold play = new MusicCard.Hold();
        assertTrue(touch(play, MotionEvent.ACTION_DOWN, true));
        offered = "Spotify play"; // the same song, paused meanwhile
        assertTrue(touch(play, MotionEvent.ACTION_MOVE, true));
        offered = "YouTube Music next";
        assertFalse(touch(play, MotionEvent.ACTION_UP, true));
        assertEquals(Collections.singletonList("Spotify pause"), done);
        touch(play, MotionEvent.ACTION_UP, true); // nothing is left of it
        assertEquals(1, done.size());
        touch(play, MotionEvent.ACTION_DOWN, true);
        touch(play, MotionEvent.ACTION_UP, true);
        assertEquals(Arrays.asList("Spotify pause", "YouTube Music next"), done);
    }

    @Test public void aSecondFingerASlideOrACancelEndsThePress() {
        for (int end : new int[]{MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_CANCEL, MotionEvent.ACTION_MOVE}) {
            MusicCard.Hold play = new MusicCard.Hold();
            touch(play, MotionEvent.ACTION_DOWN, true);
            assertFalse(touch(play, end, end != MotionEvent.ACTION_MOVE));
            assertFalse(touch(play, MotionEvent.ACTION_MOVE, true)); // back on the button
            touch(play, MotionEvent.ACTION_POINTER_UP, true);
            touch(play, MotionEvent.ACTION_UP, true);
            assertEquals("after " + end, Collections.emptyList(), done);
        }
        MusicCard.Hold play = new MusicCard.Hold();
        touch(play, MotionEvent.ACTION_DOWN, true);
        touch(play, MotionEvent.ACTION_UP, false); // lifted beside it
        assertEquals(Collections.emptyList(), done);
    }

    @Test public void fingersOnTwoButtonsKeepTheirOwnSong() {
        MusicCard.Hold previous = new MusicCard.Hold(), next = new MusicCard.Hold();
        touch(previous, MotionEvent.ACTION_DOWN, true);
        offered = "YouTube Music next";
        touch(next, MotionEvent.ACTION_DOWN, true);
        touch(next, MotionEvent.ACTION_CANCEL, true);
        touch(previous, MotionEvent.ACTION_UP, true);
        assertEquals(Collections.singletonList("Spotify pause"), done);
    }

    @Test public void mapsGetsTheRoomFirst() {
        MusicClient.Song song = song(true, 0, 1);
        List<Integer> tried = new ArrayList<>();
        assertEquals(MusicCard.FULL, MusicCard.size(song, false, size -> tried.add(size)));
        assertEquals("the small card is not laid out where the full one fits", Collections.singletonList(MusicCard.FULL), tried);
        assertEquals(MusicCard.COMPACT, MusicCard.size(song, true, size -> true));
        assertEquals(MusicCard.COMPACT, MusicCard.size(song, false, size -> size == MusicCard.COMPACT));
        assertEquals("folded stays folded", MusicCard.HIDDEN, MusicCard.size(song, true, size -> size == MusicCard.FULL));
        assertEquals(MusicCard.HIDDEN, MusicCard.size(song, false, size -> false));
        assertEquals("stopped", MusicCard.HIDDEN, MusicCard.size(null, false, size -> true));
    }

    @Test public void fitsOnlyInsideTheMapAndClearOfMapsViews() {
        List<int[]> search = Collections.singletonList(new int[]{18, 18, 1053, 630});
        assertTrue(MusicCard.fits(1448, 300, 1828, 516, 0, search));
        assertTrue("side by side", MusicCard.fits(1053, 300, 1433, 516, 0, search));
        assertFalse(MusicCard.fits(1052, 300, 1432, 516, 0, search));
        assertFalse("past the top", MusicCard.fits(1448, 20, 1828, 236, 24, search));
        assertFalse("past the side", MusicCard.fits(-1, 300, 379, 516, 0, Collections.emptyList()));
        assertFalse(MusicCard.fits(1448, 300, 1828, 516, 0, Arrays.asList(search.get(0), new int[]{1700, 500, 1720, 600})));
    }
}
