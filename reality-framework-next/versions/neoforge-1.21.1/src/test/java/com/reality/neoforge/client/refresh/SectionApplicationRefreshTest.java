package com.reality.neoforge.client.refresh;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class SectionApplicationRefreshTest {
    @Test void repeatedNotificationsAreHeldUntilThisOwnerFinishes() {
        var staging = new SectionApplicationRefresh<Integer>();
        var owner = new Object();
        var output = new ArrayList<Integer>();
        for (int i = 0; i < 4096; i++) assertTrue(staging.defer(owner, () -> true, () -> true, i % 8));
        staging.advance(2, output::add);
        assertTrue(output.isEmpty());
        staging.finish(owner, output::add);
        assertEquals(List.of(0,1,2,3,4,5,6,7), output);
        assertEquals(4088, staging.diagnostics().coalesced());
        staging.finish(owner, output::add);
        assertEquals(8, output.size(), "completion is idempotent");
    }

    @Test void continuousChangesDoNotResetDeadlineAndLaterChangesCanRefreshAgain() {
        var staging = new SectionApplicationRefresh<Integer>();
        var owner = new Object();
        var output = new ArrayList<Integer>();
        staging.defer(owner, () -> true, () -> true, 7);
        staging.advance(2, output::add);
        staging.defer(owner, () -> true, () -> true, 7);
        staging.advance(2, output::add);
        assertEquals(List.of(7), output);
        assertEquals(1, staging.diagnostics().expired());
        staging.defer(owner, () -> true, () -> true, 8);
        staging.finish(owner, output::add);
        assertEquals(List.of(7,8), output, "final dirty state is not lost after a partial flush");
    }

    @Test void removedOrReplacedUseReleasesOldPartialNotificationsNotTheNewOwners() {
        var staging = new SectionApplicationRefresh<Integer>();
        var old = new Object();
        var next = new Object();
        var current = new java.util.concurrent.atomic.AtomicReference<>(old);
        var output = new ArrayList<Integer>();
        staging.defer(old, () -> true, () -> current.get() == old, 1);
        current.set(next);
        staging.defer(next, () -> true, () -> current.get() == next, 2);
        staging.advance(4, output::add);
        assertEquals(List.of(1), output);
        staging.finish(old, output::add);
        assertEquals(1, staging.diagnostics().owners());
        staging.finish(next, output::add);
        assertEquals(List.of(1,2), output);
    }

    @Test void staleWorldAndDisconnectDiscardWithoutPublishingIntoAnotherWorld() {
        var staging = new SectionApplicationRefresh<Integer>();
        var current = new AtomicBoolean(true);
        var output = new ArrayList<Integer>();
        var owner = new Object();
        staging.defer(owner, current::get, () -> true, 1);
        current.set(false);
        staging.advance(1, output::add);
        assertTrue(output.isEmpty());
        assertEquals(1, staging.diagnostics().discarded());
        staging.defer(owner, () -> true, () -> true, 2);
        staging.clear();
        staging.finish(owner, output::add);
        staging.advance(0, output::add);
        assertTrue(output.isEmpty());
        assertEquals(0, staging.diagnostics().owners());
    }

    @Test void disablingWaitFlushesAndIncreasingItNeverExceedsFourTicks() {
        var staging = new SectionApplicationRefresh<Integer>();
        var output = new ArrayList<Integer>();
        staging.defer(new Object(), () -> true, () -> true, 1);
        staging.advance(0, output::add);
        assertEquals(List.of(1), output);
        staging.defer(new Object(), () -> true, () -> true, 2);
        for (int tick = 0; tick < 3; tick++) staging.advance(100, output::add);
        assertEquals(1, output.size());
        staging.advance(100, output::add);
        assertEquals(List.of(1,2), output);
    }

    @Test void boundedOverflowIsReturnedToCallerInsteadOfLosingOrAccumulatingNotifications() {
        var staging = new SectionApplicationRefresh<Integer>();
        var owner = new Object();
        for (int i = 0; i < SectionApplicationRefresh.MAX_SECTIONS_PER_OWNER; i++)
            assertTrue(staging.defer(owner, () -> true, () -> true, i));
        assertFalse(staging.defer(owner, () -> true, () -> true, 1000));
        assertTrue(staging.defer(owner, () -> true, () -> true, 0), "duplicates still coalesce at capacity");
        for (int i = 1; i < SectionApplicationRefresh.MAX_OWNERS; i++)
            assertTrue(staging.defer(new Object(), () -> true, () -> true, 0));
        assertFalse(staging.defer(new Object(), () -> true, () -> true, 0));
        var output = new ArrayList<Integer>();
        staging.advance(0, output::add);
        assertEquals(SectionApplicationRefresh.MAX_SECTIONS_PER_OWNER + SectionApplicationRefresh.MAX_OWNERS - 1, output.size());
        assertEquals(0, staging.diagnostics().owners());
    }

    @Test void repeatedCompleteCancelAndExpireCyclesKeepNoHistory() {
        var staging = new SectionApplicationRefresh<Integer>();
        for (int i = 0; i < 10_000; i++) {
            var owner = new Object();
            staging.defer(owner, () -> true, () -> true, i);
            if (i % 2 == 0) staging.finish(owner, value -> {});
            else staging.advance(0, value -> {});
        }
        assertEquals(0, staging.diagnostics().owners());
        assertEquals(0, staging.diagnostics().sections());
    }
}
