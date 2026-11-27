package com.reality.neoforge.creator.building;

import java.util.concurrent.atomic.AtomicLong;

/** One cumulative completion slot per connection. Network threads never enqueue game tasks.
 * Only the server thread publishes sent sequences and consumes receipts before sending more work. */
final class BuildingProgressMailbox {
    private volatile long sentThrough;
    private final AtomicLong pending = new AtomicLong();

    void sent(long sequence) { sentThrough = Math.max(sentThrough, sequence); }

    boolean offer(long sequence) {
        if (sequence <= 0 || sequence > sentThrough) return false;
        pending.accumulateAndGet(sequence, Math::max);
        return true;
    }

    // getAndSet cannot lose a newer receipt arriving while the main thread consumes the old one.
    // A repeated receipt remains eligible for ACK, including recovery after a lost ACK.
    long take() { return pending.getAndSet(0); }
}
