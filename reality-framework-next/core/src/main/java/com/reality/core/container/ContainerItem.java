package com.reality.core.container;

import java.util.Objects;
import java.util.Optional;

/**
 * Pure Java immutable data representation of an item in a container slot.
 */
public record ContainerItem(int slot, String itemId, int count, String customData) {

    public ContainerItem {
        if (slot < 0) {
            throw new IllegalArgumentException("Slot index cannot be negative: " + slot);
        }
        Objects.requireNonNull(itemId, "itemId must not be null");
        if (count <= 0) {
            throw new IllegalArgumentException("Item count must be positive: " + count);
        }
    }

    public static ContainerItem of(int slot, String itemId, int count) {
        return new ContainerItem(slot, itemId, count, null);
    }

    public static ContainerItem of(int slot, String itemId, int count, String customData) {
        return new ContainerItem(slot, itemId, count, customData);
    }

    public Optional<String> getCustomData() {
        return Optional.ofNullable(customData);
    }

    public ContainerItem withSlot(int newSlot) {
        return new ContainerItem(newSlot, this.itemId, this.count, this.customData);
    }

    public ContainerItem withCount(int newCount) {
        return new ContainerItem(this.slot, this.itemId, newCount, this.customData);
    }
}
