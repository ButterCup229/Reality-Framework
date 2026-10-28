package com.reality.common.container;

import com.reality.core.container.ContainerId;
import com.reality.core.container.ContainerItem;
import com.reality.core.container.PersonalContainerDefinition;
import com.reality.core.container.PersonalInventoryState;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("PersonalContainerManager Integration Tests")
class PersonalContainerManagerTest {

    @TempDir
    Path tempDir;

    private DefaultPersonalContainerRegistry registry;
    private JsonPersonalContainerStorage storage;
    private PersonalContainerManager manager;

    @BeforeEach
    void setUp() throws IOException {
        registry = new DefaultPersonalContainerRegistry();
        storage = new JsonPersonalContainerStorage(tempDir.resolve("containers"));
        manager = new PersonalContainerManager(registry, storage);
        manager.initialize();
    }

    @Test
    @DisplayName("Two-player isolation: Player A puts bread, Player B puts diamond, completely separated")
    void testTwoPlayerIsolation() throws IOException {
        ContainerId containerId = ContainerId.of("reality", "isolated_chest");
        PersonalContainerDefinition def = PersonalContainerDefinition.builder(containerId)
                .title("Isolated Chest")
                .slotCount(27)
                .build();
        registry.register(def);
        manager.saveDefinitions();

        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        // Player A deposits Bread in slot 0
        PersonalInventoryState invA = manager.getOrCreateInventory(containerId, playerA, 27);
        invA.setItem(0, ContainerItem.of(0, "minecraft:bread", 1));
        manager.saveInventory(invA);

        // Player B opens same container, deposits Diamond in slot 0
        PersonalInventoryState invB = manager.getOrCreateInventory(containerId, playerB, 27);
        assertTrue(invB.getItem(0).isEmpty(), "Player B should see an empty slot initially");
        invB.setItem(0, ContainerItem.of(0, "minecraft:diamond", 64));
        manager.saveInventory(invB);

        // Verify Player A still has bread
        assertEquals("minecraft:bread", manager.getOrCreateInventory(containerId, playerA, 27).getItem(0).get().itemId());
        // Verify Player B has diamond
        assertEquals("minecraft:diamond", manager.getOrCreateInventory(containerId, playerB, 27).getItem(0).get().itemId());

        // Clear cache and reload from disk to simulate server restart
        manager.clearCache();
        assertEquals("minecraft:bread", manager.getOrCreateInventory(containerId, playerA, 27).getItem(0).get().itemId());
        assertEquals("minecraft:diamond", manager.getOrCreateInventory(containerId, playerB, 27).getItem(0).get().itemId());
    }

    @Test
    @DisplayName("Concurrent operations: multi-threaded access does not corrupt or clobber states")
    void testConcurrentOperations() throws InterruptedException {
        ContainerId containerId = ContainerId.of("reality", "stress_chest");
        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch latch = new CountDownLatch(threadCount);

        List<UUID> players = new ArrayList<>();
        for (int i = 0; i < threadCount; i++) {
            players.add(UUID.randomUUID());
        }

        for (int i = 0; i < threadCount; i++) {
            final int playerIndex = i;
            final UUID playerId = players.get(playerIndex);
            executor.submit(() -> {
                try {
                    for (int round = 0; round < 20; round++) {
                        PersonalInventoryState state = manager.getOrCreateInventory(containerId, playerId, 27);
                        state.setItem(playerIndex % 27, ContainerItem.of(playerIndex % 27, "minecraft:item_" + playerIndex, round + 1));
                        manager.saveInventory(state);
                    }
                } catch (Exception e) {
                    fail("Concurrent operation failed: " + e.getMessage());
                } finally {
                    latch.countDown();
                }
            });
        }

        assertTrue(latch.await(10, TimeUnit.SECONDS));
        executor.shutdown();

        // Verify each player has their expected item count
        for (int i = 0; i < threadCount; i++) {
            UUID playerId = players.get(i);
            PersonalInventoryState state = manager.getOrCreateInventory(containerId, playerId, 27);
            assertTrue(state.getItem(i % 27).isPresent());
            assertEquals("minecraft:item_" + i, state.getItem(i % 27).get().itemId());
            assertEquals(20, state.getItem(i % 27).get().count());
        }
    }

    @Test
    @DisplayName("Normal container unaffected: querying unregistered container has no definition")
    void testNormalContainerUnaffected() {
        ContainerId normalId = ContainerId.of("reality", "unregistered_normal_chest");
        assertFalse(registry.has(normalId));
        assertTrue(registry.get(normalId).isEmpty());
    }

    @Test
    @DisplayName("Invalid slot operations rejected safely")
    void testInvalidSlotProtection() {
        ContainerId containerId = ContainerId.of("reality", "bounds_chest");
        UUID playerId = UUID.randomUUID();
        PersonalInventoryState state = manager.getOrCreateInventory(containerId, playerId, 27);

        assertThrows(IndexOutOfBoundsException.class, () -> state.setItem(-1, ContainerItem.of(0, "minecraft:stone", 1)));
        assertThrows(IndexOutOfBoundsException.class, () -> state.setItem(27, ContainerItem.of(27, "minecraft:stone", 1)));
        assertThrows(IndexOutOfBoundsException.class, () -> state.getItem(-1));
        assertThrows(IndexOutOfBoundsException.class, () -> state.getItem(27));
    }
}
