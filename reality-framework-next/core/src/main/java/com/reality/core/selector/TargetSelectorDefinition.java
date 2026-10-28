package com.reality.core.selector;

import java.util.Objects;
import java.util.Optional;

/**
 * Immutable definition of a target selector.
 */
public record TargetSelectorDefinition(
        TargetSelectorType type,
        String argument
) {

    public TargetSelectorDefinition {
        Objects.requireNonNull(type, "type must not be null");
    }

    public static TargetSelectorDefinition currentPlayer() {
        return new TargetSelectorDefinition(TargetSelectorType.CURRENT_PLAYER, null);
    }

    public static TargetSelectorDefinition currentTarget() {
        return new TargetSelectorDefinition(TargetSelectorType.CURRENT_TARGET, null);
    }

    public static TargetSelectorDefinition executor() {
        return new TargetSelectorDefinition(TargetSelectorType.EXECUTOR, null);
    }

    public static TargetSelectorDefinition heldItem() {
        return new TargetSelectorDefinition(TargetSelectorType.HELD_ITEM, null);
    }

    public static TargetSelectorDefinition world() {
        return new TargetSelectorDefinition(TargetSelectorType.WORLD, null);
    }

    public static TargetSelectorDefinition allPlayersWithVariable(String variableId) {
        return new TargetSelectorDefinition(TargetSelectorType.ALL_PLAYERS_WITH_VARIABLE, variableId);
    }

    public static TargetSelectorDefinition entitiesByTag(String tag) {
        return new TargetSelectorDefinition(TargetSelectorType.ENTITIES_BY_TAG, tag);
    }

    public static TargetSelectorDefinition entitiesByType(String typeId) {
        return new TargetSelectorDefinition(TargetSelectorType.ENTITIES_BY_TYPE, typeId);
    }

    public static TargetSelectorDefinition radius(double radius) {
        return new TargetSelectorDefinition(TargetSelectorType.RADIUS, String.valueOf(radius));
    }

    public Optional<String> getArgument() {
        return Optional.ofNullable(argument);
    }
}
