package com.reality.core.container;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * Isolated per-player state for a specific container.
 * <p>
 * Ensures player A and player B accessing the same {@link ContainerId} receive
 * distinct, isolated item states without cross-contamination.
 */
public final class PersonalInventoryState {

    private final ContainerId containerId;
    private final UUID playerId;
    private final int slotCount;
    private final Map<Integer, ContainerItem> items;
    private long lastModified;

    public PersonalInventoryState(ContainerId containerId, UUID playerId, int slotCount) {
        this(containerId, playerId, slotCount, Collections.emptyMap(), System.currentTimeMillis());
    }

    public PersonalInventoryState(ContainerId containerId, UUID playerId, int slotCount, Map<Integer, ContainerItem> initialItems, long lastModified) {
        this.containerId = Objects.requireNonNull(containerId, "containerId must not be null");
        this.playerId = Objects.requireNonNull(playerId, "playerId must not be null");
        if (slotCount <= 0) {
            throw new IllegalArgumentException("slotCount must be positive: " + slotCount);
        }
        this.slotCount = slotCount;
        this.items = new HashMap<>();
        if (initialItems != null) {
            for (Map.Entry<Integer, ContainerItem> entry : initialItems.entrySet()) {
                int slot = entry.getKey();
                if (slot >= 0 && slot < slotCount && entry.getValue() != null) {
                    this.items.put(slot, entry.getValue().withSlot(slot));
                }
            }
        }
        this.lastModified = lastModified;
    }

    public ContainerId getContainerId() {
        return containerId;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    public int getSlotCount() {
        return slotCount;
    }

    public long getLastModified() {
        return lastModified;
    }

    public synchronized Optional<ContainerItem> getItem(int slot) {
        validateSlot(slot);
        return Optional.ofNullable(items.get(slot));
    }

    public synchronized void setItem(int slot, ContainerItem item) {
        validateSlot(slot);
        if (item == null) {
            items.remove(slot);
        } else {
            items.put(slot, item.withSlot(slot));
        }
        this.lastModified = System.currentTimeMillis();
    }

    public synchronized Optional<ContainerItem> removeItem(int slot) {
        validateSlot(slot);
        ContainerItem removed = items.remove(slot);
        if (removed != null) {
            this.lastModified = System.currentTimeMillis();
        }
        return Optional.ofNullable(removed);
    }

    public synchronized void clear() {
        if (!items.isEmpty()) {
            items.clear();
            this.lastModified = System.currentTimeMillis();
        }
    }

    public synchronized boolean isEmpty() {
        return items.isEmpty();
    }

    public synchronized Map<Integer, ContainerItem> getItems() {
        return Collections.unmodifiableMap(new HashMap<>(items));
    }

    public synchronized PersonalInventoryState copy() {
        return new PersonalInventoryState(containerId, playerId, slotCount, items, lastModified);
    }

    private void validateSlot(int slot) {
        if (slot < 0 || slot >= slotCount) {
            throw new IndexOutOfBoundsException("Slot index out of bounds: " + slot + " (allowed: 0.." + (slotCount - 1) + ")");
        }
    }
}
