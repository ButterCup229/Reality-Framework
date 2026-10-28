package com.reality.core.migration;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Represents a single atomic migration step between schema versions.
 */
public interface MigrationStep {
    /**
     * Source schema version this step migrates from.
     */
    int sourceVersion();

    /**
     * Target schema version this step migrates to.
     */
    int targetVersion();

    /**
     * Executes data migration on the given data directory.
     */
    MigrationResult execute(Path dataDir, Path backupDir) throws IOException;
}
