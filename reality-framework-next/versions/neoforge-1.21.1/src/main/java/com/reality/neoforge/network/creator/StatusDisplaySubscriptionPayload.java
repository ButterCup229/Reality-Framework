package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Interest only: cannot request another player, alter an effect, or bypass author visibility. */
public record StatusDisplaySubscriptionPayload(boolean enabled) implements CustomPacketPayload {
    public static final Type<StatusDisplaySubscriptionPayload> TYPE=new Type<>(ResourceLocation.parse("reality:status_display_subscription"));
    public static final StreamCodec<FriendlyByteBuf,StatusDisplaySubscriptionPayload> CODEC=StreamCodec.of((b,p)->b.writeBoolean(p.enabled()),b->new StatusDisplaySubscriptionPayload(b.readBoolean()));
    public static void handle(StatusDisplaySubscriptionPayload p,IPayloadContext c){c.enqueueWork(()->{if(c.player() instanceof ServerPlayer player)com.reality.neoforge.creator.player.PlayerStatusDisplays.subscribe(player,p.enabled());});}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
