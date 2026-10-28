package com.reality.neoforge.network.resource;

import com.reality.core.resource.ResourceId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.resource.NeoForgeServerResourceManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;

/**
 * Client-to-server acknowledgement of a received chunk.
 */
public record ServerboundResourceAckPayload(
        ResourceId resourceId,
        String hash,
        int chunkIndex
) implements CustomPacketPayload {

    public static final Type<ServerboundResourceAckPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "resource_ack"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundResourceAckPayload> STREAM_CODEC =
            StreamCodec.of(
                    ServerboundResourceAckPayload::write,
                    ServerboundResourceAckPayload::read
            );

    public ServerboundResourceAckPayload {
        Objects.requireNonNull(resourceId, "resourceId must not be null");
        if (hash == null || !hash.matches("[a-fA-F0-9]{64}")) throw new IllegalArgumentException("Invalid ACK hash");
    }

    public static void write(FriendlyByteBuf buf, ServerboundResourceAckPayload payload) {
        buf.writeUtf(payload.resourceId.asString(), 256);
        buf.writeUtf(payload.hash, 64);
        buf.writeVarInt(payload.chunkIndex);
    }

    public static ServerboundResourceAckPayload read(FriendlyByteBuf buf) {
        ResourceId id = ResourceId.parse(buf.readUtf(256));
        String hash = buf.readUtf(64);
        int chunkIdx = buf.readVarInt();
        return new ServerboundResourceAckPayload(id, hash, chunkIdx);
    }

    public static void handle(ServerboundResourceAckPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                NeoForgeServerResourceManager.getInstance().handleChunkAck(serverPlayer, payload.resourceId(), payload.hash(), payload.chunkIndex());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
