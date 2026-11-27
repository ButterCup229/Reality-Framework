package com.reality.neoforge.network.creator;

import com.reality.common.creator.building.cache.BuildingCacheInventoryHint;
import com.reality.neoforge.creator.building.BuildingCacheServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

public record BuildingCacheInventoryHintPayload(UUID session,BuildingCacheInventoryHint hint) implements CustomPacketPayload {
    public static final Type<BuildingCacheInventoryHintPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_cache_hint"));
    public static final StreamCodec<FriendlyByteBuf,BuildingCacheInventoryHintPayload> CODEC=StreamCodec.of(
            (b,p)->{b.writeUUID(p.session);b.writeBytes(p.hint.bytes());},
            b->{var id=b.readUUID();byte[] bits=new byte[BuildingCacheInventoryHint.BYTES];b.readBytes(bits);
                return new BuildingCacheInventoryHintPayload(id,new BuildingCacheInventoryHint(bits));});
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    public static void handle(BuildingCacheInventoryHintPayload p,IPayloadContext ctx){
        if(ctx.player() instanceof ServerPlayer player)BuildingCacheServer.inventoryHint(player,p);
    }
}
