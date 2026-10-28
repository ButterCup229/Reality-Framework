package com.reality.core.rule.model;

import com.reality.core.rule.id.RuleId;

import java.util.List;
import java.util.Objects;

/** Explainable record of one rule's contribution, or why it did not contribute. */
public record RuleTraceEntry(RuleId ruleId, RuleTraceStatus status, List<PropertyOverrideTrace> propertyDecisions) {
    public RuleTraceEntry {
        Objects.requireNonNull(ruleId, "ruleId must not be null");
        Objects.requireNonNull(status, "status must not be null");
        propertyDecisions = List.copyOf(propertyDecisions);
    }
}
