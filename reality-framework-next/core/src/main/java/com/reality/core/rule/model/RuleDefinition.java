package com.reality.core.rule.model;

import com.reality.core.rule.action.RuleAction;
import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.id.RuleId;

import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Complete immutable definition of a domain rule.
 */
public record RuleDefinition(
        RuleId id,
        String displayName,
        String description,
        TargetSelector target,
        int priority,
        int order,
        int checkIntervalTicks,
        int cooldownTicks,
        boolean enabled,
        Condition condition,
        Map<String, RulePropertyValue> propertyOverrides,
        List<RuleAction> actions
) {

    public static final Comparator<RuleDefinition> PRECEDENCE =
            Comparator.comparingInt((RuleDefinition rule) -> rule.target().scope().precedence()).reversed()
                    .thenComparing(Comparator.comparingInt(RuleDefinition::priority).reversed())
                    .thenComparing(Comparator.comparingInt(RuleDefinition::order).reversed())
                    .thenComparing(RuleDefinition::id);

    public RuleDefinition {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(displayName, "displayName must not be null");
        Objects.requireNonNull(description, "description must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(condition, "condition must not be null");
        Objects.requireNonNull(propertyOverrides, "propertyOverrides must not be null");
        Objects.requireNonNull(actions, "actions must not be null");

        if (checkIntervalTicks <= 0) {
            throw new IllegalArgumentException("checkIntervalTicks must be positive: " + checkIntervalTicks);
        }
        if (cooldownTicks < 0) {
            throw new IllegalArgumentException("cooldownTicks must be non-negative: " + cooldownTicks);
        }
        LinkedHashMap<String, RulePropertyValue> copiedProperties = new LinkedHashMap<>();
        propertyOverrides.forEach((key, value) -> {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("property override key must not be blank");
            }
            copiedProperties.put(key, Objects.requireNonNull(value, "property override value must not be null"));
        });
        propertyOverrides = Collections.unmodifiableMap(copiedProperties);
        actions = List.copyOf(actions);
    }

    /**
     * Compatibility constructor for observer/action rules created before target-property
     * resolution was introduced. Such a rule targets the global layer and has no
     * property overrides. Persistence and activation of these action rules belong to T06.
     */
    public RuleDefinition(
            RuleId id,
            String displayName,
            String description,
            int priority,
            int checkIntervalTicks,
            int cooldownTicks,
            boolean enabled,
            Condition condition,
            List<RuleAction> actions
    ) {
        this(id, displayName, description, TargetSelector.global(), priority, 0,
                checkIntervalTicks, cooldownTicks, enabled, condition, Map.of(), actions);
    }

    public RuleDefinition withEnabled(boolean nextEnabled) {
        return new RuleDefinition(id, displayName, description, target, priority, order,
                checkIntervalTicks, cooldownTicks, nextEnabled, condition, propertyOverrides, actions);
    }
}
