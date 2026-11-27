package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Two opt-in proof bits per visible scheduling row. This carries no block
 * contents or player authorization. Older peers keep the original order packet. */
public record BuildingSkyOrderPayload(BuildingLayerPriorityPayload order, byte[] proofs) implements CustomPacketPayload {
    public static final Type<BuildingSkyOrderPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_sky_order"));
    public BuildingSkyOrderPayload {
        if (proofs.length != (order.entries().size()+3)/4) throw new IllegalArgumentException("Invalid sky proof count");
        proofs = proofs.clone();
    }
    @Override public byte[] proofs() { return proofs.clone(); }
    public static final StreamCodec<FriendlyByteBuf, BuildingSkyOrderPayload> CODEC = StreamCodec.of((buf,p) -> {
        BuildingLayerPriorityPayload.CODEC.encode(buf,p.order);
        buf.writeBytes(p.proofs);
    }, buf -> {
        var order = BuildingLayerPriorityPayload.CODEC.decode(buf);
        var proofs = new byte[(order.entries().size()+3)/4];
        buf.readBytes(proofs);
        return new BuildingSkyOrderPayload(order,proofs);
    });
    public static void handle(BuildingSkyOrderPayload p, IPayloadContext context) {
        context.enqueueWork(() -> com.reality.neoforge.client.refresh.ClientBuildingSchedule.receive(p.order,p.proofs));
    }
    @Override public Type<BuildingSkyOrderPayload> type() { return TYPE; }
}
