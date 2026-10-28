package com.reality.neoforge.container.adapter.impl;

import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import net.minecraft.world.inventory.MenuType;

/**
 * Universal fallback adapter that dynamically inspects any BlockEntity implementing
 * Minecraft's {@link Container} interface.
 * <p>
 * Ensures seamless compatibility with modded storage blocks (e.g. Iron Chests, Sophisticated Storage,
 * modded machines/drawers) out-of-the-box.
 */
public class GenericStorageAdapter implements StorageBlockAdapter {

    @Override
    public boolean matches(Level level, BlockPos pos, BlockState state) {
        if (level == null || pos == null) {
            return false;
        }
        BlockEntity be = level.getBlockEntity(pos);
        return be instanceof Container;
    }

    @Override
    public int getSlotCount(Level level, BlockPos pos, BlockState state) {
        if (level != null && pos != null) {
            BlockEntity be = level.getBlockEntity(pos);
            if (be instanceof Container container) {
                int size = container.getContainerSize();
                if (size > 0) {
                    return size;
                }
            }
        }
        return 27;
    }

    @Override
    public AbstractContainerMenu createMenu(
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

    @Override
    public int getPriority() {
        return -100; // Fallback priority
    }
}
