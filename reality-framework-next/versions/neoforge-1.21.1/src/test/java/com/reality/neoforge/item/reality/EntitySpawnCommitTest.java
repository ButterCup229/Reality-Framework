package com.reality.neoforge.item.reality;

import org.junit.jupiter.api.Test;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;

class EntitySpawnCommitTest {
    @Test void consumesOnlyAfterSuccessfulInsertion() {
        var consumed = new AtomicInteger();
        assertFalse(RealityEntitySpawner.commit(() -> false, consumed::incrementAndGet));
        assertEquals(0, consumed.get());
        assertTrue(RealityEntitySpawner.commit(() -> true, consumed::incrementAndGet));
        assertEquals(1, consumed.get());
    }
    @Test void insertionExceptionDoesNotConsume() {
        var consumed = new AtomicInteger();
        assertThrows(IllegalStateException.class, () -> RealityEntitySpawner.commit(
                () -> { throw new IllegalStateException("canceled"); }, consumed::incrementAndGet));
        assertEquals(0, consumed.get());
    }
}
