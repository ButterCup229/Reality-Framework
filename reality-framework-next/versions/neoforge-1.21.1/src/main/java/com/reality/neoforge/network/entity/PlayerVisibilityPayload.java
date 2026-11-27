package com.reality.neoforge.network.entity;

import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/** Peers negotiate support for the additional per-observer hide entry. */
public record PlayerVisibilityPayload(ClientboundPlayerViewPayload view) implements CustomPacketPayload {
    public static final Type<PlayerVisibilityPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("reality","player_visibility"));
    public static final StreamCodec<FriendlyByteBuf,PlayerVisibilityPayload> CODEC =
            ClientboundPlayerViewPayload.STREAM_CODEC.map(PlayerVisibilityPayload::new,PlayerVisibilityPayload::view);
    @Override public Type<PlayerVisibilityPayload> type(){return TYPE;}
}
