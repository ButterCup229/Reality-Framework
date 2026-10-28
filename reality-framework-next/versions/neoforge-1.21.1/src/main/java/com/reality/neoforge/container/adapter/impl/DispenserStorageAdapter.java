package com.reality.neoforge.container.adapter.impl;

import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.DispenserMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.DispenserBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Adapter handling Minecraft Dispensers and Droppers (9 slots with 3x3 DispenserMenu).
 */
public class DispenserStorageAdapter implements StorageBlockAdapter {

    @Override
    public boolean matches(Level level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof DispenserBlock;
    }

    @Override
    public int getSlotCount(Level level, BlockPos pos, BlockState state) {
        return 9;
    }

    @Override
    public AbstractContainerMenu createMenu(
            int windowId,
            Inventory playerInventory,
            Container container,
            Component title,
            int slotCount
    ) {
        return new DispenserMenu(windowId, playerInventory, container);
    }

    @Override
    public int getPriority() {
        return 10;
    }
}
