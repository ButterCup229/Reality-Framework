package com.reality.neoforge.container.adapter;

import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.inventory.ChestMenu;
import com.reality.core.container.PersonalInventoryState;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import java.util.Optional;

/**
 * Strategy interface abstracting storage block mechanics across vanilla and modded containers.
 * <p>
 * Decouples personal container persistence from block-specific details such as:
 * - Block type identification and matching
 * - Multi-block topology (connected halves of double chests)
 * - Physical slot capacity detection
 * - Break/split semantics and item drop calculation
 * - Open/close audio and visual animations
 * - Container menu (GUI) creation
 */
public interface StorageBlockAdapter {

    /**
     * Checks whether this adapter can handle the given block state.
     */
    boolean matches(Level level, BlockPos pos, BlockState state);

    /**
     * Detects the natural physical capacity (slot count) of the block at the given position.
     */
    int getSlotCount(Level level, BlockPos pos, BlockState state);

    /**
     * If this block forms a multi-block container (e.g. double chest), returns the position
     * of the connected sibling block, if present in the world.
     */
    default Optional<BlockPos> getConnectedPos(Level level, BlockPos pos, BlockState state) {
        return Optional.empty();
    }

    /**
     * Handles dismantling of one block in a multi-block container.
     * Calculates which items should drop into the world and how surviving items should be remapped.
     */
    default PartialBreakResult handlePartialBreak(
            Level level,
            BlockPos brokenPos,
            BlockState brokenState,
            BlockPos connectedPos,
            PersonalInventoryState invState,
            boolean isCreative
    ) {
        throw new UnsupportedOperationException("Multi-block partial breaking not supported by " + getClass().getSimpleName());
    }

    /**
     * Post-processing hook invoked after a multi-block container segment has been dismantled
     * and surviving inventories have been trimmed and rebound.
     */
    default void onPostPartialBreak(Level level, BlockPos brokenPos, BlockState brokenState, BlockPos survivingPos) {}

    /**
     * Visual and audio hook invoked when a player starts accessing the container.
     */
    default void onOpen(Level level, BlockPos pos, BlockState state, Player player) {}

    /**
     * Visual and audio hook invoked when a player stops accessing the container.
     */
    default void onClose(Level level, BlockPos pos, BlockState state, Player player) {}

    /**
     * Creates the appropriate container menu for the player.
     */
    default AbstractContainerMenu createMenu(
            int windowId,
            Inventory playerInventory,
            Container container,
            Component title,
            int slotCount
    ) {
        if (slotCount <= 9) return new ChestMenu(MenuType.GENERIC_9x1, windowId, playerInventory, container, 1);
        if (slotCount <= 18) return new ChestMenu(MenuType.GENERIC_9x2, windowId, playerInventory, container, 2);
        if (slotCount <= 27) return ChestMenu.threeRows(windowId, playerInventory, container);
        if (slotCount <= 36) return new ChestMenu(MenuType.GENERIC_9x4, windowId, playerInventory, container, 4);
        if (slotCount <= 45) return new ChestMenu(MenuType.GENERIC_9x5, windowId, playerInventory, container, 5);
        return ChestMenu.sixRows(windowId, playerInventory, container);
    }

    /**
     * Priority of this adapter when matching. Higher priority adapters are checked first.
     * Default is 0. Generic fallbacks should have negative priority (e.g. -100).
     */
    default int getPriority() {
        return 0;
    }
}
