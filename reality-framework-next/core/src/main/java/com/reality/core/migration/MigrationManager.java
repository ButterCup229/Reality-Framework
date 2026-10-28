package com.reality.core.migration;

import com.reality.core.path.WorldPaths;

import java.io.IOException;
import java.util.List;

/**
 * Extensible manager contract for orchestrating data version checks and migrations.
 * Note: Actual step implementations are plugged in as schema evolves in future gates.
 */
public interface MigrationManager {
    /**
     * Checks whether existing data version is older than target version.
     */
    boolean isMigrationRequired(int existingVersion, int targetVersion);

    /**
     * Registers a migration step into the pipeline.
     */
    void registerStep(MigrationStep step);

    /**
     * Returns registered migration steps in version order.
     */
    List<MigrationStep> getRegisteredSteps();

    /**
     * Executes migration pipeline from existingVersion to targetVersion.
     */
    MigrationResult migrate(WorldPaths worldPaths, int existingVersion, int targetVersion) throws IOException;
}
