package com.reality.common.creator.editor;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class EditorTransfersTest {
    private static final EditorTransfers.Messages M = new EditorTransfers.Messages("busy", "full", "missing");
    private static final byte[] DATA = {1, 2, 3};

    @Test void completedTransfersReleaseSlotsAndKeepBytes() {
        var pool = new EditorTransfers<String>(1);
        var peer = UUID.randomUUID();
        var id = UUID.randomUUID();
        assertTrue(pool.accept(peer, "media", id, 5, 0, 2, DATA, 0, M).isEmpty());
        assertArrayEquals(new byte[]{1,2,3,1,2,3}, pool.accept(peer, "media", id, 5, 1, 2, DATA, 1, M).orElseThrow());
        assertEquals(0, pool.size());
        assertArrayEquals(DATA, pool.accept(peer, "instance", UUID.randomUUID(), 6, 0, 1, DATA, 2, M).orElseThrow());
    }

    @Test void differentOperationsCannotShareOneUploadEvenWithTheSameRequestId() {
        var pool = new EditorTransfers<String>(2);
        var peer = UUID.randomUUID();
        var other = UUID.randomUUID();
        var id = UUID.randomUUID();
        pool.accept(peer, "media", id, 0, 0, 2, DATA, 0, M);
        pool.accept(other, "instance", id, 0, 0, 2, DATA, 0, M);
        var error = assertThrows(IllegalStateException.class,
                () -> pool.accept(peer, "instance", id, 0, 1, 2, DATA, 1, M));
        assertTrue(error.getMessage().contains("传输操作已变化"));
        assertEquals(1, pool.size());
        assertTrue(pool.accept(other, "instance", id, 0, 1, 2, DATA, 2, M).isPresent());
    }

    @Test void capacityExpiryLogoutAndStopReleaseOnlyTheirOwnState() {
        var pool = new EditorTransfers<String>(1);
        var peer = UUID.randomUUID();
        var other = UUID.randomUUID();
        var id = UUID.randomUUID();
        pool.accept(peer, "save", id, 1, 0, 2, DATA, 0, M);
        assertEquals("full", assertThrows(IllegalStateException.class,
                () -> pool.accept(other, "save", id, 1, 0, 2, DATA, 1, M)).getMessage());
        assertEquals(1, pool.size());
        pool.expire(30_000); assertEquals(1, pool.size());
        pool.expire(30_001); assertEquals(0, pool.size());
        assertEquals("missing", assertThrows(IllegalStateException.class,
                () -> pool.accept(peer, "save", id, 1, 1, 2, DATA, 30_002, M)).getMessage());
        pool.accept(peer, "save", id, 2, 0, 2, DATA, 31_000, M);
        pool.remove(peer); assertEquals(0, pool.size());
        pool.accept(other, "save", id, 3, 0, 2, DATA, 31_000, M);
        pool.clear(); assertEquals(0, pool.size());
    }

    @Test void invalidOrderOrVersionDiscardsPartialData() {
        for (boolean revisionMismatch : new boolean[]{true, false}) {
            var pool = new EditorTransfers<String>(1);
            var peer = UUID.randomUUID();
            var id = UUID.randomUUID();
            pool.accept(peer, "save", id, 1, 0, 3, DATA, 0, M);
            assertThrows(IllegalStateException.class, () -> pool.accept(peer, "save", id,
                    revisionMismatch ? 2 : 1, revisionMismatch ? 1 : 2, 3, DATA, 1, M));
            assertEquals(0, pool.size());
        }
    }
}
