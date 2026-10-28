package com.reality.common.resource.manifest;

/** Owner-thread lifecycle for native reload APIs whose recovery path may leave the original
 * future incomplete. Never starts a reload and never releases a still-visible loading overlay. */
public final class ResourceReloadWatchdog {
    public enum Observation { NONE, WAITING, STALLED, FINISHED_AFTER_BAKE, ENDED_WITHOUT_BAKE }
    private long sequence, active, started, bakeAtStart;
    private boolean warned;

    public long begin(long nowNanos, long bakeRevision) {
        if (pending()) throw new IllegalStateException("A resource reload is already active");
        active = ++sequence; started = nowNanos; bakeAtStart = bakeRevision; warned = false;
        return active;
    }
    public boolean pending() { return active != 0; }
    /** A late future cannot complete a newer reload, including after watchdog recovery. */
    public boolean complete(long token) {
        if (token == 0 || token != active) return false;
        active = 0; return true;
    }
    public Observation observe(long nowNanos, boolean overlayVisible, long bakeRevision) {
        if (!pending()) return Observation.NONE;
        long elapsed = nowNanos - started;
        if (overlayVisible) {
            if (!warned && elapsed >= 60_000_000_000L) { warned = true; return Observation.STALLED; }
            return Observation.WAITING;
        }
        if (bakeRevision > bakeAtStart) { active = 0; return Observation.FINISHED_AFTER_BAKE; }
        // Allow the queued vanilla reload to establish its overlay before declaring an abort.
        if (elapsed < 2_000_000_000L) return Observation.WAITING;
        active = 0; return Observation.ENDED_WITHOUT_BAKE;
    }
}
