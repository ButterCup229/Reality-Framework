package com.reality.neoforge.container.adapter.impl;

import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.HopperMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.HopperBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Adapter handling Minecraft Hoppers (5 slots with HopperMenu).
 */
public class HopperStorageAdapter implements StorageBlockAdapter {

    @Override
    public boolean matches(Level level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof HopperBlock;
    }

    @Override
    public int getSlotCount(Level level, BlockPos pos, BlockState state) {
        return 5;
    }

    @Override
    public AbstractContainerMenu createMenu(
            int windowId,
            Inventory playerInventory,
            Container container,
            Component title,
            int slotCount
    ) {
        return new HopperMenu(windowId, playerInventory, container);
    }

    @Override
    public int getPriority() {
        return 10;
    }
}
