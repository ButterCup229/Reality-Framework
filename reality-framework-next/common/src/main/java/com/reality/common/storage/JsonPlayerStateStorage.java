package com.reality.common.storage;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.common.playerstate.PlayerVariableState;
import com.reality.common.storage.PlayerStateStorageException.CorruptedPlayerStateException;
import com.reality.common.storage.PlayerStateStorageException.DataMigrationException;
import com.reality.common.storage.PlayerStateStorageException.UnsupportedDataVersionException;
import com.reality.common.storage.migration.PlayerStateMigrationRegistry;
import com.reality.common.variable.VariableRegistry;
import com.reality.core.id.VariableId;
import com.reality.core.metadata.RealityVersions;
import com.reality.core.path.RealityPathService;
import com.reality.core.variable.VariableDefinition;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Standard JSON-based implementation of {@link PlayerStateStorage}.
 * <p>
 * File structure:
 * <pre>
 * {
 *   "dataVersion": 1,
 *   "playerId": "c0ffee00-0000-0000-0000-000000000001",
 *   "variables": {
 *     "reality:fear": 0.0,
 *     "reality:san": 85.0
 *   }
 * }
 * </pre>
 */
public class JsonPlayerStateStorage implements PlayerStateStorage {

    private final Path playersDir;
    private final RealityPathService pathService;
    private final PlayerStateMigrationRegistry migrationRegistry;
    private final Gson gson;

    public JsonPlayerStateStorage(Path playersDir) {
        this(playersDir, new DefaultRealityPathService(), new PlayerStateMigrationRegistry());
    }

    public JsonPlayerStateStorage(
            Path playersDir,
            RealityPathService pathService,
            PlayerStateMigrationRegistry migrationRegistry
    ) {
        this.playersDir = Objects.requireNonNull(playersDir, "playersDir must not be null").normalize().toAbsolutePath();
        this.pathService = Objects.requireNonNull(pathService, "pathService must not be null");
        this.migrationRegistry = Objects.requireNonNull(migrationRegistry, "migrationRegistry must not be null");
        this.gson = new GsonBuilder().setPrettyPrinting().create();
    }

    @Override
    public Path resolvePlayerPath(UUID playerId) {
        Objects.requireNonNull(playerId, "playerId must not be null");
        Path file = playersDir.resolve(playerId.toString() + ".json").normalize();
        pathService.validatePathSafety(file, playersDir, null);
        return file;
    }

    @Override
    public boolean exists(UUID playerId) {
        return Files.isRegularFile(resolvePlayerPath(playerId));
    }

    @Override
    public PlayerVariableState load(UUID playerId, VariableRegistry registry) throws PlayerStateStorageException {
        Objects.requireNonNull(playerId, "playerId must not be null");
        Objects.requireNonNull(registry, "registry must not be null");

        Path filePath = resolvePlayerPath(playerId);
        if (!Files.exists(filePath)) {
            return PlayerVariableState.createNew(playerId);
        }

        JsonObject root;
        try (BufferedReader reader = Files.newBufferedReader(filePath, StandardCharsets.UTF_8)) {
            JsonElement parsed = JsonParser.parseReader(reader);
            if (!parsed.isJsonObject()) {
                throw new IOException("Root element is not a JSON object");
            }
            root = parsed.getAsJsonObject();
        } catch (Exception e) {
            Path backupPath = backupCorruptedFile(filePath);
            throw new CorruptedPlayerStateException(filePath, backupPath, e);
        }

        int fileDataVersion;
        try {
            fileDataVersion = readDataVersion(root);
        } catch (RuntimeException e) {
            throw corruptedState(filePath, e);
        }

        if (fileDataVersion > RealityVersions.DATA_VERSION) {
            throw new UnsupportedDataVersionException(fileDataVersion, RealityVersions.DATA_VERSION, filePath);
        } else if (fileDataVersion < RealityVersions.DATA_VERSION) {
            try {
                root = migrationRegistry.migrate(root, fileDataVersion, RealityVersions.DATA_VERSION);
            } catch (RuntimeException e) {
                throw new DataMigrationException(fileDataVersion, RealityVersions.DATA_VERSION, filePath, e);
            }
        }

        Map<VariableId, Double> knownVariables = new HashMap<>();
        Map<VariableId, Double> unrecognizedVariables = new HashMap<>();
        try {
            String filePlayerId = readPlayerId(root);
            if (!UUID.fromString(filePlayerId).equals(playerId)) {
                throw new PlayerStateStorageException("Player ID mismatch in '" + filePath + "': expected "
                        + playerId + " but found " + filePlayerId);
            }

            JsonObject varsObj = readVariablesObject(root);
            for (Map.Entry<String, JsonElement> entry : varsObj.entrySet()) {
                VariableId varId = VariableId.parse(entry.getKey());
                double val = readFiniteVariableValue(varId, entry.getValue());

                Optional<VariableDefinition> defOpt = registry.find(varId);
                if (defOpt.isPresent()) {
                    VariableDefinition def = defOpt.get();
                    double clamped = def.clamp(val);
                    knownVariables.put(varId, clamped);
                } else {
                    // Preserve unrecognized variable safely.
                    unrecognizedVariables.put(varId, val);
                }
            }
        } catch (PlayerStateStorageException e) {
            throw e;
        } catch (RuntimeException e) {
            throw corruptedState(filePath, e);
        }

        var state=PlayerVariableState.fromSnapshot(playerId, knownVariables, unrecognizedVariables);
        try{if(root.has("grantSources"))for(var entry:root.getAsJsonObject("grantSources").entrySet())state.grantSource(VariableId.parse(entry.getKey()),entry.getValue().getAsString());}
        catch(RuntimeException e){throw corruptedState(filePath,e);}
        // Restoring saved state is not a newly applied gameplay effect.
        try(var ignored=com.reality.core.holder.VariableChangeJournal.batch()){state.modifiers(TemporaryModifierJson.read(root));}catch(RuntimeException e){throw corruptedState(filePath,e);}
        state.markClean();return state;
    }

