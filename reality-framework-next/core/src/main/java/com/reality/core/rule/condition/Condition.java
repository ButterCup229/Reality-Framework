package com.reality.core.rule.condition;

import com.reality.core.rule.context.ConditionEvaluationContext;

/**
 * Functional predicate evaluating against a {@link ConditionEvaluationContext}.
 */
@FunctionalInterface
public interface Condition {

    /** Evaluates the condition against the provided evaluation context. */
    boolean evaluate(ConditionEvaluationContext context);

    default Condition and(Condition other) {
        return new AndCondition(java.util.List.of(this, other));
    }

    default Condition or(Condition other) {
        return new OrCondition(java.util.List.of(this, other));
    }

    default Condition negate() {
        return new NotCondition(this);
    }
}
