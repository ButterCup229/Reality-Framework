package com.reality.neoforge.creator.building;

import org.junit.jupiter.api.Test;
import java.util.concurrent.*;
import static org.junit.jupiter.api.Assertions.*;

class BuildingProgressMailboxTest {
    @Test void coalescesOnlySentProgressAndCanReacknowledgeAfterLoss() {
        var slot = new BuildingProgressMailbox();
        assertFalse(slot.offer(1));
        slot.sent(100);
        for (long value : new long[]{0, -1, 101, Long.MAX_VALUE}) assertFalse(slot.offer(value));
        for (int i=0; i<10000; i++) assertTrue(slot.offer(i % 100 + 1));
        assertEquals(100, slot.take());
        assertEquals(0, slot.take());
        assertTrue(slot.offer(100));
        assertEquals(100, slot.take(), "retry receives a fresh ACK without adding tasks");
        slot.sent(10);
        assertTrue(slot.offer(100), "published upper bound never moves backwards");
        assertFalse(new BuildingProgressMailbox().offer(100), "new session has no sent work");
    }

    @Test void concurrentProducersAndConsumptionDoNotLoseLatestCompletion() throws Exception {
        var slot = new BuildingProgressMailbox();
        slot.sent(20000);
        try (var workers = Executors.newFixedThreadPool(3)) {
            var start = new CountDownLatch(1);
            var a = workers.submit(() -> { start.await(); for (int i=1; i<=10000; i++) slot.offer(i); return null; });
            var b = workers.submit(() -> { start.await(); for (int i=10001; i<=20000; i++) slot.offer(i); return null; });
            var consumer = workers.submit(() -> { start.await(); long max=0; while(!a.isDone()||!b.isDone()) max=Math.max(max,slot.take()); return Math.max(max,slot.take()); });
            start.countDown(); a.get(5,TimeUnit.SECONDS); b.get(5,TimeUnit.SECONDS);
            assertEquals(20000,Math.max(consumer.get(5,TimeUnit.SECONDS),slot.take()));
        }
    }
}
