package com.reality.neoforge.holder;

import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableHolder;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.holder.TemporaryModifier;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.world.entity.Entity;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.function.Function;

/**
 * Sparse entity variables stored in NeoForge's persistent entity data.  Values
 * therefore survive normal chunk/entity save-load cycles without a server-wide
 * scan or a parallel identity map.
 */
final class NeoForgeEntityVariableHolder implements VariableHolder, com.reality.common.creator.effect.NativeAttributeTarget, com.reality.common.creator.effect.NativeStatusTarget {
    @Override public com.reality.common.creator.effect.ReversibleChange planNativeAttributes(java.util.List<com.reality.core.creator.effect.CanvasNativeAttributes.Action> actions){return NativeAttributeEffects.plan(entity,actions);}
    @Override public com.reality.common.creator.effect.ReversibleChange planNativeAttributes(java.util.List<com.reality.core.creator.effect.CanvasNativeAttributes.Action> actions,com.reality.core.holder.RuleEffectSource source){return NativeAttributeEffects.plan(entity,actions,source);}
    @Override public Change planNativeStatus(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus> statuses){return NativeStatusEffects.plan(entity,statuses);}
    @Override public Change planNativeStatus(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus> statuses,VariableHolder actor){return NativeStatusEffects.plan(entity,statuses,NativeStatusEffects.source(actor));}
    @Override public Change planNativeStatus(java.util.List<com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus> statuses,VariableHolder actor,com.reality.core.holder.RuleEffectSource source){return NativeStatusEffects.plan(entity,statuses,NativeStatusEffects.source(actor),source);}
    Entity nativeEntity(){return entity;}
    @Override public long gameTime(){return entity.level().getGameTime();}
    @Override public java.util.List<com.reality.core.holder.TemporaryModifier> modifiers(){return TemporaryModifierData.active(TemporaryModifierData.read(entity.getPersistentData()));}
    @Override public void modifiers(java.util.List<com.reality.core.holder.TemporaryModifier> entries){
        var checked=com.reality.core.holder.TemporaryModifier.validate(entries);
        for(var entry:checked)if(!has(VariableId.parse(entry.variable())))throw new IllegalArgumentException("Status requires an existing binding");
        var previous=modifiers();
        if(previous.equals(checked))return;
        TemporaryModifierData.write(entity.getPersistentData(),checked);
        observedStatuses=true;scheduleExpiry(checked);
        if(VariableChangeJournal.active())VariableChangeJournal.modifiers(type(),holderId(),snapshot(),previous,checked,gameTime(),gameTime());
    }
    @Override public void removeExplicit(VariableId id){
        Objects.requireNonNull(id);var before=observed(id);
        var next=TemporaryModifier.withoutVariable(modifiers(),id);
        TemporaryModifierData.write(entity.getPersistentData(),next);scheduleExpiry(next);
        var values=variables();values.remove(id.toString());if(values.isEmpty())entity.getPersistentData().remove(VARIABLES_KEY);
        grantSource(id,null);changed(id,before);
    }

    // Only the server lifecycle observes expiry. Reads/preview must never manufacture events.
    private boolean observedStatuses;
    private Tag expiryTag;
    private long nextExpiry=Long.MAX_VALUE;
    private void scheduleExpiry(java.util.List<TemporaryModifier> entries){
        nextExpiry=entries.stream().mapToLong(TemporaryModifier::expiresAt).min().orElse(Long.MAX_VALUE);
        expiryTag=entity.getPersistentData().get("reality:temporary_modifiers");
    }
    void tickStatuses(){
        var tag=entity.getPersistentData().get("reality:temporary_modifiers");
        if(tag!=expiryTag)scheduleExpiry(modifiers());
        boolean fresh=!observedStatuses;observedStatuses=true;
        long now=gameTime(),first=nextExpiry;var raw=TemporaryModifierData.read(entity.getPersistentData());var active=TemporaryModifierData.active(raw);if(first>now&&active==raw)return;
        var previous=raw;var next=active.stream().filter(m->m.expiresAt()>now).toList();
        TemporaryModifierData.write(entity.getPersistentData(),next);scheduleExpiry(next);
        if(!fresh&&VariableChangeJournal.active())VariableChangeJournal.modifiers(type(),holderId(),snapshot(),previous,next,first-1,now);
    }
    private Double observed(VariableId id){return VariableChangeJournal.active()?VariableChangeJournal.value(effectiveRaw(id)):null;}
    private void changed(VariableId id,Double before){if(VariableChangeJournal.active())VariableChangeJournal.record(type(),holderId(),id,before,observed(id));}

