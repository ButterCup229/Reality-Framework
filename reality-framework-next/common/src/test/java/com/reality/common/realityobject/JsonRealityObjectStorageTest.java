package com.reality.common.realityobject;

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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonRealityObjectStorageTest {
    @Test void interactionActionsSurviveRestart() throws Exception {
        var storage = new JsonRealityObjectStorage(tempDir);
        var actions = List.of(com.reality.core.action.ActionDefinition.heal(3));
        var def = RealityObjectDefinition.builder(RealityObjectId.parse("test:object"),"minecraft:overworld",new Vector3d(1,2,3))
                .interactionCapability(InteractionCapability.of("USE",actions)).build();
        storage.saveObjects(List.of(def));
        assertEquals(actions,storage.loadObjects().getFirst().interactionCapability().onInteractActions());
    }
    @Test void malformedEntryRejectsDocumentWithoutOverwriting() throws Exception {
        var storage = new JsonRealityObjectStorage(tempDir);
        var path = tempDir.resolve("definitions.json");
        String broken = "{\"dataVersion\":1,\"objects\":[{}]}";
        java.nio.file.Files.writeString(path,broken);
        org.junit.jupiter.api.Assertions.assertThrows(IOException.class,storage::loadObjects);
        assertEquals(broken,java.nio.file.Files.readString(path));
    }

    @TempDir
    Path tempDir;

    @Test
    void testSaveAndLoadRealityObjectsRoundTrip() throws IOException {
        JsonRealityObjectStorage storage = new JsonRealityObjectStorage(tempDir.resolve("objects"));

        RealityObjectId wallId = RealityObjectId.of("reality", "wall_test_1");
        ComparisonCondition cond = new ComparisonCondition(
                VariableReference.observer(VariableId.of("reality", "san")),
                ComparisonOperator.GREATER_THAN_OR_EQUAL,
                50.0
        );

        RealityObjectDefinition wallDef = RealityObjectDefinition.builder(
                wallId, "minecraft:overworld", new Vector3d(10.5, 64.0, 20.5))
                .rotation(new Vector3d(0.0, 90.0, 0.0))
                .scale(new Vector3d(1.0, 1.0, 1.0))
                .localBounds(SpatialBounds.of(0, 0, 0, 1, 2, 1))
                .renderDefinitionRef("minecraft:deepslate_bricks")
                .stateScope(StateScope.PLAYER)
                .activationCondition(cond)
                .collisionDescriptor(CollisionDescriptor.custom(SpatialBounds.of(0, 0, 0, 1, 2, 1)))
                .interactionCapability(InteractionCapability.of("USE"))
                .rangePolicy(RangePolicy.of(64.0, 48.0, 16.0, 5.0, 32.0))
                .property("custom_key", "custom_value")
                .build();

        storage.saveObjects(List.of(wallDef));

        List<RealityObjectDefinition> loaded = storage.loadObjects();
        assertEquals(1, loaded.size());

        RealityObjectDefinition loadedDef = loaded.get(0);
        assertEquals(wallId, loadedDef.id());
        assertEquals("minecraft:overworld", loadedDef.dimension());
        assertEquals(10.5, loadedDef.position().x(), 0.001);
        assertEquals(64.0, loadedDef.position().y(), 0.001);
        assertEquals(20.5, loadedDef.position().z(), 0.001);
        assertEquals(90.0, loadedDef.rotation().y(), 0.001);
        assertEquals("minecraft:deepslate_bricks", loadedDef.renderDefinitionRef());
        assertEquals(StateScope.PLAYER, loadedDef.stateScope());
        assertTrue(loadedDef.activationCondition().isPresent());
        assertTrue(loadedDef.activationCondition().get() instanceof ComparisonCondition);
        assertEquals(50.0, ((ComparisonCondition) loadedDef.activationCondition().get()).threshold(), 0.001);
        assertEquals("custom_value", loadedDef.properties().get("custom_key"));
        assertTrue(loadedDef.interactionCapability().canInteract());
        assertEquals("USE", loadedDef.interactionCapability().interactionType());
    }

    @Test
    void testLoadEmptyStorage() throws IOException {
        JsonRealityObjectStorage storage = new JsonRealityObjectStorage(tempDir.resolve("non_existent"));
        List<RealityObjectDefinition> loaded = storage.loadObjects();
        assertNotNull(loaded);
        assertTrue(loaded.isEmpty());
    }
}
