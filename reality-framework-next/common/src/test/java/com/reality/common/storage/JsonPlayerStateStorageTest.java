package com.reality.common.storage;

import com.google.gson.JsonObject;
import com.reality.common.playerstate.PlayerVariableState;
import com.reality.common.storage.PlayerStateStorageException.CorruptedPlayerStateException;
import com.reality.common.storage.PlayerStateStorageException.DataMigrationException;
import com.reality.common.storage.PlayerStateStorageException.UnsupportedDataVersionException;
import com.reality.common.storage.migration.PlayerStateMigrationRegistry;
import com.reality.common.storage.migration.PlayerStateMigrator;
import com.reality.common.variable.DefaultVariableRegistry;
import com.reality.common.variable.VariableRegistry;
import com.reality.core.id.VariableId;
import com.reality.core.variable.DefaultVariables;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("JsonPlayerStateStorage Tests")
class JsonPlayerStateStorageTest {

    @TempDir
    Path tempDir;

    private Path playersDir;
    private VariableRegistry registry;
    private PlayerStateMigrationRegistry migrationRegistry;
    private JsonPlayerStateStorage storage;

    @BeforeEach
    void setUp() {
        playersDir = tempDir.resolve("world").resolve("reality").resolve("data").resolve("players");
        registry = new DefaultVariableRegistry(true);
        migrationRegistry = new PlayerStateMigrationRegistry();
        storage = new JsonPlayerStateStorage(playersDir, new com.reality.common.path.DefaultRealityPathService(), migrationRegistry);
    }

    @Test
    @DisplayName("Roundtrip save and load accurately persists known variables")
    void testSaveAndReloadRoundtrip() throws Exception {
        UUID playerId = UUID.randomUUID();
        PlayerVariableState original = PlayerVariableState.createNew(playerId);

        original.set(DefaultVariables.SAN, 42.0);
        original.set(DefaultVariables.FEAR, 7.5);
        assertTrue(original.isDirty());

        storage.save(original);
        assertFalse(original.isDirty(), "Saving should mark state clean");
        assertTrue(storage.exists(playerId));

        // Reload into a separate instance
        PlayerVariableState reloaded = storage.load(playerId, registry);

        assertNotSame(original, reloaded);
        assertEquals(playerId, reloaded.getPlayerId());
        assertEquals(42.0, reloaded.get(DefaultVariables.SAN));
        assertEquals(7.5, reloaded.get(DefaultVariables.FEAR));
        assertFalse(reloaded.isDirty(), "Reloaded state should be clean");
    }

    @Test
    @DisplayName("Unrecognized variable IDs are safely preserved across save and reload cycles")
    void testPreservesUnrecognizedVariables() throws Exception {
        UUID playerId = UUID.randomUUID();
        PlayerVariableState original = PlayerVariableState.createNew(playerId);

        VariableId unknownId = VariableId.of("unknown_addon", "stamina");
        original.set(DefaultVariables.SAN, 90.0);
        original.setUnrecognized(unknownId, 33.3);

        storage.save(original);

        // Inspect file contents on disk
        Path filePath = storage.resolvePlayerPath(playerId);
        String jsonContent = Files.readString(filePath, StandardCharsets.UTF_8);
        assertTrue(jsonContent.contains("unknown_addon:stamina"), "JSON file must retain unrecognized variable ID");

        // Reload with registry that doesn't know unknownId
        PlayerVariableState reloaded = storage.load(playerId, registry);
        assertEquals(90.0, reloaded.get(DefaultVariables.SAN));
        assertTrue(reloaded.hasExplicitValue(unknownId));
        assertEquals(33.3, reloaded.getRaw(unknownId).orElseThrow());
        assertTrue(reloaded.getAllUnrecognizedVariables().containsKey(unknownId));
    }

    @Test
    @DisplayName("Loading a non-existent player returns fresh clean state")
    void testMissingFileReturnsNewState() throws Exception {
        UUID playerId = UUID.randomUUID();
        assertFalse(storage.exists(playerId));

        PlayerVariableState state = storage.load(playerId, registry);
        assertNotNull(state);
        assertEquals(playerId, state.getPlayerId());
        assertFalse(state.isDirty());
        assertEquals(100.0, state.get(DefaultVariables.SAN));
    }

    @Test
    @DisplayName("Corrupted JSON files trigger automatic backup and throw CorruptedPlayerStateException")
    void testCorruptedFileCreatesBackupAndThrowsDiagnosticException() throws Exception {
        UUID playerId = UUID.randomUUID();
        Files.createDirectories(playersDir);
        Path filePath = storage.resolvePlayerPath(playerId);

        // Write corrupt JSON syntax
        Files.writeString(filePath, "{\n  \"dataVersion\": 1,\n  \"playerId\": INVALID_JSON_SYNTAX...\n", StandardCharsets.UTF_8);

        CorruptedPlayerStateException ex = assertThrows(
                CorruptedPlayerStateException.class,
                () -> storage.load(playerId, registry)
        );

        assertEquals(filePath, ex.getCorruptedFile());
        assertNotNull(ex.getBackupFile());
        assertTrue(Files.exists(ex.getBackupFile()), "Backup copy of corrupted file must exist");
        assertTrue(ex.getBackupFile().toString().contains(".corrupted-"));
    }

