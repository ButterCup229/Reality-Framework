package com.reality.common.playerstate;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.holder.HolderType;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Encapsulates the runtime variable state for a single Minecraft player.
 * <p>
 * Guarantees:
 * <ul>
 *   <li>Identified strictly by immutable, non-null player {@link UUID}.</li>
 *   <li>Player states are strictly isolated; two players never share mutable state.</li>
 *   <li>Variable reads return the definition's {@code defaultValue()} if uninitialized.</li>
 *   <li>All {@code set} and {@code add} operations pass through {@link VariableDefinition} clamp/normalization.</li>
 *   <li>Unrecognized variable IDs (e.g. from uninstalled addons) are preserved safely rather than corrupted.</li>
 *   <li>Tracks dirty state to avoid redundant world disk I/O.</li>
 * </ul>
 */
public class PlayerVariableState {
    private java.util.List<com.reality.core.holder.TemporaryModifier> modifiers = java.util.List.of();
    private java.util.function.LongSupplier clock = () -> 0;
    public void clock(java.util.function.LongSupplier value) { clock=Objects.requireNonNull(value); }
    public long gameTime() { return clock.getAsLong(); }
    public java.util.List<com.reality.core.holder.TemporaryModifier> modifiers() { return modifiers; }
    public void modifiers(java.util.List<com.reality.core.holder.TemporaryModifier> entries) {
        var checked=com.reality.core.holder.TemporaryModifier.validate(entries);
        for(var entry:checked) if(!has(VariableId.parse(entry.variable()))) throw new IllegalArgumentException("Status requires an existing binding");
        if(!modifiers.equals(checked)){var previous=modifiers;modifiers=checked;dirty=true;if(VariableChangeJournal.active())VariableChangeJournal.modifiers(HolderType.PLAYER,playerId.toString(),getAllVariables(),previous,checked,gameTime(),gameTime());}
    }
    public void expireModifiers(){long now=gameTime();long first=modifiers.stream().mapToLong(com.reality.core.holder.TemporaryModifier::expiresAt).min().orElse(Long.MAX_VALUE);if(first>now)return;var previous=modifiers;modifiers=previous.stream().filter(m->m.expiresAt()>now).toList();dirty=true;if(VariableChangeJournal.active())VariableChangeJournal.modifiers(HolderType.PLAYER,playerId.toString(),getAllVariables(),previous,modifiers,first-1,now);}
    private Double observed(VariableId id){return VariableChangeJournal.active()?VariableChangeJournal.value(effectiveRaw(id)):null;}
    private void changed(VariableId id,Double before){if(VariableChangeJournal.active())VariableChangeJournal.record(HolderType.PLAYER,playerId.toString(),id,before,observed(id));}
    public OptionalDouble effectiveRaw(VariableId id) {
        var base=getRaw(id);return base.isEmpty()?base:OptionalDouble.of(com.reality.core.holder.TemporaryModifier.value(modifiers,id,base.getAsDouble(),gameTime()));
    }
    public Map<VariableId,Double> effectiveSnapshot() {
        var result=new HashMap<>(getAllVariables());long now=gameTime();
        result.replaceAll((id,value)->com.reality.core.holder.TemporaryModifier.value(modifiers,id,value,now));return Map.copyOf(result);
    }

    private final Map<VariableId,String> grantSources=new ConcurrentHashMap<>();
    public Map<VariableId,String> grantSources(){return Map.copyOf(grantSources);}
    public String grantSource(VariableId id){return grantSources.get(id);}
    public void grantSource(VariableId id,String source){
        Objects.requireNonNull(id);
        if(source==null)grantSources.remove(id);
        else{if(source.isBlank()||source.length()>256||!has(id))throw new IllegalArgumentException("Invalid temporary binding source");grantSources.put(id,source);}
        dirty=true;
    }
    private final UUID playerId;
    private final Map<VariableId, Double> variables = new ConcurrentHashMap<>();
    private final Map<VariableId, Double> unrecognizedVariables = new ConcurrentHashMap<>();
    private volatile boolean dirty = false;

