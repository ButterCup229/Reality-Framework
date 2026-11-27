package com.reality.neoforge.network;

import com.reality.core.metadata.RealityVersions;
import com.reality.neoforge.RealityMod;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;


/** All active protocol registrations. Broadcast helpers live in NeoForgeNetworkHandler. */
final class RealityPayloadRegistration {
    private RealityPayloadRegistration() {}
    public static void register(RegisterPayloadHandlersEvent event) {
        registerPlayerFeedback(event);
        BuildingPayloadRegistration.optional(event);
        PayloadRegistrar registrar = event.registrar(RealityMod.MOD_ID).versioned(String.valueOf(RealityVersions.PROTOCOL_VERSION));
        BuildingPayloadRegistration.required(registrar);
        EditorPayloadRegistration.registerCreator(registrar);
        registerClientState(registrar);
        EditorPayloadRegistration.registerRuleCommands(registrar);
        EditorPayloadRegistration.registerEventRules(registrar);
        registerWorldActions(registrar);
        RealityMod.LOGGER.info("[RealityFramework] Registered network payload channels for protocol v{}", RealityVersions.PROTOCOL_VERSION);
    }

    private static void registerPlayerFeedback(RegisterPayloadHandlersEvent event) {
        event.registrar(RealityMod.MOD_ID).optional().versioned("player-feedback-1")
                .playToClient(com.reality.neoforge.network.entity.PlayerFeedbackPayload.TYPE,
                        com.reality.neoforge.network.entity.PlayerFeedbackPayload.CODEC,com.reality.neoforge.network.entity.PlayerFeedbackPayload::handle);
        event.registrar(RealityMod.MOD_ID).optional().versioned("player-visibility-1")
                .playToClient(com.reality.neoforge.network.entity.PlayerVisibilityPayload.TYPE,
                        com.reality.neoforge.network.entity.PlayerVisibilityPayload.CODEC,
                        (packet,context)->com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.handle(packet.view(),context));
    }

    private static void registerClientState(PayloadRegistrar registrar) {
        // Clientbound payloads
        registrar.playToClient(
                com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.TYPE,
                com.reality.neoforge.network.entity.ClientboundPlayerViewPayload.STREAM_CODEC,
                com.reality.neoforge.network.entity.ClientboundPlayerViewPayload::handle);
        registrar.playToClient(
                com.reality.neoforge.network.entity.ClientboundEntityProjectionPayload.TYPE,
                com.reality.neoforge.network.entity.ClientboundEntityProjectionPayload.STREAM_CODEC,
                com.reality.neoforge.network.entity.ClientboundEntityProjectionPayload::handle);
        registrar.playToClient(
                com.reality.neoforge.network.editor.ClientboundEntityEditorResultPayload.TYPE,
                com.reality.neoforge.network.editor.ClientboundEntityEditorResultPayload.STREAM_CODEC,
                com.reality.neoforge.network.editor.ClientboundEntityEditorResultPayload::handle);
        registrar.playToClient(
                ClientboundPlayerVariableSnapshotPayload.TYPE,
                ClientboundPlayerVariableSnapshotPayload.STREAM_CODEC,
                ClientboundPlayerVariableSnapshotPayload::handle
        );

        registrar.playToClient(
                ClientboundPlayerVariableUpdatePayload.TYPE,
                ClientboundPlayerVariableUpdatePayload.STREAM_CODEC,
                ClientboundPlayerVariableUpdatePayload::handle
        );

        registrar.playToClient(
                ClientboundSyncVariableDefinitionsPayload.TYPE,
                ClientboundSyncVariableDefinitionsPayload.STREAM_CODEC,
                ClientboundSyncVariableDefinitionsPayload::handle
        );

        registrar.playToClient(
                ClientboundCreatorPermissionPayload.TYPE,
                ClientboundCreatorPermissionPayload.STREAM_CODEC,
                ClientboundCreatorPermissionPayload::handle
        );

        registrar.playToClient(
                ClientboundEditorPlayerVariableValuePayload.TYPE,
                ClientboundEditorPlayerVariableValuePayload.STREAM_CODEC,
                ClientboundEditorPlayerVariableValuePayload::handle
        );

        registrar.playToClient(
                com.reality.neoforge.network.rules.ClientboundRuleSetVersionPayload.TYPE,
                com.reality.neoforge.network.rules.ClientboundRuleSetVersionPayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ClientboundRuleSetVersionPayload::handle
        );

        registrar.playToClient(
                com.reality.neoforge.network.rules.ClientboundSyncDraftRulesPayload.TYPE,
                com.reality.neoforge.network.rules.ClientboundSyncDraftRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ClientboundSyncDraftRulesPayload::handle
        );

        registrar.playToClient(
                com.reality.neoforge.network.rules.ClientboundSyncPublishedRulesPayload.TYPE,
                com.reality.neoforge.network.rules.ClientboundSyncPublishedRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ClientboundSyncPublishedRulesPayload::handle
        );

        // M5 (T12): Reality Object Spatial Sync Payloads
        registrar.playToClient(
                com.reality.neoforge.network.realityobject.ClientboundSyncRealityObjectsPayload.TYPE,
                com.reality.neoforge.network.realityobject.ClientboundSyncRealityObjectsPayload.STREAM_CODEC,
                com.reality.neoforge.network.realityobject.ClientboundSyncRealityObjectsPayload::handle
        );

        registrar.playToClient(
                com.reality.neoforge.network.realityobject.ClientboundRemoveRealityObjectsPayload.TYPE,
                com.reality.neoforge.network.realityobject.ClientboundRemoveRealityObjectsPayload.STREAM_CODEC,
                com.reality.neoforge.network.realityobject.ClientboundRemoveRealityObjectsPayload::handle
        );

        // M7 (T16): Resource Manifest and Chunk Transfer Payloads
        registrar.playToClient(
                com.reality.neoforge.network.resource.ClientboundResourceManifestPayload.TYPE,
                com.reality.neoforge.network.resource.ClientboundResourceManifestPayload.STREAM_CODEC,
                com.reality.neoforge.network.resource.ClientboundResourceManifestPayload::handle
        );

        registrar.playToClient(
                com.reality.neoforge.network.resource.ClientboundResourceChunkPayload.TYPE,
                com.reality.neoforge.network.resource.ClientboundResourceChunkPayload.STREAM_CODEC,
                com.reality.neoforge.network.resource.ClientboundResourceChunkPayload::handle
        );

        // M8: Reality Items synchronization
        registrar.playToClient(
                com.reality.neoforge.network.item.ClientboundSyncRealityItemsPayload.TYPE,
                com.reality.neoforge.network.item.ClientboundSyncRealityItemsPayload.STREAM_CODEC,
                com.reality.neoforge.network.item.ClientboundSyncRealityItemsPayload::handle
        );
    }

