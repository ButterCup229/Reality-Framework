package com.reality.common.rule.engine;

import com.reality.core.rule.action.RuleAction;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.PropertyOverrideStatus;
import com.reality.core.rule.model.PropertyOverrideTrace;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RuleResolution;
import com.reality.core.rule.model.RuleTraceEntry;
import com.reality.core.rule.model.RuleTraceStatus;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.observer.ObserverState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Pure Java evaluation engine responsible for evaluating rules against an observer context.
 */
public class RuleEngine {

    private static final Comparator<RuleDefinition> PROPERTY_PRECEDENCE =
            Comparator.comparingInt((RuleDefinition rule) -> rule.target().scope().precedence()).reversed()
                    .thenComparing(Comparator.comparingInt(RuleDefinition::priority).reversed())
                    .thenComparing(Comparator.comparingInt(RuleDefinition::order).reversed())
                    .thenComparing(RuleDefinition::id);

    public record RuleExecution(RuleDefinition rule, List<RuleAction> actions) {
        public RuleExecution {
            Objects.requireNonNull(rule, "rule must not be null");
            actions = List.copyOf(actions);
        }
    }

    /**
     * Evaluates active rules against the given observer context and state.
     * Rules are evaluated in descending order of priority.
     *
     * @param rules the candidate rules to evaluate
     * @param context the environmental and variable evaluation context
     * @param observerState the runtime state tracking observer cooldowns
     * @return the list of satisfied rules and their triggered actions
     */
    public List<RuleExecution> evaluate(
            Collection<RuleDefinition> rules,
            ConditionEvaluationContext context,
            ObserverState observerState
    ) {
        Objects.requireNonNull(rules, "rules must not be null");
        Objects.requireNonNull(context, "context must not be null");
        Objects.requireNonNull(observerState, "observerState must not be null");

        List<RuleDefinition> sorted = rules.stream()
                .filter(RuleDefinition::enabled)
                .sorted(Comparator.comparing(RuleDefinition::priority).reversed().thenComparing(RuleDefinition::id))
                .toList();

        List<RuleExecution> executions = new ArrayList<>();
        long currentTick = context.gameTime();

        for (RuleDefinition rule : sorted) {
            // Check interval throttling
            if (rule.checkIntervalTicks() > 1 && (currentTick % rule.checkIntervalTicks()) != 0) {
                continue;
            }

            // Check observer cooldown
            if (observerState.isOnCooldown(rule.id(), currentTick, rule.cooldownTicks())) {
                continue;
            }

            // Evaluate condition
            if (rule.condition().evaluate(context)) {
                observerState.recordTrigger(rule.id(), currentTick);
                executions.add(new RuleExecution(rule, rule.actions()));
            }
        }

        return executions;
    }

    /**
     * Resolves target properties without mutating observer state or calling platform code.
     * A more specific scope wins. Within a scope, higher priority then higher explicit
     * order wins; rule id is only a deterministic tie-breaker. A winner for one property
     * does not suppress another rule's different property.
     */
    public RuleResolution resolveProperties(
            Collection<RuleDefinition> rules,
            TargetDescriptor target,
            ConditionEvaluationContext context,
            Map<String, RulePropertyValue> inheritedProperties
    ) {
        Objects.requireNonNull(rules, "rules must not be null");
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(context, "context must not be null");
        Objects.requireNonNull(inheritedProperties, "inheritedProperties must not be null");

        Map<String, RulePropertyValue> resolved = new LinkedHashMap<>();
        inheritedProperties.forEach((key, value) -> {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("inherited property key must not be blank");
            }
            resolved.put(key, Objects.requireNonNull(value, "inherited property value must not be null"));
        });
        Map<String, com.reality.core.rule.id.RuleId> sources = new LinkedHashMap<>();
        List<RuleTraceEntry> trace = new ArrayList<>();

        for (RuleDefinition rule : rules.stream().sorted(PROPERTY_PRECEDENCE).toList()) {
            if (!rule.enabled()) {
                trace.add(new RuleTraceEntry(rule.id(), RuleTraceStatus.DISABLED, List.of()));
                continue;
            }
            if (!rule.target().matches(target)) {
                trace.add(new RuleTraceEntry(rule.id(), RuleTraceStatus.TARGET_MISMATCH, List.of()));
                continue;
            }
            if (!rule.condition().evaluate(context)) {
                trace.add(new RuleTraceEntry(rule.id(), RuleTraceStatus.CONDITION_NOT_MET, List.of()));
                continue;
            }

            List<PropertyOverrideTrace> decisions = new ArrayList<>();
            for (String propertyKey : rule.propertyOverrides().keySet().stream().sorted().toList()) {
                RulePropertyValue candidate = rule.propertyOverrides().get(propertyKey);
                var higherSource = sources.get(propertyKey);
                if (higherSource == null) {
                    resolved.put(propertyKey, candidate);
                    sources.put(propertyKey, rule.id());
                    decisions.add(new PropertyOverrideTrace(propertyKey, candidate,
                            PropertyOverrideStatus.APPLIED, rule.id()));
                } else {
                    decisions.add(new PropertyOverrideTrace(propertyKey, candidate,
                            PropertyOverrideStatus.RETAINED_HIGHER_PRECEDENCE, higherSource));
                }
            }
            trace.add(new RuleTraceEntry(rule.id(), RuleTraceStatus.MATCHED, decisions));
        }

        return new RuleResolution(resolved, sources, trace);
    }
}
