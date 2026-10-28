package com.reality.neoforge.network.resource;

import com.reality.common.resource.transfer.ResourceChunk;
import com.reality.core.resource.ResourceId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.resource.NeoForgeClientResourceManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.PacketDistributor;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;

/**
 * Server-to-client packet carrying one chunk of resource data.
 */
public record ClientboundResourceChunkPayload(
        ResourceId resourceId,
        String expectedHash,
        int chunkIndex,
        int totalChunks,
        byte[] data
) implements CustomPacketPayload {

    public static final Type<ClientboundResourceChunkPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "resource_chunk"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundResourceChunkPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundResourceChunkPayload::write,
                    ClientboundResourceChunkPayload::read
            );

    public ClientboundResourceChunkPayload {
        Objects.requireNonNull(resourceId, "resourceId must not be null");
        Objects.requireNonNull(expectedHash, "expectedHash must not be null");
        Objects.requireNonNull(data, "data must not be null");
        new ResourceChunk(resourceId, expectedHash, chunkIndex, totalChunks, data);
    }

    public static void write(FriendlyByteBuf buf, ClientboundResourceChunkPayload payload) {
        buf.writeUtf(payload.resourceId.asString(), 256);
        buf.writeUtf(payload.expectedHash, 128);
        buf.writeVarInt(payload.chunkIndex);
        buf.writeVarInt(payload.totalChunks);
        buf.writeByteArray(payload.data);
    }

    public static ClientboundResourceChunkPayload read(FriendlyByteBuf buf) {
        ResourceId id = ResourceId.parse(buf.readUtf(256));
        String hash = buf.readUtf(128);
        int chunkIdx = buf.readVarInt();
        int total = buf.readVarInt();
        byte[] data = buf.readByteArray(ResourceChunk.MAX_CHUNK_BYTES);
        return new ClientboundResourceChunkPayload(id, hash, chunkIdx, total, data);
    }

    public static void handle(ClientboundResourceChunkPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) {
                ResourceChunk chunk = new ResourceChunk(
                        payload.resourceId(),
                        payload.expectedHash(),
                        payload.chunkIndex(),
                        payload.totalChunks(),
                        payload.data()
                );
                boolean accepted = NeoForgeClientResourceManager.getInstance().handleChunkReceived(chunk);

                // Send ACK back to server
                if (accepted) PacketDistributor.sendToServer(new ServerboundResourceAckPayload(payload.resourceId(), payload.expectedHash(), payload.chunkIndex()));
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
