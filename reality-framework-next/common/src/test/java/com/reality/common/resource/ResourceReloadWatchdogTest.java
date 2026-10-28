package com.reality.common.resource;

import com.reality.common.resource.manifest.ResourceReloadWatchdog;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ResourceReloadWatchdogTest {
    @Test void recoveryBakeReleasesAnUnfinishedFutureOnlyAfterTheOverlayEnds() {
        var state = new ResourceReloadWatchdog(); long token = state.begin(0, 10);
        assertEquals(ResourceReloadWatchdog.Observation.WAITING, state.observe(3_000_000_000L, true, 11));
        assertTrue(state.pending());
        assertEquals(ResourceReloadWatchdog.Observation.FINISHED_AFTER_BAKE, state.observe(3_000_000_000L, false, 11));
        assertFalse(state.pending()); assertFalse(state.complete(token));
    }
    @Test void abortAndLateFutureCannotSettleANewerGeneration() {
        var state = new ResourceReloadWatchdog(); long old = state.begin(0, 0);
        assertEquals(ResourceReloadWatchdog.Observation.WAITING, state.observe(1_000_000_000L, false, 0));
        assertEquals(ResourceReloadWatchdog.Observation.ENDED_WITHOUT_BAKE, state.observe(2_000_000_000L, false, 0));
        long current = state.begin(3_000_000_000L, 0);
        assertFalse(state.complete(old)); assertTrue(state.pending()); assertTrue(state.complete(current));
        assertFalse(state.complete(current));
    }
    @Test void slowVisibleReloadIsDiagnosedOnceButNeverOverlappedWithAnotherReload() {
        var state = new ResourceReloadWatchdog(); state.begin(0, 1);
        assertEquals(ResourceReloadWatchdog.Observation.STALLED, state.observe(60_000_000_000L, true, 1));
        assertEquals(ResourceReloadWatchdog.Observation.WAITING, state.observe(120_000_000_000L, true, 1));
        assertTrue(state.pending()); assertThrows(IllegalStateException.class, () -> state.begin(130_000_000_000L, 1));
    }
}
