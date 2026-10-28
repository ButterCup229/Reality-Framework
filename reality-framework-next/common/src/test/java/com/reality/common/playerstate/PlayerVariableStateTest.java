package com.reality.common.playerstate;

import com.reality.core.id.VariableId;
import com.reality.core.variable.DefaultVariables;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableType;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.OptionalDouble;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PlayerVariableState Tests")
class PlayerVariableStateTest {

    @Test
    @DisplayName("Player A and Player B have completely isolated state and never share mutable objects")
    void testPlayerIsolationNeverSharesMutableObjects() {
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        PlayerVariableState stateA = PlayerVariableState.createNew(playerA);
        PlayerVariableState stateB = PlayerVariableState.createNew(playerB);

        assertNotEquals(stateA, stateB);
        assertEquals(playerA, stateA.getPlayerId());
        assertEquals(playerB, stateB.getPlayerId());

        // Mutate Player A
        stateA.set(DefaultVariables.SAN, 25.0);

        // Player A should reflect 25.0, Player B should retain default 100.0
        assertEquals(25.0, stateA.get(DefaultVariables.SAN));
        assertEquals(100.0, stateB.get(DefaultVariables.SAN));

        // Mutating defensive copy returned by getAllVariables throws UnsupportedOperationException
        Map<VariableId, Double> snapshotA = stateA.getAllVariables();
        assertThrows(UnsupportedOperationException.class, () -> snapshotA.put(DefaultVariables.SAN.id(), 0.0));

        // Verify stateA was not modified by snapshot attempt
        assertEquals(25.0, stateA.get(DefaultVariables.SAN));
    }

    @Test
    @DisplayName("Uninitialized variables return definition's defaultValue without marking dirty")
    void testDefaultFallbackWhenUninitialized() {
        UUID player = UUID.randomUUID();
        PlayerVariableState state = PlayerVariableState.createNew(player);

        assertFalse(state.isDirty(), "New state must not start dirty");
        assertFalse(state.hasExplicitValue(DefaultVariables.SAN.id()));
        assertFalse(state.hasExplicitValue(DefaultVariables.FEAR.id()));

        assertEquals(100.0, state.get(DefaultVariables.SAN));
        assertEquals(0.0, state.get(DefaultVariables.FEAR));
        assertFalse(state.isDirty(), "Reading uninitialized default should not mark state dirty");
    }

    @Test
    @DisplayName("Set and Add operations strictly enforce min/max clamping, normalization, and NaN safety")
    void testClampAndNormalizationOnSetAndAdd() {
        UUID player = UUID.randomUUID();
        PlayerVariableState state = PlayerVariableState.createNew(player);

        // Clamping upper and lower bounds for INT variable (SAN 0..100)
        assertEquals(100.0, state.set(DefaultVariables.SAN, 150.0));
        assertEquals(100.0, state.get(DefaultVariables.SAN));

        assertEquals(0.0, state.set(DefaultVariables.SAN, -99.0));
        assertEquals(0.0, state.get(DefaultVariables.SAN));

        // NaN handling
        assertEquals(100.0, state.set(DefaultVariables.SAN, Double.NaN));
        assertEquals(100.0, state.get(DefaultVariables.SAN));

        // Add operations
        state.set(DefaultVariables.SAN, 50.0);
        assertEquals(30.0, state.add(DefaultVariables.SAN, -20.0));
        assertEquals(0.0, state.add(DefaultVariables.SAN, -50.0)); // Clamped at 0
        assertEquals(100.0, state.add(DefaultVariables.SAN, 200.0)); // Clamped at 100

        // Float variable (FEAR 0.0..10.0)
        assertEquals(4.75, state.set(DefaultVariables.FEAR, 4.75));
        assertEquals(4.75, state.get(DefaultVariables.FEAR));
        assertEquals(6.25, state.add(DefaultVariables.FEAR, 1.5));
    }

