package com.reality.neoforge.compat.jade;

import com.reality.common.compat.InspectionProtection;
import com.reality.neoforge.client.render.block.ClientBlockVisualManager;
import com.reality.neoforge.client.state.ClientEntityProjectionCache;
import com.reality.neoforge.client.state.ClientPlayerViewCache;
import com.reality.neoforge.client.state.ClientPublishedRuleCache;
import com.reality.neoforge.item.blueprint.BlueprintBlock;
import com.reality.neoforge.target.NeoForgeTargetAdapter;
import net.minecraft.nbt.CompoundTag;
import snownee.jade.api.*;

/** No synthetic vanilla accessor: that would let unrelated providers query the real block entity. */
@WailaPlugin
public final class RealityJadePlugin implements IWailaPlugin {
    private static final NeoForgeTargetAdapter TARGETS = new NeoForgeTargetAdapter();
    @Override public void registerClient(IWailaClientRegistration registration) {
        registration.addRayTraceCallback(Integer.MAX_VALUE, (hit, accessor, original) -> {
            if (protectedTarget(accessor) || protectedTarget(original)) {
                registration.setServerData(new CompoundTag());
                return null;
            }
            return accessor;
        });
        // Also gate the final accessor, in case another plugin replaces the ray-trace result.
        registration.addBeforeTooltipCollectCallback(Integer.MIN_VALUE,
                (theme, accessor) -> !protectedTarget(accessor));
    }

    public static boolean protectedTarget(Accessor<?> accessor) {
        if (accessor == null) return false;
        var rules = ClientPublishedRuleCache.getInstance().getPublishedRules();
        if (accessor instanceof BlockAccessor block) {
            var pos = block.getPosition();
            var level = block.getLevel();
            if (!level.hasChunkAt(pos)) return true;
            var actual = level.getBlockState(pos);
            var visuals = ClientBlockVisualManager.getInstance();
            return actual.getBlock() instanceof BlueprintBlock || visuals.isPositionOverridden(pos)
                    || visuals.getVisualBlockState(pos, actual) != actual
                    || InspectionProtection.protectedByRules(rules, TARGETS.fromBlock(level, pos, actual));
        }
        if (accessor instanceof EntityAccessor entity) {
            var target = entity.getEntity();
            if(target instanceof net.minecraft.world.entity.item.ItemEntity item
                    && com.reality.neoforge.item.blueprint.BlueprintItem.id(item.getItem()).isPresent())return true;
            return target != null && (ClientEntityProjectionCache.get(target) != null
                    || !ClientPlayerViewCache.get(target).isEmpty()
                    || InspectionProtection.protectedByRules(rules, TARGETS.fromEntity(target)));
        }
        return false;
    }
}
