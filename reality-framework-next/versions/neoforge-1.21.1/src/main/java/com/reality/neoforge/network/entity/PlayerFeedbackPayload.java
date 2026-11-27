package com.reality.neoforge.network.entity;

import net.minecraft.network.RegistryFriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.Packet;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.network.protocol.game.ClientboundLevelParticlesPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

/** Keeps the original vanilla sound/particle packet and its physical emitter together. */
public record PlayerFeedbackPayload(ResourceLocation dimension,int entityId,UUID owner,Packet<?> feedback) implements CustomPacketPayload {
    public static final Type<PlayerFeedbackPayload> TYPE=new Type<>(ResourceLocation.fromNamespaceAndPath("reality","player_feedback"));
    public static final StreamCodec<RegistryFriendlyByteBuf,PlayerFeedbackPayload> CODEC=StreamCodec.of((buf,value)->{
        buf.writeResourceLocation(value.dimension);buf.writeVarInt(value.entityId);buf.writeUUID(value.owner);
        if(value.feedback instanceof ClientboundSoundPacket sound){buf.writeBoolean(true);ClientboundSoundPacket.STREAM_CODEC.encode(buf,sound);}
        else if(value.feedback instanceof ClientboundLevelParticlesPacket particles){buf.writeBoolean(false);ClientboundLevelParticlesPacket.STREAM_CODEC.encode(buf,particles);}
        else throw new IllegalArgumentException("Unsupported player feedback");
    },buf->new PlayerFeedbackPayload(buf.readResourceLocation(),buf.readVarInt(),buf.readUUID(),buf.readBoolean()?
            ClientboundSoundPacket.STREAM_CODEC.decode(buf):ClientboundLevelParticlesPacket.STREAM_CODEC.decode(buf)));
    @Override public Type<PlayerFeedbackPayload> type(){return TYPE;}
    public static void handle(PlayerFeedbackPayload value,IPayloadContext context){
        context.enqueueWork(()->com.reality.neoforge.client.render.player.ClientPlayerViewRenderer.feedback(value));
    }
}