    @Test
    @DisplayName("Unsupported future dataVersion throws UnsupportedDataVersionException")
    void testUnsupportedFutureDataVersionThrows() throws Exception {
        UUID playerId = UUID.randomUUID();
        Files.createDirectories(playersDir);
        Path filePath = storage.resolvePlayerPath(playerId);

        String futureJson = "{\n  \"dataVersion\": 999,\n  \"playerId\": \"" + playerId + "\",\n  \"variables\": {}\n}";
        Files.writeString(filePath, futureJson, StandardCharsets.UTF_8);

        UnsupportedDataVersionException ex = assertThrows(
                UnsupportedDataVersionException.class,
                () -> storage.load(playerId, registry)
        );

        assertEquals(999, ex.getFoundVersion());
    }

    @Test
    @DisplayName("Migration pipeline is invoked for older data versions")
    void testMigrationHookInvokedWhenOlderDataVersion() throws Exception {
        UUID playerId = UUID.randomUUID();
        Files.createDirectories(playersDir);
        Path filePath = storage.resolvePlayerPath(playerId);

        // Mock older version 0 file
        String v0Json = "{\n  \"dataVersion\": 0,\n  \"playerId\": \"" + playerId + "\",\n  \"variables\": {\"reality:san\": 50.0}\n}";
        Files.writeString(filePath, v0Json, StandardCharsets.UTF_8);

        // Register a v0 -> v1 migrator
        boolean[] migratorInvoked = new boolean[]{false};
        migrationRegistry.register(new PlayerStateMigrator() {
            @Override
            public int getSourceVersion() {
                return 0;
            }

            @Override
            public int getTargetVersion() {
                return 1;
            }

            @Override
            public JsonObject migrate(JsonObject root) {
                migratorInvoked[0] = true;
                return root;
            }
        });

        PlayerVariableState reloaded = storage.load(playerId, registry);
        assertTrue(migratorInvoked[0], "Migrator must be executed for older version");
        assertEquals(50.0, reloaded.get(DefaultVariables.SAN));
    }

    @Test
    @DisplayName("Older data without a complete migration path is rejected without rewriting the source file")
    void testMissingMigrationPathIsRejectedWithoutChangingSave() throws Exception {
        UUID playerId = UUID.randomUUID();
        Files.createDirectories(playersDir);
        Path filePath = storage.resolvePlayerPath(playerId);
        String v0Json = "{\n  \"dataVersion\": 0,\n  \"playerId\": \"" + playerId
                + "\",\n  \"variables\": {\"reality:san\": 50.0}\n}";
        Files.writeString(filePath, v0Json, StandardCharsets.UTF_8);

        DataMigrationException ex = assertThrows(
                DataMigrationException.class,
                () -> storage.load(playerId, registry)
        );

        assertEquals(0, ex.getFoundVersion());
        assertEquals(v0Json, Files.readString(filePath, StandardCharsets.UTF_8));
        assertFalse(Files.exists(filePath.resolveSibling(filePath.getFileName() + ".corrupted")));
    }

    @Test
    @DisplayName("Structurally malformed variables create a backup instead of being silently dropped")
    void testMalformedVariablesCreateBackupAndThrowDiagnosticException() throws Exception {
        UUID playerId = UUID.randomUUID();
        Files.createDirectories(playersDir);
        Path filePath = storage.resolvePlayerPath(playerId);
        String malformedJson = "{\n  \"dataVersion\": 1,\n  \"playerId\": \"" + playerId
                + "\",\n  \"variables\": []\n}";
        Files.writeString(filePath, malformedJson, StandardCharsets.UTF_8);

        CorruptedPlayerStateException ex = assertThrows(
                CorruptedPlayerStateException.class,
                () -> storage.load(playerId, registry)
        );

        assertEquals(filePath, ex.getCorruptedFile());
        assertNotNull(ex.getBackupFile());
        assertTrue(Files.exists(ex.getBackupFile()));
    }
    @Test void temporarySourceSurvivesReloadAndExplicitRemoval() throws Exception {
        var player=PlayerVariableState.createNew(UUID.randomUUID());player.set(DefaultVariables.SAN,12);player.grantSource(DefaultVariables.SAN.id(),"minecraft:the_nether");storage.save(player);
        var restored=storage.load(player.getPlayerId(),registry);assertEquals("minecraft:the_nether",restored.grantSource(DefaultVariables.SAN.id()));assertFalse(restored.isDirty());restored.remove(DefaultVariables.SAN.id());assertNull(restored.grantSource(DefaultVariables.SAN.id()));storage.save(restored);assertTrue(storage.load(player.getPlayerId(),registry).grantSources().isEmpty());
    }
}
