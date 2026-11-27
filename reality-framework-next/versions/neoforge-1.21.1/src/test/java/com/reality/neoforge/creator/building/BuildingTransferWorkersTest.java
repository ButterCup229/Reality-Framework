package com.reality.neoforge.creator.building;

import org.junit.jupiter.api.Test;

import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import static org.junit.jupiter.api.Assertions.*;

class BuildingTransferWorkersTest {
    @Test void scalesWithHardwareAndQueuedIndependentJobs() {
        assertEquals(1, new BuildingTransferWorkers(4).desired(40));
        assertEquals(2, new BuildingTransferWorkers(8).desired(40));
        var large = new BuildingTransferWorkers(24);
        assertEquals(1, large.desired(3));
        assertEquals(3, large.desired(8));
        assertEquals(6, large.desired(32));
        assertEquals(8, new BuildingTransferWorkers(64).desired(128));
        var encoder = new BuildingTransferWorkers(24, 2);
        assertEquals(1, encoder.desired(1));
        assertEquals(2, encoder.desired(2));
        assertEquals(6, encoder.desired(32));
    }

    @Test void independentJobsCanStartBeforeTheOldestCompletes() throws InterruptedException {
        var allocation = new BuildingTransferWorkers(24);
        var release = new CountDownLatch(1);
        var started = new CountDownLatch(3);
        var finished = new CountDownLatch(13);
        var pool = new ThreadPoolExecutor(1, 1, 1, TimeUnit.SECONDS, new ArrayBlockingQueue<>(32));
        try {
            for (int i=0; i<13; i++) pool.execute(() -> {
                started.countDown();
                try { release.await(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
                finally { finished.countDown(); }
            });
            allocation.beforeSubmit(pool, 10, () -> false);
            assertEquals(1, pool.getMaximumPoolSize());
            allocation.beforeSubmit(pool, 11, () -> true);
            assertTrue(started.await(5, TimeUnit.SECONDS));
            assertTrue(pool.getLargestPoolSize() >= 3);
            allocation.maintain(pool, 15, () -> false);
            assertEquals(1, pool.getCorePoolSize());
            assertEquals(1, pool.getMaximumPoolSize());
            release.countDown();
            assertTrue(finished.await(5, TimeUnit.SECONDS));
        } finally {
            release.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
    }
}
