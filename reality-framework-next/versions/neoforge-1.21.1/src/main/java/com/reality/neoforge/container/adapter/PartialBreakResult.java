package com.reality.neoforge.container.adapter;

import com.reality.core.container.ContainerItem;
import net.minecraft.world.item.ItemStack;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Result of partially breaking a multi-block storage structure (e.g. one half of a double chest).
 *
 * @param itemsToDrop        Items belonging to the destroyed segment that should spill into the world.
 * @param remainingItems     Items belonging to surviving segments, remapped to their new slot coordinates.
 * @param remainingSlotCount New physical capacity of the surviving container.
 */
public record PartialBreakResult(
        List<ItemStack> itemsToDrop,
        Map<Integer, ContainerItem> remainingItems,
        int remainingSlotCount
) {
    public PartialBreakResult {
        itemsToDrop = itemsToDrop != null ? List.copyOf(itemsToDrop) : Collections.emptyList();
        remainingItems = remainingItems != null ? Map.copyOf(remainingItems) : Collections.emptyMap();
        if (remainingSlotCount < 0) {
            throw new IllegalArgumentException("remainingSlotCount must be non-negative: " + remainingSlotCount);
        }
    }
}
