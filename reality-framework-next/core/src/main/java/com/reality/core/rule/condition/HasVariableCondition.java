package com.reality.core.rule.condition;

import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.VariableReference;

import java.util.Objects;

/**
 * Condition that evaluates to true if the observer possesses the specified variable
 * (i.e. It is explicitly present on the holder, not undefined/missing).
 */
public record HasVariableCondition(VariableReference variable) implements Condition {

    public HasVariableCondition {
        Objects.requireNonNull(variable, "variable must not be null");
    }

    @Override
    public boolean evaluate(ConditionEvaluationContext context) {
        return context.getVariableValue(variable).isPresent();
    }
}
