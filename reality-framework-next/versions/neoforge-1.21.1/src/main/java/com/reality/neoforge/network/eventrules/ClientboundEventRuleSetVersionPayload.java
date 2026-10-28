package com.reality.neoforge.network.eventrules;

import com.reality.neoforge.RealityMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record ClientboundEventRuleSetVersionPayload(
        long version,
        long publishedTimestamp,
        String description
) implements CustomPacketPayload {

    public static final Type<ClientboundEventRuleSetVersionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "event_rule_set_version"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundEventRuleSetVersionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buf, payload) -> {
                        buf.writeVarLong(payload.version());
                        buf.writeVarLong(payload.publishedTimestamp());
                        buf.writeUtf(payload.description() != null ? payload.description() : "", 512);
                    },
                    buf -> new ClientboundEventRuleSetVersionPayload(
                            buf.readVarLong(),
                            buf.readVarLong(),
                            buf.readUtf(512)
                    )
            );

    public static void handle(ClientboundEventRuleSetVersionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            RealityMod.LOGGER.info("[RealityFramework] Received published event rule set version v{}", payload.version());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
