package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.*;

/** Optional content-addressed light for already authorized structure geometry. */
public record BuildingBlockPresetPayload(UUID session,String hash,byte[] frame) implements CustomPacketPayload {
    public static final Type<BuildingBlockPresetPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_block_preset"));
    public BuildingBlockPresetPayload{
        if(hash.length()!=64 || frame.length!=2048)throw new IllegalArgumentException("Invalid block preset");
        frame=frame.clone();
    }
    @Override public byte[] frame(){return frame.clone();}
    public static final StreamCodec<FriendlyByteBuf,BuildingBlockPresetPayload> CODEC=StreamCodec.of((b,p)->{
        b.writeUUID(p.session);b.writeBytes(HexFormat.of().parseHex(p.hash));b.writeBytes(p.frame);
    },b->{
        var session=b.readUUID();byte[] hash=new byte[32],frame=new byte[2048];
        b.readBytes(hash);b.readBytes(frame);return new BuildingBlockPresetPayload(session,HexFormat.of().formatHex(hash),frame);
    });
    public static void handle(BuildingBlockPresetPayload p,IPayloadContext ctx){
        ctx.enqueueWork(()->com.reality.neoforge.client.buildingcache.ClientBuildingCache.acceptBlockPreset(p));
    }
    @Override public Type<BuildingBlockPresetPayload> type(){return TYPE;}
}
