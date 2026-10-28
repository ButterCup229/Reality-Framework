package com.reality.core.holder;

import com.reality.core.id.VariableId;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Standard thread-safe, in-memory implementation of {@link VariableHolder}.
 * Stores variables sparsely in a concurrent map.
 */
public class SimpleVariableHolder implements VariableHolder {
    private java.util.List<TemporaryModifier> modifiers = java.util.List.of();
    private long nextModifierExpiry=Long.MAX_VALUE;
    private void scheduleModifiers(){nextModifierExpiry=modifiers.stream().mapToLong(TemporaryModifier::expiresAt).min().orElse(Long.MAX_VALUE);}
    private java.util.function.LongSupplier clock = () -> 0;
    public void clock(java.util.function.LongSupplier value) { clock = Objects.requireNonNull(value); }
    @Override public long gameTime() { return clock.getAsLong(); }
    @Override public java.util.List<TemporaryModifier> modifiers() { return modifiers; }
    @Override public void modifiers(java.util.List<TemporaryModifier> entries) {
        var checked = TemporaryModifier.validate(entries);
        for (var entry : checked) if (!has(VariableId.parse(entry.variable()))) throw new IllegalArgumentException("Status requires an existing binding");
        var previous=modifiers;modifiers = checked;scheduleModifiers();
        if(VariableChangeJournal.active())VariableChangeJournal.modifiers(type,holderId,snapshot(),previous,checked,gameTime(),gameTime());
    }
    public void expireModifiers(){long now=gameTime();long first=nextModifierExpiry;if(first>now)return;var previous=modifiers;modifiers=previous.stream().filter(m->m.expiresAt()>now).toList();scheduleModifiers();if(VariableChangeJournal.active())VariableChangeJournal.modifiers(type,holderId,snapshot(),previous,modifiers,first-1,now);}
    private Double observed(VariableId id){return VariableChangeJournal.active()?VariableChangeJournal.value(effectiveRaw(id)):null;}
    private void changed(VariableId id,Double before){if(VariableChangeJournal.active())VariableChangeJournal.record(type,holderId,id,before,observed(id));}

    private final Map<VariableId,String> grantSources=new ConcurrentHashMap<>();
    public Map<VariableId,String> grantSources(){return Map.copyOf(grantSources);}
    public String grantSource(VariableId id){return grantSources.get(id);}
    public void grantSource(VariableId id,String source){
        Objects.requireNonNull(id);
        if(source==null)grantSources.remove(id);
        else{if(source.isBlank()||source.length()>256||!has(id))throw new IllegalArgumentException("Invalid temporary binding source");grantSources.put(id,source);}
        
    }
    private final HolderType type;
    private final String holderId;
    private final Map<VariableId, Double> variables = new ConcurrentHashMap<>();

    public SimpleVariableHolder(HolderType type, String holderId) {
        this.type = Objects.requireNonNull(type, "type must not be null");
        this.holderId = Objects.requireNonNull(holderId, "holderId must not be null");
    }

    public SimpleVariableHolder(HolderType type, String holderId, Map<VariableId, Double> initialVariables) {
        this(type, holderId);
        if (initialVariables != null) {
            this.variables.putAll(initialVariables);
        }
    }

    public static SimpleVariableHolder player(String id) {
        return new SimpleVariableHolder(HolderType.PLAYER, id);
    }

    public static SimpleVariableHolder world() {
        return new SimpleVariableHolder(HolderType.WORLD, "world");
    }

    @Override
    public HolderType type() {
        return type;
    }

    @Override
    public String holderId() {
        return holderId;
    }

    @Override
    public double get(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        return effectiveRaw(id).orElse(0.0);
    }

    @Override
    public OptionalDouble getRaw(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        Double val = variables.get(id);
        return val != null ? OptionalDouble.of(val) : OptionalDouble.empty();
    }

    @Override
    public double set(VariableId id, double value) {
        Objects.requireNonNull(id, "id must not be null");
        requireFinite(value, "value");
        var before=observed(id);variables.put(id, value);changed(id,before);
        return value;
    }

    @Override
    public double add(VariableId id, double delta) {
        Objects.requireNonNull(id, "id must not be null");
        requireFinite(delta, "delta");
        var before=observed(id);double result=variables.compute(id, (k, current) -> {
            double next = (current == null ? 0.0 : current) + delta;
            requireFinite(next, "result");
            return next;
        });changed(id,before);return result;
    }

    @Override
    public boolean has(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        return variables.containsKey(id);
    }

    @Override
    public void reset(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        removeExplicit(id);
    }

    @Override public void removeExplicit(VariableId id) { var before=observed(id);variables.remove(Objects.requireNonNull(id));grantSources.remove(id);modifiers = TemporaryModifier.withoutVariable(modifiers,id);scheduleModifiers();changed(id,before); }

    @Override
    public Map<VariableId, Double> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(variables));
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }

    @Override
    public String toString() {
        return "SimpleVariableHolder{" +
                "type=" + type +
                ", holderId='" + holderId + '\'' +
                ", variables=" + variables +
                '}';
    }
}
