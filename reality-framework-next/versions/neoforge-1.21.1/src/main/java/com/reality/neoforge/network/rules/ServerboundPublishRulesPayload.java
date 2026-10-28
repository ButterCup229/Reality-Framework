package com.reality.neoforge.network.rules;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.rule.ServerRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ServerboundPublishRulesPayload(String comment) implements CustomPacketPayload {

    public static final Type<ServerboundPublishRulesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "publish_rules"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundPublishRulesPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeUtf(payload.comment() != null ? payload.comment() : "", 512),
                    buf -> new ServerboundPublishRulesPayload(buf.readUtf(512))
            );

    public static void handle(ServerboundPublishRulesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerRuleEditorHandler.handlePublish(serverPlayer, payload.comment());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
