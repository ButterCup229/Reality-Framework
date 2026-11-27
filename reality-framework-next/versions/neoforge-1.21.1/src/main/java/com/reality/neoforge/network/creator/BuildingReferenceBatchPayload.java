package com.reality.neoforge.network.creator;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.diagnostics.BuildingFlowTrace;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** References only. The owner, dimension and session apply to every entry. Section
 * order and individual repair identities survive batching across different content hashes. */
public record BuildingReferenceBatchPayload(UUID session,String scope,ResourceLocation dimension,String owner,List<Entry> entries)
        implements CustomPacketPayload {
    public static final int LIMIT=64;
    public static final Type<BuildingReferenceBatchPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_source_refs"));
    public record Entry(long sequence,long section,String hash,boolean air) {}
    public BuildingReferenceBatchPayload{
        entries=List.copyOf(entries);
        if(!BuildingCacheBlob.validHash(scope)||owner.length()>8192||entries.isEmpty()||entries.size()>LIMIT)
            throw new IllegalArgumentException("Invalid building references");
        long previous=0;
        for(var entry:entries){
            if(entry.sequence()<=previous||!BuildingCacheBlob.validHash(entry.hash()))throw new IllegalArgumentException("Invalid building reference");
            previous=entry.sequence();
        }
    }
    public static int budgetBytes(boolean first,boolean newHash,ResourceLocation dimension,String owner){
        return 20+(newHash?32:0)+(first?144+dimension.toString().length()+io.netty.buffer.ByteBufUtil.utf8Bytes(owner):0);
    }
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    public static final StreamCodec<FriendlyByteBuf,BuildingReferenceBatchPayload> CODEC=StreamCodec.of((b,p)->{
        b.writeUUID(p.session);b.writeUtf(p.scope,64);b.writeResourceLocation(p.dimension);b.writeUtf(p.owner,8192);
        b.writeVarInt(p.entries.size());var dictionary=new HashMap<String,Integer>();long previous=0;
        for(var e:p.entries){
            b.writeVarLong(e.sequence-previous);previous=e.sequence;b.writeLong(e.section);
            var id=dictionary.get(e.hash);boolean fresh=id==null;
            if(fresh){id=dictionary.size();dictionary.put(e.hash,id);}
            b.writeByte((id<<1)|(e.air?1:0));if(fresh)b.writeBytes(HexFormat.of().parseHex(e.hash));
        }
    },b->{
        var session=b.readUUID();var scope=b.readUtf(64);var dim=b.readResourceLocation();var owner=b.readUtf(8192);
        int count=b.readVarInt();if(count<1||count>LIMIT)throw new IllegalArgumentException("Invalid reference count");
        var entries=new ArrayList<Entry>(count);var dictionary=new ArrayList<String>();long previous=0;
        for(int i=0;i<count;i++){
            long step=b.readVarLong();if(step<=0||step>Long.MAX_VALUE-previous)throw new IllegalArgumentException("Invalid reference order");
            previous+=step;long section=b.readLong();int token=b.readUnsignedByte(),id=token>>>1;
            if(id>dictionary.size())throw new IllegalArgumentException("Missing building reference hash");
            if(id==dictionary.size()){var hash=new byte[32];b.readBytes(hash);dictionary.add(HexFormat.of().formatHex(hash));}
            entries.add(new Entry(previous,section,dictionary.get(id),(token&1)!=0));
        }
        var result=new BuildingReferenceBatchPayload(session,scope,dim,owner,entries);
        if(BuildingFlowTrace.active())for(var e:entries)BuildingFlowTrace.point(e.air?"C_PACKET_AIR":"C_PACKET",e.sequence,e.section,e.hash,0);
        return result;
    });
    public static void handle(BuildingReferenceBatchPayload p,IPayloadContext c){
        c.enqueueWork(()->com.reality.neoforge.client.buildingcache.ClientBuildingCache.receiveReferences(p));
    }
}
