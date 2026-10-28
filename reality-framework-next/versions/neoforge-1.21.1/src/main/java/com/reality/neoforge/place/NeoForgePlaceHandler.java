package com.reality.neoforge.place;

import com.reality.common.place.PlaceSettlementService;
import com.reality.core.action.settlement.PlaceSettlementResult;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.context.EvaluationContextHelper;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Server-side event listener for block place settlement.
 * Validates placement allow/deny, transforms placed blocks if required by rules,
 * and ensures accurate item consumption.
 */
public class NeoForgePlaceHandler {

    private final PlaceSettlementService placeSettlementService;

    public NeoForgePlaceHandler() {
        this(new PlaceSettlementService());
    }

    public NeoForgePlaceHandler(PlaceSettlementService placeSettlementService) {
        this.placeSettlementService = Objects.requireNonNull(placeSettlementService, "placeSettlementService must not be null");
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onBlockPlace(BlockEvent.EntityPlaceEvent event) {
        if (event.getLevel().isClientSide() || event.isCanceled()) {
            return;
        }
        if (!(event.getEntity() instanceof ServerPlayer player)) {
            return;
        }

        // 1. Authoritative context at the placement instant
        ConditionEvaluationContext context = EvaluationContextHelper.buildPlayerContext(player);

        // 2. Resolve target and active rules
        ResourceLocation placedBlockId = BuiltInRegistries.BLOCK.getKey(event.getPlacedBlock().getBlock());
        TargetDescriptor target = new com.reality.neoforge.target.NeoForgeTargetAdapter().fromBlock(player.serverLevel(),event.getPos(),event.getPlacedBlock());
        Collection<RuleDefinition> rules = getActiveRules();

        // 3. Settle place
        PlaceSettlementResult result = placeSettlementService.settlePlace(
                rules, target, context, player.isCreative(), Optional.of(placedBlockId.toString())
        );

        // 4. Enforce allow/deny (if denied, cancel event; vanilla will not consume the item)
        if (!result.allowed()) {
            event.setCanceled(true);
            return;
        }

        // 5. Handle block transformation (e.g. placing real Minecraft block overridden by rule)
        if (result.placedBlock().isPresent() && !result.placedBlock().get().equals(placedBlockId.toString())) {
            ResourceLocation targetLoc = ResourceLocation.tryParse(result.placedBlock().get());
            if (targetLoc != null) {
                Block replacement = BuiltInRegistries.BLOCK.get(targetLoc);
                if (replacement != null && replacement != Blocks.AIR) {
                    BlockState newState = replacement.defaultBlockState();
                    player.serverLevel().setBlock(event.getPos(), newState, 3);
                }
            }
        }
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
