package com.reality.core.rule.condition;

import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.VariableReference;

import java.util.Objects;
import java.util.Optional;

/**
 * Compares a variable's resolved value against a constant threshold.
 */
public record ComparisonCondition(
        VariableReference variable,
        ComparisonOperator operator,
        double threshold
) implements Condition {

    public ComparisonCondition {
        Objects.requireNonNull(variable, "variable must not be null");
        Objects.requireNonNull(operator, "operator must not be null");
        if (!Double.isFinite(threshold)) {
            throw new IllegalArgumentException("threshold must be a finite number: " + threshold);
        }
    }

    @Override
    public boolean evaluate(ConditionEvaluationContext context) {
        Optional<Double> optVal = context.getVariableValue(variable);
        if (optVal.isEmpty()) {
            return false;
        }
        return operator.test(optVal.get(), threshold);
    }
}
