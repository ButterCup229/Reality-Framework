package com.reality.common.editor.variable;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.id.VariableId;
import com.reality.core.variable.DefaultVariables;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonVariableDefinitionStorageTest {
    @Test void playerVisibilitySurvivesSaveReloadAndExplicitReenable() throws Exception {
        var storage = storage();
        var hidden = DefaultVariables.SAN.withPlayerVisible(false);
        storage.save(List.of(hidden, DefaultVariables.FEAR));
        assertEquals(hidden, storage.load().stream().filter(d -> d.id().equals(hidden.id())).findFirst().orElseThrow());
        storage.save(List.of(hidden.withPlayerVisible(true)));
        assertTrue(storage.load().getFirst().playerVisible());
    }

    @Test void previousCatalogDefaultsVisibleButNewCatalogRequiresBoolean() throws Exception {
        var storage = storage();
        storage.save(List.of(DefaultVariables.SAN));
        var json = com.google.gson.JsonParser.parseString(Files.readString(storage.getCatalogPath())).getAsJsonObject();
        json.addProperty("formatVersion", 2);
        var entry = json.getAsJsonArray("definitions").get(0).getAsJsonObject();
        entry.remove("playerVisible");
        Files.writeString(storage.getCatalogPath(), json.toString());
        assertTrue(storage.load().getFirst().playerVisible());
        json.addProperty("formatVersion", JsonVariableDefinitionStorage.FORMAT_VERSION);
        for (var invalid : List.of(com.google.gson.JsonNull.INSTANCE, new com.google.gson.JsonPrimitive("false"), new com.google.gson.JsonPrimitive(0))) {
            entry.add("playerVisible", invalid);
            Files.writeString(storage.getCatalogPath(), json.toString());
            assertThrows(VariableDefinitionStorageException.CorruptedCatalogException.class, storage::load);
        }
    }

    @TempDir
    Path temporaryDataDirectory;

    @Test
    void savesAndReloadsAWorldScopedDefinitionCatalogInStableOrder() throws Exception {
        JsonVariableDefinitionStorage storage = storage();
        VariableDefinition mana = definition("custom", "mana", "Mana", 200.0);

        storage.save(List.of(mana, DefaultVariables.SAN));
        List<VariableDefinition> loaded = storage.load();

        assertTrue(Files.isRegularFile(temporaryDataDirectory.resolve(JsonVariableDefinitionStorage.FILE_NAME)));
        assertEquals(List.of(mana.id(), DefaultVariables.SAN.id()), loaded.stream().map(VariableDefinition::id).toList());
        assertEquals(mana, loaded.get(0));
    }

    @Test
    void updatingAnIdReplacesTheCatalogEntryRatherThanCreatingDuplicates() throws Exception {
        JsonVariableDefinitionStorage storage = storage();
        VariableDefinition initial = definition("custom", "mana", "Mana", 200.0);
        VariableDefinition updated = definition("custom", "mana", "Deep Mana", 300.0);

        storage.save(List.of(DefaultVariables.SAN, initial));
        storage.save(List.of(DefaultVariables.SAN, updated));

        List<VariableDefinition> loaded = storage.load();
        assertEquals(2, loaded.size());
        assertEquals("Deep Mana", loaded.stream()
                .filter(definition -> definition.id().equals(updated.id()))
                .findFirst().orElseThrow().displayName());
    }

    @Test
    void malformedCatalogIsRejectedAndRetainedAsACorruptionBackup() throws Exception {
        JsonVariableDefinitionStorage storage = storage();
        Files.writeString(storage.getCatalogPath(), "{ broken json");

        VariableDefinitionStorageException.CorruptedCatalogException exception = assertThrows(
                VariableDefinitionStorageException.CorruptedCatalogException.class, storage::load);

        assertEquals(storage.getCatalogPath(), exception.getCatalogPath());
        assertTrue(exception.getBackupPath() != null && Files.isRegularFile(exception.getBackupPath()));
    }

    @Test
    void refusesOverLimitCatalogsBeforeAnyDiskWrite() throws Exception {
        JsonVariableDefinitionStorage storage = storage();
        VariableDefinition mana = definition("custom", "mana", "Mana", 200.0);

        assertThrows(VariableDefinitionStorageException.class, () -> storage.save(
                java.util.Collections.nCopies(JsonVariableDefinitionStorage.MAX_DEFINITIONS + 1, mana)));
        assertFalse(Files.exists(storage.getCatalogPath()));
    }

    private JsonVariableDefinitionStorage storage() {
        return new JsonVariableDefinitionStorage(temporaryDataDirectory, new DefaultRealityPathService());
    }

    private static VariableDefinition definition(String namespace, String path, String name, double max) {
        return new VariableDefinition(VariableId.of(namespace, path), name, VariableType.FLOAT,
                0.0, max, 100.0, "A creator-defined test variable");
    }

    @Test void legacyCatalogIsBackedUpBeforeCurrentFormatWrite() throws Exception {
        var storage=storage();String legacy="{\"formatVersion\":1,\"definitions\":[{\"id\":\"test:x\",\"displayName\":\"X\",\"type\":\"FLOAT\",\"min\":0,\"max\":100,\"defaultValue\":5,\"description\":\"\"}]}";
        Files.writeString(storage.getCatalogPath(),legacy);var loaded=storage.load();
        assertEquals(com.reality.core.variable.VariableDomain.LEGACY,loaded.getFirst().domain());
        storage.save(loaded);assertEquals(legacy,Files.readString(temporaryDataDirectory.resolve(JsonVariableDefinitionStorage.FILE_NAME+".v1-backup")));
        assertEquals(loaded,storage.load());
    }
}
