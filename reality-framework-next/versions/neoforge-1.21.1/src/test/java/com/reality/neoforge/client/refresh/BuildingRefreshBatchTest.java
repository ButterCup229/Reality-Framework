package com.reality.neoforge.client.refresh;

import net.minecraft.core.SectionPos;
import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import static org.junit.jupiter.api.Assertions.*;

class BuildingRefreshBatchTest {
    @Test void matchingBoundaryControlsNotificationCoalescing() {
        var batch = new BuildingRefreshBatch.State();
        var world = new Object();
        assertFalse(batch.receiving(world));
        batch.boundary(world, 1, true);
        assertTrue(batch.receiving(world));
        batch.boundary(world, 1, false);
        assertFalse(batch.receiving(world));
    }

    @Test void staleEndDoesNotCloseANewerBatch() {
        var batch = new BuildingRefreshBatch.State();
        var world = new Object();
        batch.boundary(world, 1, true);
        batch.boundary(world, 2, true);
        batch.boundary(world, 1, false);
        assertTrue(batch.receiving(world));
        batch.boundary(world, 2, false);
        assertFalse(batch.receiving(world));
    }

    @Test void duplicateAndStaleBeginsDoNotReopenCompletedBatches() {
        var batch = new BuildingRefreshBatch.State();
        var world = new Object();
        batch.boundary(world, 2, true);
        batch.boundary(world, 2, false);
        batch.boundary(world, 2, true);
        batch.boundary(world, 1, true);
        assertFalse(batch.receiving(world));
        batch.boundary(world, 3, true);
        assertTrue(batch.receiving(world));
    }

    @Test void futureEndDoesNotCloseTheCurrentBatch() {
        var batch = new BuildingRefreshBatch.State();
        var world = new Object();
        batch.boundary(world, 1, true);
        batch.boundary(world, 2, false);
        assertTrue(batch.receiving(world));
    }

    @Test void worldReplacementSeparatesVersionsAndNotifications() {
        var batch = new BuildingRefreshBatch.State();
        var first = new Object();
        var second = new Object();
        batch.boundary(first, 100, true);
        assertFalse(batch.receiving(second));
        batch.boundary(second, 1, true);
        assertTrue(batch.receiving(second));
        assertFalse(batch.receiving(first));
        batch.boundary(second, 1, false);
        assertFalse(batch.receiving(second));
    }

    @Test void disconnectClearsReceivingAndAcceptsANewSessionVersion() {
        var batch = new BuildingRefreshBatch.State();
        var world = new Object();
        batch.boundary(world, 100, true);
        batch.clear();
        assertFalse(batch.receiving(world));
        batch.boundary(world, 1, true);
        assertTrue(batch.receiving(world));
    }

    @Test void missingWorldAndInvalidVersionsDoNotStartReceiving() {
        var batch = new BuildingRefreshBatch.State();
        var world = new Object();
        batch.boundary(null, 1, true);
        batch.boundary(world, 0, true);
        batch.boundary(world, -1, true);
        assertFalse(batch.receiving(null));
        assertFalse(batch.receiving(world));
    }

    @Test void progressiveQueueDrainsWhileTheBuildingBatchIsStillReceiving() throws Exception {
        var field = BuildingRefreshBatch.class.getDeclaredField("STATE");
        field.setAccessible(true);
        var batch = (BuildingRefreshBatch.State) field.get(null);
        batch.clear();
        var world = new Object();
        batch.boundary(world, 1, true);
        var service = BlockVisualRefreshService.getInstance();
        service.clear();
        try {
            var section = SectionPos.of(0, 4, 0);
            service.beginBuildingBatch();
            try {
                assertTrue(service.captureBuildingDirty(section.x(), section.y(), section.z()));
                assertTrue(service.captureBuildingDirty(section.x(), section.y(), section.z()));
            } finally {
                service.endBuildingBatch();
            }
            var dispatched = new ArrayList<SectionPos>();
            service.processScheduled(16, 1_000_000, null, ignored -> true, ignored -> true,
                    dispatched::add, () -> 0);
            assertEquals(java.util.List.of(section), dispatched);
            assertTrue(batch.receiving(world), "No END or whole-scene-ready barrier is needed");
        } finally {
            service.clear();
            batch.clear();
        }
    }
}
