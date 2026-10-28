package com.reality.neoforge.network.resource;

import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourcePriority;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.server.resource.NeoForgeServerResourceManager;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Client-to-server packet requesting specific missing or updated resources.
 */
public record ServerboundRequestResourcePayload(
        List<RequestItem> requests
) implements CustomPacketPayload {

    public record RequestItem(ResourceId id, ResourcePriority priority) {}

    public static final Type<ServerboundRequestResourcePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "request_resource"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundRequestResourcePayload> STREAM_CODEC =
            StreamCodec.of(
                    ServerboundRequestResourcePayload::write,
                    ServerboundRequestResourcePayload::read
            );

    public ServerboundRequestResourcePayload {
        Objects.requireNonNull(requests, "requests must not be null");
        requests = List.copyOf(requests);
        if (requests.size() > 16) throw new IllegalArgumentException("Too many resource requests");
    }

    public static void write(FriendlyByteBuf buf, ServerboundRequestResourcePayload payload) {
        buf.writeVarInt(payload.requests.size());
        for (RequestItem item : payload.requests) {
            buf.writeUtf(item.id.asString(), 256);
            buf.writeEnum(item.priority);
        }
    }

    public static ServerboundRequestResourcePayload read(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        if (count < 0 || count > 16) throw new IllegalArgumentException("Invalid resource request count");
        List<RequestItem> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            ResourceId id = ResourceId.parse(buf.readUtf(256));
            ResourcePriority priority = buf.readEnum(ResourcePriority.class);
            list.add(new RequestItem(id, priority));
        }
        return new ServerboundRequestResourcePayload(list);
    }

    public static void handle(ServerboundRequestResourcePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                NeoForgeServerResourceManager.getInstance().handleResourceRequests(serverPlayer, payload.requests());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
