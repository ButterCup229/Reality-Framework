package com.reality.common.rule.store;

import java.nio.file.Path;

/**
 * Thrown when reading or writing rule persistence files fails.
 */
public class RuleStoreException extends RuntimeException {

    private final Path filePath;

    public RuleStoreException(String message) {
        super(message);
        this.filePath = null;
    }

    public RuleStoreException(String message, Throwable cause) {
        super(message, cause);
        this.filePath = null;
    }

    public RuleStoreException(Path filePath, String message, Throwable cause) {
        super("Rule storage failure at '" + filePath + "': " + message, cause);
        this.filePath = filePath;
    }

    public Path getFilePath() {
        return filePath;
    }

    public static class CorruptedRuleFileException extends RuleStoreException {
        private final Path backupPath;

        public CorruptedRuleFileException(Path sourcePath, Path backupPath, Throwable cause) {
            super(sourcePath, "File corrupted and backed up to " + backupPath, cause);
            this.backupPath = backupPath;
        }

        public Path getBackupPath() {
            return backupPath;
        }
    }
}