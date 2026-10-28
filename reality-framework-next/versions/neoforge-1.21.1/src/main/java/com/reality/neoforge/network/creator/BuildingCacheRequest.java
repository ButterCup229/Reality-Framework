package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

public record BuildingCacheRequest(int action,UUID session,long sequence,String hash,String owner) implements CustomPacketPayload {
    public static final int READY=0,NEED=1,HAVE=2,CLEAN=3,START_CLEAN=4,FALLBACK=5;
    public static final Type<BuildingCacheRequest> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_cache_request"));
    public BuildingCacheRequest{if(action<0||action>5||hash.length()>64||owner.length()>8192)throw new IllegalArgumentException("Invalid cache request");}
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    public static final StreamCodec<FriendlyByteBuf,BuildingCacheRequest> CODEC=StreamCodec.of(
        (b,p)->{b.writeVarInt(p.action);b.writeUUID(p.session);b.writeLong(p.sequence);b.writeUtf(p.hash,64);b.writeUtf(p.owner,8192);},
        b->new BuildingCacheRequest(b.readVarInt(),b.readUUID(),b.readLong(),b.readUtf(64),b.readUtf(8192)));
    /** Registered on the network thread; flood rejection precedes main-thread enqueue. */
    public static void handle(BuildingCacheRequest p,IPayloadContext c){if(c.player() instanceof ServerPlayer player){var release=com.reality.neoforge.creator.building.BuildingCacheServer.admit(player,p);if(release!=null)try{c.enqueueWork(()->{try{com.reality.neoforge.creator.building.BuildingCacheServer.request(player,p);}finally{release.run();}}).whenComplete((v,error)->release.run());}catch(RuntimeException error){release.run();throw error;}}}
}
