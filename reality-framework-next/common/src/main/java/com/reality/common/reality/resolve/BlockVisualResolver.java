package com.reality.common.reality.resolve;

import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetScope;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * Platform-independent resolver for block visual overrides.
 * Computes which blocks should visually appear as other blocks for a given observer.
 */
public class BlockVisualResolver {

    public static final String VISUAL_BLOCK_PROPERTY = "visual_block";

    private static final Comparator<RuleDefinition> PRECEDENCE_COMPARATOR =
            Comparator.comparingInt((RuleDefinition r) -> r.target().scope().precedence()).reversed()
                    .thenComparing(Comparator.comparingInt(RuleDefinition::priority).reversed())
                    .thenComparing(Comparator.comparingInt(RuleDefinition::order).reversed())
                    .thenComparing(RuleDefinition::id);

    /**
     * Resolves the visual block for a specific block target.
     *
     * @param targetKey the canonical target key of the real block (e.g. "minecraft:grass_block")
     * @param rules the candidate published rules
     * @param context the observer's evaluation context (variables, game time, etc.)
     * @return Optional containing the overridden visual target key if any rule applies
     */
    public Optional<TargetKey> resolveVisualBlock(
            TargetKey targetKey,
            Collection<RuleDefinition> rules,
            ConditionEvaluationContext context
    ) {
        Objects.requireNonNull(targetKey, "targetKey must not be null");
        Objects.requireNonNull(rules, "rules must not be null");
        Objects.requireNonNull(context, "context must not be null");

        List<RuleDefinition> candidateRules = rules.stream()
                .filter(RuleDefinition::enabled)
                .filter(r -> r.propertyOverrides().containsKey(VISUAL_BLOCK_PROPERTY))
                .filter(r -> matchesTarget(r, targetKey))
                .filter(r -> r.condition().evaluate(context))
                .sorted(PRECEDENCE_COMPARATOR)
                .toList();

        if (candidateRules.isEmpty()) {
            return Optional.empty();
        }

        RuleDefinition winner = candidateRules.get(0);
        return parseVisualTarget(winner.propertyOverrides().get(VISUAL_BLOCK_PROPERTY));
    }

    /**
     * Computes a complete mapping of all active block visual overrides for the given observer.
     * This snapshot can be cached by the client for O(1) rendering lookups.
     *
     * @param rules active published rules
     * @param context observer evaluation context
     * @return map from original TargetKey to overridden TargetKey
     */
    public Map<TargetKey, TargetKey> computeVisualMap(
            Collection<RuleDefinition> rules,
            ConditionEvaluationContext context
    ) {
        Objects.requireNonNull(rules, "rules must not be null");
        Objects.requireNonNull(context, "context must not be null");

        List<RuleDefinition> activeRules = rules.stream()
                .filter(RuleDefinition::enabled)
                .filter(r -> r.propertyOverrides().containsKey(VISUAL_BLOCK_PROPERTY))
                // A map keyed by source block type is intentionally the T10
                // renderer contract. Other scopes are rejected at publish time
                // until their position/tag-aware renderer exists.
                .filter(r -> r.target().scope() == TargetScope.TYPE)
                .filter(r -> r.condition().evaluate(context))
                .sorted(PRECEDENCE_COMPARATOR)
                .toList();

        if (activeRules.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<TargetKey, TargetKey> result = new HashMap<>();
        for (RuleDefinition rule : activeRules) {
            TargetKey sourceKey = rule.target().key();
            if (result.containsKey(sourceKey)) {
                continue; // Already assigned by higher precedence rule
            }

            parseVisualTarget(rule.propertyOverrides().get(VISUAL_BLOCK_PROPERTY))
                    .ifPresent(targetKey -> result.put(sourceKey, targetKey));
        }

        return Collections.unmodifiableMap(result);
    }

    /**
     * Computes active position/instance block visual overrides (TargetScope.INSTANCE).
     * Multiple stages (e.g. at 20, 50, 80) are sorted by rule priority so the most
     * critical/specific condition wins.
     *
     * @param rules active published rules
     * @param context observer evaluation context
     * @return map from BlockTargetIdentity to overridden TargetKey
     */
    public Map<com.reality.core.target.BlockTargetIdentity, TargetKey> computeInstanceVisualMap(
            Collection<RuleDefinition> rules,
            ConditionEvaluationContext context
    ) {
        Objects.requireNonNull(rules, "rules must not be null");
        Objects.requireNonNull(context, "context must not be null");

        List<RuleDefinition> activeInstanceRules = rules.stream()
                .filter(RuleDefinition::enabled)
                .filter(r -> r.propertyOverrides().containsKey(VISUAL_BLOCK_PROPERTY))
                .filter(r -> r.target().scope() == TargetScope.INSTANCE)
                .filter(r -> r.target().key() != null)
                .filter(r -> r.condition().evaluate(context))
                .sorted(PRECEDENCE_COMPARATOR)
                .toList();

        if (activeInstanceRules.isEmpty()) {
            return Collections.emptyMap();
        }

        Map<com.reality.core.target.BlockTargetIdentity, TargetKey> result = new HashMap<>();
        for (RuleDefinition rule : activeInstanceRules) {
            try {
                com.reality.core.target.BlockTargetIdentity identity =
                        com.reality.core.target.BlockTargetIdentity.fromInstanceKey(rule.target().key());
                if (result.containsKey(identity)) {
                    continue; // Higher precedence or higher priority rule already won
                }
                parseVisualTarget(rule.propertyOverrides().get(VISUAL_BLOCK_PROPERTY))
                        .ifPresent(targetKey -> result.put(identity, targetKey));
            } catch (IllegalArgumentException ignored) {
                // Ignore non-block instance keys
            }
        }
        return Collections.unmodifiableMap(result);
    }

    private static boolean matchesTarget(RuleDefinition rule, TargetKey targetKey) {
        TargetScope scope = rule.target().scope();
        if (scope == TargetScope.GLOBAL) {
            return true;
        }
        return rule.target().key().equals(targetKey);
    }

    private static Optional<TargetKey> parseVisualTarget(RulePropertyValue value) {
        if (!(value instanceof RulePropertyValue.Text textValue)
                || textValue.value() == null
                || textValue.value().isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(TargetKey.parse(textValue.value()));
        } catch (IllegalArgumentException ignored) {
            // Legacy or manually repaired world data may predate the server-side
            // validator. One malformed override must not stop all client visuals.
            return Optional.empty();
        }
    }
}
