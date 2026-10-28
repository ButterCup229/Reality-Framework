package com.reality.core.holder;

import com.reality.core.id.VariableId;

import java.util.Objects;
import java.util.Optional;

/**
 * Definition for automatically binding a variable to holders of a specific type or tag.
 * <p>
 * For example:
 * - All PLAYERS automatically bind SAN with default 100.
 * - Items with tag 'reality:kill_counter_weapon' automatically bind kill_count with default 0.
 * <p>
 * As specified in T18 (Gate 2.5), definition and auto-binding are decoupled.
 */
public record AutoBindingDefinition(
        HolderType targetHolderType,
        String targetFilterTag,
        VariableId variableId,
        double defaultValue,
        double min,
        double max
) {

    public AutoBindingDefinition {
        Objects.requireNonNull(targetHolderType, "targetHolderType must not be null");
        Objects.requireNonNull(variableId, "variableId must not be null");
        if (!Double.isFinite(defaultValue) || !Double.isFinite(min) || !Double.isFinite(max)) {
            throw new IllegalArgumentException("defaultValue, min and max must be finite");
        }
        if (min > max) {
            throw new IllegalArgumentException("min (" + min + ") must not be greater than max (" + max + ")");
        }
        if (defaultValue < min || defaultValue > max) {
            throw new IllegalArgumentException("defaultValue (" + defaultValue + ") must be within [" + min + ", " + max + "]");
        }
    }

    public static AutoBindingDefinition ofPlayer(VariableId variableId, double defaultValue, double min, double max) {
        return new AutoBindingDefinition(HolderType.PLAYER, null, variableId, defaultValue, min, max);
    }

    public static AutoBindingDefinition ofItem(String tag, VariableId variableId, double defaultValue, double min, double max) {
        return new AutoBindingDefinition(HolderType.ITEM, tag, variableId, defaultValue, min, max);
    }

    public static AutoBindingDefinition ofEntity(String tag, VariableId variableId, double defaultValue, double min, double max) {
        return new AutoBindingDefinition(HolderType.ENTITY, tag, variableId, defaultValue, min, max);
    }

    public static AutoBindingDefinition ofWorld(VariableId variableId, double defaultValue, double min, double max) {
        return new AutoBindingDefinition(HolderType.WORLD, null, variableId, defaultValue, min, max);
    }

    public Optional<String> filterTag() {
        return Optional.ofNullable(targetFilterTag);
    }

    public double clamp(double value) {
        return Math.max(min, Math.min(max, value));
    }
}
