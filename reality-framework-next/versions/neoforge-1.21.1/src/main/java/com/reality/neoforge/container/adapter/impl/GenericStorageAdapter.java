package com.reality.neoforge.container.adapter.impl;

import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.world.Container;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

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
    public int getPriority() {
        return -100; // Fallback priority
    }
}