    public PlayerVariableState(UUID playerId) {
        this.playerId = Objects.requireNonNull(playerId, "playerId must not be null");
    }

    public static PlayerVariableState createNew(UUID playerId) {
        return new PlayerVariableState(playerId);
    }

    public static PlayerVariableState fromSnapshot(
            UUID playerId,
            Map<VariableId, Double> knownVariables,
            Map<VariableId, Double> unrecognizedVariables
    ) {
        PlayerVariableState state = new PlayerVariableState(playerId);
        if (knownVariables != null) {
            copyFiniteSnapshot(knownVariables, state.variables);
        }
        if (unrecognizedVariables != null) {
            for (Map.Entry<VariableId, Double> entry : unrecognizedVariables.entrySet()) {
                VariableId id = Objects.requireNonNull(entry.getKey(), "snapshot variable ID must not be null");
                Double value = Objects.requireNonNull(entry.getValue(), "snapshot variable value must not be null");
                if (!Double.isFinite(value)) {
                    throw new IllegalArgumentException("Snapshot variable value must be finite: " + id);
                }
                if (!state.variables.containsKey(id)) {
                    state.unrecognizedVariables.put(id, value);
                }
            }
        }
        state.dirty = false;
        return state;
    }

    public UUID getPlayerId() {
        return playerId;
    }

    /**
     * Retrieves the current value of the variable. If the player does not have an explicitly
     * recorded value, the definition's default value is returned.
     * <p>
     * If an unrecognized raw value was loaded from disk and matches this definition, it will be
     * clamped and promoted to known variables.
     *
     * @param definition the variable definition
     * @return the current or default value
     */
    public double get(VariableDefinition definition) {
        double base=getBase(definition);
        return com.reality.core.holder.TemporaryModifier.value(modifiers,definition.id(),base,gameTime());
    }
    public double getBase(VariableDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        definition.domain().require(com.reality.core.holder.HolderType.PLAYER);
        Double known = variables.get(definition.id());
        if (known != null) {
            return known;
        }

        Double unrec = unrecognizedVariables.remove(definition.id());
        if (unrec != null) {
            double clamped = definition.clamp(unrec);
            variables.put(definition.id(), clamped);
            dirty = true;
            return clamped;
        }

        return definition.defaultValue();
    }

    /**
     * Sets the value of a variable, applying range clamping and type normalization
     * defined by the {@link VariableDefinition}.
     *
     * @param definition the variable definition
     * @param rawValue   the raw value to assign
     * @return the actual clamped value that was stored
     */
    public double set(VariableDefinition definition, double rawValue) {
        Objects.requireNonNull(definition, "definition must not be null");
        definition.domain().require(com.reality.core.holder.HolderType.PLAYER);
        double clamped = definition.set(rawValue);var before=observed(definition.id());
        Double old = variables.put(definition.id(), clamped);
        unrecognizedVariables.remove(definition.id());

        if (old == null || Double.compare(old, clamped) != 0) {
            dirty = true;
        }
        changed(definition.id(),before);return clamped;
    }

    /**
     * Adds a delta to the variable, applying range clamping and type normalization.
     *
     * @param definition the variable definition
     * @param delta      the delta amount to add (can be negative)
     * @return the new clamped value that was stored
     */
    public double add(VariableDefinition definition, double delta) {
        Objects.requireNonNull(definition, "definition must not be null");
        var before=observed(definition.id());double current = getBase(definition);
        double next = definition.add(current, delta);
        Double old = variables.put(definition.id(), next);
        unrecognizedVariables.remove(definition.id());

        if (old == null || Double.compare(old, next) != 0) {
            dirty = true;
        }
        changed(definition.id(),before);return next;
    }

    /** Removes the explicit value so the definition default is observed again. */
    public void reset(VariableDefinition definition) {
        Objects.requireNonNull(definition, "definition must not be null");
        definition.domain().require(com.reality.core.holder.HolderType.PLAYER);
        remove(definition.id());
    }

