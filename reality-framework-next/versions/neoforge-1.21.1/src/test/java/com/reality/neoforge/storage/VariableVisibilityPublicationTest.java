package com.reality.neoforge.storage;

import com.reality.common.editor.variable.JsonVariableDefinitionStorage;
import com.reality.common.editor.variable.VariableDefinitionStorageException;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.common.storage.migration.PlayerStateMigrationRegistry;
import com.reality.common.variable.DefaultVariableRegistry;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import com.reality.neoforge.path.NeoForgePathProvider;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class VariableVisibilityPublicationTest {
    @TempDir Path root;
    private final DefaultVariableRegistry registry = new DefaultVariableRegistry();
    private final VariableDefinition original = new VariableDefinition(VariableId.parse("test:visibility"), "Original",
            VariableType.FLOAT, 0, 100, 40, "Keep numeric settings", VariableDomain.PLAYER, true, true);

    private NeoForgePlayerStateManager manager() throws Exception {
        registry.register(original);
        var manager = new NeoForgePlayerStateManager(new NeoForgePathProvider(), registry, new PlayerStateMigrationRegistry());
        var storage = NeoForgePlayerStateManager.class.getDeclaredField("definitionStorage");
        storage.setAccessible(true);
        storage.set(manager, new JsonVariableDefinitionStorage(root, new DefaultRealityPathService()));
        return manager;
    }

    @Test void explicitPublicationUpdatesVisibilityAndNumericDefinitionTogether() throws Exception {
        var manager = manager();
        var requested = new VariableDefinition(original.id(), "Draft name", VariableType.FLOAT,
                0, 1, 999, "Draft", VariableDomain.PLAYER, false, false, false);
        manager.publishDefinitions(List.of(requested));
        // The database now publishes the complete authored definition, including
        // optional bounds. This is not the additive import used for an instance.
        var expected = requested;
        assertEquals(expected, registry.getOrThrow(original.id()));
        var stored = new JsonVariableDefinitionStorage(root, new DefaultRealityPathService()).load();
        assertEquals(expected, stored.stream().filter(d -> d.id().equals(original.id())).findFirst().orElseThrow());
        manager.publishDefinitions(List.of(original));
        assertEquals(original, registry.getOrThrow(original.id()));
    }

    @Test void additiveInstanceImportCannotOverrideTheSharedVisibilitySetting() throws Exception {
        var manager = manager();
        manager.publishDefinitions(List.of(original.withPlayerVisible(false)));
        manager.ensureDefinitions(List.of(original));
        assertFalse(registry.getOrThrow(original.id()).playerVisible());
    }

    @Test void failedPersistenceLeavesTheCurrentVisibilityUnchanged() throws Exception {
        var manager = manager();
        var blocked = root.resolve(JsonVariableDefinitionStorage.FILE_NAME);
        Files.createDirectory(blocked);
        Files.writeString(blocked.resolve("keep.txt"), "test fixture");
        assertThrows(VariableDefinitionStorageException.class, () -> manager.publishDefinitions(List.of(original.withPlayerVisible(false))));
        assertEquals(original, registry.getOrThrow(original.id()));
    }

    @Test void laterDomainConflictPreventsEarlierVisibilityEditFromBeingCommitted() throws Exception {
        var manager = manager();
        var conflicting = new VariableDefinition(original.id(), "Wrong domain", VariableType.FLOAT,
                0, 100, 40, "", VariableDomain.WORLD, true, true);
        assertThrows(IllegalArgumentException.class, () -> manager.publishDefinitions(List.of(original.withPlayerVisible(false), conflicting)));
        assertEquals(original, registry.getOrThrow(original.id()));
        assertFalse(Files.exists(root.resolve(JsonVariableDefinitionStorage.FILE_NAME)));
    }
}
