package com.reality.neoforge.container;

import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerItem;
import com.reality.core.container.PersonalContainerDefinition;
import com.reality.core.container.PersonalInventoryState;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.container.adapter.PartialBreakResult;
import com.reality.neoforge.container.adapter.StorageBlockAdapter;
import com.reality.neoforge.container.adapter.StorageBlockAdapterRegistry;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.Containers;
import net.minecraft.world.InteractionResult;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Event handler intercepting player block interactions for Personal Containers.
 * <p>
 * Handles vanilla-style interaction and drops across any storage block:
 * - Intercepts right-click to open personal container GUI with branch resolution.
 * - Allows sneak-interactions (e.g. placing hopper/chest against container).
 * - When mined, delegates to {@link StorageBlockAdapter}:
 *   - Vanilla naturally drops the container block item itself.
 *   - For single blocks: all stored items spill onto the ground and container is unbound.
 *   - For multi-block containers (e.g. double chest): breaking one segment drops only the items
 *     in that segment, while the remaining block stays in the world as an active container.
 */
@EventBusSubscriber(modid = RealityMod.MOD_ID)
public final class PersonalContainerInteractionHandler {

    private PersonalContainerInteractionHandler() {}
    private record PendingBreak(BlockEvent.BreakEvent event, Level level, BlockPos pos, BlockState state,
                                PersonalContainerDefinition definition, Optional<BlockPos> connected) {}
    private static final List<PendingBreak> PENDING = new ArrayList<>();

