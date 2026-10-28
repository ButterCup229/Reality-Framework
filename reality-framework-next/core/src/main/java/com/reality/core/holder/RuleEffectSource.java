package com.reality.core.holder;

import java.util.Objects;
import java.util.UUID;

/** Durable origin of a removable rule status, independent of its gameplay target. */
public record RuleEffectSource(UUID rule, long generation) {
    public RuleEffectSource {
        Objects.requireNonNull(rule);
        if (generation < 0) throw new IllegalArgumentException("Invalid rule effect generation");
    }
}
