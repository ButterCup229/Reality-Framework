package com.reality.common.resource.cache;

import com.reality.core.resource.ResourceId;

import java.nio.file.Path;

/**
 * Cache entry metadata.
 */
public record CacheEntry(
        ResourceId id,
        String hash,
        long size,
        Path filePath,
        long lastAccessedTime
) {
}
