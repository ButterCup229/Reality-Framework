package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Optional wider scheduling metadata for up to 64 boards with 33 cards each.
 * The original byte-sized channel remains available to older clients. */
public record BuildingLayerPriorityPayload(ResourceLocation dimension,long version,List<Entry> entries) implements CustomPacketPayload {
    public static final int MAX_ENTRIES=1024, LAST=64*33;
    public record Entry(long section,int rank){public Entry{if(rank< -1||rank>LAST)throw new IllegalArgumentException("Invalid layer rank");}}
    public BuildingLayerPriorityPayload{Objects.requireNonNull(dimension);entries=List.copyOf(entries);if(version<=0||entries.size()>MAX_ENTRIES)throw new IllegalArgumentException("Invalid scheduling batch");}
    public static final Type<BuildingLayerPriorityPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_layer_priority"));
    public static final StreamCodec<FriendlyByteBuf,BuildingLayerPriorityPayload> CODEC=StreamCodec.of(
            (b,p)->{b.writeResourceLocation(p.dimension);b.writeVarLong(p.version);b.writeVarInt(p.entries.size());for(var e:p.entries){b.writeLong(e.section);b.writeVarInt(e.rank);}},
            b->{var dim=b.readResourceLocation();long version=b.readVarLong();int n=b.readVarInt();if(n<0||n>MAX_ENTRIES)throw new IllegalArgumentException("Invalid scheduling count");var rows=new ArrayList<Entry>(n);for(int i=0;i<n;i++)rows.add(new Entry(b.readLong(),b.readVarInt()));return new BuildingLayerPriorityPayload(dim,version,rows);});
    public static void handle(BuildingLayerPriorityPayload p,IPayloadContext context){context.enqueueWork(()->com.reality.neoforge.client.refresh.ClientBuildingSchedule.receive(p));}
    public int budgetBytes(){return 32+dimension.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+entries.size()*13;}
    /** Legacy hints may tie late layers, but never reverse them or alter content. */
    public BuildingPriorityPayload legacy(){return new BuildingPriorityPayload(dimension,version,entries.stream().map(e->new BuildingPriorityPayload.Entry(e.section,e.rank==LAST?BuildingPriorityPayload.LAST:Math.min(63,e.rank))).toList());}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
