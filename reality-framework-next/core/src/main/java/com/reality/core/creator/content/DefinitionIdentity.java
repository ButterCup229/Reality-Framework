package com.reality.core.creator.content;

import java.util.Objects;

/** O(1) identity key for immutable definitions; different overlays can share a template ID. */
public record DefinitionIdentity<T>(T value) {
    public DefinitionIdentity { Objects.requireNonNull(value); }
    @Override public boolean equals(Object other) {
        return other instanceof DefinitionIdentity<?> key && value == key.value;
    }
    @Override public int hashCode() { return System.identityHashCode(value); }
}
