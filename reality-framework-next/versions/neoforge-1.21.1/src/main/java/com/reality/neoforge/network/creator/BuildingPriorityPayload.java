package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Optional scheduling hints sent before the existing state packets. No state, hash or ownership semantics. */
public record BuildingPriorityPayload(ResourceLocation dimension,long version,List<Entry> entries) implements CustomPacketPayload {
    public static final int MAX_ENTRIES=1024, LAST=64;
    public record Entry(long section,int rank){public Entry{if(rank< -1||rank>LAST)throw new IllegalArgumentException("Invalid layer rank");}}
    public BuildingPriorityPayload{
        Objects.requireNonNull(dimension);entries=List.copyOf(entries);
        if(version<=0||entries.size()>MAX_ENTRIES)throw new IllegalArgumentException("Invalid scheduling batch");
    }
    public static final Type<BuildingPriorityPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_priority"));
    public static final StreamCodec<FriendlyByteBuf,BuildingPriorityPayload> CODEC=StreamCodec.of(
            (b,p)->{b.writeResourceLocation(p.dimension);b.writeVarLong(p.version);b.writeVarInt(p.entries.size());for(var e:p.entries){b.writeLong(e.section);b.writeByte(e.rank);}},
            b->{var dimension=b.readResourceLocation();long version=b.readVarLong();int n=b.readVarInt();if(n<0||n>MAX_ENTRIES)throw new IllegalArgumentException("Invalid scheduling count");
                var rows=new ArrayList<Entry>(n);for(int i=0;i<n;i++)rows.add(new Entry(b.readLong(),b.readByte()));return new BuildingPriorityPayload(dimension,version,rows);});
    public static void handle(BuildingPriorityPayload p,IPayloadContext context){context.enqueueWork(()->com.reality.neoforge.client.refresh.ClientBuildingSchedule.receive(p));}
    /** Includes the variable-length dimension identifier, not just the section rows. */
    public int budgetBytes(){return 32+dimension.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8).length+entries.size()*9;}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
