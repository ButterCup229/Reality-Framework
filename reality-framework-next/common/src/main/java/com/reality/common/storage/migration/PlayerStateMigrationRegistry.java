package com.reality.common.storage.migration;

import com.google.gson.JsonObject;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Coordinator for player state version migrations.
 */
public class PlayerStateMigrationRegistry {

    private final Map<Integer, PlayerStateMigrator> migrators = new ConcurrentHashMap<>();

    /**
     * Registers a version migrator.
     */
    public void register(PlayerStateMigrator migrator) {
        Objects.requireNonNull(migrator, "migrator must not be null");
        migrators.put(migrator.getSourceVersion(), migrator);
    }

    /**
     * Sequentially applies registered migrations starting from {@code fromVersion} up to {@code targetVersion}.
     *
     * @param root          the source JSON object
     * @param fromVersion   the current version on disk
     * @param targetVersion the target runtime version
     * @return the migrated JSON object
     */
    public JsonObject migrate(JsonObject root, int fromVersion, int targetVersion) {
        JsonObject current = Objects.requireNonNull(root, "root must not be null");
        if (fromVersion < 0 || targetVersion < fromVersion) {
            throw new IllegalArgumentException("Invalid player-state migration range: "
                    + fromVersion + " -> " + targetVersion);
        }

        int version = fromVersion;
        while (version < targetVersion) {
            PlayerStateMigrator migrator = migrators.get(version);
            if (migrator == null) {
                throw new IllegalStateException("No player-state migrator is registered for dataVersion "
                        + version + " -> " + targetVersion);
            }

            int migratedVersion = migrator.getTargetVersion();
            if (migratedVersion <= version || migratedVersion > targetVersion) {
                throw new IllegalStateException("Player-state migrator from dataVersion " + version
                        + " returned invalid target dataVersion " + migratedVersion);
            }

            current = Objects.requireNonNull(migrator.migrate(current), "migrated root must not be null");
            version = migratedVersion;
        }
        current.addProperty("dataVersion", targetVersion);
        return current;
    }
}
