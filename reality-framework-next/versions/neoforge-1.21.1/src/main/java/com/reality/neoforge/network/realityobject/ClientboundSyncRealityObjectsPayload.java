package com.reality.neoforge.network.realityobject;

import com.google.gson.JsonParser;
import com.reality.common.rule.condition.ConditionJsonCodec;
import com.reality.core.realityobject.CollisionDescriptor;
import com.reality.core.realityobject.CollisionType;
import com.reality.core.realityobject.InteractionCapability;
import com.reality.core.realityobject.RangePolicy;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.StateScope;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.condition.Condition;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.realityobject.ClientRealityObjectCache;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.neoforged.fml.loading.FMLEnvironment;
import net.neoforged.neoforge.network.handling.IPayloadContext;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Server-to-client packet syncing entered or updated Reality Objects within sync range.
 */
public record ClientboundSyncRealityObjectsPayload(
        List<SyncedRealityObjectEntry> entries
) implements CustomPacketPayload {

    public record SyncedRealityObjectEntry(RealityObjectDefinition definition, boolean active) {}

    public static final Type<ClientboundSyncRealityObjectsPayload> TYPE =
            new Type<>(ResourceLocation.fromNamespaceAndPath(RealityMod.MOD_ID, "sync_reality_objects"));

    public static final StreamCodec<FriendlyByteBuf, ClientboundSyncRealityObjectsPayload> STREAM_CODEC =
            StreamCodec.of(
                    ClientboundSyncRealityObjectsPayload::write,
                    ClientboundSyncRealityObjectsPayload::read
            );

    public ClientboundSyncRealityObjectsPayload {
        Objects.requireNonNull(entries, "entries must not be null");
        entries = List.copyOf(entries);
    }

    public static void write(FriendlyByteBuf buf, ClientboundSyncRealityObjectsPayload payload) {
        buf.writeVarInt(payload.entries().size());
        for (SyncedRealityObjectEntry entry : payload.entries()) {
            writeEntry(buf, entry);
        }
    }

    public static ClientboundSyncRealityObjectsPayload read(FriendlyByteBuf buf) {
        int count = buf.readVarInt();
        List<SyncedRealityObjectEntry> entries = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            entries.add(readEntry(buf));
        }
        return new ClientboundSyncRealityObjectsPayload(entries);
    }

    public static void handle(ClientboundSyncRealityObjectsPayload payload, IPayloadContext context) {
        context.enqueueWork(() -> {
            if (FMLEnvironment.dist.isClient()) {
                ClientRealityObjectCache.getInstance().applySync(payload.entries());
            }
        });
    }

    @Override
    public Type<? extends CustomPacketPayload> type() {
        return TYPE;
    }

    private static void writeEntry(FriendlyByteBuf buf, SyncedRealityObjectEntry entry) {
        RealityObjectDefinition def = entry.definition();

        buf.writeUtf(def.id().asString(), 256);
        buf.writeUtf(def.dimension(), 256);

        // Position
        buf.writeDouble(def.position().x());
        buf.writeDouble(def.position().y());
        buf.writeDouble(def.position().z());

        // Rotation
        buf.writeDouble(def.rotation().x());
        buf.writeDouble(def.rotation().y());
        buf.writeDouble(def.rotation().z());

        // Scale
        buf.writeDouble(def.scale().x());
        buf.writeDouble(def.scale().y());
        buf.writeDouble(def.scale().z());

        // Local bounds
        buf.writeDouble(def.localBounds().minX());
        buf.writeDouble(def.localBounds().minY());
        buf.writeDouble(def.localBounds().minZ());
        buf.writeDouble(def.localBounds().maxX());
        buf.writeDouble(def.localBounds().maxY());
        buf.writeDouble(def.localBounds().maxZ());

        buf.writeUtf(def.renderDefinitionRef(), 256);

        // Condition
        boolean hasCond = def.activationCondition().isPresent();
        buf.writeBoolean(hasCond);
        if (hasCond) {
            String json = ConditionJsonCodec.serialize(def.activationCondition().get()).toString();
            buf.writeUtf(json, 32768);
        }

        // StateScope
        buf.writeUtf(def.stateScope().name(), 64);

        // CollisionDescriptor
        buf.writeUtf(def.collisionDescriptor().type().name(), 64);
        boolean hasCustomBox = def.collisionDescriptor().customBox().isPresent();
        buf.writeBoolean(hasCustomBox);
        if (hasCustomBox) {
            SpatialBounds cb = def.collisionDescriptor().customBox().get();
            buf.writeDouble(cb.minX());
            buf.writeDouble(cb.minY());
            buf.writeDouble(cb.minZ());
            buf.writeDouble(cb.maxX());
            buf.writeDouble(cb.maxY());
            buf.writeDouble(cb.maxZ());
        }

        // InteractionCapability
        buf.writeBoolean(def.interactionCapability().canInteract());
        buf.writeUtf(def.interactionCapability().interactionType(), 64);

        // RangePolicy
        buf.writeDouble(def.rangePolicy().syncRange());
        buf.writeDouble(def.rangePolicy().renderRange());
        buf.writeDouble(def.rangePolicy().collisionRange());
        buf.writeDouble(def.rangePolicy().interactionRange());
        buf.writeDouble(def.rangePolicy().simulationRange());

        // Properties
        buf.writeVarInt(def.properties().size());
        for (Map.Entry<String, String> e : def.properties().entrySet()) {
            buf.writeUtf(e.getKey(), 256);
            buf.writeUtf(e.getValue(), 1024);
        }

        // Active state
        buf.writeBoolean(entry.active());
    }

    private static SyncedRealityObjectEntry readEntry(FriendlyByteBuf buf) {
        RealityObjectId id = RealityObjectId.parse(buf.readUtf(256));
        String dimension = buf.readUtf(256);

        Vector3d pos = new Vector3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
        Vector3d rot = new Vector3d(buf.readDouble(), buf.readDouble(), buf.readDouble());
        Vector3d scale = new Vector3d(buf.readDouble(), buf.readDouble(), buf.readDouble());

        SpatialBounds localBounds = SpatialBounds.of(
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble(), buf.readDouble()
        );

        String renderRef = buf.readUtf(256);

        Optional<Condition> condition = Optional.empty();
        if (buf.readBoolean()) {
            String json = buf.readUtf(32768);
            condition = Optional.of(ConditionJsonCodec.deserialize(JsonParser.parseString(json).getAsJsonObject()));
        }

        StateScope scope = StateScope.valueOf(buf.readUtf(64));

        CollisionType colType = CollisionType.valueOf(buf.readUtf(64));
        Optional<SpatialBounds> customBox = Optional.empty();
        if (buf.readBoolean()) {
            customBox = Optional.of(SpatialBounds.of(
                    buf.readDouble(), buf.readDouble(), buf.readDouble(),
                    buf.readDouble(), buf.readDouble(), buf.readDouble()
            ));
        }
        CollisionDescriptor colDesc = new CollisionDescriptor(colType, customBox);

        boolean canInteract = buf.readBoolean();
        String interactionType = buf.readUtf(64);
        InteractionCapability interactCap = new InteractionCapability(canInteract, interactionType, List.of());

        RangePolicy rangePolicy = RangePolicy.of(
                buf.readDouble(), buf.readDouble(), buf.readDouble(),
                buf.readDouble(), buf.readDouble()
        );

        int propCount = buf.readVarInt();
        Map<String, String> props = new HashMap<>(propCount);
        for (int i = 0; i < propCount; i++) {
            props.put(buf.readUtf(256), buf.readUtf(1024));
        }

        boolean active = buf.readBoolean();

        RealityObjectDefinition def = new RealityObjectDefinition(
                id, dimension, pos, rot, scale, localBounds, renderRef,
                condition, scope, colDesc, interactCap, rangePolicy, props
        );

        return new SyncedRealityObjectEntry(def, active);
    }
}
