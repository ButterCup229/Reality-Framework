package com.reality.core.realityobject;

import com.reality.core.action.ActionDefinition;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RealityObjectDefinitionTest {

    @Test
    void testRealityObjectIdValidationAndParsing() {
        RealityObjectId id1 = RealityObjectId.parse("reality:wall_01");
        assertEquals("reality", id1.namespace());
        assertEquals("wall_01", id1.path());
        assertEquals("reality:wall_01", id1.asString());

        RealityObjectId id2 = RealityObjectId.parse("wall_02");
        assertEquals("reality", id2.namespace());
        assertEquals("wall_02", id2.path());

        assertThrows(IllegalArgumentException.class, () -> RealityObjectId.parse("INVALID:PATH!"));
        assertThrows(NullPointerException.class, () -> RealityObjectId.parse(null));

        RealityObjectId a = RealityObjectId.of("reality", "a");
        RealityObjectId b = RealityObjectId.of("reality", "b");
        assertTrue(a.compareTo(b) < 0);
    }

    @Test
    void testSpatialBoundsOperations() {
        SpatialBounds box = SpatialBounds.of(0, 0, 0, 2, 2, 2);
        assertEquals(2.0, box.sizeX());
        assertEquals(2.0, box.sizeY());
        assertEquals(2.0, box.sizeZ());
        assertEquals(new Vector3d(1, 1, 1), box.center());

        assertTrue(box.contains(1, 1, 1));
        assertTrue(box.contains(0, 0, 0));
        assertTrue(box.contains(2, 2, 2));
        assertFalse(box.contains(2.1, 1, 1));

        SpatialBounds other = SpatialBounds.of(1.5, 1.5, 1.5, 3.5, 3.5, 3.5);
        assertTrue(box.intersects(other));

        SpatialBounds distant = SpatialBounds.of(5, 5, 5, 6, 6, 6);
        assertFalse(box.intersects(distant));

        SpatialBounds offset = box.offset(10, 20, 30);
        assertEquals(10.0, offset.minX());
        assertEquals(12.0, offset.maxX());

        SpatialBounds inflated = box.inflate(1.0);
        assertEquals(-1.0, inflated.minX());
        assertEquals(3.0, inflated.maxX());

        assertThrows(IllegalArgumentException.class, () -> SpatialBounds.of(5, 0, 0, 2, 0, 0));
    }

    @Test
    void testVector3dOperations() {
        Vector3d v1 = Vector3d.of(0, 0, 0);
        Vector3d v2 = Vector3d.of(3, 4, 0);
        assertEquals(25.0, v1.distanceSq(v2));
        assertEquals(5.0, v1.distanceTo(v2));

        Vector3d added = v1.add(1, 2, 3);
        assertEquals(1.0, added.x());
        assertEquals(2.0, added.y());
        assertEquals(3.0, added.z());

        Vector3d multiplied = added.multiply(2.0);
        assertEquals(2.0, multiplied.x());
        assertEquals(4.0, multiplied.y());
        assertEquals(6.0, multiplied.z());

        assertThrows(IllegalArgumentException.class, () -> Vector3d.of(Double.NaN, 0, 0));
    }

    @Test
    void testCollisionAndRangePolicyValidation() {
        CollisionDescriptor none = CollisionDescriptor.none();
        assertEquals(CollisionType.NONE, none.type());
        assertTrue(none.customBox().isEmpty());

        CollisionDescriptor custom = CollisionDescriptor.custom(SpatialBounds.of(0, 0, 0, 1, 2, 1));
        assertEquals(CollisionType.CUSTOM_BOX, custom.type());
        assertTrue(custom.customBox().isPresent());

        RangePolicy policy = RangePolicy.DEFAULT;
        assertEquals(64.0, policy.syncRange());
        assertEquals(48.0, policy.renderRange());
        assertEquals(16.0, policy.collisionRange());

        assertThrows(IllegalArgumentException.class, () -> RangePolicy.of(-1, 10, 5, 2, 10));
    }

    @Test
    void testRealityObjectDefinitionBuilderAndActivation() {
        RealityObjectId id = RealityObjectId.of("reality", "sanity_gate");
        VariableId sanVar = VariableId.of("reality", "sanity");

        ComparisonCondition lowSanCondition = new ComparisonCondition(
                VariableReference.observer(sanVar),
                ComparisonOperator.LESS_THAN_OR_EQUAL,
                40.0
        );

        RealityObjectDefinition def = RealityObjectDefinition.builder(id, "minecraft:overworld", new Vector3d(100, 64, 200))
                .localBounds(SpatialBounds.of(0, 0, 0, 1, 3, 1))
                .renderDefinitionRef("reality:eldritch_gate")
                .stateScope(StateScope.PLAYER)
                .collisionDescriptor(CollisionDescriptor.fullBlock())
                .interactionCapability(InteractionCapability.of("CLICK", List.of(ActionDefinition.damage(5.0))))
                .rangePolicy(RangePolicy.DEFAULT)
                .activationCondition(lowSanCondition)
                .property("theme", "eldritch")
                .build();

        assertEquals(id, def.id());
        assertEquals("minecraft:overworld", def.dimension());
        assertEquals(new Vector3d(100, 64, 200), def.position());
        assertEquals(StateScope.PLAYER, def.stateScope());
        assertEquals("eldritch", def.properties().get("theme"));

        SpatialBounds worldBounds = def.getWorldBounds();
        assertEquals(100.0, worldBounds.minX());
        assertEquals(101.0, worldBounds.maxX());
        assertEquals(64.0, worldBounds.minY());
        assertEquals(67.0, worldBounds.maxY());
        assertEquals(200.0, worldBounds.minZ());
        assertEquals(201.0, worldBounds.maxZ());

        // Test activation under different player observer contexts
        UUID playerA = UUID.randomUUID();
        SimpleEvaluationContext lowSanContext = SimpleEvaluationContext.builder(playerA)
                .withVariable(VariableReference.observer(sanVar), 25.0)
                .build();
        assertTrue(def.isActive(lowSanContext), "Object should be active for player with low sanity (25 <= 40)");

        UUID playerB = UUID.randomUUID();
        SimpleEvaluationContext highSanContext = SimpleEvaluationContext.builder(playerB)
                .withVariable(VariableReference.observer(sanVar), 80.0)
                .build();
        assertFalse(def.isActive(highSanContext), "Object should be inactive for player with high sanity (80 > 40)");
    }
}
