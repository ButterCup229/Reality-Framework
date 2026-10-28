package com.reality.common.scheduler;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.core.path.RealityPathService;

import java.io.BufferedReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

/**
 * Authoritative file storage for GlobalSchedulerService state (e.g. cumulative player active times).
 * Stored at world/reality/data/active_play_times.json.
 */
public class JsonSchedulerStorage {

    public static final String FILE_NAME = "active_play_times.json";
    public static final int CURRENT_DATA_VERSION = 2;

    private final Path storageDir;
    private final Path targetPath;
    private final RealityPathService pathService;
    private final Gson gson = new GsonBuilder().setPrettyPrinting().create();

    public JsonSchedulerStorage(Path storageDir) {
        this(storageDir, new com.reality.common.path.DefaultRealityPathService());
    }

    public JsonSchedulerStorage(Path storageDir, RealityPathService pathService) {
        this.storageDir = Objects.requireNonNull(storageDir, "storageDir must not be null").toAbsolutePath().normalize();
        this.pathService = Objects.requireNonNull(pathService, "pathService must not be null");
        this.targetPath = this.storageDir.resolve(FILE_NAME).normalize();
        this.pathService.validatePathSafety(targetPath, this.storageDir, null);
    }

    public void save(Map<String, Long> activeTimes) throws IOException {
        Objects.requireNonNull(activeTimes, "activeTimes must not be null");
        saveState(new GlobalSchedulerService.SchedulerState(activeTimes, Map.of(), Map.of()));
    }

    /**
     * Persists the scheduler's counters and trigger positions.  Version 1 only
     * recorded active_times; it is migrated on load with empty trigger maps so
     * the next registration starts a fresh, safe interval rather than double
     * firing old work.
     */
    public void saveState(GlobalSchedulerService.SchedulerState state) throws IOException {
        Objects.requireNonNull(state, "state must not be null");

        JsonObject root = new JsonObject();
        root.addProperty("dataVersion", CURRENT_DATA_VERSION);
        root.addProperty("savedTimestamp", System.currentTimeMillis());

        JsonObject timesObj = new JsonObject();
        for (Map.Entry<String, Long> entry : state.activeTimes().entrySet()) {
            timesObj.addProperty(entry.getKey(), entry.getValue());
        }
        root.add("active_times", timesObj);

        JsonObject gameTriggers = new JsonObject();
        for (Map.Entry<String, Long> entry : state.gameTimeLastTrigger().entrySet()) {
            gameTriggers.addProperty(entry.getKey(), entry.getValue());
        }
        root.add("game_time_last_trigger", gameTriggers);

        JsonObject activeTriggers = new JsonObject();
        for (Map.Entry<String, Map<String, Long>> playerEntry : state.activeTimeLastTrigger().entrySet()) {
            JsonObject playerTriggers = new JsonObject();
            for (Map.Entry<String, Long> trigger : playerEntry.getValue().entrySet()) {
                playerTriggers.addProperty(trigger.getKey(), trigger.getValue());
            }
            activeTriggers.add(playerEntry.getKey(), playerTriggers);
        }
        root.add("active_time_last_trigger", activeTriggers);

        atomicWrite(targetPath, root);
    }

    public Map<String, Long> load() throws IOException {
        return loadState().activeTimes();
    }

    public GlobalSchedulerService.SchedulerState loadState() throws IOException {
        if (!Files.exists(targetPath)) {
            return new GlobalSchedulerService.SchedulerState(Map.of(), Map.of(), Map.of());
        }

        pathService.validatePathSafety(targetPath, storageDir, null);
        try (BufferedReader reader = Files.newBufferedReader(targetPath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                throw new IllegalArgumentException("Scheduler storage root must be a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            if (root.has("dataVersion")) {
                int ver = root.get("dataVersion").getAsInt();
                if (ver > CURRENT_DATA_VERSION) {
                    throw new IllegalArgumentException("Unsupported scheduler dataVersion: " + ver);
                }
            }

            Map<String, Long> activeTimes = readNonNegativeLongMap(root, "active_times");
            Map<String, Long> gameTriggers = readNonNegativeLongMap(root, "game_time_last_trigger");
            Map<String, Map<String, Long>> activeTriggers = new LinkedHashMap<>();
            if (root.has("active_time_last_trigger") && root.get("active_time_last_trigger").isJsonObject()) {
                JsonObject players = root.getAsJsonObject("active_time_last_trigger");
                for (String playerId : players.keySet()) {
                    if (players.get(playerId).isJsonObject()) {
                        activeTriggers.put(playerId, readNonNegativeLongMap(players.getAsJsonObject(playerId)));
                    }
                }
            }
            return new GlobalSchedulerService.SchedulerState(activeTimes, gameTriggers, activeTriggers);
        }
    }

    private static Map<String, Long> readNonNegativeLongMap(JsonObject root, String key) {
        if (!root.has(key) || !root.get(key).isJsonObject()) {
            return Collections.emptyMap();
        }
        return readNonNegativeLongMap(root.getAsJsonObject(key));
    }

    private static Map<String, Long> readNonNegativeLongMap(JsonObject values) {
        Map<String, Long> map = new LinkedHashMap<>();
        for (String key : values.keySet()) {
            try {
                long ticks = values.get(key).getAsLong();
                if (ticks >= 0L) {
                    map.put(key, ticks);
                }
            } catch (Exception ignored) {
                // One malformed entry must not prevent loading an otherwise
                // valid scheduler state file.
            }
        }
        return map;
    }

    private void atomicWrite(Path file, JsonObject content) throws IOException {
        com.reality.common.storage.SafeFileWriter.writeUtf8(storageDir, file, gson.toJson(content), pathService);
    }

    public Path getTargetPath() {
        return targetPath;
    }
}
