package com.reality.neoforge.network.creator;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Optional transport for identical full-air snapshots. Each section keeps its own
 * sequence and recovery identity; ownership remains in the existing verified blob. */
public record BuildingAirBatchPayload(UUID session,String scope,ResourceLocation dimension,
                                     String hash,String owner,List<Entry> entries,byte[] data) implements CustomPacketPayload {
    public static final int MAX_ENTRIES=64, MAX_PENDING=1024, SERVER_WINDOW=MAX_PENDING-64;
    public static final Type<BuildingAirBatchPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_air_batch"));
    public record Entry(long sequence,long section) {}
    /** Conservative wire accounting: one shared header/body, then two longs per section.
     * UTF-8 is at most three bytes per UTF-16 code unit; fixed overhead includes framing. */
    public static int firstEntryBudgetBytes(ResourceLocation dimension,String owner,int bodyBytes){
        return BuildingCachePayload.useBudgetBytes(dimension,owner,bodyBytes);
    }
    public BuildingAirBatchPayload {
        if(!BuildingCacheBlob.validHash(scope)||!BuildingCacheBlob.validHash(hash)||owner.length()>8192
                ||entries.isEmpty()||entries.size()>MAX_ENTRIES||data.length>BuildingCacheBlob.MAX_COMPRESSED)
            throw new IllegalArgumentException("Invalid air batch");
        entries=List.copyOf(entries);data=data.clone();
        long previous=0;
        for(var entry:entries){if(entry.sequence()<=previous)throw new IllegalArgumentException("Unordered air batch");previous=entry.sequence();}
    }
    @Override public byte[] data(){return data.clone();}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    public static final StreamCodec<FriendlyByteBuf,BuildingAirBatchPayload> CODEC=StreamCodec.of(
        (b,p)->{b.writeUUID(p.session);b.writeUtf(p.scope,64);b.writeResourceLocation(p.dimension);b.writeUtf(p.hash,64);b.writeUtf(p.owner,8192);
            b.writeVarInt(p.entries.size());for(var e:p.entries){b.writeLong(e.sequence());b.writeLong(e.section());}b.writeByteArray(p.data);},
        b->{var session=b.readUUID();var scope=b.readUtf(64);var dimension=b.readResourceLocation();var hash=b.readUtf(64);var owner=b.readUtf(8192);
            int count=b.readVarInt();if(count<1||count>MAX_ENTRIES)throw new IllegalArgumentException("Invalid air batch count");
            var entries=new ArrayList<Entry>(count);for(int i=0;i<count;i++)entries.add(new Entry(b.readLong(),b.readLong()));
            var p=new BuildingAirBatchPayload(session,scope,dimension,hash,owner,entries,b.readByteArray(BuildingCacheBlob.MAX_COMPRESSED));
            if(com.reality.common.diagnostics.BuildingFlowTrace.active())for(var e:entries)com.reality.common.diagnostics.BuildingFlowTrace.point("C_PACKET_AIR",e.sequence(),e.section(),hash,0);
            return p;});
    public static void handle(BuildingAirBatchPayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.buildingcache.ClientBuildingCache.receiveAirBatch(p));}
}
