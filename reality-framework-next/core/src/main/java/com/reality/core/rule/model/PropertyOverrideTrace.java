package com.reality.core.rule.model;

import com.reality.core.rule.id.RuleId;

import java.util.Objects;

/** One property decision made while resolving a matched rule. */
public record PropertyOverrideTrace(
        String propertyKey,
        RulePropertyValue proposedValue,
        PropertyOverrideStatus status,
        RuleId finalSource
) {
    public PropertyOverrideTrace {
        if (propertyKey == null || propertyKey.isBlank()) {
            throw new IllegalArgumentException("propertyKey must not be blank");
        }
        Objects.requireNonNull(proposedValue, "proposedValue must not be null");
        Objects.requireNonNull(status, "status must not be null");
        Objects.requireNonNull(finalSource, "finalSource must not be null");
    }
}
