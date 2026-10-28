package com.reality.neoforge.container;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.reality.common.container.PersonalContainerManager;
import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerItem;
import com.reality.core.container.PersonalInventoryState;
import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import com.reality.neoforge.container.adapter.StorageBlockAdapterRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.core.HolderLookup;
import net.minecraft.core.component.DataComponents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.nbt.TagParser;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.SimpleContainer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;

import java.io.IOException;
import java.util.Objects;
import java.util.Optional;

/**
 * Server-side Minecraft Container implementation backed by a player's
 * isolated {@link PersonalInventoryState}.
 */
public class PersonalContainerInventory extends SimpleContainer {

    private final ContainerId containerId;
    private final Player player;
    private final PersonalContainerManager manager;
    private final PersonalInventoryState state;
    private final Level level;
    private final BlockPos physicalPos;
    private final net.minecraft.world.level.block.Block originalBlock;
    private boolean suppressCommit = false;

    public PersonalContainerInventory(
            ContainerId containerId,
            Player player,
            PersonalContainerManager manager,
            PersonalInventoryState state,
            Level level,
            BlockPos physicalPos
    ) {
        super(state.getSlotCount());
        this.containerId = Objects.requireNonNull(containerId, "containerId must not be null");
        this.player = player;
        this.manager = Objects.requireNonNull(manager, "manager must not be null");
        this.state = Objects.requireNonNull(state, "state must not be null");
        this.level = level;
        this.physicalPos = physicalPos;
        this.originalBlock = level != null && physicalPos != null ? level.getBlockState(physicalPos).getBlock() : null;

        populateFromState();
    }

    private void populateFromState() {
        this.suppressCommit = true;
        try {
            HolderLookup.Provider registries = level != null ? level.registryAccess() : null;
            for (int i = 0; i < getContainerSize(); i++) {
                Optional<ContainerItem> itemOpt = state.getItem(i);
                if (itemOpt.isPresent()) {
                    ContainerItem cItem = itemOpt.get();
                    ItemStack stack = toItemStack(cItem, registries);
                    setItem(i, stack);
                } else {
                    setItem(i, ItemStack.EMPTY);
                }
            }
        } finally {
            this.suppressCommit = false;
        }
    }

    public void commitToState() {
        if (!manager.isCurrentState(state)) return;
        HolderLookup.Provider registries = level != null ? level.registryAccess() : null;
        // Serialize every slot first; a codec failure must not partially clear the state.
        java.util.Map<Integer, ContainerItem> serialized = new java.util.HashMap<>();
        for (int i = 0; i < getContainerSize(); i++) {
            if (!getItem(i).isEmpty()) serialized.put(i, toContainerItem(i, getItem(i), registries));
        }
        for (int i = 0; i < getContainerSize(); i++) {
            ItemStack stack = getItem(i);
            if (stack.isEmpty()) {
                state.removeItem(i);
            } else {
                ContainerItem cItem = serialized.get(i);
                state.setItem(i, cItem);
            }
        }
    }

    @Override
    public void setChanged() {
        super.setChanged();
        if (!suppressCommit) {
            commitToState();
        }
    }

    @Override
    public void startOpen(Player player) {
        super.startOpen(player);
        if (level != null && physicalPos != null && !level.isClientSide()) {
            BlockState blockState = level.getBlockState(physicalPos);
            StorageBlockAdapter adapter = StorageBlockAdapterRegistry.getInstance().getAdapterOrDefault(level, physicalPos, blockState);
            adapter.onOpen(level, physicalPos, blockState, player);
        }
    }

    @Override
    public void stopOpen(Player player) {
        super.stopOpen(player);
        commitToState();
        try {
            if (manager.isCurrentState(state)) manager.saveInventory(state);
        } catch (IOException e) {
            System.err.println("[Reality] Failed to save personal inventory upon closing container " + containerId + ": " + e.getMessage());
        }

        if (level != null && physicalPos != null && !level.isClientSide()) {
            BlockState blockState = level.getBlockState(physicalPos);
            StorageBlockAdapter adapter = StorageBlockAdapterRegistry.getInstance().getAdapterOrDefault(level, physicalPos, blockState);
            adapter.onClose(level, physicalPos, blockState, player);
        }
    }

