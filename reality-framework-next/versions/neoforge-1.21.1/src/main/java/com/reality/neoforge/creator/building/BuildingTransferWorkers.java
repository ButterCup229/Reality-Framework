package com.reality.neoforge.creator.building;

import java.util.concurrent.ThreadPoolExecutor;
import java.util.function.BooleanSupplier;

/** Owned by the game thread. Only independent, captured sections enter the pool. */
public final class BuildingTransferWorkers {
    private final int ceiling;
    private final int queuedPerWorker;
    private long lastBusyTick;

    public BuildingTransferWorkers(int logicalProcessors) {
        this(logicalProcessors, 4);
    }

    BuildingTransferWorkers(int logicalProcessors, int queuedPerWorker) {
        ceiling = Math.clamp(logicalProcessors / 4, 1, 8);
        this.queuedPerWorker = queuedPerWorker;
    }

    int desired(int queued) {
        return Math.min(ceiling, 1 + queued / queuedPerWorker);
    }

    public void beforeSubmit(ThreadPoolExecutor pool, long tick, BooleanSupplier hasHeadroom) {
        if (ceiling == 1) return;
        int queued = pool.getQueue().size();
        if (queued < queuedPerWorker) return;
        lastBusyTick = tick;
        int target = desired(queued);
        if (target > pool.getCorePoolSize() && hasHeadroom.getAsBoolean()) resize(pool, target);
    }

    public void maintain(ThreadPoolExecutor pool, long tick, BooleanSupplier hasHeadroom) {
        if (pool.getCorePoolSize() > 1 && (!hasHeadroom.getAsBoolean()
                || (pool.getQueue().isEmpty() && tick - lastBusyTick >= 20))) {
            resize(pool, 1);
        } else {
            beforeSubmit(pool, tick, hasHeadroom);
        }
    }

    private static void resize(ThreadPoolExecutor pool, int target) {
        // A full queue may admit threads up to maximumPoolSize, even if corePoolSize is one.
        if (target > pool.getCorePoolSize()) {
            pool.setMaximumPoolSize(target);
            pool.setCorePoolSize(target);
        } else {
            pool.setCorePoolSize(target);
            pool.setMaximumPoolSize(target);
        }
    }
}
