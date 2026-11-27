package com.reality.neoforge.network;

import com.reality.neoforge.network.creator.BlockBudgetViewPayload;
import com.reality.neoforge.network.creator.BlueprintPickBlockPayload;
import com.reality.neoforge.network.creator.BlueprintWorldValuesPayload;
import com.reality.neoforge.network.creator.BookOpenPayload;
import com.reality.neoforge.network.creator.BookSavePayload;
import com.reality.neoforge.network.creator.BookSavedPayload;
import com.reality.neoforge.network.creator.BudgetDisplaySubscriptionPayload;
import com.reality.neoforge.network.creator.BudgetDisplaysPayload;
import com.reality.neoforge.network.creator.ExternalEditorReplyPayload;
import com.reality.neoforge.network.creator.ExternalEditorRequestPayload;
import com.reality.neoforge.network.creator.ItemAirClickPayload;
import com.reality.neoforge.network.creator.ItemAreaViewPayload;
import com.reality.neoforge.network.creator.ItemAreaViewReply;
import com.reality.neoforge.network.creator.ItemBlueprintsPayload;
import com.reality.neoforge.network.creator.ItemBudgetViewsPayload;
import com.reality.neoforge.network.creator.ItemDefinitionSnapshotPayload;
import com.reality.neoforge.network.creator.MediaPlaybackBatchPayload;
import com.reality.neoforge.network.creator.MediaPlaybackPayload;
import com.reality.neoforge.network.creator.PlayerInputBindingsPayload;
import com.reality.neoforge.network.creator.PlayerInputPayload;
import com.reality.neoforge.network.creator.StatusDisplaySubscriptionPayload;
import com.reality.neoforge.network.creator.StatusDisplaysPayload;
import com.reality.neoforge.network.creator.VoicePolicyPayload;
import com.reality.neoforge.network.eventrules.ClientboundEventRuleSetVersionPayload;
import com.reality.neoforge.network.eventrules.ClientboundSyncDraftEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundDeleteDraftEventRulePayload;
import com.reality.neoforge.network.eventrules.ServerboundPublishEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundRequestDraftEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundRevertDraftEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundRollbackEventRulesPayload;
import com.reality.neoforge.network.eventrules.ServerboundSaveDraftEventRulePayload;
import com.reality.neoforge.network.rules.ServerboundCopyDraftRulePayload;
import com.reality.neoforge.network.rules.ServerboundDeleteDraftRulePayload;
import com.reality.neoforge.network.rules.ServerboundPublishRulesPayload;
import com.reality.neoforge.network.rules.ServerboundRequestDraftRulesPayload;
import com.reality.neoforge.network.rules.ServerboundRevertDraftPayload;
import com.reality.neoforge.network.rules.ServerboundRollbackRulesPayload;
import com.reality.neoforge.network.rules.ServerboundSaveDraftRulePayload;
import com.reality.neoforge.network.rules.ServerboundSetRuleEnabledPayload;
import net.neoforged.neoforge.network.registration.PayloadRegistrar;

final class EditorPayloadRegistration {
    private EditorPayloadRegistration() {}

    static void registerCreator(PayloadRegistrar registrar) {
        registrar.playToServer(PlayerInputPayload.TYPE,PlayerInputPayload.CODEC,PlayerInputPayload::handle);
        registrar.playToClient(PlayerInputBindingsPayload.TYPE,PlayerInputBindingsPayload.CODEC,PlayerInputBindingsPayload::handle);
        registrar.playToServer(ItemAirClickPayload.TYPE,ItemAirClickPayload.CODEC,ItemAirClickPayload::handle);
        registrar.playToServer(BlueprintPickBlockPayload.TYPE,BlueprintPickBlockPayload.CODEC,BlueprintPickBlockPayload::handle);
        registrar.playToClient(VoicePolicyPayload.TYPE,VoicePolicyPayload.CODEC,VoicePolicyPayload::handle);
        registrar.playToClient(ItemAreaViewPayload.TYPE,ItemAreaViewPayload.CODEC,ItemAreaViewPayload::handle);
        registrar.playToServer(ItemAreaViewReply.TYPE,ItemAreaViewReply.CODEC,ItemAreaViewReply::handle);
        registrar.playToClient(MediaPlaybackPayload.TYPE,MediaPlaybackPayload.CODEC,MediaPlaybackPayload::handle);
        registrar.playToClient(MediaPlaybackBatchPayload.TYPE,MediaPlaybackBatchPayload.CODEC,MediaPlaybackBatchPayload::handle);
        registrar.playToServer(StatusDisplaySubscriptionPayload.TYPE,StatusDisplaySubscriptionPayload.CODEC,StatusDisplaySubscriptionPayload::handle);
        registrar.playToClient(StatusDisplaysPayload.TYPE,StatusDisplaysPayload.CODEC,StatusDisplaysPayload::handle);
        registrar.playToClient(BookOpenPayload.TYPE,BookOpenPayload.CODEC,BookOpenPayload::handle);
        registrar.playToServer(BookSavePayload.TYPE,BookSavePayload.CODEC,BookSavePayload::handle);
        registrar.playToClient(BookSavedPayload.TYPE,BookSavedPayload.CODEC,BookSavedPayload::handle);
        registrar.playToServer(BudgetDisplaySubscriptionPayload.TYPE,
                BudgetDisplaySubscriptionPayload.CODEC,
                BudgetDisplaySubscriptionPayload::handle);
        registrar.playToClient(BudgetDisplaysPayload.TYPE,
                BudgetDisplaysPayload.CODEC,
                BudgetDisplaysPayload::handle);
        registrar.playToClient(ItemBudgetViewsPayload.TYPE,
                ItemBudgetViewsPayload.CODEC,
                ItemBudgetViewsPayload::handle);
        registrar.playToClient(BlockBudgetViewPayload.TYPE,BlockBudgetViewPayload.CODEC,BlockBudgetViewPayload::handle);
        registrar.playToServer(ExternalEditorRequestPayload.TYPE, ExternalEditorRequestPayload.STREAM_CODEC, ExternalEditorRequestPayload::handle);
        registrar.playToClient(ExternalEditorReplyPayload.TYPE, ExternalEditorReplyPayload.STREAM_CODEC, ExternalEditorReplyPayload::handle);
        registrar.playToClient(BlueprintWorldValuesPayload.TYPE,
                BlueprintWorldValuesPayload.STREAM_CODEC,
                BlueprintWorldValuesPayload::handle);
        registrar.playToClient(ItemBlueprintsPayload.TYPE,
                ItemBlueprintsPayload.STREAM_CODEC,
                ItemBlueprintsPayload::handle);
        registrar.playToClient(ItemDefinitionSnapshotPayload.TYPE,
                ItemDefinitionSnapshotPayload.STREAM_CODEC,
                ItemDefinitionSnapshotPayload::handle);
    }

