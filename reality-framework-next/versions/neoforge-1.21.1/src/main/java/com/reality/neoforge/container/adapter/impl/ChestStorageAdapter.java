package com.reality.neoforge.container.adapter.impl;

import com.reality.core.container.ContainerItem;
import com.reality.core.container.PersonalInventoryState;
import com.reality.neoforge.container.PersonalContainerInventory;
import com.reality.neoforge.container.adapter.PartialBreakResult;
import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.network.chat.Component;
import net.minecraft.sounds.SoundEvents;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.Container;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ChestMenu;
import net.minecraft.world.inventory.MenuType;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.block.state.properties.ChestType;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Adapter handling Minecraft Chests and Trapped Chests, including multi-block double chest fusion,
 * half-split dismantle mechanics, and lid opening/closing block events.
 */
public class ChestStorageAdapter implements StorageBlockAdapter {

    @Override
    public boolean matches(Level level, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof ChestBlock;
    }

    @Override
    public int getSlotCount(Level level, BlockPos pos, BlockState state) {
        if (level != null && pos != null && state != null) {
            if (getConnectedPos(level, pos, state).isPresent()) {
                return 54;
            }
            return 27;
        }
        if (state != null && state.hasProperty(ChestBlock.TYPE)) {
            ChestType type = state.getValue(ChestBlock.TYPE);
            if (type != ChestType.SINGLE) {
                return 54;
            }
        }
        return 27;
    }

    @Override
    public Optional<BlockPos> getConnectedPos(Level level, BlockPos pos, BlockState state) {
        if (!state.hasProperty(ChestBlock.TYPE)) {
            return Optional.empty();
        }
        ChestType type = state.getValue(ChestBlock.TYPE);
        if (type == ChestType.SINGLE) {
            return Optional.empty();
        }
        Direction dir = ChestBlock.getConnectedDirection(state);
        BlockPos connectedPos = pos.relative(dir);
        // Inspection and neighbor queries must never load an adjacent chunk merely to check identity.
        if (!level.hasChunkAt(connectedPos)) return Optional.empty();
        BlockState connectedState = level.getBlockState(connectedPos);
        if (connectedState.getBlock() == state.getBlock()) {
            return Optional.of(connectedPos);
        }
        return Optional.empty();
    }

    @Override
    public PartialBreakResult handlePartialBreak(
            Level level,
            BlockPos brokenPos,
            BlockState brokenState,
            BlockPos connectedPos,
            PersonalInventoryState invState,
            boolean isCreative
    ) {
        ChestType chestType = brokenState.hasProperty(ChestBlock.TYPE)
                ? brokenState.getValue(ChestBlock.TYPE)
                : ChestType.SINGLE;

        boolean isFirstHalf = (chestType == ChestType.RIGHT);
        List<ItemStack> itemsToDrop = new ArrayList<>();
        Map<Integer, ContainerItem> remainingItems = new HashMap<>();

        for (Map.Entry<Integer, ContainerItem> entry : invState.getItems().entrySet()) {
            int slot = entry.getKey();
            ContainerItem item = entry.getValue();

            if (isFirstHalf) {
                // Broken half is RIGHT (slots 0..26) -> these items drop
                if (slot >= 0 && slot < 27) {
                    if (!isCreative) {
                        ItemStack stack = PersonalContainerInventory.toItemStack(item, level != null ? level.registryAccess() : null);
                        if (!stack.isEmpty()) {
                            itemsToDrop.add(stack);
                        }
                    }
                } else if (slot >= 27 && slot < 54) {
                    // Surviving half was LEFT (slots 27..53) -> shift down to 0..26
                    int newSlot = slot - 27;
                    remainingItems.put(newSlot, item.withSlot(newSlot));
                }
            } else {
                // Broken half is LEFT (slots 27..53) -> these items drop
                if (slot >= 27 && slot < 54) {
                    if (!isCreative) {
                        ItemStack stack = PersonalContainerInventory.toItemStack(item, level != null ? level.registryAccess() : null);
                        if (!stack.isEmpty()) {
                            itemsToDrop.add(stack);
                        }
                    }
                } else if (slot >= 0 && slot < 27) {
                    // Surviving half was RIGHT (slots 0..26) -> keep at 0..26
                    remainingItems.put(slot, item);
                }
            }
        }

        return new PartialBreakResult(itemsToDrop, remainingItems, 27);
    }

    @Override
    public void onPostPartialBreak(Level level, BlockPos brokenPos, BlockState brokenState, BlockPos survivingPos) {
        if (level == null || survivingPos == null) {
            return;
        }
        BlockState survivingState = level.getBlockState(survivingPos);
        if (survivingState.getBlock() instanceof ChestBlock && survivingState.hasProperty(ChestBlock.TYPE)) {
            if (survivingState.getValue(ChestBlock.TYPE) != ChestType.SINGLE) {
                level.setBlock(survivingPos, survivingState.setValue(ChestBlock.TYPE, ChestType.SINGLE), 3);
            }
        }
    }

    @Override
    public void onOpen(Level level, BlockPos pos, BlockState state, Player player) {
        triggerLidEvent(level, pos, state, true);
        level.playSound(null, pos, SoundEvents.CHEST_OPEN, SoundSource.BLOCKS, 0.5f, level.random.nextFloat() * 0.1f + 0.9f);
    }

    @Override
    public void onClose(Level level, BlockPos pos, BlockState state, Player player) {
        triggerLidEvent(level, pos, state, false);
        level.playSound(null, pos, SoundEvents.CHEST_CLOSE, SoundSource.BLOCKS, 0.5f, level.random.nextFloat() * 0.1f + 0.9f);
    }

    private void triggerLidEvent(Level level, BlockPos pos, BlockState state, boolean open) {
        level.blockEvent(pos, state.getBlock(), 1, open ? 1 : 0);
        getConnectedPos(level, pos, state).ifPresent(connectedPos -> {
            BlockState connectedState = level.getBlockState(connectedPos);
            level.blockEvent(connectedPos, connectedState.getBlock(), 1, open ? 1 : 0);
        });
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
        return 10;
    }
}
