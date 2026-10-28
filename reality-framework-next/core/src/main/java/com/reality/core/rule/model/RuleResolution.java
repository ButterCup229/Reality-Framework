package com.reality.core.rule.model;

import com.reality.core.rule.id.RuleId;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/** Immutable target-property result and the trace used to produce it. */
public record RuleResolution(
        Map<String, RulePropertyValue> properties,
        Map<String, RuleId> propertySources,
        List<RuleTraceEntry> trace
) {
    public RuleResolution {
        Objects.requireNonNull(properties, "properties must not be null");
        Objects.requireNonNull(propertySources, "propertySources must not be null");
        Objects.requireNonNull(trace, "trace must not be null");
        properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        propertySources = Collections.unmodifiableMap(new LinkedHashMap<>(propertySources));
        trace = List.copyOf(trace);
    }

    public Optional<RuleId> sourceOf(String propertyKey) {
        return Optional.ofNullable(propertySources.get(propertyKey));
    }
}
