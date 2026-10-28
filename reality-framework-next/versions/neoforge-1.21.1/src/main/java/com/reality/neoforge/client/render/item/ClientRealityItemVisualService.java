package com.reality.neoforge.client.render.item;

import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.realityitem.RealityItemVisual;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.client.state.ClientObserverStateCache;
import com.reality.neoforge.item.reality.RealityItemData;
import net.minecraft.client.Minecraft;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;
import java.util.UUID;

/**
 * Client-only observer visual resolver for Reality Items. Keeping this class
 * out of the server interaction service prevents dedicated-server linkage to
 * {@code net.minecraft.client} classes.
 */
public final class ClientRealityItemVisualService {

    private ClientRealityItemVisualService() {}

    public static Optional<RealityItemVisual> resolveVisual(ItemStack stack) {
        Optional<RealityItemId> idOpt = RealityItemData.getRealityItemId(stack);
        if (idOpt.isEmpty()) return Optional.empty();

        Optional<RealityItemDefinition> definition = com.reality.neoforge.client.state.ClientRealityItemCache.getInstance()
                .getRegistry()
                .find(idOpt.get());
        if (definition.isEmpty()) return Optional.empty();

        Minecraft minecraft = Minecraft.getInstance();
        ClientObserverStateCache observerCache = ClientObserverStateCache.getInstance();
        UUID observerId = observerCache.getObservedPlayerId();
        if (observerId == null) {
            observerId = minecraft.player != null ? minecraft.player.getUUID() : UUID.randomUUID();
        }

        SimpleEvaluationContext.Builder builder = SimpleEvaluationContext.builder(observerId);
        for (var definitionValue : com.reality.neoforge.client.state.ClientVariableDefinitionCache.getInstance().all()) {
            if (!definitionValue.domain().accepts(com.reality.core.holder.HolderType.PLAYER)) continue;
            if (definitionValue.domain()!=com.reality.core.variable.VariableDomain.LEGACY && observerCache.getRaw(definitionValue.id()).isEmpty()) continue;
            double value = observerCache.get(definitionValue);
            builder.withVariable(VariableReference.observer(definitionValue.id()), value);
            builder.withVariable(VariableReference.player(definitionValue.id()), value);
            builder.withVariable(VariableReference.executor(definitionValue.id()), value);
        }
        if (minecraft.level != null) {
            builder.withGameTime(minecraft.level.getGameTime());
        }

        ConditionEvaluationContext context = builder.build();
        return Optional.of(com.reality.neoforge.client.state.ClientRealityItemCache.getInstance()
                .getResolver()
                .resolveVisual(definition.get(), context));
    }
}
