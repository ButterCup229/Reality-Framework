package com.reality.core.selector;

/**
 * Defines the selection mechanism to determine which holder(s) or entity(ies)
 * are targeted by an action.
 * Specified in T18 Sections 33 & 34.
 */
public enum TargetSelectorType {
    CURRENT_PLAYER,
    CURRENT_TARGET,
    EXECUTOR,
    HELD_ITEM,
    WORLD,
    ALL_PLAYERS_WITH_VARIABLE,
    ENTITIES_BY_TYPE,
    ENTITIES_BY_TAG,
    RADIUS
}
