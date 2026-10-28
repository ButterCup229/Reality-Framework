package com.reality.core.rule.condition;

import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.Objects;

/**
 * Condition checking environmental attributes such as ambient light level or darkness.
 */
public record EnvironmentCondition(
        String environmentProperty,
        ComparisonOperator operator,
        double threshold
) implements Condition {

    public static final String PROP_LIGHT_LEVEL = "light_level";
    public static final String PROP_IN_DARKNESS = "in_darkness";

    public EnvironmentCondition {
        Objects.requireNonNull(environmentProperty, "environmentProperty must not be null");
        Objects.requireNonNull(operator, "operator must not be null");
    }

    public static EnvironmentCondition inDarkness() {
        return new EnvironmentCondition(PROP_IN_DARKNESS, ComparisonOperator.EQUAL, 1.0);
    }

    public static EnvironmentCondition lightLevelAtMost(int maxLight) {
        return new EnvironmentCondition(PROP_LIGHT_LEVEL, ComparisonOperator.LESS_THAN_OR_EQUAL, maxLight);
    }

    @Override
    public boolean evaluate(ConditionEvaluationContext context) {
        if (PROP_IN_DARKNESS.equalsIgnoreCase(environmentProperty)) {
            double actual = context.inDarkness() ? 1.0 : 0.0;
            return operator.test(actual, threshold);
        }
        if (PROP_LIGHT_LEVEL.equalsIgnoreCase(environmentProperty)) {
            return operator.test(context.lightLevel(), threshold);
        }
        return false;
    }
}
