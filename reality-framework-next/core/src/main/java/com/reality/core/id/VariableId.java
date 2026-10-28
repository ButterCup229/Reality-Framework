package com.reality.core.id;

import java.util.Locale;
import java.util.Objects;

/**
 * Immutable identifier representing a domain variable (e.g. "reality:san", "modid:fear").
 * Enforces canonical lowercase namespace:path syntax.
 */
public record VariableId(String namespace, String path) implements Comparable<VariableId> {

    public static final String DEFAULT_NAMESPACE = "reality";

    public VariableId {
        Objects.requireNonNull(namespace, "namespace must not be null");
        Objects.requireNonNull(path, "path must not be null");

        if (!isValidIdentifier(namespace)) {
            throw new IllegalArgumentException("Invalid namespace '" + namespace + "': must match [a-z0-9_.-]+");
        }
        if (!isValidIdentifier(path)) {
            throw new IllegalArgumentException("Invalid path '" + path + "': must match [a-z0-9_.-]+");
        }
    }

    /**
     * Parses a string in format "namespace:path" or "path" (defaults to "reality" namespace).
     */
    public static VariableId parse(String rawId) {
        Objects.requireNonNull(rawId, "rawId must not be null");
        int colonIdx = rawId.indexOf(':');
        if (colonIdx < 0) {
            return new VariableId(DEFAULT_NAMESPACE, toLowerAscii(rawId));
        }
        String ns = toLowerAscii(rawId.substring(0, colonIdx));
        String p = toLowerAscii(rawId.substring(colonIdx + 1));
        return new VariableId(ns, p);
    }

    public static VariableId of(String namespace, String path) {
        return new VariableId(toLowerAscii(namespace), toLowerAscii(path));
    }

    public String asString() {
        return namespace + ":" + path;
    }

    @Override
    public String toString() {
        return asString();
    }

    @Override
    public int compareTo(VariableId o) {
        int cmp = this.namespace.compareTo(o.namespace);
        return cmp != 0 ? cmp : this.path.compareTo(o.path);
    }

    private static boolean isValidIdentifier(String s) {
        int len = s.length();
        if (len == 0) {
            return false;
        }
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (!((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == '_' || c == '.' || c == '-')) {
                return false;
            }
        }
        return true;
    }

    private static String toLowerAscii(String s) {
        if (s == null) {
            return s.toLowerCase(Locale.ROOT);
        }
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char c = s.charAt(i);
            if (c >= 'A' && c <= 'Z') {
                char[] chars = s.toCharArray();
                for (int j = i; j < len; j++) {
                    char ch = chars[j];
                    if (ch >= 'A' && ch <= 'Z') {
                        chars[j] = (char) (ch + 32);
                    } else if (ch >= 128) {
                        return s.toLowerCase(Locale.ROOT);
                    }
                }
                return new String(chars);
            } else if (c >= 128) {
                return s.toLowerCase(Locale.ROOT);
            }
        }
        return s;
    }
}
