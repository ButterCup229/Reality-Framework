package com.reality.neoforge.network.item;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.reality.common.realityitem.JsonRealityItemStore;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.neoforge.RealityMod;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.List;
import java.util.Objects;

/**
 * Synchronizes external data-driven Reality Item definitions from server to client.
 */
public record ClientboundSyncRealityItemsPayload(
        List<RealityItemDefinition> definitions
) implements CustomPacketPayload {

    public static final int MAX_PAYLOAD_BYTES = 2097152; // 2MB buffer

    public static final Type<ClientboundSyncRealityItemsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "sync_reality_items"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundSyncRealityItemsPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundSyncRealityItemsPayload::write,
                    ClientboundSyncRealityItemsPayload::read
            );

    public ClientboundSyncRealityItemsPayload {
        Objects.requireNonNull(definitions, "definitions must not be null");
        definitions = List.copyOf(definitions);
    }

    public static void write(FriendlyByteBuf buf, ClientboundSyncRealityItemsPayload payload) {
        JsonArray arr = JsonRealityItemStore.serializeAll(payload.definitions());
        buf.writeUtf(arr.toString(), MAX_PAYLOAD_BYTES);
    }

    public static ClientboundSyncRealityItemsPayload read(FriendlyByteBuf buf) {
        String json = buf.readUtf(MAX_PAYLOAD_BYTES);
        JsonArray arr = JsonParser.parseString(json).getAsJsonArray();
        List<RealityItemDefinition> definitions = JsonRealityItemStore.deserializeAll(arr);
        return new ClientboundSyncRealityItemsPayload(definitions);
    }

    public static void handle(ClientboundSyncRealityItemsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            var registry = com.reality.neoforge.client.state.ClientRealityItemCache.getInstance().getRegistry();
            registry.resetToDefaultSeeds();
            registry.registerAll(payload.definitions());
            RealityMod.LOGGER.info("[RealityFramework] Synced {} Reality Items to client cache", payload.definitions().size());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
