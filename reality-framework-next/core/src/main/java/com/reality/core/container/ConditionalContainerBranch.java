package com.reality.core.container;

import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.Objects;

/**
 * A condition-gated container branch that resolves to a distinct container ID, title, and layout
 * when the player's runtime variables meet the condition.
 */
public record ConditionalContainerBranch(
        Condition condition,
        ContainerId targetContainerId,
        String title,
        int slotCount
) {

    public ConditionalContainerBranch {
        Objects.requireNonNull(condition, "condition must not be null");
        Objects.requireNonNull(targetContainerId, "targetContainerId must not be null");
        Objects.requireNonNull(title, "title must not be null");
        if (slotCount <= 0 || slotCount > 54) {
            throw new IllegalArgumentException("slotCount must be between 1 and 54: " + slotCount);
        }
    }

    public static ConditionalContainerBranch of(Condition condition, ContainerId targetContainerId, String title, int slotCount) {
        return new ConditionalContainerBranch(condition, targetContainerId, title, slotCount);
    }

    public static ConditionalContainerBranch of(Condition condition, ContainerId targetContainerId, String title) {
        return new ConditionalContainerBranch(condition, targetContainerId, title, PersonalContainerDefinition.DEFAULT_SLOT_COUNT);
    }

    public boolean matches(ConditionEvaluationContext context) {
        if (context == null) return false;
        return condition.evaluate(context);
    }
}
