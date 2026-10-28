package com.reality.common.editor.variable;

import com.reality.core.validation.ValidationResult;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableType;
import com.reality.core.variable.VariableValidator;

import java.util.Objects;

/**
 * Service providing validation and business rules for the creator variable management UI.
 * Completely loader-agnostic and testable in pure Java.
 */
public class VariableEditorService {
    public ValidationResult validateDefinition(VariableDefinition definition) {
        Objects.requireNonNull(definition);
        // Numeric/optional-bound invariants are enforced by the immutable definition itself.
        if (definition.id().asString().length() > MAX_VARIABLE_ID_LENGTH
                || definition.displayName().length() > MAX_DISPLAY_NAME_LENGTH
                || definition.description().length() > MAX_DESCRIPTION_LENGTH)
            return ValidationResult.failure("变量文字超出存储长度");
        return ValidationResult.success();
    }

    public static final int CREATOR_PERMISSION_LEVEL = 2;
    public static final int MAX_VARIABLE_ID_LENGTH = 128;
    public static final int MAX_DISPLAY_NAME_LENGTH = 128;
    public static final int MAX_DESCRIPTION_LENGTH = 512;

    /**
     * Validates candidate parameters before creating a VariableDefinition.
     */
    public ValidationResult validateDefinition(
            String rawId,
            String displayName,
            VariableType type,
            double min,
            double max,
            double defaultValue,
            String description
    ) {
        ValidationResult baseValidation = VariableValidator.validate(rawId, displayName, type, min, max, defaultValue, description);
        java.util.List<String> errors = new java.util.ArrayList<>(baseValidation.errors());
        if (rawId != null && rawId.length() > MAX_VARIABLE_ID_LENGTH) {
            errors.add("Variable ID must be at most " + MAX_VARIABLE_ID_LENGTH + " characters");
        }
        if (displayName != null && displayName.length() > MAX_DISPLAY_NAME_LENGTH) {
            errors.add("Display name must be at most " + MAX_DISPLAY_NAME_LENGTH + " characters");
        }
        if (description != null && description.length() > MAX_DESCRIPTION_LENGTH) {
            errors.add("Description must be at most " + MAX_DESCRIPTION_LENGTH + " characters");
        }
        return errors.isEmpty() ? ValidationResult.success() : ValidationResult.failure(errors);
    }

    /**
     * Validates that a requested variable value change is finite.
     */
    public ValidationResult validateValue(double value) {
        if (!Double.isFinite(value)) {
            return ValidationResult.failure("Variable value must be a finite number (found " + value + ")");
        }
        return ValidationResult.success();
    }

    /**
     * Clamps a valid value to the bounds of the given definition.
     */
    public double clampValue(VariableDefinition definition, double rawValue) {
        Objects.requireNonNull(definition, "definition must not be null");
        return definition.clamp(rawValue);
    }

    /**
     * Centralizes the creator threshold used by the platform adapter. The
     * adapter still asks the server for the actual player permission.
     */
    public boolean isCreatorPermissionLevel(int permissionLevel) {
        return permissionLevel >= CREATOR_PERMISSION_LEVEL;
    }
}
