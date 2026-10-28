package com.reality.core.variable;

import com.reality.core.id.VariableId;
import com.reality.core.validation.ValidationResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Validates variable definition parameters and produces user-friendly diagnostic messages
 * suitable for UI dialogs and configuration error logs.
 */
public final class VariableValidator {

    private VariableValidator() {}

    /**
     * Validates candidate parameters before creating a VariableDefinition.
     */
    public static ValidationResult validate(
            String rawId,
            String displayName,
            VariableType type,
            double min,
            double max,
            double defaultValue,
            String description
    ) {
        List<String> errors = new ArrayList<>();

        if (rawId == null || rawId.isBlank()) {
            errors.add("Variable ID cannot be empty");
        } else {
            try {
                VariableId.parse(rawId);
            } catch (IllegalArgumentException e) {
                errors.add("Variable ID is invalid: " + e.getMessage());
            }
        }

        if (displayName == null || displayName.isBlank()) {
            errors.add("Display name cannot be empty");
        }

        if (type == null) {
            errors.add("Variable type must be specified");
        }

        boolean minIsFinite = Double.isFinite(min);
        boolean maxIsFinite = Double.isFinite(max);
        boolean defaultIsFinite = Double.isFinite(defaultValue);

        if (!minIsFinite) {
            errors.add("Minimum value must be a valid finite number");
        }

        if (!maxIsFinite) {
            errors.add("Maximum value must be a valid finite number");
        }

        if (!defaultIsFinite) {
            errors.add("Default value must be a valid finite number");
        }

        if (minIsFinite && maxIsFinite) {
            double normalizedMin = type == null ? min : type.normalize(min);
            double normalizedMax = type == null ? max : type.normalize(max);
            boolean boundsAreValid = normalizedMin < normalizedMax;

            if (!boundsAreValid) {
                String normalizationNote = type == null ? "" : " after " + type + " normalization";
                errors.add("Minimum bound (" + normalizedMin + ") must be strictly less than maximum bound ("
                        + normalizedMax + ")" + normalizationNote);
            } else if (defaultIsFinite) {
                double normalizedDefault = type == null ? defaultValue : type.normalize(defaultValue);
                if (normalizedDefault < normalizedMin || normalizedDefault > normalizedMax) {
                    errors.add("Default value (" + normalizedDefault + ") must fall within range ["
                            + normalizedMin + ", " + normalizedMax + "]"
                            + (type == null ? "" : " after " + type + " normalization"));
                }
            }
        }

        if (description == null) {
            errors.add("Description cannot be null");
        }

        if (errors.isEmpty()) {
            return ValidationResult.success();
        }
        return ValidationResult.failure(errors);
    }
}
