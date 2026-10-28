package com.reality.neoforge.interaction.realityobject;

import com.reality.common.raycast.Direction3d;
import com.reality.core.id.VariableId;
import com.reality.core.realityobject.InteractionCapability;
import com.reality.core.realityobject.RangePolicy;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import com.reality.neoforge.network.realityobject.ServerboundInteractRealityObjectPayload;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RealityObjectInteractionValidationTest {

    private static final RealityObjectId OBJ_ID = RealityObjectId.of("reality", "shadow_wall_01");
    private static final VariableId SANITY = VariableId.of("reality", "sanity");

    private RealityObjectDefinition createTestObject(boolean canInteract) {
        return RealityObjectDefinition.builder(OBJ_ID, "minecraft:overworld", new Vector3d(10.0, 64.0, 10.0))
                .rangePolicy(RangePolicy.of(64.0, 48.0, 16.0, 4.5, 32.0))
                .interactionCapability(canInteract ? InteractionCapability.of("USE") : InteractionCapability.none())
                .activationCondition(new ComparisonCondition(
                        VariableReference.observer(SANITY),
                        ComparisonOperator.LESS_THAN,
                        50.0
                ))
                .build();
    }

    private ConditionEvaluationContext createContext(double sanityValue) {
        return SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.observer(SANITY), sanityValue)
                .build();
    }

    @Test
    @DisplayName("Validation fails with OBJECT_NOT_FOUND when definition is absent")
    void testObjectNotFound() {
        ServerboundInteractRealityObjectPayload payload = new ServerboundInteractRealityObjectPayload(
                OBJ_ID, "USE", new Vector3d(10.0, 64.0, 10.0), Direction3d.NORTH
        );

        var result = RealityObjectInteractionHandler.validate(
                Optional.empty(),
                "minecraft:overworld",
                new Vector3d(10.0, 64.0, 10.0),
                createContext(30.0),
                payload
        );

        assertFalse(result.success());
        assertEquals(RealityObjectInteractionHandler.ValidationStatus.OBJECT_NOT_FOUND, result.status());
    }

    @Test
    @DisplayName("Validation fails with OUT_OF_RANGE when player is in different dimension")
    void testDimensionMismatch() {
        RealityObjectDefinition def = createTestObject(true);
        ServerboundInteractRealityObjectPayload payload = new ServerboundInteractRealityObjectPayload(
                OBJ_ID, "USE", new Vector3d(10.0, 64.0, 10.0), Direction3d.NORTH
        );

        var result = RealityObjectInteractionHandler.validate(
                Optional.of(def),
                "minecraft:the_nether",
                new Vector3d(10.0, 64.0, 10.0),
                createContext(30.0),
                payload
        );

        assertFalse(result.success());
        assertEquals(RealityObjectInteractionHandler.ValidationStatus.OUT_OF_RANGE, result.status());
    }

    @Test
    @DisplayName("Validation fails with OUT_OF_RANGE when player is beyond interaction range + tolerance")
    void testOutOfRange() {
        RealityObjectDefinition def = createTestObject(true); // range is 4.5 (+ 1.0 margin = 5.5)
        ServerboundInteractRealityObjectPayload payload = new ServerboundInteractRealityObjectPayload(
                OBJ_ID, "USE", new Vector3d(10.0, 64.0, 10.0), Direction3d.NORTH
        );

        var result = RealityObjectInteractionHandler.validate(
                Optional.of(def),
                "minecraft:overworld",
                new Vector3d(10.0, 64.0, 18.0), // dist = 8.0 > 5.5
                createContext(30.0),
                payload
        );

        assertFalse(result.success());
        assertEquals(RealityObjectInteractionHandler.ValidationStatus.OUT_OF_RANGE, result.status());
    }

    @Test
    @DisplayName("Validation fails with OBJECT_INACTIVE when activation condition fails (high sanity)")
    void testObjectInactive() {
        RealityObjectDefinition def = createTestObject(true); // condition: sanity < 50
        ServerboundInteractRealityObjectPayload payload = new ServerboundInteractRealityObjectPayload(
                OBJ_ID, "USE", new Vector3d(10.0, 64.0, 10.0), Direction3d.NORTH
        );

        var result = RealityObjectInteractionHandler.validate(
                Optional.of(def),
                "minecraft:overworld",
                new Vector3d(10.0, 64.0, 12.0), // dist = 2.0 <= 5.5
                createContext(80.0), // sanity 80 is not < 50
                payload
        );

        assertFalse(result.success());
        assertEquals(RealityObjectInteractionHandler.ValidationStatus.OBJECT_INACTIVE, result.status());
    }

    @Test
    @DisplayName("Validation fails with ACTION_DISALLOWED when interaction capability is disabled")
    void testActionDisallowed() {
        RealityObjectDefinition def = createTestObject(false); // disabled
        ServerboundInteractRealityObjectPayload payload = new ServerboundInteractRealityObjectPayload(
                OBJ_ID, "USE", new Vector3d(10.0, 64.0, 10.0), Direction3d.NORTH
        );

        var result = RealityObjectInteractionHandler.validate(
                Optional.of(def),
                "minecraft:overworld",
                new Vector3d(10.0, 64.0, 12.0),
                createContext(30.0), // sanity 30 is < 50 (active)
                payload
        );

        assertFalse(result.success());
        assertEquals(RealityObjectInteractionHandler.ValidationStatus.ACTION_DISALLOWED, result.status());
    }

    @Test
    @DisplayName("Validation succeeds when all checks pass")
    void testValidationSuccess() {
        RealityObjectDefinition def = createTestObject(true);
        ServerboundInteractRealityObjectPayload payload = new ServerboundInteractRealityObjectPayload(
                OBJ_ID, "USE", new Vector3d(10.0, 64.0, 10.0), Direction3d.NORTH
        );

        var result = RealityObjectInteractionHandler.validate(
                Optional.of(def),
                "minecraft:overworld",
                new Vector3d(10.0, 64.0, 12.0), // dist = 2.0
                createContext(30.0), // active
                payload
        );

        assertTrue(result.success());
        assertEquals(RealityObjectInteractionHandler.ValidationStatus.SUCCESS, result.status());
        assertTrue(result.object().isPresent());
        assertEquals(OBJ_ID, result.object().get().id());
    }
}
