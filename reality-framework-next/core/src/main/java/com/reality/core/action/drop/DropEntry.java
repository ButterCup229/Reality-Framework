package com.reality.core.action.drop;

import java.util.Objects;

/**
 * Immutable entry representing a drop item candidate in a drop list.
 */
public record DropEntry(String itemId, int count) {

    public DropEntry {
        Objects.requireNonNull(itemId, "itemId must not be null");
        if (itemId.isBlank()) {
            throw new IllegalArgumentException("itemId must not be blank");
        }
        if (count <= 0) {
            throw new IllegalArgumentException("count must be positive: " + count);
        }
    }

    public DropEntry withCount(int newCount) {
        return new DropEntry(itemId, newCount);
    }

    public DropEntry withItemId(String newItemId) {
        return new DropEntry(newItemId, count);
    }
}
