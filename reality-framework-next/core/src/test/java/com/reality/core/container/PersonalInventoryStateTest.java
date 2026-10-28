package com.reality.core.container;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PersonalInventoryState Core Domain Tests")
class PersonalInventoryStateTest {

    @Test
    @DisplayName("Player states accessing same container ID remain completely isolated")
    void testTwoPlayerIsolation() {
        ContainerId containerId = ContainerId.of("reality", "shared_chest");
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        PersonalInventoryState stateA = new PersonalInventoryState(containerId, playerA, 27);
        PersonalInventoryState stateB = new PersonalInventoryState(containerId, playerB, 27);

        stateA.setItem(0, ContainerItem.of(0, "minecraft:bread", 5));
        stateB.setItem(0, ContainerItem.of(0, "minecraft:diamond", 64));

        assertTrue(stateA.getItem(0).isPresent());
        assertEquals("minecraft:bread", stateA.getItem(0).get().itemId());
        assertEquals(5, stateA.getItem(0).get().count());

        assertTrue(stateB.getItem(0).isPresent());
        assertEquals("minecraft:diamond", stateB.getItem(0).get().itemId());
        assertEquals(64, stateB.getItem(0).get().count());

        // Modifying A does not touch B
        stateA.removeItem(0);
        assertTrue(stateA.getItem(0).isEmpty());
        assertTrue(stateB.getItem(0).isPresent());
        assertEquals("minecraft:diamond", stateB.getItem(0).get().itemId());
    }

    @Test
    @DisplayName("Slot boundary validation")
    void testSlotBoundaryValidation() {
        ContainerId containerId = ContainerId.of("reality", "small_chest");
        UUID playerId = UUID.randomUUID();
        PersonalInventoryState state = new PersonalInventoryState(containerId, playerId, 9);

        // Valid slots 0..8
        state.setItem(0, ContainerItem.of(0, "minecraft:apple", 1));
        state.setItem(8, ContainerItem.of(8, "minecraft:golden_apple", 1));

        // Invalid negative or overflow
        assertThrows(IndexOutOfBoundsException.class, () -> state.getItem(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> state.getItem(9));
        assertThrows(IndexOutOfBoundsException.class, () -> state.setItem(-1, ContainerItem.of(0, "minecraft:apple", 1)));
        assertThrows(IndexOutOfBoundsException.class, () -> state.setItem(9, ContainerItem.of(9, "minecraft:apple", 1)));
        assertThrows(IndexOutOfBoundsException.class, () -> state.removeItem(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> state.removeItem(9));
    }

    @Test
    @DisplayName("Deep copy state preserves items independently")
    void testStateCopy() {
        ContainerId containerId = ContainerId.of("reality", "vault");
        UUID playerId = UUID.randomUUID();
        PersonalInventoryState original = new PersonalInventoryState(containerId, playerId, 27);
        original.setItem(3, ContainerItem.of(3, "minecraft:iron_ingot", 10, "{\"custom\":\"data\"}"));

        PersonalInventoryState copy = original.copy();
        assertEquals(original.getContainerId(), copy.getContainerId());
        assertEquals(original.getPlayerId(), copy.getPlayerId());
        assertEquals(original.getSlotCount(), copy.getSlotCount());
        assertTrue(copy.getItem(3).isPresent());
        assertEquals("minecraft:iron_ingot", copy.getItem(3).get().itemId());
        assertEquals("{\"custom\":\"data\"}", copy.getItem(3).get().customData());

        // Modifying original does not alter copy
        original.clear();
        assertTrue(original.isEmpty());
        assertFalse(copy.isEmpty());
        assertTrue(copy.getItem(3).isPresent());
    }
}
