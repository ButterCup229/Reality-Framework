package com.reality.common.storage;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Root exception for all player variable storage operations.
 */
public class PlayerStateStorageException extends IOException {

    public PlayerStateStorageException(String message) {
        super(message);
    }

    public PlayerStateStorageException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * Thrown when a player save file contains a dataVersion newer than the runtime supports.
     */
    public static class UnsupportedDataVersionException extends PlayerStateStorageException {
        private final int foundVersion;
        private final int currentVersion;

        public UnsupportedDataVersionException(int foundVersion, int currentVersion, Path file) {
            super("Save file '" + file + "' has dataVersion " + foundVersion
                    + ", which is newer than the supported dataVersion " + currentVersion
                    + ". Downgrading world versions is not supported.");
            this.foundVersion = foundVersion;
            this.currentVersion = currentVersion;
        }

        public int getFoundVersion() {
            return foundVersion;
        }

        public int getCurrentVersion() {
            return currentVersion;
        }
    }

    /**
     * Thrown when a historical save cannot be upgraded through a complete, safe migration chain.
     * The original file is deliberately left untouched so a later runtime can still recover it.
     */
    public static class DataMigrationException extends PlayerStateStorageException {
        private final int foundVersion;
        private final int currentVersion;

        public DataMigrationException(int foundVersion, int currentVersion, Path file, Throwable cause) {
            super("Save file '" + file + "' uses older dataVersion " + foundVersion
                    + ", but no complete safe migration path to dataVersion " + currentVersion
                    + " is available. The file was left unchanged.", cause);
            this.foundVersion = foundVersion;
            this.currentVersion = currentVersion;
        }

        public int getFoundVersion() {
            return foundVersion;
        }

        public int getCurrentVersion() {
            return currentVersion;
        }
    }

    /**
     * Thrown when a player save file contains malformed or unparseable JSON content.
     */
    public static class CorruptedPlayerStateException extends PlayerStateStorageException {
        private final Path corruptedFile;
        private final Path backupFile;

        public CorruptedPlayerStateException(Path corruptedFile, Path backupFile, Throwable cause) {
            super("Player state file '" + corruptedFile + "' is corrupted and cannot be read. "
                    + (backupFile != null ? "A backup copy was created at '" + backupFile + "'." : ""), cause);
            this.corruptedFile = corruptedFile;
            this.backupFile = backupFile;
        }

        public Path getCorruptedFile() {
            return corruptedFile;
        }

        public Path getBackupFile() {
            return backupFile;
        }
    }
}
