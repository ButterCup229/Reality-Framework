package com.reality.core.holder;

import com.reality.core.id.VariableId;

import java.util.Map;
import java.util.OptionalDouble;

/**
 * Universal interface for any entity, item, object, or context that can hold variables.
 * <p>
 * Core abstraction for T18 (Gate 2.5), decoupling variables from player-only state.
 * Implementations must maintain pure Java domain isolation.
 */
public interface VariableHolder {

    /**
     * The type of this holder (PLAYER, ITEM, ENTITY, REALITY_OBJECT, WORLD).
     */
    HolderType type();

    /**
     * Unique identifier for this holder instance (e.g. player UUID, item instance ID, entity UUID, or "world").
     */
    String holderId();
    /** Plain game profile name, never a display name; non-player holders leave this empty. */
    default String playerName(){return null;}

    /**
     * Gets the value of the variable, or 0.0 if not present.
     */
    double get(VariableId id);

    /**
     * Gets the raw value of the variable if present.
     */
    OptionalDouble getRaw(VariableId id);

    /**
     * Sets the variable value.
     *
     * @return the new value.
     */
    double set(VariableId id, double value);

    /**
     * Adds delta to the variable value.
     *
     * @return the new value.
     */
    double add(VariableId id, double delta);

    /**
     * Checks if this holder currently stores a value for the variable.
     */
    boolean has(VariableId id);

    /**
     * Resets or removes the variable from this holder.
     */
    void reset(VariableId id);

    /** Remove explicit membership, distinct from resetting to a default. */
    default void removeExplicit(VariableId id) { throw new UnsupportedOperationException("Holder does not support removing membership"); }

    /**
     * Returns an immutable snapshot map of all currently held variables.
     */
    Map<VariableId, Double> snapshot();

    /** Raw values and snapshot remain BASE values for persistence, mutation and rollback. */
    default java.util.List<TemporaryModifier> modifiers() { return java.util.List.of(); }
    default void modifiers(java.util.List<TemporaryModifier> entries) {
        if (!entries.isEmpty()) throw new UnsupportedOperationException("Temporary statuses unsupported by holder");
    }
    default long gameTime() { return 0; }
    default OptionalDouble effectiveRaw(VariableId id) {
        var base = getRaw(id);
        return base.isEmpty() ? base : OptionalDouble.of(TemporaryModifier.value(modifiers(), id, base.getAsDouble(), gameTime()));
    }
    default Map<VariableId, Double> effectiveSnapshot() {
        var base = snapshot(); var statuses = modifiers();
        if (statuses.isEmpty()) return base;
        var result = new java.util.LinkedHashMap<VariableId,Double>(); long now = gameTime();
        base.forEach((id,value) -> result.put(id,TemporaryModifier.value(statuses,id,value,now)));
        return Map.copyOf(result);
    }

    /** Provenance belongs to a binding, and must be cleared when that binding is removed. */
    default Map<VariableId,String> grantSources(){return Map.of();}
    default String grantSource(VariableId id){return grantSources().get(id);}
    default void grantSource(VariableId id,String source){if(source!=null)throw new UnsupportedOperationException("Holder does not support temporary bindings");}

}
