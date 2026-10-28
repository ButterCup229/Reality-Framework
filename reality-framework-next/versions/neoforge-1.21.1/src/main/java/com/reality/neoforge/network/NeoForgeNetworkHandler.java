package com.reality.neoforge.network;

import com.reality.common.network.model.PlayerVariableSnapshotModel;
import com.reality.common.network.model.PlayerVariableUpdateModel;
import com.reality.common.playerstate.PlayerVariableState;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;

import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Handles network payload registration and bidirectional dispatching.
 */
public class NeoForgeNetworkHandler {

    @SubscribeEvent
    public static void register(RegisterPayloadHandlersEvent event) {
        RealityPayloadRegistration.register(event);
    }

    public static void sendSnapshot(
            ServerPlayer player,
            PlayerVariableState state,
            Collection<VariableDefinition> definitions
    ) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(state, "state must not be null");
        Objects.requireNonNull(definitions, "definitions must not be null");

        Map<VariableId, Double> values = new LinkedHashMap<>();
        for (VariableDefinition definition : definitions) {
            if (!definition.domain().accepts(com.reality.core.holder.HolderType.PLAYER)) continue;
            if (!state.has(definition.id())) continue;
            values.put(definition.id(), state.get(definition));
        }
        PlayerVariableSnapshotModel model = PlayerVariableSnapshotModel.of(player.getUUID(), values);
        PacketDistributor.sendToPlayer(player, new ClientboundPlayerVariableSnapshotPayload(model));
    }

    public static void sendRemoval(ServerPlayer player,VariableId id){net.neoforged.neoforge.network.PacketDistributor.sendToPlayer(player,new ClientboundPlayerVariableUpdatePayload(com.reality.common.network.model.PlayerVariableUpdateModel.removal(player.getUUID(),id)));}

    public static void sendUpdate(ServerPlayer player, VariableId variableId, double value) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");

        PlayerVariableUpdateModel model = PlayerVariableUpdateModel.of(player.getUUID(), variableId, value);
        PacketDistributor.sendToPlayer(player, new ClientboundPlayerVariableUpdatePayload(model));
    }

    public static void sendDefinitions(ServerPlayer player, Collection<VariableDefinition> definitions) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(definitions, "definitions must not be null");

        PacketDistributor.sendToPlayer(player, ClientboundSyncVariableDefinitionsPayload.of(definitions));
    }

    public static void broadcastDefinitions(Collection<VariableDefinition> definitions) {
        Objects.requireNonNull(definitions, "definitions must not be null");

        PacketDistributor.sendToAllPlayers(ClientboundSyncVariableDefinitionsPayload.of(definitions));
    }

    public static void sendCreatorPermission(ServerPlayer player, boolean creator) {
        Objects.requireNonNull(player, "player must not be null");
        PacketDistributor.sendToPlayer(player, new ClientboundCreatorPermissionPayload(creator));
    }

    public static void sendEditorValue(ServerPlayer creator, java.util.UUID targetPlayerId, VariableId variableId, double value) {
        Objects.requireNonNull(creator, "creator must not be null");
        PacketDistributor.sendToPlayer(creator,
                new ClientboundEditorPlayerVariableValuePayload(targetPlayerId, variableId, value));
    }

    public static void sendRuleSetVersion(ServerPlayer player, long version, int ruleCount) {
        Objects.requireNonNull(player, "player must not be null");
        PacketDistributor.sendToPlayer(player,
                new com.reality.neoforge.network.rules.ClientboundRuleSetVersionPayload(version, ruleCount));
    }

    public static void broadcastRuleSetVersion(long version, int ruleCount) {
        PacketDistributor.sendToAllPlayers(
                new com.reality.neoforge.network.rules.ClientboundRuleSetVersionPayload(version, ruleCount));
    }

    public static void sendPublishedRules(ServerPlayer player, com.reality.core.rule.model.RuleSet ruleSet) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(ruleSet, "ruleSet must not be null");
        PacketDistributor.sendToPlayer(player,
                com.reality.neoforge.network.rules.ClientboundSyncPublishedRulesPayload.of(ruleSet));
    }

    public static void broadcastPublishedRules(com.reality.core.rule.model.RuleSet ruleSet) {
        Objects.requireNonNull(ruleSet, "ruleSet must not be null");
        PacketDistributor.sendToAllPlayers(
                com.reality.neoforge.network.rules.ClientboundSyncPublishedRulesPayload.of(ruleSet));
    }

    public static void sendSyncRealityItems(ServerPlayer player, Collection<com.reality.core.realityitem.RealityItemDefinition> definitions) {
        Objects.requireNonNull(player, "player must not be null");
        Objects.requireNonNull(definitions, "definitions must not be null");
        PacketDistributor.sendToPlayer(player,
                new com.reality.neoforge.network.item.ClientboundSyncRealityItemsPayload(java.util.List.copyOf(definitions)));
    }

    public static void broadcastSyncRealityItems(Collection<com.reality.core.realityitem.RealityItemDefinition> definitions) {
        Objects.requireNonNull(definitions, "definitions must not be null");
        PacketDistributor.sendToAllPlayers(
                new com.reality.neoforge.network.item.ClientboundSyncRealityItemsPayload(java.util.List.copyOf(definitions)));
    }
}
