package com.reality.neoforge.network.eventrules;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.eventrule.ServerEventRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ServerboundRequestDraftEventRulesPayload() implements CustomPacketPayload {

    public static final Type<ServerboundRequestDraftEventRulesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "request_draft_event_rules"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundRequestDraftEventRulesPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {},
                    buf -> new ServerboundRequestDraftEventRulesPayload()
            );

    public static void handle(ServerboundRequestDraftEventRulesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerEventRuleEditorHandler.handleRequestDraft(serverPlayer);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
