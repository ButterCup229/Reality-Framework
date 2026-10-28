package com.reality.neoforge.network.rules;

import com.reality.neoforge.RealityMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/**
 * Server-to-client payload syncing the currently active RuleSetVersion.
 */
public record ClientboundRuleSetVersionPayload(long version, int ruleCount) implements CustomPacketPayload {

    public static final Type<ClientboundRuleSetVersionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "ruleset_version"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundRuleSetVersionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        buffer.writeVarLong(payload.version());
                        buffer.writeVarInt(payload.ruleCount());
                    },
                    buffer -> new ClientboundRuleSetVersionPayload(buffer.readVarLong(), buffer.readVarInt())
            );

    public static void handle(ClientboundRuleSetVersionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            RealityMod.LOGGER.debug("[RealityFramework] Received active RuleSetVersion v{} ({} rules)",
                    payload.version(), payload.ruleCount());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}