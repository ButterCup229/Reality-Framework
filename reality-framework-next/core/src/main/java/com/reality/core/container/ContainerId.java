package com.reality.core.container;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Immutable identifier representing a Container (e.g. "reality:vault_01").
 */
public record ContainerId(String namespace, String path) implements Comparable<ContainerId> {

    private static final Pattern VALID_IDENTIFIER = Pattern.compile("^[a-z0-9_.-]+$");
    public static final String DEFAULT_NAMESPACE = "reality";

    public ContainerId {
        Objects.requireNonNull(namespace, "namespace must not be null");
        Objects.requireNonNull(path, "path must not be null");

        if (!VALID_IDENTIFIER.matcher(namespace).matches()) {
            throw new IllegalArgumentException("Invalid namespace '" + namespace + "': must match [a-z0-9_.-]+");
        }
        if (!VALID_IDENTIFIER.matcher(path).matches()) {
            throw new IllegalArgumentException("Invalid path '" + path + "': must match [a-z0-9_.-]+");
        }
    }

    public static ContainerId parse(String rawId) {
        Objects.requireNonNull(rawId, "rawId must not be null");
        int colonIdx = rawId.indexOf(':');
        if (colonIdx < 0) {
            return new ContainerId(DEFAULT_NAMESPACE, rawId.toLowerCase(Locale.ROOT));
        }
        String ns = rawId.substring(0, colonIdx).toLowerCase(Locale.ROOT);
        String p = rawId.substring(colonIdx + 1).toLowerCase(Locale.ROOT);
        return new ContainerId(ns, p);
    }

    public static ContainerId of(String namespace, String path) {
        return new ContainerId(namespace.toLowerCase(Locale.ROOT), path.toLowerCase(Locale.ROOT));
    }

    public String asString() {
        return namespace + ":" + path;
    }

    @Override
    public String toString() {
        return asString();
    }

    @Override
    public int compareTo(ContainerId o) {
        int cmp = this.namespace.compareTo(o.namespace);
        return cmp != 0 ? cmp : this.path.compareTo(o.path);
    }
}
