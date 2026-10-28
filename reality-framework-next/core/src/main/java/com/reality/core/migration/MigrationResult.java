package com.reality.core.migration;

import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

/**
 * Result of executing a migration step or migration pipeline.
 */
public record MigrationResult(
        Status status,
        String message,
        Instant timestamp,
        Optional<Path> backupPath
) {
    public enum Status {
        SUCCESS,
        NO_OP,
        FAILED
    }

    public static MigrationResult noOp(String reason) {
        return new MigrationResult(Status.NO_OP, reason, Instant.now(), Optional.empty());
    }

    public static MigrationResult success(String message, Path backupPath) {
        return new MigrationResult(Status.SUCCESS, message, Instant.now(), Optional.ofNullable(backupPath));
    }

    public static MigrationResult failure(String error, Path backupPath) {
        return new MigrationResult(Status.FAILED, error, Instant.now(), Optional.ofNullable(backupPath));
    }
}
