package com.reality.neoforge.container.adapter;

import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerItem;
import com.reality.core.container.PersonalInventoryState;
import com.reality.neoforge.container.adapter.impl.BarrelStorageAdapter;
import com.reality.neoforge.container.adapter.impl.ChestStorageAdapter;
import com.reality.neoforge.container.adapter.impl.DispenserStorageAdapter;
import com.reality.neoforge.container.adapter.impl.GenericStorageAdapter;
import com.reality.neoforge.container.adapter.impl.HopperStorageAdapter;
import com.reality.neoforge.container.adapter.impl.ShulkerBoxStorageAdapter;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("StorageBlockAdapter and Registry Tests")
class StorageBlockAdapterRegistryTest {

    @Test
    @DisplayName("StorageBlockAdapterRegistry contains all standard built-in adapters sorted by priority")
    void testRegistryAdapters() {
        StorageBlockAdapterRegistry registry = StorageBlockAdapterRegistry.getInstance();
        List<StorageBlockAdapter> adapters = registry.getAllAdapters();

        assertFalse(adapters.isEmpty());
        assertTrue(adapters.stream().anyMatch(a -> a instanceof ChestStorageAdapter));
        assertTrue(adapters.stream().anyMatch(a -> a instanceof BarrelStorageAdapter));
        assertTrue(adapters.stream().anyMatch(a -> a instanceof ShulkerBoxStorageAdapter));
        assertTrue(adapters.stream().anyMatch(a -> a instanceof DispenserStorageAdapter));
        assertTrue(adapters.stream().anyMatch(a -> a instanceof HopperStorageAdapter));
        assertTrue(adapters.stream().anyMatch(a -> a instanceof GenericStorageAdapter));

        // Lowest priority must be GenericStorageAdapter (-100)
        StorageBlockAdapter last = adapters.get(adapters.size() - 1);
        assertInstanceOf(GenericStorageAdapter.class, last);
    }

    @Test
    @DisplayName("Single block storage adapters report accurate slot counts")
    void testAdapterSlotCounts() {
        assertEquals(27, new BarrelStorageAdapter().getSlotCount(null, null, null));
        assertEquals(27, new ShulkerBoxStorageAdapter().getSlotCount(null, null, null));
        assertEquals(9, new DispenserStorageAdapter().getSlotCount(null, null, null));
        assertEquals(5, new HopperStorageAdapter().getSlotCount(null, null, null));
    }

    @Test
    @DisplayName("PartialBreakResult properly encapsulates drop items and remapped state")
    void testPartialBreakResultEncapsulation() {
        Map<Integer, ContainerItem> remaining = new HashMap<>();
        remaining.put(0, ContainerItem.of(0, "minecraft:iron_ingot", 10));
        remaining.put(1, ContainerItem.of(1, "minecraft:diamond", 3));

        PartialBreakResult result = new PartialBreakResult(Collections.emptyList(), remaining, 27);

        assertEquals(27, result.remainingSlotCount());
        assertEquals(2, result.remainingItems().size());
        assertTrue(result.remainingItems().containsKey(0));
        assertTrue(result.remainingItems().containsKey(1));
        assertEquals("minecraft:iron_ingot", result.remainingItems().get(0).itemId());
        assertEquals("minecraft:diamond", result.remainingItems().get(1).itemId());
    }

    @Test
    @DisplayName("PersonalInventoryState multi-item isolation and mutation test")
    void testMultiItemStateIntegrity() {
        ContainerId cid = ContainerId.of("reality", "multi_item_test");
        UUID playerId = UUID.randomUUID();

        Map<Integer, ContainerItem> initial = new HashMap<>();
        initial.put(0, ContainerItem.of(0, "minecraft:iron_ingot", 5));
        initial.put(1, ContainerItem.of(1, "minecraft:gold_ingot", 10));
        initial.put(2, ContainerItem.of(2, "minecraft:diamond", 64));
        initial.put(5, ContainerItem.of(5, "minecraft:emerald", 12));

        PersonalInventoryState state = new PersonalInventoryState(cid, playerId, 27, initial, System.currentTimeMillis());

        assertEquals(4, state.getItems().size(), "State should retain all 4 items");
        assertTrue(state.getItem(0).isPresent());
        assertTrue(state.getItem(1).isPresent());
        assertTrue(state.getItem(2).isPresent());
        assertTrue(state.getItem(5).isPresent());

        assertEquals("minecraft:iron_ingot", state.getItem(0).get().itemId());
        assertEquals("minecraft:gold_ingot", state.getItem(1).get().itemId());
        assertEquals("minecraft:diamond", state.getItem(2).get().itemId());
        assertEquals("minecraft:emerald", state.getItem(5).get().itemId());

        // Test mutating one item does not affect others
        state.setItem(1, ContainerItem.of(1, "minecraft:netherite_ingot", 2));
        assertEquals("minecraft:netherite_ingot", state.getItem(1).get().itemId());
        assertEquals(4, state.getItems().size());
        assertEquals("minecraft:iron_ingot", state.getItem(0).get().itemId());
    }
}
