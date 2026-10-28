package com.reality.core.resource;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Pure domain identifier for a custom resource (e.g. textures, models, audio).
 * Format: "namespace:path"
 */
public record ResourceId(String namespace, String path) implements Comparable<ResourceId> {

    private static final Pattern NAMESPACE_PATTERN = Pattern.compile("^[a-z0-9_.-]+$");
    private static final Pattern PATH_PATTERN = Pattern.compile("^[a-z0-9_./-]+$");

    public ResourceId {
        Objects.requireNonNull(namespace, "namespace must not be null");
        Objects.requireNonNull(path, "path must not be null");

        String lowerNamespace = namespace.toLowerCase(Locale.ROOT);
        String lowerPath = path.toLowerCase(Locale.ROOT);

        if (!NAMESPACE_PATTERN.matcher(lowerNamespace).matches()) {
            throw new IllegalArgumentException("Invalid resource namespace: '" + namespace + "'");
        }
        if (!PATH_PATTERN.matcher(lowerPath).matches() || lowerPath.contains("..")) {
            throw new IllegalArgumentException("Invalid resource path: '" + path + "'");
        }
        namespace = lowerNamespace;
        path = lowerPath;
    }

    public static ResourceId of(String namespace, String path) {
        return new ResourceId(namespace, path);
    }

    public static ResourceId parse(String raw) {
        Objects.requireNonNull(raw, "raw identifier must not be null");
        int colon = raw.indexOf(':');
        if (colon < 0) {
            return new ResourceId("reality", raw);
        }
        return new ResourceId(raw.substring(0, colon), raw.substring(colon + 1));
    }

    public String asString() {
        return namespace + ":" + path;
    }

    @Override
    public String toString() {
        return asString();
    }

    @Override
    public int compareTo(ResourceId o) {
        int cmp = this.namespace.compareTo(o.namespace);
        return cmp != 0 ? cmp : this.path.compareTo(o.path);
    }
}
