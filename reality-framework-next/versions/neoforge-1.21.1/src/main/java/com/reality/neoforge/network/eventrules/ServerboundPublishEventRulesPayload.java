package com.reality.neoforge.network.eventrules;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.editor.eventrule.ServerEventRuleEditorHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ServerboundPublishEventRulesPayload(String comment) implements CustomPacketPayload {

    public static final Type<ServerboundPublishEventRulesPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "publish_event_rules"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundPublishEventRulesPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> buf.writeUtf(payload.comment() != null ? payload.comment() : "", 512),
                    buf -> new ServerboundPublishEventRulesPayload(buf.readUtf(512))
            );

    public static void handle(ServerboundPublishEventRulesPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                ServerEventRuleEditorHandler.handlePublish(serverPlayer, payload.comment());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
