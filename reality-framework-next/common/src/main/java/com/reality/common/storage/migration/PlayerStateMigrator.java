package com.reality.common.storage.migration;

import com.google.gson.JsonObject;

/**
 * Strategy interface for migrating player state JSON data across dataVersions.
 */
public interface PlayerStateMigrator {

    /**
     * The input dataVersion this migrator accepts.
     */
    int getSourceVersion();

    /**
     * The output dataVersion produced after migration.
     */
    int getTargetVersion();

    /**
     * Migrates the provided JSON payload.
     *
     * @param root the raw JSON object from the source version
     * @return the transformed JSON object conforming to the target version
     */
    JsonObject migrate(JsonObject root);
}
