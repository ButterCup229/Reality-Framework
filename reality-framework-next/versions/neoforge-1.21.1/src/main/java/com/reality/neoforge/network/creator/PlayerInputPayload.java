package com.reality.neoforge.network.creator;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

public record PlayerInputPayload(int key,boolean down) implements CustomPacketPayload {
    public static final Type<PlayerInputPayload> TYPE=new Type<>(ResourceLocation.parse("reality:player_input"));
    public static final StreamCodec<FriendlyByteBuf,PlayerInputPayload> CODEC=StreamCodec.of((b,p)->{b.writeVarInt(p.key);b.writeBoolean(p.down);},b->new PlayerInputPayload(b.readVarInt(),b.readBoolean()));
    public static void handle(PlayerInputPayload p,IPayloadContext c){c.enqueueWork(()->{if(c.player() instanceof ServerPlayer player)com.reality.neoforge.creator.player.PlayerInputEvents.key(player,p.key,p.down);});}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
