package com.reality.neoforge.client.refresh;

import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

/** Monotonic logical ticks; only recent actual dispatches are retained, not every loaded section. */
final class RefreshRateGate<K> {
    private final Map<K, Long> until = new HashMap<>();
    private final TreeMap<Long, Map<K, Long>> expiry = new TreeMap<>();
    private long tick;

    void advance() {
        tick++;
        while (!expiry.isEmpty() && expiry.firstKey() <= tick) {
            expiry.pollFirstEntry().getValue().forEach((key, value) -> until.remove(key, value));
        }
    }
    boolean ready(K key) { return until.getOrDefault(key, 0L) <= tick; }
    void dispatched(K key, int interval) {
        long end = tick + Math.clamp(interval, 1, 20);
        until.put(key, end);
        expiry.computeIfAbsent(end, ignored -> new HashMap<>()).put(key, end);
    }
    void clear() { until.clear(); expiry.clear(); tick = 0; }
    int size() { return until.size(); }
}
