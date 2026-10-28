package com.reality.core.rule.action;

import com.reality.core.rule.model.VariableReference;

import java.util.Objects;

/**
 * Mutates a referenced variable via SET, ADD, or SUBTRACT.
 */
public record VariableMutationAction(
        VariableReference target,
        MutationType mutationType,
        double value
) implements RuleAction {

    public VariableMutationAction {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(mutationType, "mutationType must not be null");
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException("value must be a finite number: " + value);
        }
    }

    public static VariableMutationAction add(VariableReference target, double delta) {
        return new VariableMutationAction(target, MutationType.ADD, delta);
    }

    public static VariableMutationAction subtract(VariableReference target, double delta) {
        return new VariableMutationAction(target, MutationType.SUBTRACT, delta);
    }

    public static VariableMutationAction set(VariableReference target, double value) {
        return new VariableMutationAction(target, MutationType.SET, value);
    }
}
