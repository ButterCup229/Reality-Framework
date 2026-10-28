package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Optional progressive notification batch. Does not hold presentation or carry world state. */
public record BuildingRenderBoundary(ResourceLocation dimension, long version, boolean begin) implements CustomPacketPayload {
    public static final Type<BuildingRenderBoundary> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_render_boundary"));
    public BuildingRenderBoundary {
        java.util.Objects.requireNonNull(dimension);
        if(version <= 0) throw new IllegalArgumentException("Invalid render version");
    }
    public static final StreamCodec<FriendlyByteBuf, BuildingRenderBoundary> CODEC = StreamCodec.of(
            (b,p)->{b.writeResourceLocation(p.dimension);b.writeVarLong(p.version);b.writeBoolean(p.begin);},
            b->new BuildingRenderBoundary(b.readResourceLocation(),b.readVarLong(),b.readBoolean()));
    public static void handle(BuildingRenderBoundary p, IPayloadContext context) {
        context.enqueueWork(()->com.reality.neoforge.client.refresh.BuildingRefreshBatch.boundary(p));
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
