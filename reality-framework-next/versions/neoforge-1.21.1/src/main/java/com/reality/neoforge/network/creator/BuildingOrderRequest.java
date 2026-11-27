package com.reality.neoforge.network.creator;

import com.reality.neoforge.creator.building.BuildingUpdateOrder;
import com.reality.neoforge.creator.building.BuildingScheduling;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Optional client preference. It grants no access and carries no coordinates or work budget. */
public record BuildingOrderRequest(BuildingUpdateOrder order) implements CustomPacketPayload {
    public BuildingOrderRequest { java.util.Objects.requireNonNull(order); }
    public static final Type<BuildingOrderRequest> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_order"));
    public static final StreamCodec<FriendlyByteBuf,BuildingOrderRequest> CODEC=StreamCodec.of(
            (b,p)->b.writeEnum(p.order),b->new BuildingOrderRequest(b.readEnum(BuildingUpdateOrder.class)));
    public static void handle(BuildingOrderRequest p,IPayloadContext context){
        if(context.player() instanceof ServerPlayer player)BuildingScheduling.offer(player,p.order);
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
