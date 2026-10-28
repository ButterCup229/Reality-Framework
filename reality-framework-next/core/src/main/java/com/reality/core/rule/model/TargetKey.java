package com.reality.core.rule.model;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Stable, platform-neutral identifier for a rule target, target type, group, or tag.
 */
public record TargetKey(String namespace, String path) implements Comparable<TargetKey> {
    private static final Pattern NAMESPACE = Pattern.compile("^[a-z0-9_.-]+$");
    private static final Pattern PATH = Pattern.compile("^[a-z0-9_./-]+$");

    public TargetKey {
        Objects.requireNonNull(namespace, "namespace must not be null");
        Objects.requireNonNull(path, "path must not be null");
        if (!NAMESPACE.matcher(namespace).matches()) {
            throw new IllegalArgumentException("Invalid target namespace: " + namespace);
        }
        if (!PATH.matcher(path).matches()) {
            throw new IllegalArgumentException("Invalid target path: " + path);
        }
    }

    public static TargetKey of(String namespace, String path) {
        return new TargetKey(namespace.toLowerCase(Locale.ROOT), path.toLowerCase(Locale.ROOT));
    }

    public static TargetKey parse(String raw) {
        Objects.requireNonNull(raw, "raw must not be null");
        int colon = raw.indexOf(':');
        if (colon <= 0 || colon != raw.lastIndexOf(':') || colon == raw.length() - 1) {
            throw new IllegalArgumentException("Target key must use namespace:path syntax: " + raw);
        }
        return of(raw.substring(0, colon), raw.substring(colon + 1));
    }

    public String asString() {
        return namespace + ":" + path;
    }

    @Override
    public int compareTo(TargetKey other) {
        return asString().compareTo(other.asString());
    }

    @Override
    public String toString() {
        return asString();
    }
}
