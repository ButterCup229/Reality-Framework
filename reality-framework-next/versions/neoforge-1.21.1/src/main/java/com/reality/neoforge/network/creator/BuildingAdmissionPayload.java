package com.reality.neoforge.network.creator;

import com.reality.neoforge.creator.building.BuildingCacheServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

/** Cumulative receipt while the client still has room for a full transfer window. */
public record BuildingAdmissionPayload(UUID session,long sequence) implements CustomPacketPayload {
    public static final Type<BuildingAdmissionPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","building_admission"));
    public static final StreamCodec<FriendlyByteBuf,BuildingAdmissionPayload> CODEC=StreamCodec.of(
            (b,p)->{b.writeUUID(p.session);b.writeLong(p.sequence);},
            b->new BuildingAdmissionPayload(b.readUUID(),b.readLong()));
    @Override public Type<? extends CustomPacketPayload> type(){return TYPE;}
    public static void handle(BuildingAdmissionPayload p,IPayloadContext ctx){
        if(ctx.player() instanceof ServerPlayer player)BuildingCacheServer.admission(player,p);
    }
}
