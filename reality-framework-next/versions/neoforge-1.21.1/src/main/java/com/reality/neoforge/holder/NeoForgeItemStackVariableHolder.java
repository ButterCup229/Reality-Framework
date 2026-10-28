package com.reality.neoforge.holder;

import com.reality.core.holder.HolderType;
import com.reality.core.holder.VariableHolder;
import com.reality.core.holder.VariableChangeJournal;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.Optional;
import java.util.function.Function;

/**
 * Persistent variable holder backed by the individual ItemStack's CUSTOM_DATA.
 *
 * <p>The values travel with an unstackable item through inventory moves and a
 * server restart. The bridge rejects stackable items: splitting or merging a
 * stack cannot truthfully retain per-instance variables without a different
 * data model. A copied unstackable item starts with a snapshot of the values,
 * then diverges because each ItemStack owns its own CUSTOM_DATA.</p>
 */
public final class NeoForgeItemStackVariableHolder implements VariableHolder, com.reality.common.creator.content.ObjectStageTarget {
    @Override public java.util.UUID objectStage(java.util.UUID flow){return ObjectStageData.get(customData(),flow);}
    @Override public void objectStage(java.util.UUID flow,java.util.UUID node){
        if(itemStack.isEmpty()||itemStack.getCount()!=1)throw new IllegalStateException("原物品已不存在或不再唯一，跳过形态变化");
        CustomData.update(DataComponents.CUSTOM_DATA,itemStack,data->ObjectStageData.put(data,flow,node));
    }
    @Override public long gameTime(){var server=net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer();return server==null?0:server.overworld().getGameTime();}
    @Override public java.util.List<com.reality.core.holder.TemporaryModifier> modifiers(){return TemporaryModifierData.active(TemporaryModifierData.read(itemStack));}
    @Override public void modifiers(java.util.List<com.reality.core.holder.TemporaryModifier> entries){
        var checked=com.reality.core.holder.TemporaryModifier.validate(entries);
        for(var entry:checked)if(!has(VariableId.parse(entry.variable())))throw new IllegalArgumentException("Status requires an existing binding");
        var previous=TemporaryModifierData.read(itemStack);
        if(!previous.equals(checked)){
            CustomData.update(DataComponents.CUSTOM_DATA,itemStack,data->TemporaryModifierData.write(data,checked));
            if(VariableChangeJournal.active())VariableChangeJournal.modifiers(type(),holderId,snapshot(),previous,checked,gameTime(),gameTime());
        }
    }
    /** Called only by the authoritative runtime at a known expiry, never by a render/read. */
    public void expireModifiers(){
        var previous=TemporaryModifierData.read(itemStack);long now=gameTime(),first=previous.stream().mapToLong(com.reality.core.holder.TemporaryModifier::expiresAt).min().orElse(Long.MAX_VALUE);
        var active=TemporaryModifierData.active(previous);if(first>now&&active==previous)return;var next=active.stream().filter(m->m.expiresAt()>now).toList();
        CustomData.update(DataComponents.CUSTOM_DATA,itemStack,data->TemporaryModifierData.write(data,next));
        if(VariableChangeJournal.active())VariableChangeJournal.modifiers(type(),holderId,snapshot(),previous,next,first-1,now);
    }
    private Double observed(VariableId id){return VariableChangeJournal.active()?VariableChangeJournal.value(effectiveRaw(id)):null;}
    private void changed(VariableId id,Double before){if(VariableChangeJournal.active())VariableChangeJournal.record(type(),holderId,id,before,observed(id));}

    static final String HOLDER_ID_KEY = "reality:holder_id";
    static final String VARIABLES_KEY = "reality:variables";

    private final ItemStack itemStack;
    private final String holderId;
    private final Function<VariableId, Optional<VariableDefinition>> definitionLookup;
    private final boolean rejectUnknownDefinitions;

    NeoForgeItemStackVariableHolder(ItemStack itemStack, String holderId) {
        this(itemStack, holderId, id -> Optional.empty(), false);
    }

    NeoForgeItemStackVariableHolder(
            ItemStack itemStack,
            String holderId,
            Function<VariableId, Optional<VariableDefinition>> definitionLookup,
            boolean rejectUnknownDefinitions
    ) {
        this.itemStack = Objects.requireNonNull(itemStack, "itemStack must not be null");
        this.holderId = Objects.requireNonNull(holderId, "holderId must not be null");
        this.definitionLookup = Objects.requireNonNull(definitionLookup, "definitionLookup must not be null");
        this.rejectUnknownDefinitions = rejectUnknownDefinitions;
    }

    @Override
    public HolderType type() {
        return HolderType.ITEM;
    }

    @Override
    public String holderId() {
        return holderId;
    }

    @Override
    public double get(VariableId id) {
        return effectiveRaw(id).orElse(0.0);
    }

