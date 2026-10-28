package com.reality.neoforge.network.realityobject;

import com.reality.core.id.VariableId;
import com.reality.core.realityobject.CollisionDescriptor;
import com.reality.core.realityobject.InteractionCapability;
import com.reality.core.realityobject.RangePolicy;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.StateScope;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.network.realityobject.ClientboundSyncRealityObjectsPayload.SyncedRealityObjectEntry;
import io.netty.buffer.Unpooled;
import net.minecraft.network.FriendlyByteBuf;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class RealityObjectNetworkPayloadTest {

    @Test
    @DisplayName("ClientboundSyncRealityObjectsPayload roundtrip codec")
    void testSyncRealityObjectsPayloadCodec() {
        RealityObjectId id = RealityObjectId.of("reality", "shadow_wall_01");
        VariableId san = VariableId.of("reality", "sanity");

        RealityObjectDefinition def = RealityObjectDefinition.builder(id, "minecraft:overworld", new Vector3d(123.5, 64.0, -456.25))
                .rotation(new Vector3d(0.0, 90.0, 0.0))
                .scale(new Vector3d(1.0, 2.0, 1.0))
                .localBounds(SpatialBounds.of(0, 0, 0, 1, 2, 1))
                .renderDefinitionRef("reality:eldritch_brick")
                .stateScope(StateScope.PLAYER)
                .collisionDescriptor(CollisionDescriptor.custom(SpatialBounds.of(0, 0, 0, 1, 2, 1)))
                .interactionCapability(InteractionCapability.of("USE"))
                .rangePolicy(RangePolicy.of(64.0, 48.0, 16.0, 5.0, 32.0))
                .activationCondition(new ComparisonCondition(
                        VariableReference.observer(san),
                        ComparisonOperator.LESS_THAN,
                        50.0
                ))
                .properties(Map.of("lore", "haunted_wall", "tier", "1"))
                .build();

        SyncedRealityObjectEntry entry = new SyncedRealityObjectEntry(def, true);
        ClientboundSyncRealityObjectsPayload original = new ClientboundSyncRealityObjectsPayload(List.of(entry));

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundSyncRealityObjectsPayload.STREAM_CODEC.encode(buf, original);

        ClientboundSyncRealityObjectsPayload decoded = ClientboundSyncRealityObjectsPayload.STREAM_CODEC.decode(buf);

        assertEquals(1, decoded.entries().size());
        SyncedRealityObjectEntry decodedEntry = decoded.entries().get(0);
        assertTrue(decodedEntry.active());

        RealityObjectDefinition decodedDef = decodedEntry.definition();
        assertEquals(def.id(), decodedDef.id());
        assertEquals(def.dimension(), decodedDef.dimension());
        assertEquals(def.position(), decodedDef.position());
        assertEquals(def.rotation(), decodedDef.rotation());
        assertEquals(def.scale(), decodedDef.scale());
        assertEquals(def.localBounds(), decodedDef.localBounds());
        assertEquals(def.renderDefinitionRef(), decodedDef.renderDefinitionRef());
        assertEquals(def.stateScope(), decodedDef.stateScope());
        assertEquals(def.collisionDescriptor().type(), decodedDef.collisionDescriptor().type());
        assertEquals(def.collisionDescriptor().customBox(), decodedDef.collisionDescriptor().customBox());
        assertEquals(def.interactionCapability().canInteract(), decodedDef.interactionCapability().canInteract());
        assertEquals(def.interactionCapability().interactionType(), decodedDef.interactionCapability().interactionType());
        assertEquals(def.rangePolicy(), decodedDef.rangePolicy());
        assertEquals(def.properties(), decodedDef.properties());
        assertTrue(decodedDef.activationCondition().isPresent());
    }

    @Test
    @DisplayName("ClientboundRemoveRealityObjectsPayload roundtrip codec")
    void testRemoveRealityObjectsPayloadCodec() {
        List<RealityObjectId> ids = List.of(
                RealityObjectId.of("reality", "wall_a"),
                RealityObjectId.of("reality", "wall_b"),
                RealityObjectId.of("custom_mod", "door_1")
        );
        ClientboundRemoveRealityObjectsPayload original = new ClientboundRemoveRealityObjectsPayload(ids);

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ClientboundRemoveRealityObjectsPayload.STREAM_CODEC.encode(buf, original);

        ClientboundRemoveRealityObjectsPayload decoded = ClientboundRemoveRealityObjectsPayload.STREAM_CODEC.decode(buf);

        assertEquals(3, decoded.ids().size());
        assertEquals(ids, decoded.ids());
    }

    @Test
    @DisplayName("ServerboundInteractRealityObjectPayload roundtrip codec")
    void testInteractRealityObjectPayloadCodec() {
        RealityObjectId id = RealityObjectId.of("reality", "secret_passage_door");
        Vector3d hitLoc = new Vector3d(15.25, 65.5, -42.75);
        com.reality.common.raycast.Direction3d face = com.reality.common.raycast.Direction3d.EAST;

        ServerboundInteractRealityObjectPayload original = new ServerboundInteractRealityObjectPayload(
                id,
                "USE",
                hitLoc,
                face
        );

        FriendlyByteBuf buf = new FriendlyByteBuf(Unpooled.buffer());
        ServerboundInteractRealityObjectPayload.STREAM_CODEC.encode(buf, original);

        ServerboundInteractRealityObjectPayload decoded = ServerboundInteractRealityObjectPayload.STREAM_CODEC.decode(buf);

        assertEquals(id, decoded.objectId());
        assertEquals("USE", decoded.interactionType());
        assertEquals(hitLoc.x(), decoded.hitLocation().x(), 1e-6);
        assertEquals(hitLoc.y(), decoded.hitLocation().y(), 1e-6);
        assertEquals(hitLoc.z(), decoded.hitLocation().z(), 1e-6);
        assertEquals(face, decoded.hitFace());
    }
}
