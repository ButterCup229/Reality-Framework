package com.reality.neoforge.client.buildingcache;

import java.util.function.LongConsumer;

/** Client-thread cumulative receipt. At most one pending sequence, independent of control queues. */
final class CacheProgressReceipt {
    private long latest, acknowledged, retryAt;
    private int attempts;

    void completed(long sequence, long tick, LongConsumer send) {
        if (sequence > latest) {
            latest = sequence;
            attempts = 0;
            retryAt = 0;
        }
        if (latest <= acknowledged || tick < retryAt) return;
        send.accept(latest);
        retryAt = tick + (20L << Math.min(3, attempts));
        attempts = Math.min(3, attempts + 1);
    }

    void acknowledge(long sequence) {
        if (sequence > 0 && sequence <= latest) acknowledged = Math.max(acknowledged, sequence);
    }

    void clear() { latest = acknowledged = retryAt = 0; attempts = 0; }
}
