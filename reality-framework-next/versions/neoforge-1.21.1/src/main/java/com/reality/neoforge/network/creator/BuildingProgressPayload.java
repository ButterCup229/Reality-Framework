package com.reality.neoforge.network.creator;

import com.reality.neoforge.creator.building.BuildingCacheServer;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;
import java.util.UUID;

/** Optional completion-only channel. No download, cleanup or world mutation is admitted here. */
public record BuildingProgressPayload(UUID session, long sequence) implements CustomPacketPayload {
    public static final Type<BuildingProgressPayload> TYPE = new Type<>(ResourceLocation.fromNamespaceAndPath("reality", "building_progress"));
    public static final StreamCodec<FriendlyByteBuf, BuildingProgressPayload> CODEC = StreamCodec.of(
            (b, p) -> { b.writeUUID(p.session); b.writeLong(p.sequence); },
            b -> new BuildingProgressPayload(b.readUUID(), b.readLong()));
    @Override public Type<? extends CustomPacketPayload> type() { return TYPE; }

    /** Runs on the network thread, validates identity then merges into a bounded session slot. */
    public static void handle(BuildingProgressPayload p, IPayloadContext context) {
        if (context.player() instanceof ServerPlayer player) BuildingCacheServer.progress(player, p);
    }
}
