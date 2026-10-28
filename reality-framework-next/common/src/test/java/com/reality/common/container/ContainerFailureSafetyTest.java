package com.reality.common.container;

import com.reality.core.container.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class ContainerFailureSafetyTest {
    @Test void legacyDirectoryAliasCannotDeleteAnotherContainer() throws Exception {
        var storage = new JsonPersonalContainerStorage(dir);
        var actual = ContainerId.parse("a:b_c"); var alias = ContainerId.parse("a_b:c");
        var inventory = new PersonalInventoryState(actual,player,27);
        inventory.setItem(0,ContainerItem.of(0,"minecraft:diamond",4)); storage.savePlayerInventory(inventory);
        assertThrows(IOException.class,() -> storage.deletePlayerInventory(alias,player));
        assertThrows(IOException.class,() -> storage.deleteContainer(alias));
        assertEquals(4,storage.loadPlayerInventory(actual,player,27).orElseThrow().getItem(0).orElseThrow().count());
    }
    @TempDir Path dir;
    final ContainerId id = ContainerId.of("reality", "test");
    final UUID player = UUID.randomUUID();

    @Test void loadFailureMustNotBecomeWritableEmptyInventory() {
        int[] writes = {0};
        var storage = new JsonPersonalContainerStorage(dir) {
            @Override public Optional<PersonalInventoryState> loadPlayerInventory(ContainerId id, UUID p, int n) throws IOException {
                throw new IOException("injected read failure");
            }
            @Override public void savePlayerInventory(PersonalInventoryState s) { writes[0]++; }
        };
        var manager = new PersonalContainerManager(new DefaultPersonalContainerRegistry(), storage);
        assertThrows(UncheckedIOException.class, () -> manager.getOrCreateInventory(id, player, 27));
        manager.flushAll();
        assertEquals(0, writes[0]);
    }

    @Test void shrinkingOccupiedSlotsMustFailInCacheAndOnDisk() throws IOException {
        var storage = new JsonPersonalContainerStorage(dir);
        var manager = new PersonalContainerManager(new DefaultPersonalContainerRegistry(), storage);
        var state = manager.getOrCreateInventory(id, player, 54);
        state.setItem(53, ContainerItem.of(53, "minecraft:diamond", 3));
        manager.saveInventory(state);
        assertThrows(IllegalStateException.class, () -> manager.getOrCreateInventory(id, player, 27));
        manager.clearCache();
        assertThrows(UncheckedIOException.class, () -> manager.getOrCreateInventory(id, player, 27));
        assertEquals(3, manager.getOrCreateInventory(id, player, 54).getItem(53).orElseThrow().count());
    }

    @Test void allInventoryReadFailureMustNotReturnPartialSuccess() {
        var storage = new JsonPersonalContainerStorage(dir) {
            @Override public List<PersonalInventoryState> loadAllInventories(ContainerId id) throws IOException {
                throw new IOException("injected");
            }
        };
        var manager = new PersonalContainerManager(new DefaultPersonalContainerRegistry(), storage);
        assertThrows(UncheckedIOException.class, () -> manager.getAllInventories(id));
    }

    @Test void failedDeleteRetainsCachedUnsavedContents() throws IOException {
        var storage = new JsonPersonalContainerStorage(dir) {
            @Override public void deleteContainer(ContainerId id) throws IOException { throw new IOException("injected"); }
        };
        var manager = new PersonalContainerManager(new DefaultPersonalContainerRegistry(), storage);
        var state = manager.getOrCreateInventory(id, player, 27);
        state.setItem(0, ContainerItem.of(0, "minecraft:diamond", 3));
        assertThrows(IOException.class, () -> manager.deleteContainer(id));
        assertSame(state, manager.getOrCreateInventory(id, player, 27));
    }

    @Test void failedDefinitionWriteLeavesRegistryUntouched() {
        var registry = new DefaultPersonalContainerRegistry();
        var storage = new JsonPersonalContainerStorage(dir) {
            @Override public void saveDefinitions(Collection<PersonalContainerDefinition> definitions) throws IOException { throw new IOException("injected"); }
        };
        var manager = new PersonalContainerManager(registry,storage);
        assertThrows(IOException.class,() -> manager.registerDefinition(PersonalContainerDefinition.builder(id).build()));
        assertFalse(registry.has(id));
    }

    @Test void failedReplacementSaveRetainsOriginalCache() {
        var storage = new JsonPersonalContainerStorage(dir) {
            @Override public void savePlayerInventory(PersonalInventoryState s) throws IOException { throw new IOException("injected"); }
        };
        var manager = new PersonalContainerManager(new DefaultPersonalContainerRegistry(),storage);
        var old = manager.getOrCreateInventory(id,player,27);
        old.setItem(0,ContainerItem.of(0,"minecraft:diamond",2));
        assertThrows(IOException.class,() -> manager.saveInventory(new PersonalInventoryState(id,player,27)));
        assertTrue(manager.isCurrentState(old));
        assertEquals(2,manager.getOrCreateInventory(id,player,27).getItem(0).orElseThrow().count());
    }
}
