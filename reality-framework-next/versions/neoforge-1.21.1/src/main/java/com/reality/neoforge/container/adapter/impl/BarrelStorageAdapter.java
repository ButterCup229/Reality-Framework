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
import net.minecraft.world.level.block.BarrelBlock;
import net.minecraft.world.level.block.state.BlockState;

/**
 * Adapter handling Minecraft Barrels (27 slots, OPEN property toggle, and barrel audio).
 */
public class BarrelStorageAdapter implements StorageBlockAdapter {

    @Override
    public boolean matches(Level level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof BarrelBlock;
    }

    @Override
    public int getSlotCount(Level level, BlockPos pos, BlockState state) {
        return 27;
    }

    @Override
    public void onOpen(Level level, BlockPos pos, BlockState state, Player player) {
        if (state.hasProperty(BarrelBlock.OPEN) && !state.getValue(BarrelBlock.OPEN)) {
            level.setBlock(pos, state.setValue(BarrelBlock.OPEN, true), 3);
        }
        level.playSound(null, pos, SoundEvents.BARREL_OPEN, SoundSource.BLOCKS, 0.5f, level.random.nextFloat() * 0.1f + 0.9f);
    }

    @Override
    public void onClose(Level level, BlockPos pos, BlockState state, Player player) {
        BlockState currentState = level.getBlockState(pos);
        if (currentState.is(state.getBlock()) && currentState.hasProperty(BarrelBlock.OPEN) && currentState.getValue(BarrelBlock.OPEN)) {
            level.setBlock(pos, currentState.setValue(BarrelBlock.OPEN, false), 3);
        }
        level.playSound(null, pos, SoundEvents.BARREL_CLOSE, SoundSource.BLOCKS, 0.5f, level.random.nextFloat() * 0.1f + 0.9f);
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
