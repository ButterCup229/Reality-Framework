package com.reality.neoforge.network.creator;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

/** Presentation interest only; cannot choose another player/source or bypass author opt-in. */
public record BudgetDisplaySubscriptionPayload(boolean enabled) implements CustomPacketPayload {
    public static final Type<BudgetDisplaySubscriptionPayload> TYPE=new Type<>(ResourceLocation.parse("reality:budget_display_subscription"));
    public static final StreamCodec<FriendlyByteBuf,BudgetDisplaySubscriptionPayload> CODEC=StreamCodec.of((b,p)->b.writeBoolean(p.enabled()),b->new BudgetDisplaySubscriptionPayload(b.readBoolean()));
    public static void handle(BudgetDisplaySubscriptionPayload p,IPayloadContext c){c.enqueueWork(()->{if(c.player() instanceof ServerPlayer player)com.reality.neoforge.creator.player.PlayerBudgetDisplays.subscribe(player,p.enabled());});}
    public Type<? extends CustomPacketPayload> type(){return TYPE;}
}
