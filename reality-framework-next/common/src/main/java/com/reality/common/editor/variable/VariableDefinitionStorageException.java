package com.reality.common.editor.variable;

import java.io.IOException;
import java.nio.file.Path;

/**
 * Raised when the world-scoped variable-definition catalog cannot be read or
 * written safely.
 */
public class VariableDefinitionStorageException extends IOException {

    public VariableDefinitionStorageException(String message) {
        super(message);
    }

    public VariableDefinitionStorageException(String message, Throwable cause) {
        super(message, cause);
    }

    /**
     * The source catalog was malformed. A sibling safety copy is retained when
     * possible so a creator can recover its data instead of silently losing it.
     */
    public static final class CorruptedCatalogException extends VariableDefinitionStorageException {
        private final Path catalogPath;
        private final Path backupPath;

        public CorruptedCatalogException(Path catalogPath, Path backupPath, Throwable cause) {
            super("Variable definition catalog '" + catalogPath + "' is corrupted and cannot be read. "
                    + (backupPath == null ? "" : "A backup copy was created at '" + backupPath + ".'"), cause);
            this.catalogPath = catalogPath;
            this.backupPath = backupPath;
        }

        public Path getCatalogPath() {
            return catalogPath;
        }

        public Path getBackupPath() {
            return backupPath;
        }
    }
}
