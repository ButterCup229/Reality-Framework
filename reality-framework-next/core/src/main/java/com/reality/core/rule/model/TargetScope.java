package com.reality.core.rule.model;

/**
 * Specificity layers used when resolving a rule for an abstract target.
 */
public enum TargetScope {
    GLOBAL(0),
    TYPE(1),
    GROUP_OR_TAG(2),
    INSTANCE(3);

    private final int precedence;

    TargetScope(int precedence) {
        this.precedence = precedence;
    }

    public int precedence() {
        return precedence;
    }
}
