package com.reality.common.dependency;

import com.reality.common.reality.resolve.BlockVisualResolver;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.AndCondition;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.condition.OrCondition;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.TargetKey;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Dependency index tracking which variables and threshold values affect block visual rules.
 * Enables the client to only invalidate and trigger chunk section rebuilds when an observer's
 * variable actually crosses a meaningful threshold boundary, avoiding unneeded rebuilds.
 */
public class BlockVisualDependencyIndex {

    public record ThresholdEntry(ComparisonOperator operator, double threshold, TargetKey targetType) {}

    private final Map<VariableId, List<ThresholdEntry>> variableThresholds = new HashMap<>();
    private final Map<VariableId, Set<TargetKey>> affectedTargets = new HashMap<>();

    public BlockVisualDependencyIndex() {}

    public static BlockVisualDependencyIndex fromRules(Collection<RuleDefinition> rules) {
        BlockVisualDependencyIndex index = new BlockVisualDependencyIndex();
        index.rebuild(rules);
        return index;
    }

    public synchronized void rebuild(Collection<RuleDefinition> rules) {
        variableThresholds.clear();
        affectedTargets.clear();

        if (rules == null) return;

        for (RuleDefinition rule : rules) {
            if (!rule.enabled() || !rule.propertyOverrides().containsKey(BlockVisualResolver.VISUAL_BLOCK_PROPERTY)) {
                continue;
            }

            TargetKey targetKey = rule.target().key();
            extractConditionDependencies(rule.condition(), targetKey);
        }
    }

    private void extractConditionDependencies(Condition condition, TargetKey targetKey) {
        if (condition instanceof ComparisonCondition comp) {
            VariableId varId = comp.variable().variableId();
            double threshold = comp.threshold();
            ComparisonOperator op = comp.operator();

            variableThresholds.computeIfAbsent(varId, k -> new ArrayList<>())
                    .add(new ThresholdEntry(op, threshold, targetKey));
            affectedTargets.computeIfAbsent(varId, k -> new HashSet<>())
                    .add(targetKey);
        } else if (condition instanceof AndCondition and) {
            for (Condition child : and.conditions()) {
                extractConditionDependencies(child, targetKey);
            }
        } else if (condition instanceof OrCondition or) {
            for (Condition child : or.conditions()) {
                extractConditionDependencies(child, targetKey);
            }
        }
    }

    /**
     * Checks if a variable value transition crosses any registered threshold condition.
     *
     * @param varId the variable ID that changed
     * @param oldValue the previous value
     * @param newValue the updated value
     * @return true if the truth value of at least one condition changed across this transition
     */
    public synchronized boolean isThresholdCrossed(VariableId varId, double oldValue, double newValue) {
        List<ThresholdEntry> entries = variableThresholds.get(varId);
        if (entries == null || entries.isEmpty()) {
            return false;
        }

        for (ThresholdEntry entry : entries) {
            boolean oldSatisfied = testOperator(entry.operator(), oldValue, entry.threshold());
            boolean newSatisfied = testOperator(entry.operator(), newValue, entry.threshold());
            if (oldSatisfied != newSatisfied) {
                return true;
            }
        }

        return false;
    }

    /**
     * Returns the set of block target keys that are influenced by changes to the specified variable.
     */
    public synchronized Set<TargetKey> getAffectedTargetTypes(VariableId varId) {
        Set<TargetKey> targets = affectedTargets.get(varId);
        return targets != null ? Collections.unmodifiableSet(targets) : Collections.emptySet();
    }

    /**
     * Returns true if any active block visual rule depends on the given variable.
     */
    public synchronized boolean hasVariable(VariableId varId) {
        return variableThresholds.containsKey(varId);
    }

    private static boolean testOperator(ComparisonOperator op, double value, double threshold) {
        return switch (op) {
            case LESS_THAN -> value < threshold;
            case LESS_THAN_OR_EQUAL -> value <= threshold;
            case GREATER_THAN -> value > threshold;
            case GREATER_THAN_OR_EQUAL -> value >= threshold;
            case EQUAL -> Math.abs(value - threshold) < 1e-6;
            case NOT_EQUAL -> Math.abs(value - threshold) >= 1e-6;
        };
    }
}
