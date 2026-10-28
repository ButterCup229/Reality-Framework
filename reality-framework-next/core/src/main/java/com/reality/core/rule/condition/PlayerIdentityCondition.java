package com.reality.core.rule.condition;

import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.Objects;
import java.util.UUID;

/**
 * Condition that evaluates whether the observer matches (or does not match) a specific player UUID.
 */
public record PlayerIdentityCondition(UUID targetPlayerUuid, boolean negated) implements Condition {

    public PlayerIdentityCondition {
        Objects.requireNonNull(targetPlayerUuid, "targetPlayerUuid must not be null");
    }

    public static PlayerIdentityCondition isPlayer(UUID targetPlayerUuid) {
        return new PlayerIdentityCondition(targetPlayerUuid, false);
    }

    public static PlayerIdentityCondition isNotPlayer(UUID targetPlayerUuid) {
        return new PlayerIdentityCondition(targetPlayerUuid, true);
    }

    @Override
    public boolean evaluate(ConditionEvaluationContext context) {
        boolean match = context.observerId().equals(targetPlayerUuid);
        return negated ? !match : match;
    }
}
