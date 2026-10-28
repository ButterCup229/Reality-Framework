package com.reality.neoforge.network.creator;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
public record ItemAirClickPayload(boolean sneaking) implements CustomPacketPayload {
    public static final Type<ItemAirClickPayload> TYPE=new Type<>(ResourceLocation.parse("reality:item_air_click"));
    public static final StreamCodec<FriendlyByteBuf,ItemAirClickPayload> CODEC=StreamCodec.of((b,p)->b.writeBoolean(p.sneaking),b->new ItemAirClickPayload(b.readBoolean()));
    public static void handle(ItemAirClickPayload p,IPayloadContext c){c.enqueueWork(()->{if(c.player() instanceof ServerPlayer player)com.reality.neoforge.item.blueprint.BlueprintClickActions.airAttack(player,p.sneaking);});}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
