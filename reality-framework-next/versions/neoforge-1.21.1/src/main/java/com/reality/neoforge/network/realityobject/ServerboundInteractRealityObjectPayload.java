package com.reality.neoforge.network.realityobject;

import com.reality.common.raycast.Direction3d;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.Vector3d;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.interaction.realityobject.RealityObjectInteractionHandler;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;

/**
 * Client-to-server request to interact with a Reality Object.
 * Re-validated authoritatively on the server to prevent client cheating.
 */
public record ServerboundInteractRealityObjectPayload(
        RealityObjectId objectId,
        String interactionType,
        Vector3d hitLocation,
        Direction3d hitFace
) implements CustomPacketPayload {

    public static final Type<ServerboundInteractRealityObjectPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "interact_reality_object"));

    public static final StreamCodec<FriendlyByteBuf, ServerboundInteractRealityObjectPayload> STREAM_CODEC =
            StreamCodec.of(
                    ServerboundInteractRealityObjectPayload::write,
                    ServerboundInteractRealityObjectPayload::read
            );

    public ServerboundInteractRealityObjectPayload {
        Objects.requireNonNull(objectId, "objectId must not be null");
        Objects.requireNonNull(interactionType, "interactionType must not be null");
        Objects.requireNonNull(hitLocation, "hitLocation must not be null");
        Objects.requireNonNull(hitFace, "hitFace must not be null");
    }

    public static void write(FriendlyByteBuf buf, ServerboundInteractRealityObjectPayload payload) {
        buf.writeUtf(payload.objectId().asString(), 256);
        buf.writeUtf(payload.interactionType(), 64);
        buf.writeDouble(payload.hitLocation().x());
        buf.writeDouble(payload.hitLocation().y());
        buf.writeDouble(payload.hitLocation().z());
        buf.writeUtf(payload.hitFace().name(), 32);
    }

    public static ServerboundInteractRealityObjectPayload read(FriendlyByteBuf buf) {
        RealityObjectId id = RealityObjectId.parse(buf.readUtf(256));
        String type = buf.readUtf(64);
        Vector3d hitLoc = new Vector3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
        Direction3d face = Direction3d.valueOf(buf.readUtf(32));
        return new ServerboundInteractRealityObjectPayload(id, type, hitLoc, face);
    }

    public static void handle(ServerboundInteractRealityObjectPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (context.player() instanceof ServerPlayer serverPlayer) {
                RealityObjectInteractionHandler.handleInteraction(serverPlayer, payload);
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
