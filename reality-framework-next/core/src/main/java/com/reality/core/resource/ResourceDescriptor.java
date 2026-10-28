package com.reality.core.resource;

import java.util.Objects;

/**
 * Metadata description for a single transferable resource item.
 */
public record ResourceDescriptor(
        ResourceId id,
        String relativePath,
        String hash,
        long size,
        ResourceType type,
        long version
) {
    public ResourceDescriptor {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(relativePath, "relativePath must not be null");
        Objects.requireNonNull(hash, "hash must not be null");
        Objects.requireNonNull(type, "type must not be null");
        if (size < 0) {
            throw new IllegalArgumentException("Resource size cannot be negative: " + size);
        }
        if (version < 0) {
            throw new IllegalArgumentException("Resource version cannot be negative: " + version);
        }
    }
}
