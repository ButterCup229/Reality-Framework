package com.reality.core.validation;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Encapsulates the outcome of a validation check with user/UI-friendly error descriptions.
 */
public record ValidationResult(boolean isValid, List<String> errors) {

    private static final ValidationResult SUCCESS = new ValidationResult(true, Collections.emptyList());

    public ValidationResult {
        Objects.requireNonNull(errors, "errors must not be null");
        errors = List.copyOf(errors);
    }

    public static ValidationResult success() {
        return SUCCESS;
    }

    public static ValidationResult failure(String errorMessage) {
        Objects.requireNonNull(errorMessage, "errorMessage must not be null");
        return new ValidationResult(false, List.of(errorMessage));
    }

    public static ValidationResult failure(List<String> errorMessages) {
        Objects.requireNonNull(errorMessages, "errorMessages must not be null");
        if (errorMessages.isEmpty()) {
            throw new IllegalArgumentException("Failure ValidationResult must contain at least one error message");
        }
        return new ValidationResult(false, errorMessages);
    }

    public String summary() {
        if (isValid) {
            return "Valid";
        }
        return String.join("; ", errors);
    }
}