    @SubscribeEvent public static void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) { PENDING.clear(); }

    @SubscribeEvent public static void afterTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post tick) {
        var pending = List.copyOf(PENDING); PENDING.clear();
        for (var operation : pending) {
            if (operation.event.isCanceled() || operation.level.getBlockState(operation.pos).getBlock() == operation.state.getBlock()) continue;
            try { finishBreak(operation); }
            catch (RuntimeException error) {
                RealityMod.LOGGER.error("Container break finalization failed; retained remaining inventories at {}", operation.pos, error);
                operation.event.getPlayer().sendSystemMessage(net.minecraft.network.chat.Component.literal("§c[Reality] 库存结算失败，剩余数据已保留，请停止操作并检查日志。"));
            }
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClickBlock(PlayerInteractEvent.RightClickBlock event) {
        BlockPos pos = event.getPos();
        Level level = event.getLevel();

        NeoForgePersonalContainerService service = NeoForgePersonalContainerService.getInstance();
        Optional<PersonalContainerDefinition> defOpt = service.getContainerAt(level, pos);
        if (defOpt.isEmpty()) {
            return; // Normal container or block - let vanilla proceed unaffected
        }

        // If player is sneaking and holding an item (e.g. placing a hopper or another chest against it), allow vanilla placement
        if (event.getEntity().isSecondaryUseActive() && !event.getItemStack().isEmpty()) {
            return;
        }

        // It is a personal container! Cancel vanilla container opening
        event.setCancellationResult(InteractionResult.SUCCESS);
        event.setCanceled(true);

        if (event.getEntity() instanceof ServerPlayer serverPlayer) {
            service.openPersonalContainer(serverPlayer, defOpt.get().id(), pos);
        }
    }

    @SubscribeEvent(priority = EventPriority.NORMAL)
    public static void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.isCanceled()) {
            return;
        }
        if (!(event.getLevel() instanceof Level level)) {
            return;
        }
        BlockPos pos = event.getPos();
        String dimension = level.dimension().location().toString();

        NeoForgePersonalContainerService service = NeoForgePersonalContainerService.getInstance();
        if (!service.isInitialized()) {
            return;
        }

        Optional<PersonalContainerDefinition> defOpt = service.getContainerAt(level, pos);
        if (defOpt.isEmpty()) {
            return;
        }

        PersonalContainerDefinition def = defOpt.get();
        try {
            // Read-only preflight. A later listener may still cancel the actual block break.
            var ids = new java.util.HashSet<ContainerId>(); ids.add(def.id());
            def.branches().forEach(b -> ids.add(b.targetContainerId()));
            for (var id : ids) for (var inv : service.getManager().getAllInventories(id))
                for (var item : inv.getItems().values()) PersonalContainerInventory.toItemStack(item, level.registryAccess());
            var state = level.getBlockState(pos);
            var adapter = StorageBlockAdapterRegistry.getInstance().getAdapterOrDefault(level,pos,state);
            if (PENDING.stream().noneMatch(p -> p.level == level && p.pos.equals(pos)))
                PENDING.add(new PendingBreak(event,level,pos.immutable(),state,def,adapter.getConnectedPos(level,pos,state)));
        } catch (RuntimeException error) {
            event.setCanceled(true);
            RealityMod.LOGGER.error("Container break blocked to protect unreadable data", error);
            event.getPlayer().sendSystemMessage(net.minecraft.network.chat.Component.literal("§c[Reality] 库存无法完整读取，已阻止破坏以保护数据。"));
        }
    }

    private static void finishBreak(PendingBreak operation) {
        Level level = operation.level; BlockPos pos = operation.pos; BlockState state = operation.state;
        String dimension = level.dimension().location().toString();
        var service = NeoForgePersonalContainerService.getInstance();
        var def = operation.definition;
        if (service.getRegistry().get(def.id()).filter(def::equals).isEmpty()) return;
        boolean isCreative = operation.event.getPlayer().isCreative();

        // Collect all container IDs (base container + all conditional branches)
        List<ContainerId> containerIds = new ArrayList<>();
        containerIds.add(def.id());
        for (var branch : def.branches()) {
            containerIds.add(branch.targetContainerId());
        }
        containerIds = new ArrayList<>(new java.util.LinkedHashSet<>(containerIds));
        var affected = java.util.Set.copyOf(containerIds);
        for (var online : level.getServer().getPlayerList().getPlayers()) {
            if (online.containerMenu.slots.stream().anyMatch(slot -> slot.container instanceof PersonalContainerInventory inv && affected.contains(inv.getContainerId())))
                online.closeContainer();
        }

        StorageBlockAdapter adapter = StorageBlockAdapterRegistry.getInstance().getAdapterOrDefault(level, pos, state);
        Optional<BlockPos> connectedOpt = operation.connected.filter(p -> level.getBlockState(p).getBlock() == state.getBlock());

        // Check if this block forms a multi-block container with another segment still alive in the world
        if (connectedOpt.isPresent()) {
            BlockPos connectedPos = connectedOpt.get();
            int remainingSlotCount = 27;

            for (ContainerId cid : containerIds) {
                List<PersonalInventoryState> states = service.getManager().getAllInventories(cid);
                for (PersonalInventoryState invState : states) {
                    PartialBreakResult result = adapter.handlePartialBreak(level, pos, state, connectedPos, invState, isCreative);
                    remainingSlotCount = result.remainingSlotCount();

                    // Save trimmed state for the surviving segment
                    PersonalInventoryState trimmedState = new PersonalInventoryState(
                            cid, invState.getPlayerId(), result.remainingSlotCount(), result.remainingItems(), System.currentTimeMillis()
                    );
                    try {
                        service.getManager().saveInventory(trimmedState);
                    } catch (IOException e) {
                        throw new java.io.UncheckedIOException(e);
                    }
                    for (ItemStack stack : result.itemsToDrop()) Containers.dropItemStack(level,pos.getX(),pos.getY(),pos.getZ(),stack);
                }
            }

            // Transfer definition binding to the surviving segment
            try {
                service.rebindLocation(def.id(), dimension, connectedPos, remainingSlotCount);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }

            // Let adapter update surviving block state and visuals
            adapter.onPostPartialBreak(level, pos, state, connectedPos);

            // Let vanilla break the block and drop the block item naturally
            return;
        }

        // Single block or the last remaining segment: drop all stored items and remove container data
        for (ContainerId cid : containerIds) {
            List<PersonalInventoryState> states = service.getManager().getAllInventories(cid);
            for (PersonalInventoryState invState : states) {
                // Persist an empty successor before emitting drops; stale open menus cannot resurrect it.
                try { service.getManager().saveInventory(new PersonalInventoryState(cid, invState.getPlayerId(), invState.getSlotCount())); }
                catch (IOException e) { throw new java.io.UncheckedIOException(e); }
                if (!isCreative) {
                    for (ContainerItem item : invState.getItems().values()) {
                        ItemStack stack = PersonalContainerInventory.toItemStack(item, level.registryAccess());
                        if (!stack.isEmpty()) {
                            Containers.dropItemStack(level, pos.getX(), pos.getY(), pos.getZ(), stack);
                        }
                    }
                }
            }
        }

        try {
            service.unbindAt(dimension, pos);
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }

        // Vanilla naturally destroys the block, plays sound, particles, and drops the block item!
    }
}
