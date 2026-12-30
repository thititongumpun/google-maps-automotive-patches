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

    // The car's map: 1844 px beside the round buttons, 583 high; Maps' search box with its row of shortcuts, then its turn and trip cards.
    private static final int[] SEARCH = {1353, 18, 1826, 174}, TURN = {1353, 18, 1826, 161}, TRIP = {1429, 441, 1902, 567};

    private static int under(int height, int floor, int[]... boxes) {
        return MusicCard.under(1446, 1826, height, 8, floor, 8, Arrays.asList(boxes));
    }

    @Test public void onTheRightTheCardGoesUnderMapsSearchBox() {
        assertEquals(182, under(207, 567, SEARCH));
        assertEquals("nothing there", 8, under(207, 567));
        assertEquals("the order of Maps' views does not matter", 169, under(76, 567, TRIP, TURN));
        assertEquals("a box beside the card is not in its way", 182, under(207, 567, SEARCH, new int[]{18, 182, 1446, 500}));
        assertEquals("past a second box when it does not fit before it", 308, under(207, 567, SEARCH, new int[]{1700, 280, 1800, 300}));
    }

    @Test public void whileMapsGuidesTheCardSitsBesideTheTripCardOnTheDriversSide() {
        int side = MusicCard.beside(1844, true, 8, TRIP), left = 1844 - side - 380;
        assertEquals("its right edge one gap before the trip card", TRIP[0] - 8, left + 380);
        assertTrue("clear of the trip card and of a turn card with lanes, bottoms in line",
                MusicCard.fits(left, TRIP[3] - 76, left + 380, TRIP[3], 8, Arrays.asList(new int[]{1353, 18, 1826, 360}, TRIP)));
        assertTrue("the open card too", MusicCard.fits(left, TRIP[3] - 207, left + 380, TRIP[3], 8, Arrays.asList(TURN, TRIP)));
        assertEquals("a left-hand-drive car: on the other side of its trip card", 493 + 8, MusicCard.beside(1844, false, 8, new int[]{20, 441, 493, 567}));
    }

    @Test public void neverOverMapsCards() {
        int top = under(76, 567, TURN, TRIP);
        assertTrue(top >= TURN[3] + 8 && top + 76 <= TRIP[1] - 8);
        assertEquals("exactly the room", 169, under(264, 567, TURN, TRIP));
        assertEquals("one pixel short", -1, under(265, 567, TURN, TRIP));
        assertEquals("a turn card with lanes leaves none", -1, under(76, 567, new int[]{1353, 18, 1826, 360}, TRIP));
        assertEquals("an open search page", -1, under(76, 567, new int[]{1353, 18, 1826, 567}));
        assertEquals("a low window", -1, under(207, 380, SEARCH));
    }

    @Test public void itsOuterEdgeIsInLineWithTheSearchBox() {
        assertEquals(18, MusicCard.edge(1844, 380, true, 16, Collections.singletonList(SEARCH)));
        assertEquals(20, MusicCard.edge(1844, 380, false, 16, Collections.singletonList(new int[]{20, 18, 493, 174})));
        assertEquals("the highest box, not the trip card out over the buttons", 18, MusicCard.edge(1844, 380, true, 16, Arrays.asList(TRIP, TURN)));
        assertEquals("not a box past the map's edge", 16, MusicCard.edge(1844, 380, true, 16, Collections.singletonList(TRIP)));
        assertEquals("not a small button", 16, MusicCard.edge(1844, 380, true, 16, Collections.singletonList(new int[]{1700, 18, 1763, 81})));
        assertEquals("not the other side's", 16, MusicCard.edge(1844, 380, true, 16, Collections.singletonList(new int[]{18, 18, 491, 94})));
    }

    @Test public void guidanceFoldsTheCardAndItsEndOpensIt() {
        MusicCard.Fold fold = new MusicCard.Fold();
        assertFalse(fold.now(false));
        assertTrue("by itself", fold.now(true));
        assertFalse("open again at the end", fold.now(false));
        fold.now(true);
        fold.toggle();
        assertFalse("the driver opened it during guidance", fold.now(true));
        assertFalse(fold.now(false));
        assertTrue("the next trip folds it again", fold.now(true));
        fold.now(false);
        fold.toggle();
        assertTrue("the driver's own fold", fold.now(false));
        fold.now(true);
        assertTrue("outlives a trip", fold.now(false));
    }

    @Test public void onlyTheRightSideHasAnotherOne() {
        assertEquals(Arrays.asList(true, false), MusicCard.sides("right"));
        assertEquals(Collections.singletonList(false), MusicCard.sides("left"));
        assertEquals(Collections.emptyList(), MusicCard.sides("off"));
        assertEquals("right", MusicCard.known(null));
        assertEquals("right", MusicCard.known("top"));
        assertEquals("left", MusicCard.known("left"));
        assertEquals("off", MusicCard.known("off"));
    }
}
