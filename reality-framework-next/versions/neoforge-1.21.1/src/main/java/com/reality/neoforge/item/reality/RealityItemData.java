package com.reality.neoforge.item.reality;

import com.reality.core.realityitem.RealityItemId;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Objects;
import java.util.Optional;

/**
 * Utility for persisting and reading RealityItemId on an ItemStack using DataComponents.CUSTOM_DATA.
 */
public final class RealityItemData {

    public static final String REALITY_ITEM_ID_KEY = "reality:item_id";

    private RealityItemData() {}

    public static boolean hasRealityItemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return false;
        CustomData customData = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY);
        return !customData.isEmpty() && customData.copyTag().contains(REALITY_ITEM_ID_KEY);
    }

    public static Optional<RealityItemId> getRealityItemId(ItemStack stack) {
        if (!hasRealityItemId(stack)) return Optional.empty();
        CompoundTag tag = stack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
        return readLogicalId(tag);
    }

    /**
     * Pure NBT codec used by ItemStack storage and JVM-level regression tests.
     * It deliberately tolerates legacy or manually edited malformed data.
     */
    public static Optional<RealityItemId> readLogicalId(CompoundTag tag) {
        if (tag == null || !tag.contains(REALITY_ITEM_ID_KEY)) return Optional.empty();
        String raw = tag.getString(REALITY_ITEM_ID_KEY);
        if (raw.isBlank()) return Optional.empty();
        try {
            return Optional.of(RealityItemId.parse(raw));
        } catch (IllegalArgumentException ignored) {
            return Optional.empty();
        }
    }

    public static void setRealityItemId(ItemStack stack, RealityItemId itemId) {
        Objects.requireNonNull(stack, "stack must not be null");
        Objects.requireNonNull(itemId, "itemId must not be null");
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            writeLogicalId(tag, itemId);
        });
    }

    /** Writes the logical ID without touching unrelated custom data. */
    public static void writeLogicalId(CompoundTag tag, RealityItemId itemId) {
        Objects.requireNonNull(tag, "tag must not be null");
        Objects.requireNonNull(itemId, "itemId must not be null");
        tag.putString(REALITY_ITEM_ID_KEY, itemId.asString());
    }

    public static void removeRealityItemId(ItemStack stack) {
        if (stack == null || stack.isEmpty()) return;
        CustomData.update(DataComponents.CUSTOM_DATA, stack, tag -> {
            removeLogicalId(tag);
        });
    }

    /** Removes only the Reality logical ID from a custom-data tag. */
    public static void removeLogicalId(CompoundTag tag) {
        if (tag != null) tag.remove(REALITY_ITEM_ID_KEY);
    }
}
