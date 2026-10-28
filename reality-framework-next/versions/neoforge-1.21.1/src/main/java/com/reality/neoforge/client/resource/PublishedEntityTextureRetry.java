package com.reality.neoforge.client.resource;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;

/** Content-keyed retries: unrelated tracking changes cannot replenish a bad image's budget.
 * History is bounded and fails closed when full; only an explicit manifest/reload/session
 * boundary clears it. A new image is never held behind another image's backoff. */
final class PublishedEntityTextureRetry {
    private static final long[] DELAYS = {2_000_000_000L, 10_000_000_000L};
    private static final int MAX_HISTORY = 4096;
    private record Failure(int attempts, long retryAt) {}
    private final Map<PublishedAssetResidency.Key, Failure> failures = new HashMap<>();

    boolean mayAttempt(PublishedAssetResidency.Key key, long now) {
        var failure = failures.get(key);
        return failure == null ? failures.size() < MAX_HISTORY
                : failure.attempts() <= DELAYS.length && now - failure.retryAt() >= 0;
    }

    /** Returns whether another retry remains, not whether it is already due. */
    boolean failed(PublishedAssetResidency.Key key, long now) {
        var previous = failures.get(key);
        if (previous == null && failures.size() >= MAX_HISTORY) return false;
        int attempts = previous == null ? 1 : Math.min(previous.attempts() + 1, DELAYS.length + 1);
        failures.put(key, new Failure(attempts, attempts <= DELAYS.length ? now + DELAYS[attempts - 1] : 0));
        return attempts <= DELAYS.length;
    }

    void succeeded(PublishedAssetResidency.Key key) { failures.remove(key); }
    void reset() { failures.clear(); }

    boolean due(Collection<PublishedAssetResidency.Key> wanted, long now) {
        if (failures.isEmpty()) return false;
        for (var key : wanted) {
            var failure = failures.get(key);
            if (failure != null && failure.attempts() <= DELAYS.length && now - failure.retryAt() >= 0) return true;
        }
        return false;
    }

    boolean pending(Collection<PublishedAssetResidency.Key> wanted) {
        if (failures.isEmpty()) return false;
        for (var key : wanted) {
            var failure = failures.get(key);
            if (failure != null && failure.attempts() <= DELAYS.length) return true;
        }
        return false;
    }
}
