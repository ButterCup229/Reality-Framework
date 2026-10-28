package com.reality.core.rule.model;

/**
 * Defines what entity or holder a variable reference targets.
 * Designed to seamlessly extend in Gate 2.5 (T18) to support
 * TARGET_ENTITY, HELD_ITEM, WORLD, etc.
 */
public enum VariableTargetType {
    /** The player / observer currently being evaluated. */
    PLAYER_SELF,

    /** The observer looking at the target. */
    OBSERVER,

    /** The actor/executor performing the action. */
    EXECUTOR,

    /** The target entity or block receiving the effect. */
    TARGET,

    /** The direct holder of the variable. */
    HOLDER,

    /** The item held in the hand. */
    HELD_ITEM,

    /** Global world-level variable. */
    WORLD,

    /** Event source entity or object. */
    SOURCE,

    /** Global world-level variable (alias for WORLD). */
    GLOBAL
}
