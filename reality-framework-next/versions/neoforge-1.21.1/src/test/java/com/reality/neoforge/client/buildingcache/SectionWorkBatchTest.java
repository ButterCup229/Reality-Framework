package com.reality.neoforge.client.buildingcache;

import java.util.ArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class SectionWorkBatchTest {
    @Test void releasesReadyGroupsAndFlushesThePartialGroupInTheSamePass() {
        var queued = new ArrayList<Runnable>();
        var wakes = new AtomicInteger();
        var tickets = new ArrayList<SectionWorkBatch.Ticket<Integer,Integer>>();
        var batch = new SectionWorkBatch<Integer,Integer>(8, queued::add, input -> {
            assertFalse(tickets.get(input).ready());
            return input * 2;
        }, () -> true, wakes::incrementAndGet);

        for (int i=0; i<19; i++) tickets.add(batch.add(i));
        assertEquals(2, queued.size());
        batch.flush();
        batch.flush();
        assertEquals(3, queued.size());
        assertEquals(19, batch.items);
        assertEquals(3, batch.jobs);

        queued.get(2).run();
        assertEquals(1, wakes.get());
        assertTrue(tickets.get(18).ready());
        assertFalse(tickets.get(0).ready());
        queued.get(1).run();
        queued.get(0).run();
        assertEquals(3, wakes.get());
        for (int i=0; i<tickets.size(); i++) assertEquals(i*2, tickets.get(i).result());
    }

    @Test void oneFailedOrCancelledItemDoesNotDiscardTheOtherResults() {
        var queued = new ArrayList<Runnable>();
        var calls = new ArrayList<Integer>();
        var batch = new SectionWorkBatch<Integer,Integer>(8, queued::add, i -> {
            calls.add(i);
            if (i==1) throw new IllegalArgumentException();
            return i;
        }, () -> true, () -> {});
        var failed = batch.add(1);
        var cancelled = batch.add(2);
        var complete = batch.add(3);
        batch.flush();
        cancelled.cancel();
        queued.get(0).run();
        assertEquals(java.util.List.of(1,3), calls);
        assertTrue(failed.ready());
        assertNull(failed.result());
        assertNull(cancelled.result());
        assertEquals(3, complete.result());
    }

    @Test void oldGenerationAndRejectedWorkReleaseWithoutAResult() {
        var queued = new ArrayList<Runnable>();
        var current = new AtomicBoolean(true);
        var wakes = new AtomicInteger();
        var batch = new SectionWorkBatch<Integer,Integer>(8, queued::add,
                i -> { throw new AssertionError("obsolete calculation"); }, current::get, wakes::incrementAndGet);
        var obsolete = batch.add(1);
        batch.flush();
        current.set(false);
        queued.get(0).run();
        assertTrue(obsolete.ready());
        assertNull(obsolete.result());
        assertEquals(0, wakes.get());

        var rejected = new SectionWorkBatch<Integer,Integer>(8, work -> false, i -> i, () -> true, wakes::incrementAndGet);
        var solo = rejected.add(7);
        rejected.flush();
        assertTrue(solo.ready());
        assertNull(solo.result());
        assertEquals(0, rejected.jobs);
        assertEquals(0, rejected.items);
    }
}
