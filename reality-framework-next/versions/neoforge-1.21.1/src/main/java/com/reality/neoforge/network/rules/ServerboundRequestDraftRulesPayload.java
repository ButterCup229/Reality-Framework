package com.reality.neoforge.network.rules;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.rule.ServerRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ServerboundRequestDraftRulesPayload() implements CustomPacketPayload {

    public static final Type<ServerboundRequestDraftRulesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "request_draft_rules"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundRequestDraftRulesPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {},
                    buf -> new ServerboundRequestDraftRulesPayload()
            );

    public static void handle(ServerboundRequestDraftRulesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerRuleEditorHandler.handleRequestDraft(serverPlayer);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