    @Test
    @DisplayName("Unrecognized variable IDs are safely preserved and promoted when definition becomes available")
    void testUnrecognizedVariableRetention() {
        UUID player = UUID.randomUUID();
        PlayerVariableState state = PlayerVariableState.createNew(player);

        VariableId customId = VariableId.of("custom_mod", "mana");
        state.setUnrecognized(customId, 75.5);

        assertTrue(state.hasExplicitValue(customId));
        OptionalDouble raw = state.getRaw(customId);
        assertTrue(raw.isPresent());
        assertEquals(75.5, raw.getAsDouble());
        assertTrue(state.getAllUnrecognizedVariables().containsKey(customId));
        assertFalse(state.getAllKnownVariables().containsKey(customId));

        // When a definition is later registered and queried
        VariableDefinition manaDef = new VariableDefinition(
                customId, "Mana", VariableType.FLOAT, 0.0, 100.0, 50.0, "Mana points"
        );

        double promotedValue = state.get(manaDef);
        assertEquals(75.5, promotedValue);

        // Should now be promoted to known variables
        assertTrue(state.getAllKnownVariables().containsKey(customId));
        assertFalse(state.getAllUnrecognizedVariables().containsKey(customId));
    }

    @Test
    @DisplayName("A variable ID cannot exist in known and unrecognized state at the same time")
    void testKnownAndUnrecognizedStateNeverOverlap() {
        UUID player = UUID.randomUUID();
        PlayerVariableState state = PlayerVariableState.createNew(player);
        VariableId customId = VariableId.of("custom_mod", "mana");
        VariableDefinition manaDef = new VariableDefinition(
                customId, "Mana", VariableType.FLOAT, 0.0, 100.0, 50.0, "Mana points"
        );

        state.set(manaDef, 20.0);
        state.setUnrecognized(customId, 70.0);

        assertFalse(state.getAllKnownVariables().containsKey(customId));
        assertEquals(70.0, state.getAllUnrecognizedVariables().get(customId));
        assertEquals(70.0, state.get(manaDef));
        assertTrue(state.getAllKnownVariables().containsKey(customId));
        assertFalse(state.getAllUnrecognizedVariables().containsKey(customId));
    }

    @Test
    @DisplayName("Unrecognized variables reject non-finite values that cannot be safely persisted")
    void testUnrecognizedVariableRejectsNonFiniteValues() {
        PlayerVariableState state = PlayerVariableState.createNew(UUID.randomUUID());
        VariableId customId = VariableId.of("custom_mod", "mana");

        assertThrows(IllegalArgumentException.class, () -> state.setUnrecognized(customId, Double.NaN));
        assertThrows(IllegalArgumentException.class, () -> state.setUnrecognized(customId, Double.POSITIVE_INFINITY));
    }

    @Test
    @DisplayName("Dirty state transitions accurately on mutations")
    void testDirtyTracking() {
        UUID player = UUID.randomUUID();
        PlayerVariableState state = PlayerVariableState.createNew(player);

        assertFalse(state.isDirty());

        state.set(DefaultVariables.SAN, 80.0);
        assertTrue(state.isDirty());

        state.markClean();
        assertFalse(state.isDirty());

        // Setting same value again should not mark dirty
        state.set(DefaultVariables.SAN, 80.0);
        assertFalse(state.isDirty());

        // Changing value marks dirty
        state.set(DefaultVariables.SAN, 75.0);
        assertTrue(state.isDirty());
    }

    @Test
    void resetRemovesExplicitValueAndReturnsToDefinitionDefault() {
        PlayerVariableState state = PlayerVariableState.createNew(UUID.randomUUID());
        state.set(DefaultVariables.SAN, 40.0);
        assertTrue(state.hasExplicitValue(DefaultVariables.SAN.id()));

        state.reset(DefaultVariables.SAN);

        assertFalse(state.hasExplicitValue(DefaultVariables.SAN.id()));
        assertEquals(DefaultVariables.SAN.defaultValue(), state.get(DefaultVariables.SAN));
        assertTrue(state.isDirty());
    }

    @Test
    @DisplayName("Remove deletes explicit value and has returns true only when present")
    void testRemoveAndHas() {
        PlayerVariableState state = PlayerVariableState.createNew(UUID.randomUUID());
        VariableId sanId = DefaultVariables.SAN.id();

        assertFalse(state.has(sanId));

        state.set(DefaultVariables.SAN, 40.0);
        assertTrue(state.has(sanId));

        boolean removed = state.remove(sanId);
        assertTrue(removed);
        assertFalse(state.has(sanId));

        // Removing non-existent returns false
        assertFalse(state.remove(sanId));
    }
}