    private static final String VARIABLES_KEY = "reality:variables";

    private final Entity entity;
    private final Function<VariableId, Optional<VariableDefinition>> definitionLookup;
    private final boolean rejectUnknownDefinitions;

    NeoForgeEntityVariableHolder(
            Entity entity,
            Function<VariableId, Optional<VariableDefinition>> definitionLookup,
            boolean rejectUnknownDefinitions
    ) {
        this.entity = Objects.requireNonNull(entity, "entity must not be null");
        this.definitionLookup = Objects.requireNonNull(definitionLookup, "definitionLookup must not be null");
        this.rejectUnknownDefinitions = rejectUnknownDefinitions;
    }

    @Override
    public HolderType type() {
        return HolderType.ENTITY;
    }

    @Override
    public String holderId() {
        return entity.getStringUUID();
    }

    @Override
    public double get(VariableId id) {
        return effectiveRaw(id).orElse(0.0);
    }

    @Override
    public OptionalDouble getRaw(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        CompoundTag variables = variables();
        if (!variables.contains(id.asString(),Tag.TAG_ANY_NUMERIC)) {
            return OptionalDouble.empty();
        }
        double value = variables.getDouble(id.asString());
        return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
    }

    @Override
    public double set(VariableId id, double value) {
        VariableDefinition definition = definitionFor(id);
        double normalised = definition == null ? value : definition.set(value);
        requireFinite(normalised, "value");
        var before=observed(id);var old=getRaw(id);
        if(old.isEmpty()||old.getAsDouble()!=normalised){
            var values=variables();values.putDouble(id.asString(),normalised);entity.getPersistentData().put(VARIABLES_KEY,values);
        }
        changed(id,before);
        return normalised;
    }

    @Override
    public double add(VariableId id, double delta) {
        VariableDefinition definition = definitionFor(id);
        if (definition != null) {
            return set(id, definition.add(getRaw(id).orElse(0), delta));
        }
        requireFinite(delta, "delta");
        return set(id, getRaw(id).orElse(0) + delta);
    }

    @Override
    public boolean has(VariableId id) {
        return getRaw(id).isPresent();
    }

    @Override
    public void reset(VariableId id) {
        VariableDefinition definition = definitionFor(id);
        if (definition == null) {
            removeExplicit(id);
        } else {
            set(id, definition.defaultValue());
        }
    }

    @Override
    public Map<VariableId, Double> snapshot() {
        Map<VariableId, Double> snapshot = new LinkedHashMap<>();
        for (String key : variables().getAllKeys()) {
            try {
                VariableId id = VariableId.parse(key);
                getRaw(id).ifPresent(value -> snapshot.put(id, value));
            } catch (IllegalArgumentException ignored) {
                // Foreign or malformed persistent data must not break entity use.
            }
        }
        return Collections.unmodifiableMap(snapshot);
    }

    private CompoundTag variables() {
        return entity.getPersistentData().getCompound(VARIABLES_KEY);
    }

    @Override public Map<VariableId,String> grantSources(){
        var result=new LinkedHashMap<VariableId,String>();var sources=entity.getPersistentData().getCompound("reality:grant_sources");
        for(var key:sources.getAllKeys())try{var id=VariableId.parse(key);var value=sources.getString(key);if(has(id)&&!value.isBlank()&&value.length()<=256)result.put(id,value);}catch(IllegalArgumentException ignored){}
        return Map.copyOf(result);
    }
    @Override public String grantSource(VariableId id){var value=entity.getPersistentData().getCompound("reality:grant_sources").getString(id.toString());return value.isEmpty()?null:value;}
    @Override public void grantSource(VariableId id,String source){
        Objects.requireNonNull(id);
        if(source!=null&&(source.isBlank()||source.length()>256||!has(id)))throw new IllegalArgumentException("Invalid temporary entity binding");
        var root=entity.getPersistentData();var sources=root.getCompound("reality:grant_sources");
        if(source==null)sources.remove(id.toString());else sources.putString(id.toString(),source);
        if(sources.isEmpty())root.remove("reality:grant_sources");else root.put("reality:grant_sources",sources);
    }

    private VariableDefinition definitionFor(VariableId id) {
        Optional<VariableDefinition> definition = definitionLookup.apply(id);
        if (definition.isPresent()) {
            definition.get().domain().require(type());
            return definition.get();
        }
        if (rejectUnknownDefinitions) {
            throw new IllegalArgumentException("No registered variable definition for " + id);
        }
        return null;
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }
}