    @Override public boolean stillValid(Player actor) {
        if (actor != player || !manager.isCurrentState(state)) return false;
        if (physicalPos == null || level == null) return true;
        if (actor.level() != level || actor.distanceToSqr(physicalPos.getCenter()) > 64
                || level.getBlockState(physicalPos).getBlock() != originalBlock) return false;
        var definition = NeoForgePersonalContainerService.getInstance().getContainerAt(level, physicalPos);
        if (definition.isEmpty()) return false;
        if (actor instanceof net.minecraft.server.level.ServerPlayer serverPlayer)
            return definition.get().resolveEffectiveContainerId(com.reality.neoforge.context.EvaluationContextHelper.buildPlayerContext(serverPlayer)).equals(containerId);
        return true;
    }

    public static ContainerItem toContainerItem(int slot, ItemStack stack) {
        return toContainerItem(slot, stack, null);
    }

    public static ContainerItem toContainerItem(int slot, ItemStack stack, HolderLookup.Provider registries) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        ResourceLocation loc = BuiltInRegistries.ITEM != null ? BuiltInRegistries.ITEM.getKey(stack.getItem()) : null;
        String itemId = loc != null ? loc.toString() : "minecraft:air";
        int count = stack.getCount();

        String customData = null;
        if (registries != null) {
            try {
                Tag tag = stack.save(registries);
                customData = tag.toString();
            } catch (Exception error) { throw new IllegalStateException("物品组件无法保存，拒绝降级丢失数据", error); }
        }

        if (customData == null) {
            CustomData cd = stack.get(DataComponents.CUSTOM_DATA);
            if (cd != null && !cd.isEmpty()) {
                customData = cd.copyTag().toString();
            }
        }

        return ContainerItem.of(slot, itemId, count, customData);
    }

    public static ItemStack toItemStack(ContainerItem item) {
        return toItemStack(item, null);
    }

    public static ItemStack toItemStack(ContainerItem item, HolderLookup.Provider registries) {
        if (item == null) {
            return ItemStack.EMPTY;
        }

        if (registries != null && item.getCustomData().isPresent()) {
            try {
                CompoundTag tag = TagParser.parseTag(item.getCustomData().get());
                if (tag.contains("id") && tag.contains("count")) {
                    Optional<ItemStack> parsed = ItemStack.parse(registries, tag);
                    if (parsed.isPresent() && !parsed.get().isEmpty()) {
                        return parsed.get();
                    }
                    throw new IllegalStateException("完整物品组件无法解析");
                }
            } catch (Exception error) { throw new IllegalStateException("库存物品无法读取，原数据保留", error); }
        }

        ResourceLocation loc = ResourceLocation.tryParse(item.itemId());
        if (loc == null) {
            throw new IllegalStateException("库存物品 ID 非法: " + item.itemId());
        }
        if (BuiltInRegistries.ITEM == null || !BuiltInRegistries.ITEM.containsKey(loc)) {
            throw new IllegalStateException("库存物品对应的 Mod 缺失: " + item.itemId());
        }
        Item mcItem = BuiltInRegistries.ITEM.get(loc);
        if (mcItem == null || "air".equals(BuiltInRegistries.ITEM.getKey(mcItem).getPath())) {
            return ItemStack.EMPTY;
        }

        ItemStack stack = new ItemStack(mcItem, item.count());
        if (item.getCustomData().isPresent()) {
            try {
                CompoundTag tag = TagParser.parseTag(item.getCustomData().get());
                CustomData.set(DataComponents.CUSTOM_DATA, stack, tag);
            } catch (CommandSyntaxException error) { throw new IllegalStateException("库存 NBT 损坏", error); }
        }
        return stack;
    }

    public ContainerId getContainerId() {
        return containerId;
    }

    public PersonalInventoryState getState() {
        return state;
    }
}
