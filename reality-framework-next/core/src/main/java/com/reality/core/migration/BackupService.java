package com.reality.core.migration;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Service responsible for taking pre-migration snapshots and backups.
 */
public interface BackupService {
    /**
     * Creates a timestamped backup of the data directory before migration.
     *
     * @param dataDir     Source data directory
     * @param backupsDir  Target directory where backups are stored
     * @param reason      Human-readable reason for backup (e.g. "migration_v1_to_v2")
     * @param fromVersion Current data version
     * @return Path to the created backup snapshot directory or archive
     */
    Path createBackup(Path dataDir, Path backupsDir, String reason, int fromVersion) throws IOException;
}
