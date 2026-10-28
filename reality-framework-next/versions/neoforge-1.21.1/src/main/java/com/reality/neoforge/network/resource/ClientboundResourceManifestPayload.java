package com.reality.neoforge.network.resource;

import com.reality.core.resource.ResourceDescriptor;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceManifest;
import com.reality.core.resource.ResourceType;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.resource.NeoForgeClientResourceManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Server-to-client packet carrying the resource manifest.
 */
public record ClientboundResourceManifestPayload(
        long manifestVersion,
        List<ResourceDescriptor> descriptors
) implements CustomPacketPayload {

    public static final Type<ClientboundResourceManifestPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "resource_manifest"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundResourceManifestPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundResourceManifestPayload::write,
                    ClientboundResourceManifestPayload::read
            );

    public ClientboundResourceManifestPayload {
        Objects.requireNonNull(descriptors, "descriptors must not be null");
        descriptors = List.copyOf(descriptors);
        if (manifestVersion < 0 || descriptors.size() > 1024) throw new IllegalArgumentException("Invalid manifest size/version");
        long total = 0;
        var ids = new java.util.HashSet<ResourceId>();
        for (var desc : descriptors) {
            if (!ids.add(desc.id()) || desc.size() > 10L * 1024 * 1024 || !desc.hash().matches("[a-fA-F0-9]{64}")) throw new IllegalArgumentException("Invalid resource descriptor");
            total += desc.size();
        }
        if (total > 100L * 1024 * 1024) throw new IllegalArgumentException("Manifest exceeds world limit");
    }

    public static void write(FriendlyByteBuf buf, ClientboundResourceManifestPayload payload) {
        buf.writeLong(payload.manifestVersion);
        buf.writeVarInt(payload.descriptors.size());
        for (ResourceDescriptor desc : payload.descriptors) {
            buf.writeUtf(desc.id().asString(), 256);
            buf.writeUtf(desc.relativePath(), 512);
            buf.writeUtf(desc.hash(), 128);
            buf.writeVarLong(desc.size());
            buf.writeEnum(desc.type());
            buf.writeVarLong(desc.version());
        }
    }

    public static ClientboundResourceManifestPayload read(FriendlyByteBuf buf) {
        long version = buf.readLong();
        int count = buf.readVarInt();
        if (count < 0 || count > 1024) throw new IllegalArgumentException("Invalid manifest count");
        List<ResourceDescriptor> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ResourceId id = ResourceId.parse(buf.readUtf(256));
            String relPath = buf.readUtf(512);
            String hash = buf.readUtf(128);
            long size = buf.readVarLong();
            ResourceType type = buf.readEnum(ResourceType.class);
            long descVer = buf.readVarLong();
            list.add(new ResourceDescriptor(id, relPath, hash, size, type, descVer));
        }
        return new ClientboundResourceManifestPayload(version, list);
    }

    public static void handle(ClientboundResourceManifestPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) {
                ResourceManifest manifest = ResourceManifest.of(payload.manifestVersion(), payload.descriptors());
                NeoForgeClientResourceManager.getInstance().handleManifestReceived(manifest);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
