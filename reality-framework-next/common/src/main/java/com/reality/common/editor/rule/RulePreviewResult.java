package com.reality.common.editor.rule;

import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.RuleTraceEntry;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.target.TargetExplanation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Immutable preview result for a candidate target under a set of rules and evaluation context.
 * Provides original target properties, resolved properties, winning rule sources, detailed
 * rule trace decisions, and target match/mismatch explanations.
 */
public record RulePreviewResult(
        TargetDescriptor target,
        Map<String, RulePropertyValue> initialProperties,
        Map<String, RulePropertyValue> resolvedProperties,
        Map<String, RuleId> propertySources,
        List<RuleTraceEntry> traceEntries,
        Map<RuleId, TargetExplanation> targetExplanations
) {

    public RulePreviewResult {
        Objects.requireNonNull(initialProperties, "initialProperties must not be null");
        Objects.requireNonNull(resolvedProperties, "resolvedProperties must not be null");
        Objects.requireNonNull(propertySources, "propertySources must not be null");
        Objects.requireNonNull(traceEntries, "traceEntries must not be null");
        Objects.requireNonNull(targetExplanations, "targetExplanations must not be null");

        initialProperties = Collections.unmodifiableMap(new LinkedHashMap<>(initialProperties));
        resolvedProperties = Collections.unmodifiableMap(new LinkedHashMap<>(resolvedProperties));
        propertySources = Collections.unmodifiableMap(new LinkedHashMap<>(propertySources));
        traceEntries = List.copyOf(traceEntries);
        targetExplanations = Collections.unmodifiableMap(new LinkedHashMap<>(targetExplanations));
    }

    public static RulePreviewResult empty(TargetDescriptor target) {
        return new RulePreviewResult(target, Map.of(), Map.of(), Map.of(), List.of(), Map.of());
    }

    /**
     * Checks whether a property was modified by any rule.
     */
    public boolean isPropertyModified(String propertyKey) {
        return propertySources.containsKey(propertyKey);
    }
}
