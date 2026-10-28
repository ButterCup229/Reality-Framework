package com.reality.neoforge.network;

import com.reality.core.id.VariableId;
import com.reality.core.metadata.RealityVersions;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableType;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.ClientVariableDefinitionCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Clientbound packet that synchronizes all known variable definitions from server to client.
 */
public record ClientboundSyncVariableDefinitionsPayload(
        int protocolVersion,
        List<VariableDefinition> definitions
) implements CustomPacketPayload {

    public static final int MAX_DEFINITIONS = 1024;

    public static final Type<ClientboundSyncVariableDefinitionsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "sync_variable_definitions"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundSyncVariableDefinitionsPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundSyncVariableDefinitionsPayload::write,
                    ClientboundSyncVariableDefinitionsPayload::read
            );

    public ClientboundSyncVariableDefinitionsPayload {
        Objects.requireNonNull(definitions, "definitions must not be null");
        if (definitions.size() > MAX_DEFINITIONS) {
            throw new IllegalArgumentException("Too many variable definitions to sync: " + definitions.size());
        }
        definitions = List.copyOf(definitions);
    }

    public static ClientboundSyncVariableDefinitionsPayload of(Collection<VariableDefinition> definitions) {
        return new ClientboundSyncVariableDefinitionsPayload(
                RealityVersions.PROTOCOL_VERSION,
                new ArrayList<>(definitions)
        );
    }

    public static void write(FriendlyByteBuf buf, ClientboundSyncVariableDefinitionsPayload payload) {
        buf.writeVarInt(payload.protocolVersion());
        List<VariableDefinition> list = payload.definitions();
        buf.writeVarInt(list.size());
        for (VariableDefinition def : list) {
            buf.writeUtf(def.id().toString(), 128);
            buf.writeUtf(def.displayName(), 128);
            buf.writeEnum(def.type());
            buf.writeDouble(def.min());
            buf.writeDouble(def.max());
            buf.writeDouble(def.defaultValue());
            buf.writeUtf(def.description(), 512);
            buf.writeEnum(def.domain());
            buf.writeBoolean(def.minimumEnabled());
            buf.writeBoolean(def.maximumEnabled());
            buf.writeBoolean(def.playerVisible());
        }
    }

    public static ClientboundSyncVariableDefinitionsPayload read(FriendlyByteBuf buf) {
        int protocolVersion = buf.readVarInt();
        if (protocolVersion != RealityVersions.PROTOCOL_VERSION) {
            throw new IllegalArgumentException("Unsupported protocol version: " + protocolVersion);
        }

        int count = buf.readVarInt();
        if (count < 0 || count > MAX_DEFINITIONS) {
            throw new IllegalArgumentException("Invalid variable definition count: " + count);
        }

        List<VariableDefinition> definitions = new ArrayList<>(count);
        Set<VariableId> seenIds = new HashSet<>();

        for (int i = 0; i < count; i++) {
            String rawId = buf.readUtf(128);
            String displayName = buf.readUtf(128);
            VariableType type = buf.readEnum(VariableType.class);
            double min = buf.readDouble();
            double max = buf.readDouble();
            double defaultValue = buf.readDouble();
            String description = buf.readUtf(512);
            var domain = buf.readEnum(com.reality.core.variable.VariableDomain.class);
            boolean minimumEnabled = buf.readBoolean();
            boolean maximumEnabled = buf.readBoolean();
            boolean playerVisible = buf.readBoolean();

            if (!Double.isFinite(min) || !Double.isFinite(max) || !Double.isFinite(defaultValue)) {
                throw new IllegalArgumentException("Non-finite numeric bounds in variable definition");
            }

            VariableId id = VariableId.parse(rawId);
            if (!seenIds.add(id)) {
                throw new IllegalArgumentException("Duplicate variable definition ID in sync payload: " + id);
            }

            definitions.add(new VariableDefinition(
                    id,
                    displayName,
                    type,
                    min,
                    max,
                    defaultValue,
                    description, domain, minimumEnabled, maximumEnabled, playerVisible
            ));
        }

        return new ClientboundSyncVariableDefinitionsPayload(protocolVersion, Collections.unmodifiableList(definitions));
    }

    public static void handle(ClientboundSyncVariableDefinitionsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            ClientVariableDefinitionCache.getInstance().setDefinitions(payload.definitions());
            RealityMod.LOGGER.debug("[RealityFramework] Synced {} variable definitions from server", payload.definitions().size());
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }
}