    private static void registerWorldActions(PayloadRegistrar registrar) {
        // M5 (T13): Reality Object Interaction Request
        registrar.playToServer(
                com.reality.neoforge.network.realityobject.ServerboundInteractRealityObjectPayload.TYPE,
                com.reality.neoforge.network.realityobject.ServerboundInteractRealityObjectPayload.STREAM_CODEC,
                com.reality.neoforge.network.realityobject.ServerboundInteractRealityObjectPayload::handle
        );

        // M7 (T16): Resource Requests and Acknowledgements
        registrar.playToServer(
                com.reality.neoforge.network.resource.ServerboundRequestResourcePayload.TYPE,
                com.reality.neoforge.network.resource.ServerboundRequestResourcePayload.STREAM_CODEC,
                com.reality.neoforge.network.resource.ServerboundRequestResourcePayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.resource.ServerboundResourceAckPayload.TYPE,
                com.reality.neoforge.network.resource.ServerboundResourceAckPayload.STREAM_CODEC,
                com.reality.neoforge.network.resource.ServerboundResourceAckPayload::handle
        );

        // M7: Creator Tool Target Configuration
        registrar.playToServer(
                com.reality.neoforge.network.editor.ServerboundConfigureBlockTargetPayload.TYPE,
                com.reality.neoforge.network.editor.ServerboundConfigureBlockTargetPayload.STREAM_CODEC,
                com.reality.neoforge.network.editor.ServerboundConfigureBlockTargetPayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.editor.ServerboundConfigureEntityTargetPayload.TYPE,
                com.reality.neoforge.network.editor.ServerboundConfigureEntityTargetPayload.STREAM_CODEC,
                com.reality.neoforge.network.editor.ServerboundConfigureEntityTargetPayload::handle
        );

        // M8 / T17: Reality Item in-game creation payload
        registrar.playToServer(
                com.reality.neoforge.network.item.ServerboundSaveRealityItemPayload.TYPE,
                com.reality.neoforge.network.item.ServerboundSaveRealityItemPayload.STREAM_CODEC,
                com.reality.neoforge.network.item.ServerboundSaveRealityItemPayload::handle
        );
    }
}
