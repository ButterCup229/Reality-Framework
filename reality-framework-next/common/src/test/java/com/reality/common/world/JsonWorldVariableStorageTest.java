package com.reality.common.world;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.holder.HolderType;
import com.reality.core.holder.SimpleVariableHolder;
import com.reality.core.id.VariableId;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("JsonWorldVariableStorage Unit Tests")
class JsonWorldVariableStorageTest {

    @Test
    @DisplayName("World variables are saved and loaded correctly")
    void testSaveAndLoadWorldVariables(@TempDir Path tempDir) throws IOException {
        JsonWorldVariableStorage storage = new JsonWorldVariableStorage(tempDir, new DefaultRealityPathService());

        SimpleVariableHolder holder = new SimpleVariableHolder(HolderType.WORLD, "world");
        VariableId corruption = VariableId.parse("reality:corruption");
        VariableId phase = VariableId.parse("world:phase");

        holder.set(corruption, 42.5);
        holder.set(phase, 2.0);

        storage.save(holder);
        assertTrue(Files.exists(storage.getTargetPath()));

        SimpleVariableHolder reloaded = new SimpleVariableHolder(HolderType.WORLD, "world");
        storage.load(reloaded);

        assertEquals(42.5, reloaded.get(corruption));
        assertEquals(2.0, reloaded.get(phase));
    }

    @Test
    @DisplayName("Loading non-existent storage does not fail")
    void testLoadNonExistent(@TempDir Path tempDir) throws IOException {
        JsonWorldVariableStorage storage = new JsonWorldVariableStorage(tempDir, new DefaultRealityPathService());
        SimpleVariableHolder holder = new SimpleVariableHolder(HolderType.WORLD, "world");

        assertDoesNotThrow(() -> storage.load(holder));
        assertTrue(holder.snapshot().isEmpty());
    }

    @Test
    @DisplayName("Rejects unsupported future dataVersion")
    void testRejectHigherVersion(@TempDir Path tempDir) throws IOException {
        JsonWorldVariableStorage storage = new JsonWorldVariableStorage(tempDir, new DefaultRealityPathService());
        String badJson = """
                {
                  "dataVersion": 999,
                  "holderId": "world",
                  "variables": {}
                }
                """;
        Files.writeString(storage.getTargetPath(), badJson);

        SimpleVariableHolder holder = new SimpleVariableHolder(HolderType.WORLD, "world");
        assertThrows(IllegalArgumentException.class, () -> storage.load(holder));
    }
    @Test void temporarySourcePersistsWithWorldValues(@TempDir Path dir)throws Exception{var storage=new JsonWorldVariableStorage(dir);var holder=SimpleVariableHolder.world();var id=VariableId.parse("temp:world");holder.set(id,5);holder.grantSource(id,"weather");storage.save(holder);var restored=SimpleVariableHolder.world();storage.load(restored);assertEquals(5,restored.get(id));assertEquals("weather",restored.grantSource(id));restored.removeExplicit(id);assertTrue(restored.grantSources().isEmpty());}
}
