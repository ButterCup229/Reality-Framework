package com.reality.neoforge.context;

import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.storage.NeoForgePlayerStateManager;
import net.minecraft.server.level.ServerPlayer;

import java.util.Objects;

/**
 * Authoritative helper to construct the executor/observer {@link ConditionEvaluationContext}
 * for a {@link ServerPlayer} at the exact instant of action completion.
 * Never retains start-of-action snapshots.
 */
public final class EvaluationContextHelper {

    private EvaluationContextHelper() {}

    public static ConditionEvaluationContext buildPlayerContext(ServerPlayer player) {
        Objects.requireNonNull(player, "player must not be null");

        NeoForgePlayerStateManager stateManager = RealityMod.getInstance() != null ? RealityMod.getInstance().getPlayerStateManager() : null;
        SimpleEvaluationContext.Builder builder = SimpleEvaluationContext.builder(player.getUUID());

        if (stateManager != null && stateManager.getVariableRegistry() != null) {
            for (var def : stateManager.getVariableRegistry().all()) {
                if (stateManager.hasVariableValue(player, def)) {
                double val = stateManager.getVariableValue(player, def);
                builder.withVariable(VariableReference.observer(def.id()), val);
                builder.withVariable(VariableReference.player(def.id()), val);
                builder.withVariable(VariableReference.executor(def.id()), val);
                }

                var bridge = RealityMod.getInstance().getHolderBridge();
                if (def.domain().accepts(com.reality.core.holder.HolderType.WORLD) && bridge != null && bridge.ofLevel(player.level()).has(def.id()))
                    builder.withVariable(VariableReference.world(def.id()),bridge.ofLevel(player.level()).get(def.id()));
            }
        }

        if (player.serverLevel() != null) {
            builder.withGameTime(player.serverLevel().getGameTime());
            builder.withLightLevel(player.serverLevel().getMaxLocalRawBrightness(player.blockPosition()));
        }

        return builder.build();
    }
}