    @Override
    public OptionalDouble getRaw(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        CompoundTag variables = customData().getCompound(VARIABLES_KEY);
        String key = id.asString();
        if (!variables.contains(key)) {
            return OptionalDouble.empty();
        }
        double value = variables.getDouble(key);
        return Double.isFinite(value) ? OptionalDouble.of(value) : OptionalDouble.empty();
    }

    @Override
    public double set(VariableId id, double value) {
        Objects.requireNonNull(id, "id must not be null");
        VariableDefinition definition = definitionFor(id);
        double normalised = definition == null ? value : definition.set(value);
        requireFinite(normalised, "value");
        var before=observed(id);
        if(getRaw(id).isEmpty()||getRaw(id).getAsDouble()!=normalised)updateVariables(variables -> variables.putDouble(id.asString(), normalised));
        changed(id,before);
        return normalised;
    }

    @Override
    public double add(VariableId id, double delta) {
        Objects.requireNonNull(id, "id must not be null");
        VariableDefinition definition = definitionFor(id);
        if (definition != null) {
            return set(id, definition.add(getRaw(id).orElse(0), delta));
        }
        requireFinite(delta, "delta");
        double next = getRaw(id).orElse(0) + delta;
        requireFinite(next, "result");
        return set(id, next);
    }

    @Override
    public boolean has(VariableId id) {
        return getRaw(id).isPresent();
    }

    @Override
    public void reset(VariableId id) {
        Objects.requireNonNull(id, "id must not be null");
        VariableDefinition definition = definitionFor(id);
        if (definition == null) {
            removeExplicit(id);
        } else {
            set(id, definition.defaultValue());
        }
    }

    @Override
    public Map<VariableId, Double> snapshot() {
        CompoundTag variables = customData().getCompound(VARIABLES_KEY);
        Map<VariableId, Double> snapshot = new LinkedHashMap<>();
        for (String key : variables.getAllKeys()) {
            try {
                double value = variables.getDouble(key);
                if (Double.isFinite(value)) {
                    snapshot.put(VariableId.parse(key), value);
                }
            } catch (IllegalArgumentException ignored) {
                // A foreign or malformed component key must not corrupt the item.
            }
        }
        return Collections.unmodifiableMap(snapshot);
    }

    @Override public void removeExplicit(VariableId id){
        var before=observed(id);
        try(var batch=VariableChangeJournal.batch()){
            // Removing a binding is one effective change, not a modifier removal followed by a second root.
            CustomData.update(DataComponents.CUSTOM_DATA,itemStack,data->TemporaryModifierData.write(data,com.reality.core.holder.TemporaryModifier.withoutVariable(modifiers(),id)));
            updateVariables(variables->variables.remove(id.toString()));grantSource(id,null);changed(id,before);batch.commit();
        }
    }
    @Override public Map<VariableId,String> grantSources(){var result=new LinkedHashMap<VariableId,String>();var data=customData().getCompound("reality:grant_sources");for(String key:data.getAllKeys())result.put(VariableId.parse(key),data.getString(key));return Map.copyOf(result);}
    @Override public String grantSource(VariableId id){String value=customData().getCompound("reality:grant_sources").getString(id.toString());return value.isEmpty()?null:value;}
    @Override public void grantSource(VariableId id,String source){
        if(source!=null&&(source.isBlank()||source.length()>256||!has(id)))throw new IllegalArgumentException("Invalid temporary item binding");
        CustomData.update(DataComponents.CUSTOM_DATA,itemStack,data->{var sources=data.getCompound("reality:grant_sources");if(source==null)sources.remove(id.toString());else sources.putString(id.toString(),source);if(sources.isEmpty())data.remove("reality:grant_sources");else data.put("reality:grant_sources",sources);});
    }
    public ItemStack itemStack() {
        return itemStack;
    }

    private CompoundTag customData() {
        return itemStack.getOrDefault(DataComponents.CUSTOM_DATA, CustomData.EMPTY).copyTag();
    }

    private void updateVariables(java.util.function.Consumer<CompoundTag> update) {
        CustomData.update(DataComponents.CUSTOM_DATA, itemStack, data -> {
            CompoundTag variables = data.getCompound(VARIABLES_KEY);
            update.accept(variables);
            if (variables.isEmpty()) {
                data.remove(VARIABLES_KEY);
            } else {
                data.put(VARIABLES_KEY, variables);
            }
        });
    }

    private static void requireFinite(double value, String name) {
        if (!Double.isFinite(value)) {
            throw new IllegalArgumentException(name + " must be finite");
        }
    }

    private VariableDefinition definitionFor(VariableId id) {
        Optional<VariableDefinition> definition = definitionLookup.apply(id);
        if (definition.isPresent()) {
            definition.get().domain().require(HolderType.ITEM);
            return definition.get();
        }
        if ("reality".equals(id.namespace()) && "kill_count".equals(id.path())) {
            return new VariableDefinition(id, "Kill Count", com.reality.core.variable.VariableType.INT, 0.0, 1_000_000.0, 0.0, "");
        }
        if (rejectUnknownDefinitions) {
            throw new IllegalArgumentException("No registered variable definition for " + id);
        }
        return null;
    }
}
