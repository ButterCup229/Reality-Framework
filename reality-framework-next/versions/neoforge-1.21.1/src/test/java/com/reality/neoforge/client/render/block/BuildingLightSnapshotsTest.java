package com.reality.neoforge.client.render.block;

import net.minecraft.world.level.chunk.DataLayer;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class BuildingLightSnapshotsTest {
    @Test void identicalFrozenBytesCanBeSharedAndLaterNativeMutationIsIsolated() {
        var pool = new BuildingLightSnapshots();
        var live = new DataLayer();
        live.set(2, 3, 4, 8);
        var first = pool.freeze(17L, 1, live);
        assertNotSame(live, first);
        assertSame(first, pool.freeze(17L, 1, live.copy()));
        live.set(2, 3, 4, 12);
        var changed = pool.freeze(17L, 1, live);
        assertNotSame(first, changed);
        assertEquals(8, first.get(2, 3, 4));
        assertEquals(12, changed.get(2, 3, 4));
        assertNull(pool.freeze(17L, 1, null));
    }

    @Test void compactValuesStayIndependentFromTheMutableLiveSlot() {
        var pool = new BuildingLightSnapshots();
        for (int level = 0; level < 16; level++) {
            var live = new DataLayer(level);
            var prior = pool.freeze(1L, 0, live);
            assertSame(prior, pool.freeze(2L, 1, new DataLayer(level)));
            live.set(0, 0, 0, 15 - level);
            assertTrue(prior.isDefinitelyFilledWith(level));
        }
    }
}
