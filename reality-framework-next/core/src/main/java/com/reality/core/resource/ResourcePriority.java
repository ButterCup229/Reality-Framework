package com.reality.core.resource;

/**
 * Transfer priority for client resource requests.
 * Lower priority rank means higher urgency.
 */
public enum ResourcePriority {
    /**
     * Currently rendered in player's open UI or currently held in hands. Highest priority.
     */
    HELD_OR_UI(0),

    /**
     * In direct camera frustum / field of view.
     */
    VIEW(1),

    /**
     * In close proximity (e.g. within 32 blocks).
     */
    NEARBY(2),

    /**
     * Prefetching based on movement direction or common assets.
     */
    PREFETCH(3),

    /**
     * Distant or background assets.
     */
    FAR(4);

    private final int rank;

    ResourcePriority(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }

    public boolean isMoreUrgentThan(ResourcePriority other) {
        return this.rank < other.rank;
    }
}
