package app.morphe.extension.mapsautomotive.patches;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

public class GuidanceFocusTest {
    private static final int GUIDANCE = 12, MAY_DUCK = 3, NORMAL = 0, IDLE = 0, GRANTED = 1;

    @Test public void skipsOnlyADuckingDirectionOutsideACall() {
        assertTrue(GuidanceFocus.skips(true, GUIDANCE, MAY_DUCK, NORMAL, IDLE));
        assertFalse(GuidanceFocus.skips(false, GUIDANCE, MAY_DUCK, NORMAL, IDLE));
        for (int usage : new int[]{0, 10, 16}) assertFalse(GuidanceFocus.skips(true, usage, MAY_DUCK, NORMAL, IDLE));
        for (int gain : new int[]{1, 2, 4}) assertFalse(GuidanceFocus.skips(true, GUIDANCE, gain, NORMAL, IDLE));
        for (int mode : new int[]{1, 2, 3}) assertFalse(GuidanceFocus.skips(true, GUIDANCE, MAY_DUCK, mode, IDLE));
        for (int call : new int[]{1, 2}) assertFalse(GuidanceFocus.skips(true, GUIDANCE, MAY_DUCK, NORMAL, call));
    }

    @Test public void skippedPromptIsGrantedWithoutAskingTheCar() {
        int[] asked = {0};
        assertEquals(GRANTED, GuidanceFocus.decide(() -> true, () -> ++asked[0]));
        assertEquals(0, asked[0]);
    }

    @Test public void otherwiseAsksOnceAndKeepsTheAnswer() {
        for (int answer : new int[]{0, 1, 2}) {
            int[] asked = {0};
            assertEquals(answer, GuidanceFocus.decide(() -> false, () -> {
                asked[0]++;
                return answer;
            }));
            assertEquals(1, asked[0]);
        }
    }

    @Test public void failingCheckAsksTheCar() {
        int[] asked = {0};
        assertEquals(0, GuidanceFocus.decide(() -> {
            throw new NullPointerException("no attributes");
        }, () -> {
            asked[0]++;
            return 0;
        }));
        assertEquals(1, asked[0]);
    }

    @Test public void theCarsExceptionReachesMapsAfterOneRequest() {
        int[] asked = {0};
        RuntimeException error = new SecurityException("refused");
        try {
            GuidanceFocus.decide(() -> false, () -> {
                asked[0]++;
                throw error;
            });
            fail("expected the car's exception");
        } catch (RuntimeException thrown) {
            assertSame(error, thrown);
        }
        assertEquals(1, asked[0]);
    }
}
