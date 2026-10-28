package com.reality.core.realityobject;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable identifier representing a Reality Object (e.g. "reality:shadow_wall_01").
 */
public record RealityObjectId(String namespace, String path) implements Comparable<RealityObjectId> {

    private static final Pattern VALID_IDENTIFIER = Pattern.compile("^[a-z0-9_.-]+$");
    public static final String DEFAULT_NAMESPACE = "reality";

    public RealityObjectId {
        Objects.requireNonNull(namespace, "namespace must not be null");
        Objects.requireNonNull(path, "path must not be null");

        if (!VALID_IDENTIFIER.matcher(namespace).matches()) {
            throw new IllegalArgumentException("Invalid namespace '" + namespace + "': must match [a-z0-9_.-]+");
        }
        if (!VALID_IDENTIFIER.matcher(path).matches()) {
            throw new IllegalArgumentException("Invalid path '" + path + "': must match [a-z0-9_.-]+");
        }
    }

    public static RealityObjectId parse(String rawId) {
        Objects.requireNonNull(rawId, "rawId must not be null");
        int colonIdx = rawId.indexOf(':');
        if (colonIdx < 0) {
            return new RealityObjectId(DEFAULT_NAMESPACE, rawId.toLowerCase(Locale.ROOT));
        }
        String ns = rawId.substring(0, colonIdx).toLowerCase(Locale.ROOT);
        String p = rawId.substring(colonIdx + 1).toLowerCase(Locale.ROOT);
        return new RealityObjectId(ns, p);
    }

    public static RealityObjectId of(String namespace, String path) {
        return new RealityObjectId(namespace.toLowerCase(Locale.ROOT), path.toLowerCase(Locale.ROOT));
    }

    public String asString() {
        return namespace + ":" + path;
    }

    @Override
    public String toString() {
        return asString();
    }

    @Override
    public int compareTo(RealityObjectId o) {
        int cmp = this.namespace.compareTo(o.namespace);
        return cmp != 0 ? cmp : this.path.compareTo(o.path);
    }
}
