package com.reality.common.entity;

import com.reality.core.entity.EntityAttitude;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.*;
import java.util.*;

/** Shared property precedence for entity visuals, combat and per-player attitude. */
public final class EntityRuleResolver {
    public static final String MAX_HEALTH = "entity_max_health";
    public static final String DAMAGE_MULTIPLIER = "entity_damage_multiplier";
    public static final String ATTITUDE = "entity_attitude";
    public static final String INTERACTION = "entity_interaction_allowed";
    public static final Set<String> PROPERTIES = Set.of(
            "visual_entity", "visual_name", "visual_glowing",
            MAX_HEALTH, DAMAGE_MULTIPLIER, ATTITUDE, INTERACTION);

    public static Map<String, RulePropertyValue> resolve(TargetDescriptor target,
            Collection<RuleDefinition> rules, ConditionEvaluationContext context) {
        Map<String, RulePropertyValue> resolved = new LinkedHashMap<>();
        rules.stream().filter(RuleDefinition::enabled)
                .filter(r -> r.propertyOverrides().keySet().stream().anyMatch(PROPERTIES::contains))
                .filter(r -> matches(r, target)).sorted(RuleDefinition.PRECEDENCE)
                .filter(r -> r.condition().evaluate(context))
                .forEach(r -> r.propertyOverrides().forEach((key, value) -> {
                    if (PROPERTIES.contains(key)) resolved.putIfAbsent(key, value);
                }));
        return Map.copyOf(resolved);
    }

    public static boolean matches(RuleDefinition rule, TargetDescriptor target) {
        return switch (rule.target().scope()) {
            case GLOBAL -> true;
            case INSTANCE -> rule.target().key().equals(target.instanceKey());
            case TYPE -> rule.target().key().equals(target.typeKey());
            case GROUP_OR_TAG -> target.groupOrTagKeys().contains(rule.target().key());
        };
    }

    public static double maxHealth(Map<String, RulePropertyValue> result, double fallback) {
        return result.get(MAX_HEALTH) instanceof RulePropertyValue.Numeric n
                && Double.isFinite(n.value()) && n.value() > 0 ? n.value() : fallback;
    }

    public static double damageMultiplier(Map<String, RulePropertyValue> result) {
        return result.get(DAMAGE_MULTIPLIER) instanceof RulePropertyValue.Numeric n
                && Double.isFinite(n.value()) && n.value() >= 0 ? n.value() : 1.0;
    }

    public static EntityAttitude attitude(Map<String, RulePropertyValue> result) {
        if (result.get(ATTITUDE) instanceof RulePropertyValue.Text t) {
            try { return EntityAttitude.valueOf(t.value()); } catch (IllegalArgumentException ignored) {}
        }
        return EntityAttitude.DEFAULT;
    }

    public static boolean interactionAllowed(Map<String, RulePropertyValue> result) {
        return !(result.get(INTERACTION) instanceof RulePropertyValue.Flag f) || f.value();
    }
}
