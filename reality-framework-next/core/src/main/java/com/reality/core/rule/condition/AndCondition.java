package com.reality.core.rule.condition;

import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.List;
import java.util.Objects;

/**
 * Evaluates to true if all child conditions evaluate to true.
 */
public record AndCondition(List<Condition> conditions) implements Condition {

    public AndCondition {
        Objects.requireNonNull(conditions, "conditions must not be null");
        conditions = List.copyOf(conditions);
    }

    public static AndCondition of(Condition... conditions) {
        return new AndCondition(List.of(conditions));
    }

    @Override
    public boolean evaluate(ConditionEvaluationContext context) {
        for (Condition condition : conditions) {
            if (!condition.evaluate(context)) {
                return false;
            }
        }
        return true;
    }
}
