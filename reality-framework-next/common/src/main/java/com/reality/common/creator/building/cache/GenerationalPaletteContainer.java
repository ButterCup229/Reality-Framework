package com.reality.common.creator.building.cache;

import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/** Small registry-state cache scoped to one captured world generation. No world or GPU access. */
public final class GenerationalPaletteContainer<V> {
    public static final class Snapshot<V> {
        private final ConcurrentHashMap<String,V> values = new ConcurrentHashMap<>();
        private Snapshot() {}
        public V get(String key) { return values.get(key); }
        public int size() { return values.size(); }
    }

    private final int maxCapacity;
    private volatile Snapshot<V> current = new Snapshot<>();

    public GenerationalPaletteContainer(int maxCapacity) {
        if (maxCapacity <= 0) throw new IllegalArgumentException("maxCapacity must be positive");
        this.maxCapacity = maxCapacity;
    }

    public Snapshot<V> snapshot() { return current; }

    public synchronized void advanceGeneration() { current = new Snapshot<>(); }

    /** Generation transition and commit share one short lock; parsing happens outside it. */
    public synchronized boolean putIfCurrent(Snapshot<V> expected, String key, V value) {
        Objects.requireNonNull(expected, "snapshot");
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(value, "value");
        if (expected != current) return false;
        if (!expected.values.containsKey(key) && expected.values.size() >= maxCapacity) return false;
        expected.values.put(key, value);
        return true;
    }
}
