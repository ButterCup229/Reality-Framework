package com.reality.common.container;

import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerItem;
import com.reality.core.container.ContainerLocation;
import com.reality.core.container.PersonalContainerDefinition;
import com.reality.core.container.PersonalInventoryState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("JsonPersonalContainerStorage Tests")
class JsonPersonalContainerStorageTest {

    @TempDir
    Path tempDir;

    private JsonPersonalContainerStorage storage;

    @BeforeEach
    void setUp() {
        storage = new JsonPersonalContainerStorage(tempDir.resolve("containers"));
    }

    @Test
    @DisplayName("Definitions save and load round-trip")
    void testDefinitionsRoundTrip() throws IOException {
        ContainerId id1 = ContainerId.of("reality", "chest_1");
        ContainerId id2 = ContainerId.of("reality", "chest_2");
        PersonalContainerDefinition def1 = PersonalContainerDefinition.builder(id1)
                .title("Chest One")
                .slotCount(27)
                .location(ContainerLocation.of("minecraft:overworld", 1, 2, 3))
                .build();
        PersonalContainerDefinition def2 = PersonalContainerDefinition.builder(id2)
                .title("Chest Two")
                .slotCount(54)
                .build();

        storage.saveDefinitions(List.of(def1, def2));

        List<PersonalContainerDefinition> loaded = storage.loadDefinitions();
        assertEquals(2, loaded.size());
        assertTrue(loaded.stream().anyMatch(d -> d.id().equals(id1) && d.slotCount() == 27 && d.title().equals("Chest One")));
        assertTrue(loaded.stream().anyMatch(d -> d.id().equals(id2) && d.slotCount() == 54 && d.title().equals("Chest Two")));
    }

    @Test
    @DisplayName("Player inventory save and load round-trip across simulated restart")
    void testPlayerInventoryRoundTripAcrossRestart() throws IOException {
        ContainerId containerId = ContainerId.of("reality", "shared_vault");
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        PersonalInventoryState stateA = new PersonalInventoryState(containerId, playerA, 27);
        stateA.setItem(0, ContainerItem.of(0, "minecraft:bread", 16));
        stateA.setItem(5, ContainerItem.of(5, "reality:eldritch_flesh", 2, "{\"custom\":\"tag\"}"));

        PersonalInventoryState stateB = new PersonalInventoryState(containerId, playerB, 27);
        stateB.setItem(0, ContainerItem.of(0, "minecraft:diamond", 64));

        storage.savePlayerInventory(stateA);
        storage.savePlayerInventory(stateB);

        // Simulate server restart by creating a new storage instance pointing to the same directory
        JsonPersonalContainerStorage newStorage = new JsonPersonalContainerStorage(tempDir.resolve("containers"));

        Optional<PersonalInventoryState> loadedA = newStorage.loadPlayerInventory(containerId, playerA, 27);
        assertTrue(loadedA.isPresent());
        assertEquals("minecraft:bread", loadedA.get().getItem(0).get().itemId());
        assertEquals(16, loadedA.get().getItem(0).get().count());
        assertEquals("reality:eldritch_flesh", loadedA.get().getItem(5).get().itemId());
        assertEquals("{\"custom\":\"tag\"}", loadedA.get().getItem(5).get().customData());

        Optional<PersonalInventoryState> loadedB = newStorage.loadPlayerInventory(containerId, playerB, 27);
        assertTrue(loadedB.isPresent());
        assertEquals("minecraft:diamond", loadedB.get().getItem(0).get().itemId());
        assertEquals(64, loadedB.get().getItem(0).get().count());
        assertTrue(loadedB.get().getItem(5).isEmpty());
    }

    @Test
    @DisplayName("Delete player inventory removes disk file")
    void testDeletePlayerInventory() throws IOException {
        ContainerId containerId = ContainerId.of("reality", "vault");
        UUID playerId = UUID.randomUUID();
        PersonalInventoryState state = new PersonalInventoryState(containerId, playerId, 27);
        state.setItem(0, ContainerItem.of(0, "minecraft:stone", 1));
        storage.savePlayerInventory(state);

        assertTrue(storage.loadPlayerInventory(containerId, playerId, 27).isPresent());
        assertTrue(storage.deletePlayerInventory(containerId, playerId));
        assertTrue(storage.loadPlayerInventory(containerId, playerId, 27).isEmpty());
    }

    @Test
    @DisplayName("Container definition with condition branches saves and loads round-trip")
    void testDefinitionsWithBranchesRoundTrip() throws IOException {
        ContainerId baseId = ContainerId.of("reality", "branching_chest");
        ContainerId abyssId = ContainerId.of("reality", "branching_chest_abyss");

        com.reality.core.id.VariableId sanId = com.reality.core.id.VariableId.of("reality", "san");
        com.reality.core.rule.condition.ComparisonCondition cond = new com.reality.core.rule.condition.ComparisonCondition(
                com.reality.core.rule.model.VariableReference.player(sanId),
                com.reality.core.rule.condition.ComparisonOperator.LESS_THAN,
                50.0
        );

        PersonalContainerDefinition def = PersonalContainerDefinition.builder(baseId)
                .title("High Sanity Chest")
                .slotCount(27)
                .location(ContainerLocation.of("minecraft:overworld", 10, 20, 30))
                .branch(com.reality.core.container.ConditionalContainerBranch.of(cond, abyssId, "Low Sanity Chest", 27))
                .build();

        storage.saveDefinitions(List.of(def));

        List<PersonalContainerDefinition> loaded = storage.loadDefinitions();
        assertEquals(1, loaded.size());
        PersonalContainerDefinition loadedDef = loaded.get(0);
        assertEquals(baseId, loadedDef.id());
        assertEquals("High Sanity Chest", loadedDef.title());
        assertEquals(1, loadedDef.branches().size());

        com.reality.core.container.ConditionalContainerBranch loadedBranch = loadedDef.branches().get(0);
        assertEquals(abyssId, loadedBranch.targetContainerId());
        assertEquals("Low Sanity Chest", loadedBranch.title());
    }

    @Test
    @DisplayName("loadAllInventories returns all player inventories for a container and deleteContainer clears them")
    void testLoadAllInventoriesAndCleanContainer() throws IOException {
        ContainerId containerId = ContainerId.of("reality", "mining_test_chest");
        UUID player1 = UUID.randomUUID();
        UUID player2 = UUID.randomUUID();

        PersonalInventoryState state1 = new PersonalInventoryState(containerId, player1, 27);
        state1.setItem(0, ContainerItem.of(0, "minecraft:iron_ingot", 5));
        PersonalInventoryState state2 = new PersonalInventoryState(containerId, player2, 27);
        state2.setItem(1, ContainerItem.of(1, "minecraft:gold_ingot", 10));

        storage.savePlayerInventory(state1);
        storage.savePlayerInventory(state2);

        List<PersonalInventoryState> all = storage.loadAllInventories(containerId);
        assertEquals(2, all.size());

        storage.deleteContainer(containerId);
        List<PersonalInventoryState> afterDelete = storage.loadAllInventories(containerId);
        assertTrue(afterDelete.isEmpty());
    }
}
