package com.reality.core.rule.context;

import com.reality.core.rule.model.VariableReference;

import java.util.Optional;
import java.util.UUID;

/**
 * Context provided during condition and rule evaluation.
 * Decouples rule logic from game engine internals.
 */
public interface ConditionEvaluationContext {

    /** The unique ID of the observer (typically player UUID). */
    UUID observerId();

    /** Resolves the current numeric value of a referenced variable. */
    Optional<Double> getVariableValue(VariableReference ref);

    /** Current game tick/time. */
    long gameTime();

    /** Block light level at the observer's position (0-15). */
    int lightLevel();

    /** True if the observer is considered to be in darkness (e.g. lightLevel <= 4). */
    default boolean inDarkness() {
        return lightLevel() <= 4;
    }

    /** Extensible attribute query for custom or future contextual data. */
    Optional<Object> getAttribute(String key);
}
