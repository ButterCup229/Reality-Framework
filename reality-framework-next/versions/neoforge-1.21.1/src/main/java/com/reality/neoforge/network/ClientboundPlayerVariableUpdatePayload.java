package com.reality.neoforge.network;

import com.reality.common.network.model.PlayerVariableUpdateModel;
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

import java.util.Objects;
import java.util.UUID;

/**
 * Server-to-client packet carrying an incremental update for a single player variable.
 */
public record ClientboundPlayerVariableUpdatePayload(
        PlayerVariableUpdateModel model
) implements CustomPacketPayload {

    public static final Type<ClientboundPlayerVariableUpdatePayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "player_variable_update"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundPlayerVariableUpdatePayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundPlayerVariableUpdatePayload::write,
                    ClientboundPlayerVariableUpdatePayload::read
            );

    public ClientboundPlayerVariableUpdatePayload {
        Objects.requireNonNull(model, "model must not be null");
    }

    public static void write(FriendlyByteBuf buf, ClientboundPlayerVariableUpdatePayload payload) {
        PlayerVariableUpdateModel model = payload.model();
        buf.writeVarInt(model.protocolVersion());
        buf.writeUUID(model.playerId());
        buf.writeUtf(model.variableId().toString());
        buf.writeDouble(model.value());buf.writeBoolean(model.removed());
    }

    public static ClientboundPlayerVariableUpdatePayload read(FriendlyByteBuf buf) {
        int protocolVersion = buf.readVarInt();
        UUID playerId = buf.readUUID();
        VariableId id = VariableId.parse(buf.readUtf(PlayerVariableSnapshotModel.MAX_VARIABLE_ID_LENGTH));
        double value = buf.readDouble();
        return new ClientboundPlayerVariableUpdatePayload(new PlayerVariableUpdateModel(protocolVersion, playerId, id, value,buf.readBoolean()));
    }

    public static void handle(ClientboundPlayerVariableUpdatePayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (payload.model().protocolVersion() != RealityVersions.PROTOCOL_VERSION) {
                RealityMod.LOGGER.warn("[RealityFramework] Ignoring update with mismatched protocol version {}", payload.model().protocolVersion());
                return;
            }
            boolean applied = payload.model().removed()?ClientObserverStateCache.getInstance().applyRemoval(context.player().getUUID(),payload.model().playerId(),payload.model().variableId()):ClientObserverStateCache.getInstance().applyUpdate(
                    context.player().getUUID(),
                    payload.model().playerId(),
                    payload.model().variableId(),
                    payload.model().value()
            );
            if (!applied) {
                RealityMod.LOGGER.warn("[RealityFramework] Ignored update intended for different player {}", payload.model().playerId());
                return;
            }
            RealityMod.LOGGER.debug("[RealityFramework] Received variable update for {}: {} = {}",
                    payload.model().playerId(), payload.model().variableId(), payload.model().value());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
