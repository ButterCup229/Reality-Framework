package com.reality.neoforge.drop;

import com.reality.common.drop.DropSettlementService;
import com.reality.core.action.drop.DropEntry;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.context.EvaluationContextHelper;
import net.minecraft.core.BlockPos;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockDropsEvent;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Server-side event listener for block drops settlement.
 * Modifies the drop list authoritatively at the break completion instant
 * according to the breaker's reality and active rules.
 */
public class NeoForgeDropHandler {

    private final DropSettlementService dropSettlementService;

    public NeoForgeDropHandler() {
        this(new DropSettlementService());
    }

    public NeoForgeDropHandler(DropSettlementService dropSettlementService) {
        this.dropSettlementService = Objects.requireNonNull(dropSettlementService, "dropSettlementService must not be null");
    }

    @SubscribeEvent(priority = EventPriority.LOWEST)
    public void onBlockDrops(BlockDropsEvent event) {
        if (event.getLevel().isClientSide() || event.isCanceled()) {
            return;
        }
        if (!(event.getBreaker() instanceof ServerPlayer player)) {
            return;
        }

        // Check if the broken block is a placed Reality Object
        com.reality.neoforge.placed.PlacedRealityObjectManager placedManager =
                com.reality.neoforge.placed.PlacedRealityObjectManager.getInstance();
        if (placedManager != null && event.getLevel() instanceof net.minecraft.world.level.Level level) {
            var placedOpt = placedManager.getPlacedObject(level, event.getPos());
            if (placedOpt.isPresent()) {
                var placed = placedOpt.get();
                ItemStack restoredStack = com.reality.neoforge.item.reality.NeoForgeRealityItemService.getInstance()
                        .createItemStack(placed.itemId(), 1);
                BlockPos pos = event.getPos();
                try { placedManager.removeObject(level, pos); }
                catch (java.io.UncheckedIOException failure) {
                    RealityMod.LOGGER.error("Placed identity removal failed; restoring block and canceling drops",failure);
                    event.setCanceled(true); level.setBlock(pos,event.getState(),3); return;
                }
                event.getDrops().clear();
                ItemEntity dropEntity = new ItemEntity(level,
                        pos.getX() + 0.5, pos.getY() + 0.5, pos.getZ() + 0.5, restoredStack);
                dropEntity.setDefaultPickUpDelay();
                event.getDrops().add(dropEntity);

                return;
            }
        }

        // 1. Authoritative context of the breaker at the completion instant
        ConditionEvaluationContext context = EvaluationContextHelper.buildPlayerContext(player);

        // 2. Resolve target and active rules
        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(event.getState().getBlock());
        TargetDescriptor target = new com.reality.neoforge.target.NeoForgeTargetAdapter().fromBlock(event.getLevel(),event.getPos(),event.getState());
        Collection<RuleDefinition> rules = getActiveRules();

        // 3. Extract in-flight drops list
        List<ItemEntity> dropsList = event.getDrops();
        List<DropEntry> initialDrops = new ArrayList<>();
        for (ItemEntity entity : dropsList) {
            ItemStack stack = entity.getItem();
            ResourceLocation itemId = BuiltInRegistries.ITEM.getKey(stack.getItem());
            initialDrops.add(new DropEntry(itemId.toString(), stack.getCount()));
        }

        // 4. Settle drops via DropSettlementService
        List<DropEntry> finalDrops = dropSettlementService.settleDrops(rules, target, context, initialDrops);
        if (finalDrops.equals(initialDrops)) return; // Preserve all original components and ItemEntity metadata.
        if (finalDrops.stream().mapToLong(DropEntry::count).sum() > 4096) {
            RealityMod.LOGGER.warn("Drop override exceeds 4096 items; leaving original drops unchanged"); return;
        }
        var originals = new java.util.HashMap<String, java.util.Deque<ItemStack>>();
        for (var entity : dropsList) {
            var original = entity.getItem();
            originals.computeIfAbsent(BuiltInRegistries.ITEM.getKey(original.getItem()).toString(),k -> new java.util.ArrayDeque<>()).add(original.copy());
        }

        // 5. Directly modify the event's drops list
        List<ItemEntity> replacements = new ArrayList<>();
        BlockPos pos = event.getPos();
        for (DropEntry entry : finalDrops) {
            int remaining = entry.count();
            var matching = originals.get(entry.itemId());
            while (remaining > 0 && matching != null && !matching.isEmpty()) {
                ItemStack original = matching.peekFirst();
                int take = Math.min(remaining,original.getCount());
                ItemStack preserved = original.copyWithCount(take); original.shrink(take); remaining -= take;
                if (original.isEmpty()) matching.removeFirst();
                ItemEntity kept = new ItemEntity(event.getLevel(),pos.getX()+0.5,pos.getY()+0.5,pos.getZ()+0.5,preserved);
                kept.setDefaultPickUpDelay(); replacements.add(kept);
            }
            if (remaining == 0) continue;
            ResourceLocation loc = ResourceLocation.tryParse(entry.itemId());
            if (loc == null) return;

            Item item = BuiltInRegistries.ITEM.get(loc);
            ItemStack stack;
            if (item != null && item != Items.AIR) {
                stack = new ItemStack(item, remaining);
            } else {
                RealityItemId logicalId;
                try { logicalId = RealityItemId.of(loc.getNamespace(),loc.getPath()); }
                catch (IllegalArgumentException invalid) { return; }
                var service = com.reality.neoforge.item.reality.NeoForgeRealityItemService.getInstance();
                if (!service.getRegistry().has(logicalId)) return;
                stack = service.createItemStack(logicalId,remaining);
            }

            while (!stack.isEmpty()) {
                var part = stack.split(Math.min(stack.getCount(),stack.getMaxStackSize()));
                ItemEntity entity = new ItemEntity(event.getLevel(),pos.getX()+0.5,pos.getY()+0.5,pos.getZ()+0.5,part);
                entity.setDefaultPickUpDelay(); replacements.add(entity);
            }
        }
        dropsList.clear(); dropsList.addAll(replacements);
    }

    private Item resolveRealityCarrier(ResourceLocation loc) {
        if ("reality_wall".equals(loc.getPath())) {
            Item carrier = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("minecraft", "deepslate_tile_wall"));
            return carrier != null && carrier != Items.AIR ? carrier : Items.STONE;
        }
        if ("eldritch_flesh".equals(loc.getPath())) {
            Item carrier = BuiltInRegistries.ITEM.get(ResourceLocation.fromNamespaceAndPath("minecraft", "beef"));
            return carrier != null && carrier != Items.AIR ? carrier : Items.ROTTEN_FLESH;
        }
        return Items.STONE;
    }

    private Collection<RuleDefinition> getActiveRules() {
        if (RealityMod.getInstance() != null && RealityMod.getInstance().getRuleLifecycleManager() != null) {
            var publishServiceOpt = RealityMod.getInstance().getRuleLifecycleManager().getPublishService();
            if (publishServiceOpt.isPresent() && publishServiceOpt.get().getPublishedRuleSet() != null) {
                return publishServiceOpt.get().getPublishedRuleSet().rules();
            }
        }
        return List.of();
    }
}
