package com.reality.neoforge.network;

import com.reality.core.id.VariableId;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientEditorTargetValueCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.Objects;
import java.util.UUID;

/** A creator-only response containing one requested online-player value. */
public record ClientboundEditorPlayerVariableValuePayload(UUID playerId, VariableId variableId, double value)
        implements CustomPacketPayload {

    public static final Type<ClientboundEditorPlayerVariableValuePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "editor_player_variable_value"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundEditorPlayerVariableValuePayload> STREAM_CODEC =
            StreamCodec.of(
                    (buffer, payload) -> {
                        buffer.writeUUID(payload.playerId());
                        buffer.writeUtf(payload.variableId().toString(), 128);
                        buffer.writeDouble(payload.value());
                    },
                    buffer -> new ClientboundEditorPlayerVariableValuePayload(
                            buffer.readUUID(), VariableId.parse(buffer.readUtf(128)), readFiniteValue(buffer))
            );

    public ClientboundEditorPlayerVariableValuePayload {
        Objects.requireNonNull(playerId, "playerId must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Editor response value must be finite");
        }
    }

    public static void handle(ClientboundEditorPlayerVariableValuePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> ClientEditorTargetValueCache.getInstance()
                .put(payload.playerId(), payload.variableId(), payload.value()));
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static double readFiniteValue(FriendlyByteBuf buffer) {
        double value = buffer.readDouble();
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("Non-finite editor response value");
        }
        return value;
    }
}
