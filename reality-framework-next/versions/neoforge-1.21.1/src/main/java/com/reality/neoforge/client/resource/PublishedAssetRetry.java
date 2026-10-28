package com.reality.neoforge.client.resource;

/** Bounded owner-thread recovery for a single desired asset revision. A failed load is
 * retryable, not a successfully installed set. No timers, IO, or reloads live here. */
final class PublishedAssetRetry {
    private static final long[] DELAYS = {2_000_000_000L, 10_000_000_000L};
    private int failures;
    private long retryAt;
    private boolean pending;

    boolean failed(long now) {
        failures++;
        pending = failures <= DELAYS.length;
        if (pending) retryAt = now + DELAYS[failures - 1];
        return pending;
    }
    boolean due(long now) { return pending && now - retryAt >= 0; }
    boolean pending() { return pending; }
    void started() { pending = false; }
    void reset() { failures = 0; pending = false; }
}
