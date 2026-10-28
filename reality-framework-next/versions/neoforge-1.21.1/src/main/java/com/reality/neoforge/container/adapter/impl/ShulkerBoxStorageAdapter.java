package com.reality.neoforge.container.adapter.impl;

import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ShulkerBoxBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Adapter handling Shulker Boxes (27 slots, blockEvent animation, and shulker box audio).
 */
public class ShulkerBoxStorageAdapter implements StorageBlockAdapter {

    @Override
    public boolean matches(Level level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof ShulkerBoxBlock;
    }

    @Override
    public int getSlotCount(Level level, BlockPos pos, BlockState state) {
        return 27;
    }

    @Override
    public void onOpen(Level level, BlockPos pos, BlockState state, Player player) {
        level.blockEvent(pos, state.getBlock(), 1, 1);
        level.playSound(null, pos, SoundEvents.SHULKER_BOX_OPEN, SoundSource.BLOCKS, 0.5f, level.random.nextFloat() * 0.1f + 0.9f);
    }

    @Override
    public void onClose(Level level, BlockPos pos, BlockState state, Player player) {
        level.blockEvent(pos, state.getBlock(), 1, 0);
        level.playSound(null, pos, SoundEvents.SHULKER_BOX_CLOSE, SoundSource.BLOCKS, 0.5f, level.random.nextFloat() * 0.1f + 0.9f);
    }

    @Override
    public AbstractContainerMenu createMenu(
            int windowId,
            Inventory playerInventory,
            Container container,
            Component title,
            int slotCount
    ) {
        return ChestMenu.threeRows(windowId, playerInventory, container);
    }

    @Override
    public int getPriority() {
        return 10;
    }
}
