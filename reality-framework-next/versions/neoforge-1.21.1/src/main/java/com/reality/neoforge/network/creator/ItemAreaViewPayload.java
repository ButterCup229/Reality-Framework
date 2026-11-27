package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Only server-selected nearby source tokens are offered for camera visibility checks. */
public record ItemAreaViewPayload(ResourceLocation dimension,long revision,List<Point> points) implements CustomPacketPayload {
    public record Point(UUID token,double x,double y,double z){
        public Point{Objects.requireNonNull(token);if(!Double.isFinite(x)||!Double.isFinite(y)||!Double.isFinite(z))throw new IllegalArgumentException("Invalid source position");}
    }
    public static final Type<ItemAreaViewPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","item_area_view"));
    public ItemAreaViewPayload{Objects.requireNonNull(dimension);points=List.copyOf(points);if(revision<1||points.size()>128)throw new IllegalArgumentException("Invalid area view batch");}
    public static final StreamCodec<FriendlyByteBuf,ItemAreaViewPayload> CODEC=StreamCodec.of((b,p)->{
        b.writeResourceLocation(p.dimension);b.writeVarLong(p.revision);b.writeVarInt(p.points.size());
        for(var point:p.points){b.writeUUID(point.token);b.writeDouble(point.x);b.writeDouble(point.y);b.writeDouble(point.z);}
    },b->{
        var dimension=b.readResourceLocation();long revision=b.readVarLong();int count=b.readVarInt();
        if(count<0||count>128)throw new IllegalArgumentException("Area view batch too large");
        var points=new ArrayList<Point>();for(int i=0;i<count;i++)points.add(new Point(b.readUUID(),b.readDouble(),b.readDouble(),b.readDouble()));
        return new ItemAreaViewPayload(dimension,revision,points);
    });
    public static void handle(ItemAreaViewPayload payload,IPayloadContext context){context.enqueueWork(()->com.reality.neoforge.client.media.ClientItemAreaView.accept(payload));}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
