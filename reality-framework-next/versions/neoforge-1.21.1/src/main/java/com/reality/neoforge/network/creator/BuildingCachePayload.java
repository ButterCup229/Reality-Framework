package com.reality.neoforge.network.creator;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

public record BuildingCachePayload(int action,UUID session,String scope,long sequence,ResourceLocation dimension,long section,String hash,String owner,byte[] data) implements CustomPacketPayload {
    public static final int HELLO=0,OFFER=1,DATA=2,USE=3,INVALIDATE=4,CLEAN_REPLY=5,CLEAN_START=6,INVALIDATE_COLUMN=7,ACK=8,MANIFEST=9;
    public static final Type<BuildingCachePayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_cache"));
    /** Full USE or first air-batch entry. ASCII hashes, UUID and two longs are fixed.
     * Reserve 64 more bytes for lengths, dispatch/framing and transport overhead. */
    public static int useBudgetBytes(ResourceLocation dimension,String owner,int bodyBytes){
        return 16+16+64+64+64+dimension.toString().length()+io.netty.buffer.ByteBufUtil.utf8Bytes(owner)+bodyBytes;
    }
    public BuildingCachePayload{if(action<0||action>9||scope.length()>64||hash.length()>64||owner.length()>8192||data.length>BuildingCacheBlob.MAX_COMPRESSED||action==MANIFEST&&data.length>com.reality.common.creator.building.cache.BuildingSectionManifest.MAX_BYTES)throw new IllegalArgumentException("Invalid cache payload");data=data.clone();}
    @Override public byte[] data(){return data.clone();}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    public static final StreamCodec<FriendlyByteBuf,BuildingCachePayload> CODEC=StreamCodec.of(
        (b,p)->{b.writeVarInt(p.action);b.writeUUID(p.session);b.writeUtf(p.scope,64);b.writeLong(p.sequence);b.writeResourceLocation(p.dimension);b.writeLong(p.section);b.writeUtf(p.hash,64);b.writeUtf(p.owner,8192);b.writeByteArray(p.data);},
        b->{var p=new BuildingCachePayload(b.readVarInt(),b.readUUID(),b.readUtf(64),b.readLong(),b.readResourceLocation(),b.readLong(),b.readUtf(64),b.readUtf(8192),b.readByteArray(BuildingCacheBlob.MAX_COMPRESSED));
            if(p.action==USE||p.action==MANIFEST)com.reality.common.diagnostics.BuildingFlowTrace.point("C_PACKET",p.sequence,p.section,p.hash,0);
            return p;});
    public static void handle(BuildingCachePayload p,IPayloadContext c){c.enqueueWork(()->com.reality.neoforge.client.buildingcache.ClientBuildingCache.receive(p));}
}