    static void registerRuleCommands(PayloadRegistrar registrar) {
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
                ServerboundRequestDraftRulesPayload.TYPE,
                ServerboundRequestDraftRulesPayload.STREAM_CODEC,
                ServerboundRequestDraftRulesPayload::handle
        );

        registrar.playToServer(
                ServerboundSaveDraftRulePayload.TYPE,
                ServerboundSaveDraftRulePayload.STREAM_CODEC,
                ServerboundSaveDraftRulePayload::handle
        );

        registrar.playToServer(
                ServerboundDeleteDraftRulePayload.TYPE,
                ServerboundDeleteDraftRulePayload.STREAM_CODEC,
                ServerboundDeleteDraftRulePayload::handle
        );

        registrar.playToServer(
                ServerboundSetRuleEnabledPayload.TYPE,
                ServerboundSetRuleEnabledPayload.STREAM_CODEC,
                ServerboundSetRuleEnabledPayload::handle
        );

        registrar.playToServer(
                ServerboundCopyDraftRulePayload.TYPE,
                ServerboundCopyDraftRulePayload.STREAM_CODEC,
                ServerboundCopyDraftRulePayload::handle
        );

        registrar.playToServer(
                ServerboundPublishRulesPayload.TYPE,
                ServerboundPublishRulesPayload.STREAM_CODEC,
                ServerboundPublishRulesPayload::handle
        );

        registrar.playToServer(
                ServerboundRollbackRulesPayload.TYPE,
                ServerboundRollbackRulesPayload.STREAM_CODEC,
                ServerboundRollbackRulesPayload::handle
        );

        registrar.playToServer(
                ServerboundRevertDraftPayload.TYPE,
                ServerboundRevertDraftPayload.STREAM_CODEC,
                ServerboundRevertDraftPayload::handle
        );
    }

    static void registerEventRules(PayloadRegistrar registrar) {
        // Stage B (T18 Gate 2.5): Event Rule & Sandboxed Script Payloads
        registrar.playToClient(
                ClientboundEventRuleSetVersionPayload.TYPE,
                ClientboundEventRuleSetVersionPayload.STREAM_CODEC,
                ClientboundEventRuleSetVersionPayload::handle
        );

        registrar.playToClient(
                ClientboundSyncDraftEventRulesPayload.TYPE,
                ClientboundSyncDraftEventRulesPayload.STREAM_CODEC,
                ClientboundSyncDraftEventRulesPayload::handle
        );

        registrar.playToServer(
                ServerboundRequestDraftEventRulesPayload.TYPE,
                ServerboundRequestDraftEventRulesPayload.STREAM_CODEC,
                ServerboundRequestDraftEventRulesPayload::handle
        );

        registrar.playToServer(
                ServerboundSaveDraftEventRulePayload.TYPE,
                ServerboundSaveDraftEventRulePayload.STREAM_CODEC,
                ServerboundSaveDraftEventRulePayload::handle
        );

        registrar.playToServer(
                ServerboundDeleteDraftEventRulePayload.TYPE,
                ServerboundDeleteDraftEventRulePayload.STREAM_CODEC,
                ServerboundDeleteDraftEventRulePayload::handle
        );

        registrar.playToServer(
                ServerboundPublishEventRulesPayload.TYPE,
                ServerboundPublishEventRulesPayload.STREAM_CODEC,
                ServerboundPublishEventRulesPayload::handle
        );

        registrar.playToServer(
                ServerboundRevertDraftEventRulesPayload.TYPE,
                ServerboundRevertDraftEventRulesPayload.STREAM_CODEC,
                ServerboundRevertDraftEventRulesPayload::handle
        );

        registrar.playToServer(
                ServerboundRollbackEventRulesPayload.TYPE,
                ServerboundRollbackEventRulesPayload.STREAM_CODEC,
                ServerboundRollbackEventRulesPayload::handle
        );
    }
}
