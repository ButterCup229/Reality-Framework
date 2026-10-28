package com.reality.core.rule.condition;

import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.Objects;

/**
 * Inverts the result of the wrapped condition.
 */
public record NotCondition(Condition inner) implements Condition {

    public NotCondition {
        Objects.requireNonNull(inner, "inner condition must not be null");
    }

    @Override
    public boolean evaluate(ConditionEvaluationContext context) {
        return !inner.evaluate(context);
    }
}
