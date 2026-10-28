package com.reality.core.metadata;

import java.util.Objects;
/**
 * Immutable metadata representing the complete version specification of Reality Framework.
 */
public record VersionMetadata(
        String programVersion,
        int dataVersion,
        int protocolVersion,
        int resourceFormatVersion,
        String mcAdapterVersion
) {
    public VersionMetadata {
        Objects.requireNonNull(programVersion, "programVersion must not be null");
        Objects.requireNonNull(mcAdapterVersion, "mcAdapterVersion must not be null");
        if (programVersion.isBlank()) {
            throw new IllegalArgumentException("programVersion must not be blank");
        }
        if (mcAdapterVersion.isBlank()) {
            throw new IllegalArgumentException("mcAdapterVersion must not be blank");
        }
        if (dataVersion < 1) {
            throw new IllegalArgumentException("dataVersion must be positive");
        }
        if (protocolVersion < 1) {
            throw new IllegalArgumentException("protocolVersion must be positive");
        }
        if (resourceFormatVersion < 1) {
            throw new IllegalArgumentException("resourceFormatVersion must be positive");
        }
    }
}
