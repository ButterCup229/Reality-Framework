package com.reality.core.rule.condition;

import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.List;
import java.util.Objects;

/**
 * Evaluates to true if at least one child condition evaluates to true.
 */
public record OrCondition(List<Condition> conditions) implements Condition {

    public OrCondition {
        Objects.requireNonNull(conditions, "conditions must not be null");
        conditions = List.copyOf(conditions);
    }

    public static OrCondition of(Condition... conditions) {
        return new OrCondition(List.of(conditions));
    }

    @Override
    public boolean evaluate(ConditionEvaluationContext context) {
        if (conditions.isEmpty()) {
            return false;
        }
        for (Condition condition : conditions) {
            if (condition.evaluate(context)) {
                return true;
            }
        }
        return false;
    }
}
