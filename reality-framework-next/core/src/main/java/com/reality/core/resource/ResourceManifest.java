package com.reality.core.resource;

import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Manifest containing metadata of all resources exposed by the world/server.
 */
public record ResourceManifest(
        long version,
        Map<ResourceId, ResourceDescriptor> descriptors,
        long totalSize
) {
    public ResourceManifest {
        Objects.requireNonNull(descriptors, "descriptors must not be null");
        descriptors = Collections.unmodifiableMap(new LinkedHashMap<>(descriptors));
        if (totalSize < 0) {
            throw new IllegalArgumentException("totalSize cannot be negative: " + totalSize);
        }
    }

    public static ResourceManifest of(long version, Collection<ResourceDescriptor> list) {
        Objects.requireNonNull(list, "resource list must not be null");
        Map<ResourceId, ResourceDescriptor> map = new LinkedHashMap<>();
        long total = 0;
        for (ResourceDescriptor desc : list) {
            map.put(desc.id(), desc);
            total += desc.size();
        }
        return new ResourceManifest(version, map, total);
    }

    public static ResourceManifest empty() {
        return new ResourceManifest(0, Collections.emptyMap(), 0);
    }

    public Optional<ResourceDescriptor> find(ResourceId id) {
        return Optional.ofNullable(descriptors.get(id));
    }

    public int size() {
        return descriptors.size();
    }
}
