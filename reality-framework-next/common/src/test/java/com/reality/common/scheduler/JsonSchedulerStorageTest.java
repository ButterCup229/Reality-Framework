package com.reality.common.scheduler;

import com.reality.common.path.DefaultRealityPathService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("JsonSchedulerStorage Unit Tests")
class JsonSchedulerStorageTest {

    @Test
    @DisplayName("Active play times are saved and loaded correctly")
    void testSaveAndLoadActiveTimes(@TempDir Path tempDir) throws IOException {
        JsonSchedulerStorage storage = new JsonSchedulerStorage(tempDir, new DefaultRealityPathService());

        Map<String, Long> initial = Map.of(
                "player-uuid-1", 12000L,
                "player-uuid-2", 48000L
        );

        storage.save(initial);
        assertTrue(Files.exists(storage.getTargetPath()));

        Map<String, Long> loaded = storage.load();
        assertEquals(2, loaded.size());
        assertEquals(12000L, loaded.get("player-uuid-1"));
        assertEquals(48000L, loaded.get("player-uuid-2"));
    }

    @Test
    @DisplayName("Loading non-existent file returns empty map")
    void testLoadNonExistent(@TempDir Path tempDir) throws IOException {
        JsonSchedulerStorage storage = new JsonSchedulerStorage(tempDir, new DefaultRealityPathService());
        Map<String, Long> loaded = storage.load();
        assertTrue(loaded.isEmpty());
    }

    @Test
    @DisplayName("Version 2 persists game and active-time trigger positions")
    void testSaveAndLoadFullSchedulerState(@TempDir Path tempDir) throws IOException {
        JsonSchedulerStorage storage = new JsonSchedulerStorage(tempDir, new DefaultRealityPathService());
        GlobalSchedulerService.SchedulerState state = new GlobalSchedulerService.SchedulerState(
                Map.of("player-uuid-1", 12000L),
                Map.of("world_decay", 7000L),
                Map.of("player-uuid-1", Map.of("active_decay", 11000L))
        );

        storage.saveState(state);
        GlobalSchedulerService.SchedulerState loaded = storage.loadState();

        assertEquals(12000L, loaded.activeTimes().get("player-uuid-1"));
        assertEquals(7000L, loaded.gameTimeLastTrigger().get("world_decay"));
        assertEquals(11000L, loaded.activeTimeLastTrigger().get("player-uuid-1").get("active_decay"));
    }

    @Test
    @DisplayName("Rejects unsupported future dataVersion")
    void testRejectHigherVersion(@TempDir Path tempDir) throws IOException {
        JsonSchedulerStorage storage = new JsonSchedulerStorage(tempDir, new DefaultRealityPathService());
        String badJson = """
                {
                  "dataVersion": 999,
                  "active_times": {}
                }
                """;
        Files.writeString(storage.getTargetPath(), badJson);

        assertThrows(IllegalArgumentException.class, storage::load);
    }
}
