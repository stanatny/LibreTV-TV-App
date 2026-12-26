package org.stanatny.libretvtv;

import org.junit.Test;
import static org.junit.Assert.*;

public final class ScreenLayoutTest {
    @Test public void fullHdTelevisionKeepsThreeAndSixColumns() {
        ScreenLayout normal = new ScreenLayout(960, 540, 1f);
        assertFalse(normal.compact);
        assertFalse(normal.shortScreen);
        assertEquals(3, normal.results);
        assertEquals(6, normal.episodes);
    }

    @Test public void compactRowsLeaveUsableWidthForLabels() {
        for (int w : new int[]{480, 533, 640, 720, 800, 895}) {
            ScreenLayout small = new ScreenLayout(w, 360, 1f);
            assertTrue(small.compact && small.shortScreen);
            assertTrue(small.contentWidth / small.results >= 216);
            assertTrue(small.contentWidth / small.episodes >= 138);
        }
    }

    @Test public void extraWideLowWindowsUseShortControls() {
        ScreenLayout wide = new ScreenLayout(1280, 360, 1f);
        assertTrue(wide.compact);
        assertTrue(wide.shortScreen);
        assertEquals(5, wide.results);
        assertEquals(8, wide.episodes);
    }

    @Test public void largeTextReservesRoomEvenOnAFullSizeScreen() {
        ScreenLayout large = new ScreenLayout(960, 540, 1.4f);
        assertTrue(large.compact);
        assertTrue(large.shortScreen);
        assertTrue(large.episodes < 6);
        assertTrue(large.results < 3 || large.contentWidth / large.results >= 302);
    }

    @Test public void gridsAreBoundedAndAlwaysNonempty() {
        for (int w : new int[]{0, 320, 3840}) {
            ScreenLayout s = new ScreenLayout(w, 540, 2f);
            assertTrue(s.results >= 1 && s.results <= 5);
            assertTrue(s.episodes >= 1 && s.episodes <= 10);
        }
    }
}
