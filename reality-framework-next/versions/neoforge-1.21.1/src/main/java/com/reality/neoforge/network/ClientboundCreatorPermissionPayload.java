package com.reality.neoforge.network;

import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientCreatorPermissionState;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Server-authoritative creator capability mirror used only to shape the UI. */
public record ClientboundCreatorPermissionPayload(boolean creator) implements CustomPacketPayload {

    public static final Type<ClientboundCreatorPermissionPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "creator_permission"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundCreatorPermissionPayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> buffer.writeBoolean(payload.creator()),
                    buffer -> new ClientboundCreatorPermissionPayload(buffer.readBoolean())
            );

    public static void handle(ClientboundCreatorPermissionPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientCreatorPermissionState.getInstance().setCreator(payload.creator()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
