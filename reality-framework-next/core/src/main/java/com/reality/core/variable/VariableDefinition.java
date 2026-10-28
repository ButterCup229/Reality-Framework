package com.reality.core.variable;

import com.reality.core.id.VariableId;

import java.util.Objects;

/**
 * Immutable definition specification of a Reality Framework domain variable.
 *
 * @param id           Unique canonical variable identifier
 * @param displayName  Human-readable name for creator UI and HUD
 * @param type         Data type (INT / FLOAT)
 * @param min          Minimum allowable bound
 * @param max          Maximum allowable bound
 * @param defaultValue Default starting value
 * @param description  Detailed description / lore for creators
 */
public record VariableDefinition(
        VariableId id,
        String displayName,
        VariableType type,
        double min,
        double max,
        double defaultValue,
        String description,
        VariableDomain domain,
        boolean minimumEnabled,
        boolean maximumEnabled,
        boolean playerVisible
) {
    /** Display preference only; hidden variables still synchronize and participate in all calculations. */
    public VariableDefinition(VariableId id, String displayName, VariableType type,
                              double min, double max, double defaultValue, String description,
                              VariableDomain domain, boolean minimumEnabled, boolean maximumEnabled) {
        this(id, displayName, type, min, max, defaultValue, description, domain, minimumEnabled, maximumEnabled, true);
    }

    public VariableDefinition withPlayerVisible(boolean visible) {
        return new VariableDefinition(id, displayName, type, min, max, defaultValue, description,
                domain, minimumEnabled, maximumEnabled, visible);
    }

    /** Old source/data remains explicitly unclassified instead of guessing ownership. */
    public VariableDefinition(VariableId id, String displayName, VariableType type,
                              double min, double max, double defaultValue, String description) {
        this(id, displayName, type, min, max, defaultValue, description, VariableDomain.LEGACY, true, true);
    }

    public VariableDefinition {
        Objects.requireNonNull(domain, "domain must not be null");
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(displayName, "displayName must not be null");
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(description, "description must not be null");

        if (displayName.isBlank()) {
            throw new IllegalArgumentException("displayName must not be blank");
        }
        if (!Double.isFinite(min) || !Double.isFinite(max) || !Double.isFinite(defaultValue)) {
            throw new IllegalArgumentException("Numeric bounds and default must be finite numbers");
        }

        min = minimumEnabled ? type.normalize(min) : -Double.MAX_VALUE;
        max = maximumEnabled ? type.normalize(max) : Double.MAX_VALUE;
        if (type == VariableType.INT && (!minimumEnabled || !maximumEnabled)) requireIntegerCapacity(defaultValue);
        defaultValue = type.normalize(defaultValue);

        if (!Double.isFinite(min) || !Double.isFinite(max) || !Double.isFinite(defaultValue)) {
            throw new IllegalArgumentException("Normalized numeric bounds and default must be finite numbers");
        }
        if (min >= max) {
            throw new IllegalArgumentException("min (" + min + ") must be strictly less than max (" + max + ") after " + type + " normalization");
        }
        if (defaultValue < min || defaultValue > max) {
            throw new IllegalArgumentException("defaultValue (" + defaultValue + ") must fall within range [" + min + ", " + max + "] after " + type + " normalization");
        }
    }

    /**
     * Clamps and normalizes a candidate value strictly to [min, max].
     */
    public double clamp(double value) {
        if (Double.isNaN(value)) {
            return defaultValue;
        }
        if ((!Double.isFinite(value)) && ((value > 0 && !maximumEnabled) || (value < 0 && !minimumEnabled))) {
            throw new IllegalArgumentException("结果超出数值存储能力");
        }
        // Clamp enabled bounds before the storage-capacity check, including +/- infinity.
        if (minimumEnabled && value < min) return min;
        if (maximumEnabled && value > max) return max;
        if (type == VariableType.INT && (!minimumEnabled || !maximumEnabled)) requireIntegerCapacity(value);
        double normalized = type.normalize(value);
        if (normalized < min) {
            return min;
        }
        if (normalized > max) {
            return max;
        }
        return normalized;
    }

    /**
     * Computes the new value when adding delta to current, clamped to bounds.
     */
    public double add(double current, double delta) {
        return clamp(current + delta);
    }

    /**
     * Computes the new value when setting a new value directly, clamped to bounds.
     */
    public double set(double newValue) {
        return clamp(newValue);
    }

    /**
     * Formats a given value using this definition's type rules.
     */
    public String formatValue(double value) {
        return type.format(clamp(value));
    }

    private static void requireIntegerCapacity(double value) {
        if (!Double.isFinite(value) || value < Long.MIN_VALUE || value >= 0x1.0p63)
            throw new IllegalArgumentException("整数超出 64 位存储能力，请使用小数类型");
    }
}
