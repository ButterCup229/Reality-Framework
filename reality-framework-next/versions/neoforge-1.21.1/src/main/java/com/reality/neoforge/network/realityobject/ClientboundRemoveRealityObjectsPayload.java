package com.reality.neoforge.network.realityobject;

import com.reality.core.realityobject.RealityObjectId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.realityobject.ClientRealityObjectCache;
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
 * Server-to-client packet notifying the client to remove Reality Objects that left sync range.
 */
public record ClientboundRemoveRealityObjectsPayload(
        List<RealityObjectId> ids
) implements CustomPacketPayload {

    public static final Type<ClientboundRemoveRealityObjectsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "remove_reality_objects"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundRemoveRealityObjectsPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundRemoveRealityObjectsPayload::write,
                    ClientboundRemoveRealityObjectsPayload::read
            );

    public ClientboundRemoveRealityObjectsPayload {
        Objects.requireNonNull(ids, "ids must not be null");
        ids = List.copyOf(ids);
    }

    public static void write(FriendlyByteBuf buf, ClientboundRemoveRealityObjectsPayload payload) {
        buf.writeVarInt(payload.ids().size());
        for (RealityObjectId id : payload.ids()) {
            buf.writeUtf(id.asString(), 256);
        }
    }

    public static ClientboundRemoveRealityObjectsPayload read(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<RealityObjectId> ids = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ids.add(RealityObjectId.parse(buf.readUtf(256)));
        }
        return new ClientboundRemoveRealityObjectsPayload(ids);
    }

    public static void handle(ClientboundRemoveRealityObjectsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) {
                ClientRealityObjectCache.getInstance().applyRemove(payload.ids());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
