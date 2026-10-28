package com.reality.common.script.javascript;

import java.util.Objects;
import java.util.Set;

/** All grants are explicit. Read authorization does not imply write, and vice versa. */
public record JavaScriptAccess(Set<String> read, Set<String> write,
                               Set<String> nativeStatuses, Set<String> buffs) {
    public static final JavaScriptAccess NONE = new JavaScriptAccess(Set.of(), Set.of(), Set.of(), Set.of());
    public JavaScriptAccess {
        read = bounded(read, 512, false); write = bounded(write, 512, false);
        nativeStatuses = bounded(nativeStatuses, 128, true); buffs = bounded(buffs, 128, true);
    }
    static Set<String> bounded(Set<String> values, int limit, boolean namespaced) {
        Objects.requireNonNull(values);
        if (values.size() > limit) throw new IllegalArgumentException("AUTHORIZATION_LIMIT");
        var result = Set.copyOf(values);
        for (String value : result) {
            if (value.isBlank() || value.length() > 128 || (namespaced && !value.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")))
                throw new IllegalArgumentException("INVALID_AUTHORIZATION_ID");
        }
        return result;
    }
}
