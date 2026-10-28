package com.reality.common.container;

import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerLocation;
import com.reality.core.container.PersonalContainerDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("DefaultPersonalContainerRegistry Tests")
class DefaultPersonalContainerRegistryTest {

    private DefaultPersonalContainerRegistry registry;

    @BeforeEach
    void setUp() {
        registry = new DefaultPersonalContainerRegistry();
    }

    @Test
    @DisplayName("Register, lookup, and unregister container definitions")
    void testRegisterAndLookup() {
        ContainerId id = ContainerId.of("reality", "test_vault");
        ContainerLocation loc = ContainerLocation.of("minecraft:overworld", 10, 64, -20);
        PersonalContainerDefinition def = PersonalContainerDefinition.builder(id)
                .title("Test Vault")
                .slotCount(27)
                .location(loc)
                .build();

        registry.register(def);

        assertTrue(registry.has(id));
        assertEquals(def, registry.get(id).orElse(null));
        assertEquals(def, registry.findByLocation("minecraft:overworld", 10, 64, -20).orElse(null));
        assertEquals(def, registry.findByLocation(loc).orElse(null));
        assertEquals(1, registry.getAll().size());

        // Unregister
        assertTrue(registry.unregister(id));
        assertFalse(registry.has(id));
        assertTrue(registry.get(id).isEmpty());
        assertTrue(registry.findByLocation(loc).isEmpty());
    }

    @Test
    @DisplayName("Unbound normal container query returns empty")
    void testUnboundContainerQuery() {
        assertTrue(registry.findByLocation("minecraft:overworld", 999, 10, 999).isEmpty());
        assertFalse(registry.has(ContainerId.of("reality", "unbound_chest")));
    }

    @Test
    @DisplayName("Rebinding to new location and clearing location properly updates locationIndex")
    void testRebindAndClearLocation() {
        ContainerId id = ContainerId.of("reality", "movable_vault");
        ContainerLocation loc1 = ContainerLocation.of("minecraft:overworld", 10, 64, 10);
        ContainerLocation loc2 = ContainerLocation.of("minecraft:overworld", 50, 70, 50);

        PersonalContainerDefinition def1 = PersonalContainerDefinition.builder(id)
                .title("Movable Vault")
                .location(loc1)
                .build();
        registry.register(def1);
        assertEquals(def1, registry.findByLocation(loc1).orElse(null));

        // Rebind to loc2
        PersonalContainerDefinition def2 = PersonalContainerDefinition.builder(id)
                .title("Movable Vault")
                .location(loc2)
                .build();
        registry.register(def2);
        assertTrue(registry.findByLocation(loc1).isEmpty(), "Old location loc1 should be removed from locationIndex");
        assertEquals(def2, registry.findByLocation(loc2).orElse(null), "New location loc2 should be in locationIndex");
        assertEquals(def2, registry.get(id).orElse(null));

        // Clear location (unplaced / sealed in item)
        PersonalContainerDefinition defUnbound = PersonalContainerDefinition.builder(id)
                .title("Movable Vault")
                .location(null)
                .build();
        registry.register(defUnbound);
        assertTrue(registry.findByLocation(loc2).isEmpty(), "Location loc2 should be removed when unplaced");
        assertTrue(registry.has(id), "Container should remain registered by ID even when unplaced");
        assertTrue(registry.get(id).get().location().isEmpty());
    }
}
