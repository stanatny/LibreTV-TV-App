package org.stanatny.libretvtv;

import org.junit.Test;
import static org.junit.Assert.*;

public final class UpdatePolicyTest {
    @Test public void automaticChecksRespectOptOutClockAndRateLimits() {
        assertFalse(UpdatePolicy.due(false, 100, 0, 0));
        assertFalse(UpdatePolicy.due(true, 100, 101, 0));
        assertFalse(UpdatePolicy.due(true, 100, 0, 102));
        assertTrue(UpdatePolicy.due(true, 100, 100, 100));
        assertTrue(UpdatePolicy.due(true, 100, 101 + UpdatePolicy.DAY, 0));
    }

    @Test public void retryBackoffStopsAtOneDay() {
        assertEquals(1800000, UpdatePolicy.retryDelay(1));
        assertEquals(3600000, UpdatePolicy.retryDelay(2));
        assertEquals(UpdatePolicy.DAY, UpdatePolicy.retryDelay(100));
    }

    @Test public void installationRechecksAlphaAndMonotonicCode() {
        assertTrue(UpdatePolicy.allowed(false, false, 6, 7));
        assertTrue(UpdatePolicy.allowed(true, true, 6, 7));
        assertFalse(UpdatePolicy.allowed(true, false, 6, 7));
        assertFalse(UpdatePolicy.allowed(false, true, 7, 7));
        assertFalse(UpdatePolicy.allowed(false, false, 7, 6));
    }
}
