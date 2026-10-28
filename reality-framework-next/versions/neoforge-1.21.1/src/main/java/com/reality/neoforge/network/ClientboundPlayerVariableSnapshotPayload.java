package com.reality.neoforge.network;

import com.reality.common.network.model.PlayerVariableSnapshotModel;
import com.reality.core.id.VariableId;
import com.reality.core.metadata.RealityVersions;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientObserverStateCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Server-to-client packet carrying an initial complete snapshot of player variables.
 */
public record ClientboundPlayerVariableSnapshotPayload(
        PlayerVariableSnapshotModel model
) implements CustomPacketPayload {

    public static final Type<ClientboundPlayerVariableSnapshotPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "player_variable_snapshot"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundPlayerVariableSnapshotPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundPlayerVariableSnapshotPayload::write,
                    ClientboundPlayerVariableSnapshotPayload::read
            );

    public ClientboundPlayerVariableSnapshotPayload {
        Objects.requireNonNull(model, "model must not be null");
    }

    public static void write(FriendlyByteBuf buf, ClientboundPlayerVariableSnapshotPayload payload) {
        PlayerVariableSnapshotModel model = payload.model();
        buf.writeVarInt(model.protocolVersion());
        buf.writeUUID(model.playerId());
        Map<VariableId, Double> vars = model.variables();
        buf.writeVarInt(vars.size());
        for (Map.Entry<VariableId, Double> entry : vars.entrySet()) {
            buf.writeUtf(entry.getKey().toString());
            buf.writeDouble(entry.getValue());
        }
    }

    public static ClientboundPlayerVariableSnapshotPayload read(FriendlyByteBuf buf) {
        int protocolVersion = buf.readVarInt();
        UUID playerId = buf.readUUID();
        int size = buf.readVarInt();
        if (size < 0 || size > PlayerVariableSnapshotModel.MAX_VARIABLES_PER_SNAPSHOT) {
            throw new IllegalArgumentException("Invalid snapshot variable count: " + size);
        }
        Map<VariableId, Double> vars = new HashMap<>(size);
        for (int i = 0; i < size; i++) {
            VariableId id = VariableId.parse(buf.readUtf(PlayerVariableSnapshotModel.MAX_VARIABLE_ID_LENGTH));
            double val = buf.readDouble();
            if (vars.put(id, val) != null) {
                throw new IllegalArgumentException("Duplicate variable ID in snapshot: " + id);
            }
        }
        return new ClientboundPlayerVariableSnapshotPayload(new PlayerVariableSnapshotModel(protocolVersion, playerId, vars));
    }

    public static void handle(ClientboundPlayerVariableSnapshotPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (payload.model().protocolVersion() != RealityVersions.PROTOCOL_VERSION) {
                RealityMod.LOGGER.warn("[RealityFramework] Ignoring snapshot with mismatched protocol version {}", payload.model().protocolVersion());
                return;
            }
            boolean applied = ClientObserverStateCache.getInstance().applySnapshot(
                    context.player().getUUID(),
                    payload.model().playerId(),
                    payload.model().variables()
            );
            if (!applied) {
                RealityMod.LOGGER.warn("[RealityFramework] Ignored snapshot intended for different player {}", payload.model().playerId());
                return;
            }
            RealityMod.LOGGER.debug("[RealityFramework] Received variable snapshot for player {} with {} variables",
                    payload.model().playerId(), payload.model().variables().size());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
