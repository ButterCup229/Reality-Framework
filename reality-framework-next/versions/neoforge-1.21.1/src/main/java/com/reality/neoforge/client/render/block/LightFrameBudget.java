package com.reality.neoforge.client.render.block;

import java.util.IdentityHashMap;
import java.util.function.LongSupplier;

/** Client-thread accounting shared by tick repairs and rendering within one frame.
 * A layer cannot claim a fresh allowance on every invocation. Deadlines are soft:
 * one native node, propagation entry, or storage publication is indivisible. */
public final class LightFrameBudget {
    private final LongSupplier clock;
    private final long frameNanos, layerNanos;
    private final IdentityHashMap<Object, Long> layers = new IdentityHashMap<>();
    private Object world;
    private long spent, epoch;

    public LightFrameBudget(LongSupplier clock, long frameNanos, long layerNanos) {
        if (frameNanos <= 0 || layerNanos <= 0) throw new IllegalArgumentException("Positive light budget required");
        this.clock = clock; this.frameNanos = frameNanos; this.layerNanos = layerNanos;
    }

    static LightFrameBudget untimed(LongSupplier clock) {
        return new LightFrameBudget(clock, Long.MAX_VALUE, Long.MAX_VALUE);
    }

    public void beginFrame(Object currentWorld) {
        world = currentWorld; spent = 0; layers.clear(); epoch++;
    }

    public Ticket open(Object currentWorld, Object layer) {
        return open(currentWorld, layer, false);
    }

    public Ticket open(Object currentWorld, Object layer, boolean peerIdle) {
        if (currentWorld != world) beginFrame(currentWorld);
        // Borrow half the spare allowance; leave frame time for visible mesh updates.
        if (frameNanos == Long.MAX_VALUE) return openUncapped(currentWorld, layer);
        long ceiling = peerIdle ? layerNanos + Math.max(0, frameNanos - layerNanos) / 2 : layerNanos;
        long remaining = Math.min(frameNanos - spent, ceiling - layers.getOrDefault(layer, 0L));
        return new Ticket(layer, epoch, clock.getAsLong(), Math.max(0, remaining));
    }

    Ticket openUncapped(Object currentWorld, Object layer) {
        if (currentWorld != world) beginFrame(currentWorld);
        return new Ticket(layer, epoch, clock.getAsLong(), Long.MAX_VALUE);
    }

    public final class Ticket implements AutoCloseable {
        private final Object layer;
        private final long generation, start, allowance;
        private int steps;
        private boolean closed, exhausted;
        private long elapsed;
        private Ticket(Object layer, long generation, long start, long allowance) {
            this.layer = layer; this.generation = generation; this.start = start; this.allowance = allowance;
        }
        public boolean available() { return allowance > 0 && !closed; }
        public boolean step() {
            if (!available() || exhausted) return false;
            if (allowance == Long.MAX_VALUE) return true;
            // Clock checks are amortized; never stop between the position and metadata
            // longs of one vanilla propagation entry.
            if ((steps++ & 31) == 0 && clock.getAsLong() - start >= allowance) exhausted = true;
            return !exhausted;
        }
        @Override public void close() {
            if (closed) return;
            closed = true;
            if (generation != epoch) return;
            elapsed = Math.max(0, clock.getAsLong() - start);
            if (frameNanos != Long.MAX_VALUE) {
                spent += elapsed;
                layers.merge(layer, elapsed, Long::sum);
            }
        }
        public long elapsedNanos() { return elapsed; }
    }
}
