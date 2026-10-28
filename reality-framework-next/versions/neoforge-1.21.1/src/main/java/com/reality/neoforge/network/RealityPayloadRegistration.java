package com.reality.neoforge.network;

import com.reality.core.metadata.RealityVersions;
import com.reality.neoforge.RealityMod;
import net.neoforged.neoforge.network.event.RegisterPayloadHandlersEvent;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;


/** All active protocol registrations. Broadcast helpers live in NeoForgeNetworkHandler. */
final class RealityPayloadRegistration {
    private RealityPayloadRegistration() {}
    public static void register(RegisterPayloadHandlersEvent event) {
        event.registrar(RealityMod.MOD_ID).optional().versioned("render-1")
                .playToClient(com.reality.neoforge.network.creator.BuildingRenderBoundary.TYPE,
                        com.reality.neoforge.network.creator.BuildingRenderBoundary.CODEC,
                        com.reality.neoforge.network.creator.BuildingRenderBoundary::handle);
        PayloadRegistrar registrar = event.registrar(RealityMod.MOD_ID).versioned(String.valueOf(RealityVersions.PROTOCOL_VERSION));
        registrar.playToClient(com.reality.neoforge.network.creator.BuildingCachePayload.TYPE,com.reality.neoforge.network.creator.BuildingCachePayload.CODEC,com.reality.neoforge.network.creator.BuildingCachePayload::handle);
        registrar.executesOn(net.neoforged.neoforge.network.registration.HandlerThread.NETWORK).playToServer(com.reality.neoforge.network.creator.BuildingCacheRequest.TYPE,com.reality.neoforge.network.creator.BuildingCacheRequest.CODEC,com.reality.neoforge.network.creator.BuildingCacheRequest::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.BuildingSceneLightPayload.TYPE,com.reality.neoforge.network.creator.BuildingSceneLightPayload.STREAM_CODEC,com.reality.neoforge.network.creator.BuildingSceneLightPayload::handle);
        registrar.playToServer(com.reality.neoforge.network.creator.PlayerInputPayload.TYPE,com.reality.neoforge.network.creator.PlayerInputPayload.CODEC,com.reality.neoforge.network.creator.PlayerInputPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.PlayerInputBindingsPayload.TYPE,com.reality.neoforge.network.creator.PlayerInputBindingsPayload.CODEC,com.reality.neoforge.network.creator.PlayerInputBindingsPayload::handle);
        registrar.playToServer(com.reality.neoforge.network.creator.ItemAirClickPayload.TYPE,com.reality.neoforge.network.creator.ItemAirClickPayload.CODEC,com.reality.neoforge.network.creator.ItemAirClickPayload::handle);
        registrar.playToServer(com.reality.neoforge.network.creator.BlueprintPickBlockPayload.TYPE,com.reality.neoforge.network.creator.BlueprintPickBlockPayload.CODEC,com.reality.neoforge.network.creator.BlueprintPickBlockPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.VoicePolicyPayload.TYPE,com.reality.neoforge.network.creator.VoicePolicyPayload.CODEC,com.reality.neoforge.network.creator.VoicePolicyPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.MediaPlaybackPayload.TYPE,com.reality.neoforge.network.creator.MediaPlaybackPayload.CODEC,com.reality.neoforge.network.creator.MediaPlaybackPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.MediaPlaybackBatchPayload.TYPE,com.reality.neoforge.network.creator.MediaPlaybackBatchPayload.CODEC,com.reality.neoforge.network.creator.MediaPlaybackBatchPayload::handle);
        registrar.playToServer(com.reality.neoforge.network.creator.StatusDisplaySubscriptionPayload.TYPE,com.reality.neoforge.network.creator.StatusDisplaySubscriptionPayload.CODEC,com.reality.neoforge.network.creator.StatusDisplaySubscriptionPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.StatusDisplaysPayload.TYPE,com.reality.neoforge.network.creator.StatusDisplaysPayload.CODEC,com.reality.neoforge.network.creator.StatusDisplaysPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.BookOpenPayload.TYPE,com.reality.neoforge.network.creator.BookOpenPayload.CODEC,com.reality.neoforge.network.creator.BookOpenPayload::handle);
        registrar.playToServer(com.reality.neoforge.network.creator.BookSavePayload.TYPE,com.reality.neoforge.network.creator.BookSavePayload.CODEC,com.reality.neoforge.network.creator.BookSavePayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.BookSavedPayload.TYPE,com.reality.neoforge.network.creator.BookSavedPayload.CODEC,com.reality.neoforge.network.creator.BookSavedPayload::handle);
        registrar.playToServer(com.reality.neoforge.network.creator.BudgetDisplaySubscriptionPayload.TYPE,
                com.reality.neoforge.network.creator.BudgetDisplaySubscriptionPayload.CODEC,
                com.reality.neoforge.network.creator.BudgetDisplaySubscriptionPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.BudgetDisplaysPayload.TYPE,
                com.reality.neoforge.network.creator.BudgetDisplaysPayload.CODEC,
                com.reality.neoforge.network.creator.BudgetDisplaysPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.ItemBudgetViewsPayload.TYPE,
                com.reality.neoforge.network.creator.ItemBudgetViewsPayload.CODEC,
                com.reality.neoforge.network.creator.ItemBudgetViewsPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.BlockBudgetViewPayload.TYPE,com.reality.neoforge.network.creator.BlockBudgetViewPayload.CODEC,com.reality.neoforge.network.creator.BlockBudgetViewPayload::handle);
        registrar.playToServer(com.reality.neoforge.network.creator.ExternalEditorRequestPayload.TYPE, com.reality.neoforge.network.creator.ExternalEditorRequestPayload.STREAM_CODEC, com.reality.neoforge.network.creator.ExternalEditorRequestPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.ExternalEditorReplyPayload.TYPE, com.reality.neoforge.network.creator.ExternalEditorReplyPayload.STREAM_CODEC, com.reality.neoforge.network.creator.ExternalEditorReplyPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.BlueprintWorldValuesPayload.TYPE,
                com.reality.neoforge.network.creator.BlueprintWorldValuesPayload.STREAM_CODEC,
                com.reality.neoforge.network.creator.BlueprintWorldValuesPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.ItemBlueprintsPayload.TYPE,
                com.reality.neoforge.network.creator.ItemBlueprintsPayload.STREAM_CODEC,
                com.reality.neoforge.network.creator.ItemBlueprintsPayload::handle);
        registrar.playToClient(com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload.TYPE,
                com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload.STREAM_CODEC,
                com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload::handle);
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

        // Serverbound payloads
        registrar.playToServer(
                ServerboundSaveVariableDefinitionPayload.TYPE,
                ServerboundSaveVariableDefinitionPayload.STREAM_CODEC,
                ServerboundSaveVariableDefinitionPayload::handle
        );

        registrar.playToServer(
                ServerboundSetPlayerVariablePayload.TYPE,
                ServerboundSetPlayerVariablePayload.STREAM_CODEC,
                ServerboundSetPlayerVariablePayload::handle
        );

        registrar.playToServer(
                ServerboundRequestPlayerVariableValuePayload.TYPE,
                ServerboundRequestPlayerVariableValuePayload.STREAM_CODEC,
                ServerboundRequestPlayerVariableValuePayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.rules.ServerboundRequestDraftRulesPayload.TYPE,
                com.reality.neoforge.network.rules.ServerboundRequestDraftRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ServerboundRequestDraftRulesPayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.rules.ServerboundSaveDraftRulePayload.TYPE,
                com.reality.neoforge.network.rules.ServerboundSaveDraftRulePayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ServerboundSaveDraftRulePayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.rules.ServerboundDeleteDraftRulePayload.TYPE,
                com.reality.neoforge.network.rules.ServerboundDeleteDraftRulePayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ServerboundDeleteDraftRulePayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.rules.ServerboundSetRuleEnabledPayload.TYPE,
                com.reality.neoforge.network.rules.ServerboundSetRuleEnabledPayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ServerboundSetRuleEnabledPayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.rules.ServerboundCopyDraftRulePayload.TYPE,
                com.reality.neoforge.network.rules.ServerboundCopyDraftRulePayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ServerboundCopyDraftRulePayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.rules.ServerboundPublishRulesPayload.TYPE,
                com.reality.neoforge.network.rules.ServerboundPublishRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ServerboundPublishRulesPayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.rules.ServerboundRollbackRulesPayload.TYPE,
                com.reality.neoforge.network.rules.ServerboundRollbackRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ServerboundRollbackRulesPayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.rules.ServerboundRevertDraftPayload.TYPE,
                com.reality.neoforge.network.rules.ServerboundRevertDraftPayload.STREAM_CODEC,
                com.reality.neoforge.network.rules.ServerboundRevertDraftPayload::handle
        );

        // Stage B (T18 Gate 2.5): Event Rule & Sandboxed Script Payloads
        registrar.playToClient(
                com.reality.neoforge.network.eventrules.ClientboundEventRuleSetVersionPayload.TYPE,
                com.reality.neoforge.network.eventrules.ClientboundEventRuleSetVersionPayload.STREAM_CODEC,
                com.reality.neoforge.network.eventrules.ClientboundEventRuleSetVersionPayload::handle
        );

        registrar.playToClient(
                com.reality.neoforge.network.eventrules.ClientboundSyncDraftEventRulesPayload.TYPE,
                com.reality.neoforge.network.eventrules.ClientboundSyncDraftEventRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.eventrules.ClientboundSyncDraftEventRulesPayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.eventrules.ServerboundRequestDraftEventRulesPayload.TYPE,
                com.reality.neoforge.network.eventrules.ServerboundRequestDraftEventRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.eventrules.ServerboundRequestDraftEventRulesPayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.eventrules.ServerboundSaveDraftEventRulePayload.TYPE,
                com.reality.neoforge.network.eventrules.ServerboundSaveDraftEventRulePayload.STREAM_CODEC,
                com.reality.neoforge.network.eventrules.ServerboundSaveDraftEventRulePayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.eventrules.ServerboundDeleteDraftEventRulePayload.TYPE,
                com.reality.neoforge.network.eventrules.ServerboundDeleteDraftEventRulePayload.STREAM_CODEC,
                com.reality.neoforge.network.eventrules.ServerboundDeleteDraftEventRulePayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.eventrules.ServerboundPublishEventRulesPayload.TYPE,
                com.reality.neoforge.network.eventrules.ServerboundPublishEventRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.eventrules.ServerboundPublishEventRulesPayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.eventrules.ServerboundRevertDraftEventRulesPayload.TYPE,
                com.reality.neoforge.network.eventrules.ServerboundRevertDraftEventRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.eventrules.ServerboundRevertDraftEventRulesPayload::handle
        );

        registrar.playToServer(
                com.reality.neoforge.network.eventrules.ServerboundRollbackEventRulesPayload.TYPE,
                com.reality.neoforge.network.eventrules.ServerboundRollbackEventRulesPayload.STREAM_CODEC,
                com.reality.neoforge.network.eventrules.ServerboundRollbackEventRulesPayload::handle
        );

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

        RealityMod.LOGGER.info("[RealityFramework] Registered network payload channels for protocol v{}", RealityVersions.PROTOCOL_VERSION);
    }
}
