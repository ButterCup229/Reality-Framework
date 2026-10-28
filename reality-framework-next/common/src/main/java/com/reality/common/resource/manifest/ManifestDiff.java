package com.reality.common.resource.manifest;

import com.reality.core.resource.ResourceDescriptor;
import com.reality.core.resource.ResourceId;
import com.reality.core.resource.ResourceManifest;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Function;

/**
 * Calculates differences between a target manifest and existing local client assets.
 */
public record ManifestDiff(
        List<ResourceDescriptor> missing,
        List<ResourceDescriptor> updated,
        List<ResourceDescriptor> unchanged
) {
    public ManifestDiff {
        missing = Collections.unmodifiableList(new ArrayList<>(missing));
        updated = Collections.unmodifiableList(new ArrayList<>(updated));
        unchanged = Collections.unmodifiableList(new ArrayList<>(unchanged));
    }

    public static ManifestDiff calculate(ResourceManifest manifest, Function<ResourceId, Optional<String>> localHashProvider) {
        Objects.requireNonNull(manifest, "manifest must not be null");
        Objects.requireNonNull(localHashProvider, "localHashProvider must not be null");

        List<ResourceDescriptor> missing = new ArrayList<>();
        List<ResourceDescriptor> updated = new ArrayList<>();
        List<ResourceDescriptor> unchanged = new ArrayList<>();

        for (ResourceDescriptor desc : manifest.descriptors().values()) {
            Optional<String> localHash = localHashProvider.apply(desc.id());
            if (localHash.isEmpty()) {
                missing.add(desc);
            } else if (localHash.get().equalsIgnoreCase(desc.hash())) {
                unchanged.add(desc);
            } else {
                updated.add(desc);
            }
        }

        return new ManifestDiff(missing, updated, unchanged);
    }

    public boolean isUpToDate() {
        return missing.isEmpty() && updated.isEmpty();
    }
}
