package com.reality.core.rule.condition;

import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.VariableReference;

import java.util.Objects;

/**
 * Condition that evaluates to true if the observer does NOT possess the specified variable
 * (i.e. The variable is missing/undefined on the holder, which is strictly distinct from being zero).
 */
public record NotHasVariableCondition(VariableReference variable) implements Condition {

    public NotHasVariableCondition {
        Objects.requireNonNull(variable, "variable must not be null");
    }

    @Override
    public boolean evaluate(ConditionEvaluationContext context) {
        return context.getVariableValue(variable).isEmpty();
    }
}
