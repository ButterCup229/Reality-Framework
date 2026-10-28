package com.reality.neoforge.blockbreak;

import com.reality.common.blockbreak.BreakSettlementService;
import com.reality.core.action.settlement.BreakSettlementResult;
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
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.level.BlockEvent;

import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * Server-side event listener for block break settlement.
 * Evaluates the player's reality at the exact instant of break completion.
 */
public class NeoForgeBreakHandler {

    private final BreakSettlementService breakSettlementService;
    private record PendingBreak(BlockEvent.BreakEvent event, net.minecraft.server.level.ServerLevel level,
                                net.minecraft.world.level.block.state.BlockState replacement) {}
    private final java.util.List<PendingBreak> pending = new java.util.ArrayList<>();

    @SubscribeEvent
    public void afterTick(net.neoforged.neoforge.event.tick.ServerTickEvent.Post tick) {
        var batch = java.util.List.copyOf(pending); pending.clear();
        for (var item : batch) {
            var event = item.event();
            if (event.isCanceled() || item.level().getBlockState(event.getPos()).equals(event.getState())) continue;
            var placed = com.reality.neoforge.placed.PlacedRealityObjectManager.getInstance();
            try {
                if (placed != null) placed.removeObject(item.level(),event.getPos());
                if (item.replacement() != null && item.level().getBlockState(event.getPos()).isAir()) {
                    item.level().setBlock(event.getPos(),item.replacement(),3);
                }
            } catch (java.io.UncheckedIOException failure) {
                RealityMod.LOGGER.error("Could not finalize placed block removal", failure);
                item.level().setBlock(event.getPos(),event.getState(),3);
            }
        }
    }

    @SubscribeEvent
    public void stopped(net.neoforged.neoforge.event.server.ServerStoppedEvent event) { pending.clear(); }

    public NeoForgeBreakHandler() {
        this(new BreakSettlementService());
    }

    public NeoForgeBreakHandler(BreakSettlementService breakSettlementService) {
        this.breakSettlementService = Objects.requireNonNull(breakSettlementService, "breakSettlementService must not be null");
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public void onBlockBreak(BlockEvent.BreakEvent event) {
        if (event.getLevel().isClientSide() || event.isCanceled()) {
            return;
        }
        if (!(event.getPlayer() instanceof ServerPlayer player)) {
            return;
        }

        // 1. Authoritatively obtain player's context at the completion moment
        ConditionEvaluationContext context = EvaluationContextHelper.buildPlayerContext(player);

        // 2. Resolve active published rules
        Collection<RuleDefinition> rules = getActiveRules();

        ResourceLocation blockId = BuiltInRegistries.BLOCK.getKey(event.getState().getBlock());
        TargetDescriptor target = new com.reality.neoforge.target.NeoForgeTargetAdapter().fromBlock(player.serverLevel(),event.getPos(),event.getState());

        // 3. Settle break
        BreakSettlementResult result = breakSettlementService.settleBreak(rules, target, context, List.of());

        // 4. Enforce allow/deny
        if (!result.allowed()) {
            event.setCanceled(true);
            return;
        }

        // Only finalize once the break actually happened, after every cancellation listener.
        net.minecraft.world.level.block.state.BlockState replacement = null;
        if (result.postBreakBlock().isPresent()) {
            String replacementId = result.postBreakBlock().get();
            ResourceLocation loc = ResourceLocation.tryParse(replacementId);
            if (loc != null) {
                Block replacementBlock = BuiltInRegistries.BLOCK.get(loc);
                if (replacementBlock != null && replacementBlock != Blocks.AIR) {
                    replacement = replacementBlock.defaultBlockState();
                }
            }
        }
        pending.add(new PendingBreak(event,player.serverLevel(),replacement));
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
