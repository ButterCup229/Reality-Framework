package com.reality.neoforge.network.rules;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.rule.ServerRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ServerboundRevertDraftPayload() implements CustomPacketPayload {

    public static final Type<ServerboundRevertDraftPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "revert_draft"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundRevertDraftPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {},
                    buf -> new ServerboundRevertDraftPayload()
            );

    public static void handle(ServerboundRevertDraftPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerRuleEditorHandler.handleRevertDraft(serverPlayer);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
