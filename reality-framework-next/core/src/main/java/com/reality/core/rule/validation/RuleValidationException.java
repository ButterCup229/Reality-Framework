package com.reality.core.rule.validation;

import java.util.List;
import java.util.Objects;

/**
 * Thrown when rule or rule-set validation fails.
 */
public class RuleValidationException extends RuntimeException {

    private final List<String> errors;

    public RuleValidationException(String message) {
        super(message);
        this.errors = List.of(message);
    }

    public RuleValidationException(List<String> errors) {
        super("Rule validation failed: " + String.join("; ", Objects.requireNonNull(errors, "errors must not be null")));
        this.errors = List.copyOf(errors);
    }

    public List<String> getErrors() {
        return errors;
    }
}
