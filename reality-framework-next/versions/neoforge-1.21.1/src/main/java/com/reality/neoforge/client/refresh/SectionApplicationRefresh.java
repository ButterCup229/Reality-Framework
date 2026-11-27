package com.reality.neoforge.client.refresh;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Client-thread-only, bounded notification staging. Never owns world data or a worker future.
 * Completion/cancellation is observed via the existing owner's identity, not a new task protocol.
 */
final class SectionApplicationRefresh<K> {
    static final int MAX_OWNERS = 128, MAX_SECTIONS_PER_OWNER = 128;
    private static final class Pending<K> {
        final BooleanSupplier sameWorld, stillApplying;
        final long firstTick;
        final LinkedHashSet<K> sections = new LinkedHashSet<>();
        Pending(BooleanSupplier sameWorld, BooleanSupplier stillApplying, long tick) {
            this.sameWorld = sameWorld;
            this.stillApplying = stillApplying;
            firstTick = tick;
        }
    }

    private final Map<Object, Pending<K>> pending = new LinkedHashMap<>();
    private long tick, coalesced, released, expired, discarded;

    boolean defer(Object owner, BooleanSupplier sameWorld, BooleanSupplier stillApplying, K section) {
        Objects.requireNonNull(owner);
        Objects.requireNonNull(section);
        var entry = pending.get(owner);
        if (entry == null) {
            if (pending.size() >= MAX_OWNERS) return false; // caller dispatches normally
            entry = new Pending<>(Objects.requireNonNull(sameWorld), Objects.requireNonNull(stillApplying), tick);
            pending.put(owner, entry);
        }
        if (entry.sections.contains(section)) {
            coalesced++;
            return true; // importantly: do NOT reset the first-dirty deadline
        }
        if (entry.sections.size() >= MAX_SECTIONS_PER_OWNER) return false;
        entry.sections.add(section);
        return true;
    }

    void finish(Object owner, Consumer<K> enqueue) {
        var entry = pending.remove(owner);
        if (entry != null) release(entry, enqueue);
    }

    void advance(int maximumWaitTicks, Consumer<K> enqueue) {
        tick++;
        int wait = Math.clamp(maximumWaitTicks, 0, 4);
        var iterator = pending.entrySet().iterator();
        while (iterator.hasNext()) {
            var entry = iterator.next().getValue();
            if (!entry.sameWorld.getAsBoolean()) {
                iterator.remove();
                discarded++;
            } else if (!entry.stillApplying.getAsBoolean() || tick - entry.firstTick >= wait) {
                iterator.remove();
                if (entry.stillApplying.getAsBoolean() && tick - entry.firstTick >= wait) expired++;
                released++;
                entry.sections.forEach(enqueue);
            }
        }
    }

    private void release(Pending<K> entry, Consumer<K> enqueue) {
        if (entry.sameWorld.getAsBoolean()) {
            released++;
            entry.sections.forEach(enqueue);
        } else discarded++;
    }

    record Diagnostics(int owners, int sections, long coalesced, long released, long expired, long discarded) {}
    boolean hasOwners() { return !pending.isEmpty(); }
    Diagnostics diagnostics() {
        return new Diagnostics(pending.size(), pending.values().stream().mapToInt(e -> e.sections.size()).sum(),
                coalesced, released, expired, discarded);
    }

    void clear() {
        pending.clear();
        tick = coalesced = released = expired = discarded = 0;
    }
}
