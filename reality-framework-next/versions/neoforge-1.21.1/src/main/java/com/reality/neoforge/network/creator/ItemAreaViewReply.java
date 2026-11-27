package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

public record ItemAreaViewReply(long revision,List<UUID> visible) implements CustomPacketPayload {
    public static final Type<ItemAreaViewReply> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","item_area_view_reply"));
    public ItemAreaViewReply{visible=List.copyOf(visible);if(revision<1||visible.size()>128||new HashSet<>(visible).size()!=visible.size())throw new IllegalArgumentException("Invalid area view reply");}
    public static final StreamCodec<FriendlyByteBuf,ItemAreaViewReply> CODEC=StreamCodec.of((b,p)->{b.writeVarLong(p.revision);b.writeVarInt(p.visible.size());p.visible.forEach(b::writeUUID);},b->{
        long revision=b.readVarLong();int count=b.readVarInt();if(count<0||count>128)throw new IllegalArgumentException("Area view reply too large");
        var visible=new ArrayList<UUID>();for(int i=0;i<count;i++)visible.add(b.readUUID());return new ItemAreaViewReply(revision,visible);
    });
    public static void handle(ItemAreaViewReply payload,IPayloadContext context){context.enqueueWork(()->{if(context.player() instanceof ServerPlayer player)com.reality.neoforge.item.blueprint.ItemAreaVisibility.reply(player,payload);});}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
