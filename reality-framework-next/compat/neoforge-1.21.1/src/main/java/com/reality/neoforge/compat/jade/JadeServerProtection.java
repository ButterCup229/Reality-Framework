package com.reality.neoforge.compat.jade;

import com.reality.common.compat.InspectionProtection;
import com.reality.core.rule.model.RuleSet;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.container.NeoForgePersonalContainerService;
import com.reality.neoforge.creator.rule.ExternalRuleService;
import com.reality.neoforge.creator.player.PlayerDisplayEvents;
import com.reality.neoforge.entity.BlueprintEntityRuntime;
import com.reality.neoforge.item.blueprint.BlueprintBlock;
import com.reality.neoforge.placed.PlacedRealityObjectManager;
import com.reality.neoforge.target.NeoForgeTargetAdapter;
import net.minecraft.core.BlockPos;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.LivingEntity;

/** Runs before Jade creates an accessor/provider. Never trusts a requested fake block state. */
public final class JadeServerProtection {
    private static final NeoForgeTargetAdapter TARGETS = new NeoForgeTargetAdapter();

    public static boolean denyBlock(ServerPlayer player, BlockPos pos) {
        var level = player.serverLevel();
        double range = player.blockInteractionRange() + 21;
        if (!level.hasChunkAt(pos) || player.distanceToSqr(pos.getCenter()) > range * range) return true;
        com.reality.neoforge.creator.building.BuildingSceneService.refresh(player);
        if (!com.reality.neoforge.creator.building.BuildingSceneService.nativeVisible(player, pos)) return true;
        return level.getBlockState(pos).getBlock() instanceof BlueprintBlock
                || PlacedRealityObjectManager.getInstance().getPlacedObject(level, pos).isPresent()
                || NeoForgePersonalContainerService.getInstance().getContainerAt(level, pos).isPresent()
                || InspectionProtection.protectedByRules(rules(), TARGETS.fromBlock(level, pos));
    }

    public static boolean denyEntity(ServerPlayer player, int entityId) {
        var entity = player.serverLevel().getEntity(entityId);
        double range = player.entityInteractionRange() + 21;
        if (entity == null || entity.isRemoved() || player.distanceToSqr(entity) > range * range) return true;
        if (entity instanceof ServerPlayer target && (!ExternalRuleService.playerViews().isEmpty()
                || !PlayerDisplayEvents.outputs(target).isEmpty())) return true;
        if (entity instanceof LivingEntity living && BlueprintEntityRuntime.templateId(living) != null) return true;
        if (entity instanceof net.minecraft.world.entity.item.ItemEntity item
                && com.reality.neoforge.item.blueprint.BlueprintItem.id(item.getItem()).isPresent()) return true;
        return InspectionProtection.protectedByRules(rules(), TARGETS.fromEntity(entity));
    }

    private static RuleSet rules() {
        var mod = RealityMod.getInstance();
        return mod == null || mod.getRuleLifecycleManager() == null ? RuleSet.empty()
                : mod.getRuleLifecycleManager().getPublishService().map(s -> s.getPublishedRuleSet()).orElseGet(RuleSet::empty);
    }
    private JadeServerProtection() {}
}