    /**
     * Explicitly removes a variable from the player's state.
     * The variable is now undefined/missing for this player (distinguishable from 0).
     *
     * @param id the variable ID to remove
     * @return true if the variable was present and removed, false otherwise
     */
    public boolean remove(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        var before=observed(id);
        grantSources.remove(id);
        modifiers=com.reality.core.holder.TemporaryModifier.withoutVariable(modifiers,id);
        Double known = variables.remove(id);
        Double unrecognized = unrecognizedVariables.remove(id);
        if (known != null || unrecognized != null) {
            dirty = true;
            changed(id,before);return true;
        }
        return false;
    }

    /**
     * Checks if this player explicitly possesses the specified variable.
     */
    public boolean has(VariableId id) {
        return hasExplicitValue(id);
    }

    /**
     * Reads a raw stored value by variable ID without requiring a known definition.
     * Checks known variables first, then unrecognized variables.
     *
     * @param id the variable ID
     * @return OptionalDouble containing the value if explicitly stored
     */
    public OptionalDouble getRaw(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        Double known = variables.get(id);
        if (known != null) {
            return OptionalDouble.of(known);
        }
        Double unrec = unrecognizedVariables.get(id);
        if (unrec != null) {
            return OptionalDouble.of(unrec);
        }
        return OptionalDouble.empty();
    }

    /**
     * Preserves a variable whose definition is not registered in the current runtime.
     * Useful when loading world saves containing data from optional/uninstalled addons.
     *
     * @param id       the variable ID
     * @param rawValue the raw value to preserve
     */
    public void setUnrecognized(VariableId id, double rawValue) {
        Objects.requireNonNull(id, "id must not be null");
        if (!Double.isFinite(rawValue)) {
            throw new IllegalArgumentException("Unrecognized variable value must be finite: " + id);
        }
        grantSources.remove(id);
        Double known = variables.remove(id);
        Double old = unrecognizedVariables.put(id, rawValue);
        if (known != null || old == null || Double.compare(old, rawValue) != 0) {
            dirty = true;
        }
    }

    private static void copyFiniteSnapshot(Map<VariableId, Double> source, Map<VariableId, Double> target) {
        for (Map.Entry<VariableId, Double> entry : source.entrySet()) {
            VariableId id = Objects.requireNonNull(entry.getKey(), "snapshot variable ID must not be null");
            Double value = Objects.requireNonNull(entry.getValue(), "snapshot variable value must not be null");
            if (!Double.isFinite(value)) {
                throw new IllegalArgumentException("Snapshot variable value must be finite: " + id);
            }
            target.put(id, value);
        }
    }

    /**
     * Checks whether this player state contains an explicit value for the variable ID.
     */
    public boolean hasExplicitValue(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        return variables.containsKey(id) || unrecognizedVariables.containsKey(id);
    }

    /**
     * Returns an unmodifiable defensive snapshot of all known variables and their values.
     */
    public Map<VariableId, Double> getAllKnownVariables() {
        return Collections.unmodifiableMap(new HashMap<>(variables));
    }

    /**
     * Returns an unmodifiable defensive snapshot of all unrecognized variables.
     */
    public Map<VariableId, Double> getAllUnrecognizedVariables() {
        return Collections.unmodifiableMap(new HashMap<>(unrecognizedVariables));
    }

    /**
     * Returns an unmodifiable combined defensive snapshot of all stored variables.
     */
    public Map<VariableId, Double> getAllVariables() {
        Map<VariableId, Double> combined = new HashMap<>(variables);
        combined.putAll(unrecognizedVariables);
        return Collections.unmodifiableMap(combined);
    }

    public boolean isDirty() {
        return dirty;
    }

    public void markClean() {
        this.dirty = false;
    }

    public void markDirty() {
        this.dirty = true;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PlayerVariableState that)) return false;
        return Objects.equals(playerId, that.playerId);
    }

    @Override
    public int hashCode() {
        return Objects.hash(playerId);
    }

    @Override
    public String toString() {
        return "PlayerVariableState{" +
                "playerId=" + playerId +
                ", variables=" + variables +
                ", unrecognizedVariables=" + unrecognizedVariables +
                ", dirty=" + dirty +
                '}';
    }
}