    @Override
    public void save(PlayerVariableState state) throws PlayerStateStorageException {
        Objects.requireNonNull(state, "state must not be null");

        Path targetPath = resolvePlayerPath(state.getPlayerId());
        Path tmpPath = playersDir.resolve(state.getPlayerId().toString() + ".json.tmp");
        pathService.validatePathSafety(tmpPath, playersDir, null);

        try {
            Files.createDirectories(playersDir);

            JsonObject root = new JsonObject();
            root.addProperty("dataVersion", RealityVersions.DATA_VERSION);
            root.addProperty("playerId", state.getPlayerId().toString());

            JsonObject varsObj = new JsonObject();
            // Use TreeMap to ensure deterministic key order in JSON output
            Map<String, Double> sorted = new TreeMap<>();
            for (Map.Entry<VariableId, Double> entry : state.getAllVariables().entrySet()) {
                sorted.put(entry.getKey().toString(), entry.getValue());
            }
            for (Map.Entry<String, Double> entry : sorted.entrySet()) {
                varsObj.addProperty(entry.getKey(), entry.getValue());
            }
            root.add("variables", varsObj);
            TemporaryModifierJson.write(root,state.modifiers());
            var sources=new JsonObject();state.grantSources().forEach((id,source)->sources.addProperty(id.toString(),source));root.add("grantSources",sources);

            // Write to temporary file first
            try (BufferedWriter writer = Files.newBufferedWriter(tmpPath, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING, StandardOpenOption.WRITE)) {
                gson.toJson(root, writer);
            }

            // Atomic move/replace
            try {
                Files.move(tmpPath, targetPath, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(tmpPath, targetPath, StandardCopyOption.REPLACE_EXISTING);
            }

            state.markClean();
        } catch (IOException e) {
            throw new PlayerStateStorageException("Failed to save player state for " + state.getPlayerId(), e);
        } finally {
            try {
                Files.deleteIfExists(tmpPath);
            } catch (IOException ignored) {
            }
        }
    }

    private Path backupCorruptedFile(Path filePath) {
        try {
            Path backupPath = filePath.resolveSibling(filePath.getFileName().toString() + ".corrupted-" + System.currentTimeMillis());
            Files.copy(filePath, backupPath, StandardCopyOption.REPLACE_EXISTING);
            return backupPath;
        } catch (IOException ignored) {
            return null;
        }
    }

    private CorruptedPlayerStateException corruptedState(Path filePath, Throwable cause) {
        Path backupPath = backupCorruptedFile(filePath);
        return new CorruptedPlayerStateException(filePath, backupPath, cause);
    }

    private static int readDataVersion(JsonObject root) {
        if (!root.has("dataVersion") || !root.get("dataVersion").isJsonPrimitive()
                || !root.getAsJsonPrimitive("dataVersion").isNumber()) {
            throw new IllegalArgumentException("dataVersion must be a JSON number");
        }

        double value = root.get("dataVersion").getAsDouble();
        if (!Double.isFinite(value) || value < 0 || value > Integer.MAX_VALUE || value != Math.rint(value)) {
            throw new IllegalArgumentException("dataVersion must be a non-negative integer");
        }
        return (int) value;
    }

    private static String readPlayerId(JsonObject root) {
        if (!root.has("playerId") || !root.get("playerId").isJsonPrimitive()
                || !root.getAsJsonPrimitive("playerId").isString()) {
            throw new IllegalArgumentException("playerId must be a UUID string");
        }
        return root.get("playerId").getAsString();
    }

    private static JsonObject readVariablesObject(JsonObject root) {
        if (!root.has("variables") || !root.get("variables").isJsonObject()) {
            throw new IllegalArgumentException("variables must be a JSON object");
        }
        return root.getAsJsonObject("variables");
    }

    private static double readFiniteVariableValue(VariableId id, JsonElement value) {
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) {
            throw new IllegalArgumentException("Variable '" + id + "' must have a numeric value");
        }
        double parsed = value.getAsDouble();
        if (!Double.isFinite(parsed)) {
            throw new IllegalArgumentException("Variable '" + id + "' must have a finite numeric value");
        }
        return parsed;
    }

    public Path getPlayersDir() {
        return playersDir;
    }

    public PlayerStateMigrationRegistry getMigrationRegistry() {
        return migrationRegistry;
    }
}
