package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import com.reality.neoforge.RealityMod;
import com.reality.neoforge.client.state.*;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.Tag;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import net.minecraft.world.level.Level;
import java.util.*;

/** Pure reads. Building a visual context must not give values, assign identities or execute actions. */
public final class BlueprintContext implements com.reality.core.creator.trigger.CanvasBudgetView.Selection {
    private final ItemStack stack;
    private final com.reality.core.creator.content.ItemBlueprint definition;
    private final Level level;
    private final long eventDayTime;
    private final Player player;
    private final OptionalDouble inputKey;
    private net.minecraft.world.entity.Entity carrier;
    private net.minecraft.world.entity.LivingEntity potionTarget;
    private UUID potionActor;
    private boolean potionSource;
    /** The adapter owns a verified hit receipt or a still-live cloud payload. */
    BlueprintContext withPotionSource(java.util.function.BooleanSupplier current){potionSource=true;return withSourceGuard(current);}
    boolean potionSource(){return potionSource;}
    public BlueprintContext withPotionTarget(net.minecraft.world.entity.LivingEntity target){potionTarget=Objects.requireNonNull(target);return withPosition("target",target);}
    public BlueprintContext withPotionTarget(net.minecraft.world.entity.LivingEntity target,UUID actor){potionActor=actor;return withPotionTarget(target);}
    net.minecraft.world.entity.LivingEntity runtimePotionTarget(){return potionTarget;}
    UUID runtimeActorId(){return potionActor!=null?potionActor:runtimeActor()==null?null:runtimeActor().getUUID();}
    private ItemStack eventStack;
    private boolean completedUse,consumedUse;
    private java.util.function.BooleanSupplier completionCurrent=()->true;
    private java.util.function.BooleanSupplier eventCurrent=()->true;
    public BlueprintContext withSourceGuard(java.util.function.BooleanSupplier guard){eventCurrent=Objects.requireNonNull(guard);return this;}
    /** A verified native finish is an event from the used form, even after its last
     * item is consumed. Keep its input snapshot, but never expose a writable ghost self. */
    public BlueprintContext withCompletedUse(boolean consumed,java.util.function.BooleanSupplier stillCurrent){
        return withCompletedAction(consumed,stillCurrent);
    }
    /** Successful native use, placement or mining owns this completion. A destroyed
     * source is readable evidence of that action, not a new writable physical item. */
    public BlueprintContext withCompletedAction(boolean consumed,java.util.function.BooleanSupplier stillCurrent){
        completedUse=true;consumedUse=consumed;completionCurrent=Objects.requireNonNull(stillCurrent);return this;
    }
    boolean completedUse(){return completedUse;}
    boolean consumedUse(){return consumedUse;}
    private String equipmentSlot;
    private Set<UUID> eventSources=Set.of();
    public BlueprintContext withEventSources(Set<UUID> sources){eventSources=Set.copyOf(sources);return this;}
    @Override public boolean eventSource(UUID id){return eventSources.contains(id);}
    public BlueprintContext withEquipmentSlot(String slot){equipmentSlot=slot;return this;}
    private com.reality.core.creator.content.ItemBlueprint.Form form=com.reality.core.creator.content.ItemBlueprint.Form.HELD;
    public BlueprintContext withForm(com.reality.core.creator.content.ItemBlueprint.Form value){form=Objects.requireNonNull(value);return this;}
    ItemStack runtimeStack(){return eventStack==null?stack:eventStack;}
    com.reality.core.creator.content.ItemBlueprint.Form runtimeForm(){return form;}
    /** Preserve the captured input values but commit progress only to the settled physical stack. */
    public BlueprintContext withRuntimeStack(ItemStack actual){eventStack=Objects.requireNonNull(actual);return this;}
    Level runtimeLevel(){return level;}
    long eventDayTime(){return eventDayTime;}
    public boolean acceptsTime(com.reality.core.creator.trigger.CanvasEventProgram program){return program.timeWindow()==null||level!=null&&program.acceptsTime(eventDayTime);}
    ServerPlayer runtimeActor(){return player instanceof ServerPlayer p?p:null;}
    net.minecraft.world.entity.Entity runtimeCarrier(){return carrier==null?player:carrier;}
    public BlueprintDeferredRuntime.Pending prepareDeferred(com.reality.core.creator.content.ItemBlueprint definition,UUID owner,com.reality.core.event.EventContext event,java.util.function.Predicate<com.reality.core.creator.trigger.CanvasEventProgram> ready,Map<UUID,Integer> paid){return BlueprintDeferredRuntime.prepare(this,definition,owner,event,ready,paid);}
    public BlueprintDeferredRuntime.Pending prepareDeferred(com.reality.core.creator.content.ItemBlueprint definition,UUID owner,com.reality.core.event.EventContext event,java.util.function.Predicate<com.reality.core.creator.trigger.CanvasEventProgram> ready,Map<UUID,Integer> paid,StudioDataInput.Context roles){return BlueprintDeferredRuntime.prepare(this,definition,owner,event,ready,paid,roles);}
    public com.reality.common.creator.trigger.CanvasItemBudgetPlanner.Planned prepareEffects(com.reality.core.creator.content.ItemBlueprint item,UUID owner,com.reality.core.event.EventContext event,StudioDataInput.Context input,
            com.reality.common.creator.effect.CanvasEffectEngine.Holders holders,java.util.function.Function<VariableId,Optional<com.reality.core.variable.VariableDefinition>> definitions,java.util.function.Predicate<com.reality.core.creator.trigger.CanvasEventProgram> accepts,BlueprintCombinationRuntime.Pending combinations){
        return prepareEffects(item,owner,List.of(event),input,holders,definitions,accepts,combinations);
    }
    com.reality.common.creator.trigger.CanvasItemBudgetPlanner.Planned prepareEffects(com.reality.core.creator.content.ItemBlueprint item,UUID owner,List<com.reality.core.event.EventContext> events,StudioDataInput.Context input,
            com.reality.common.creator.effect.CanvasEffectEngine.Holders holders,java.util.function.Function<VariableId,Optional<com.reality.core.variable.VariableDefinition>> definitions,java.util.function.Predicate<com.reality.core.creator.trigger.CanvasEventProgram> accepts,BlueprintCombinationRuntime.Pending combinations){
        // An actual completed consumption may already have an empty result stack. The captured
        // source is still that event's original single item, never a search for a replacement.
        var clocks=item.budgets().isEmpty()?Map.<UUID,com.reality.common.creator.trigger.CanvasTimeBudgetRuntime>of():BlueprintItemTimeBudgets.runtimes(stack,level,item);
        var tokens=new EnumMap<com.reality.core.event.EventType,String>(com.reality.core.event.EventType.class);
        for(var event:events)tokens.put(event.eventType(),UUID.nameUUIDFromBytes((event.eventType()+":"+event.deduplicationKey().orElseGet(()->UUID.randomUUID().toString())).getBytes(java.nio.charset.StandardCharsets.UTF_8)).toString());
        return com.reality.common.creator.trigger.CanvasItemBudgetPlanner.prepare(item,owner,events.stream().map(com.reality.core.event.EventContext::eventType).toList(),runtimeActorId(),level.getServer().overworld().getGameTime(),input,holders,definitions,
                p->accepts.test(p)&&(p.delay()==null||!BlueprintDeferredRuntime.waiting(this,p.id())),clocks,tokens::get,combinations==null?null:combinations.funding(),combinations==null?Set.of():combinations.managed(),combinations==null?Map.of():combinations.priorities());
    }
    private final Map<String,com.reality.core.creator.trigger.CanvasRegion.Position> positions=new HashMap<>();
    private final Map<String,net.minecraft.world.entity.Entity> positionEntities=new HashMap<>();
    /** Re-read live inputs for the original roles; do not borrow the item's new holder. */
    BlueprintContext fresh(List<StudioDataInput> references){
        var fresh=new BlueprintContext(runtimeStack(),level,player,references).withForm(form).withEventSources(eventSources);
        fresh.equipmentSlot=equipmentSlot;fresh.potionActor=potionActor;fresh.potionTarget=potionTarget;fresh.potionSource=potionSource;fresh.carrier=carrier;fresh.positions.putAll(positions);
        fresh.completedUse=completedUse;fresh.consumedUse=consumedUse;fresh.completionCurrent=completionCurrent;fresh.eventCurrent=eventCurrent;
        positionEntities.forEach(fresh::withPosition);
        return fresh;
    }
    boolean currentSource(com.reality.core.creator.content.ItemBlueprint item){
        if(level==null||level.isClientSide()||level.getServer()==null)return false;
        if(!eventCurrent.getAsBoolean())return false;
        var actor=runtimeActor();if(actor!=null&&(actor.isRemoved()||level.getServer().getPlayerList().getPlayer(actor.getUUID())!=actor||actor.level()!=level))return false;
        var target=positionEntities.get("target");
        if(target!=null&&(target.isRemoved()||target.level()!=level||target instanceof ServerPlayer p&&level.getServer().getPlayerList().getPlayer(p.getUUID())!=p))return false;
        if(completedUse&&!completionCurrent.getAsBoolean())return false;
        if(consumedUse)return actor!=null&&Objects.equals(BlueprintItem.definition(stack,level).orElse(null),item);
        if(potionTarget!=null&&potionTarget.isRemoved())return false;
        var actual=runtimeStack();var source=runtimeCarrier();
        if(!actual.isEmpty()){
            if(!Objects.equals(BlueprintItem.definition(actual,level).orElse(null),item))return false;
            if(potionSource)return potionTarget!=null;
            if(source instanceof net.minecraft.world.entity.item.ItemEntity dropped)return !dropped.isRemoved()&&dropped.getItem()==actual&&dropped.level()==level;
            if(source instanceof Player owner)return BlueprintStacks.findOwnedInstance(owner,actual)==actual;
            if(source instanceof net.minecraft.world.entity.LivingEntity living){if(living.isRemoved())return false;for(var slot:net.minecraft.world.entity.EquipmentSlot.values())if(living.getItemBySlot(slot)==actual)return true;return false;}
            return false;
        }
        // Only the explicit completed-action receipt above can authorize a missing source.
        // Destruction while an ordinary immediate worker runs is not completed consumption.
        return false;
    }
    private final Map<VariableDomain,Map<String,Double>> values=new EnumMap<>(VariableDomain.class);
    private final Map<String,OptionalDouble> timers=new HashMap<>();
    private final Map<String,OptionalDouble> playerForms=new HashMap<>();
    public BlueprintContext(ItemStack stack,Level level,Player player){
        this.stack=stack;this.level=level;this.player=player;this.inputKey=com.reality.neoforge.creator.player.PlayerInputEvents.currentKey(player);this.eventDayTime=level==null?0:level.getDayTime();this.definition=BlueprintItem.definition(stack,level).orElse(null);
        var item=new LinkedHashMap<String,Double>();
        var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).copyTag().getCompound("reality:variables");
        for(String key:data.getAllKeys())if(data.contains(key,Tag.TAG_ANY_NUMERIC)&&Double.isFinite(data.getDouble(key)))item.put(key,com.reality.neoforge.holder.TemporaryModifierData.value(stack,VariableId.parse(key),data.getDouble(key),level==null?0:level.getGameTime()));
        values.put(VariableDomain.ITEM,Map.copyOf(item));
        if(level!=null&&level.isClientSide()){
            values.put(VariableDomain.WORLD,ClientBlueprintWorldValues.snapshot());
            var own=new LinkedHashMap<String,Double>();
            if(player!=null)for(var def:ClientVariableDefinitionCache.getInstance().all())
                if(def.domain()==VariableDomain.PLAYER||def.domain()==VariableDomain.LEGACY)
                    ClientObserverStateCache.getInstance().getRaw(def.id()).ifPresent(value->own.put(def.id().toString(),value));
            values.put(VariableDomain.PLAYER,Map.copyOf(own));
        }else if(level!=null){
            var bridge=RealityMod.getInstance().getHolderBridge();
            if(bridge!=null){
                values.put(VariableDomain.WORLD,strings(bridge.ofLevel(level).effectiveSnapshot()));
                // ofPlayer() applies auto-bindings; a read-only condition must never grant values.
                if(player instanceof ServerPlayer serverPlayer){
                    var manager=RealityMod.getInstance().getPlayerStateManager();
                    if(manager!=null&&manager.getPlayerStateService()!=null)manager.getPlayerStateService().get(serverPlayer.getUUID())
                            .ifPresent(state->values.put(VariableDomain.PLAYER,strings(state.effectiveSnapshot())));
                }
            }
        }
    }
    /** Rendering reads only dependencies. No complete registry scan or whole-holder snapshot. */
    public BlueprintContext(ItemStack stack,Level level,Player player,List<StudioDataInput> references){
        this.stack=stack;this.level=level;this.player=player;this.inputKey=com.reality.neoforge.creator.player.PlayerInputEvents.currentKey(player);this.eventDayTime=level==null?0:level.getDayTime();this.definition=BlueprintItem.definition(stack,level).orElse(null);
        for(var ref:references)if(ref.kind()==StudioDataInput.Kind.VARIABLE&&ref.role()!=StudioDataInput.Role.TARGET){
            var domain=ref.source();var bag=values.computeIfAbsent(domain,k->new HashMap<>());String key=ref.key();
            if(bag.containsKey(key))continue;Double value=null;
            if(domain==VariableDomain.ITEM){var data=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound("reality:variables");if(data.contains(key,Tag.TAG_ANY_NUMERIC))value=com.reality.neoforge.holder.TemporaryModifierData.value(stack,VariableId.parse(key),data.getDouble(key),level==null?0:level.getGameTime());}
            else if(level!=null&&level.isClientSide()){
                if(domain==VariableDomain.WORLD)value=ClientBlueprintWorldValues.snapshot().get(key);
                else if(domain==VariableDomain.PLAYER&&player!=null){var raw=ClientObserverStateCache.getInstance().getRaw(VariableId.parse(key));if(raw.isPresent())value=raw.getAsDouble();}
            }
            else if(level!=null){
                var mod=RealityMod.getInstance();var id=VariableId.parse(key);java.util.OptionalDouble raw=java.util.OptionalDouble.empty();
                if(domain==VariableDomain.WORLD&&mod.getHolderBridge()!=null)raw=mod.getHolderBridge().ofLevel(level).effectiveRaw(id);
                else if(domain==VariableDomain.PLAYER&&player instanceof ServerPlayer p&&mod.getPlayerStateManager().getPlayerStateService()!=null){var state=mod.getPlayerStateManager().getPlayerStateService().get(p.getUUID());if(state.isPresent())raw=state.get().effectiveRaw(id);}
                if(raw.isPresent())value=raw.getAsDouble();
            }
            if(value!=null&&Double.isFinite(value))bag.put(key,value);
        }
    }
    private static Map<String,Double> strings(Map<VariableId,Double> values){var result=new LinkedHashMap<String,Double>();values.forEach((key,value)->result.put(key.toString(),value));return Map.copyOf(result);}
    /** Resolve from this event's exact stack, never search inventory for another matching definition. */
    public Optional<com.reality.core.creator.content.ItemBlueprint> definition(){return Optional.ofNullable(definition);}
    public Optional<UUID> blueprintId(){return definition().map(com.reality.core.creator.content.ItemBlueprint::id);}
    public boolean readyForItemEvents(){return definition().map(d->!d.requiresIndividual()||stack.getCount()==1).orElse(false);}
    public BlueprintCombinationRuntime.Pending prepareCombinations(com.reality.core.creator.content.ItemBlueprint definition,UUID owner,com.reality.core.event.EventContext event){
        if(level==null||level.isClientSide())throw new IllegalStateException("组合进度只能由服务端实际事件推进");
        return BlueprintCombinationRuntime.prepare(runtimeStack(),definition,owner,event,this);
    }
    public BlueprintCombinationRuntime.Pending prepareCombinations(com.reality.core.creator.content.ItemBlueprint definition,UUID owner,com.reality.core.event.EventContext event,StudioDataInput.Context roles){return BlueprintCombinationRuntime.prepare(runtimeStack(),definition,owner,event,this,roles);}
    public String eventState() {
        if(level==null)return null;
        return definition().map(d->{var state=d.resolve(this,form).stateId();return state==null?"default":state.toString();}).orElse(null);
    }
    public BlueprintContext withPosition(String subject,net.minecraft.world.entity.Entity entity){
        if(subject.equals("self"))carrier=entity;
        if(entity!=null){positions.put(subject,new com.reality.core.creator.trigger.CanvasRegion.Position(entity.getX(),entity.getY(),entity.getZ(),entity.level().dimension().location().toString()));positionEntities.put(subject,entity);}
        return this;
    }
    public BlueprintContext withPosition(String subject,com.reality.core.creator.trigger.CanvasRegion.Position position){
        if(position!=null){positions.put(subject,position);positionEntities.remove(subject);}return this;
    }
    @Override public com.reality.core.creator.trigger.CanvasRegion.Position position(String subject){
        if(positions.containsKey(subject))return positions.get(subject);
        if(player==null||level==null||!(java.util.Set.of("actor","observer").contains(subject)||subject.equals("self")&&!stack.isEmpty()))return null;
        return new com.reality.core.creator.trigger.CanvasRegion.Position(player.getX(),player.getY(),player.getZ(),player.level().dimension().location().toString());
    }
    @Override public boolean available(VariableDomain source){return switch(source){case PLAYER->player!=null;case WORLD->level!=null;case ITEM->!stack.isEmpty();default->false;};}
    @Override public OptionalDouble variable(VariableDomain source,VariableId id){var value=values.getOrDefault(source,Map.of()).get(id.toString());return value==null?OptionalDouble.empty():OptionalDouble.of(value);}
    // This context's player is the actual viewer for visual selection; event role snapshots
    // are built independently from EventContext and never infer a target from this viewer.
    @Override public boolean available(StudioDataInput.Subject source){return source.role()!=StudioDataInput.Role.TARGET&&available(source.domain());}
    @Override public OptionalDouble variable(StudioDataInput.Subject source,VariableId id){return available(source)?variable(source.domain(),id):OptionalDouble.empty();}
    @Override public OptionalDouble builtin(StudioDataInput.Subject source,String key){
        var target=potionTarget!=null?potionTarget:positionEntities.get("target") instanceof net.minecraft.world.entity.LivingEntity living?living:null;
        if(source.role()==StudioDataInput.Role.TARGET&&target!=null&&source.domain()==(target instanceof Player?VariableDomain.PLAYER:VariableDomain.ENTITY)){
            Double value=switch(key){case "health"->(double)target.getHealth();case "max_health"->(double)target.getMaxHealth();case "food"->target instanceof Player p?(double)p.getFoodData().getFoodLevel():null;case "saturation"->target instanceof Player p?(double)p.getFoodData().getSaturationLevel():null;default->null;};
            return value==null?OptionalDouble.empty():OptionalDouble.of(value);
        }
        return available(source)?builtin(source.domain(),key):OptionalDouble.empty();
    }
    @Override public OptionalDouble timer(StudioDataInput.Subject source,VariableId id){
        if(definition==null||level==null||level.isClientSide()||!available(source))return OptionalDouble.empty();
        var binding=definition.budgets().values().stream().filter(b->b.id().equals(id.toString())).findFirst().orElse(null);
        if(binding==null||(binding.value().scope().equals("player")?source.domain()!=VariableDomain.PLAYER:source.domain()!=VariableDomain.ITEM))return OptionalDouble.empty();
        return timers.computeIfAbsent(id.toString(),key->BlueprintItemTimeBudgets.read(stack,level,definition,player==null?null:player.getUUID(),key));
    }
    @Override public com.reality.core.creator.content.ItemBlueprint.Resolved selectedObject(com.reality.core.creator.trigger.CanvasItemProgram canvas,String title,String description){
        if(level==null||!level.isClientSide()||definition==null)return com.reality.core.creator.trigger.CanvasBudgetView.pending(title,description);
        var selectedForm=canvas==definition.ground()?com.reality.core.creator.content.ItemBlueprint.Form.GROUND:com.reality.core.creator.content.ItemBlueprint.Form.HELD;
        return com.reality.neoforge.client.state.ClientItemBudgetViews.resolve(stack,definition,selectedForm,level.dimension().location().toString());
    }
    @Override public OptionalDouble builtin(VariableDomain source,String key){
        if(!available(source))return OptionalDouble.empty();
        if(source==VariableDomain.PLAYER&&key.equals(com.reality.core.creator.trigger.CanvasInputKeys.INPUT))return inputKey;
        if(source==VariableDomain.PLAYER&&key.startsWith(com.reality.core.creator.player.CanvasPlayerObjects.PREFIX)&&player instanceof ServerPlayer actual)
            return playerForms.computeIfAbsent(key,k->com.reality.neoforge.creator.player.PlayerObjectRuntime.read(actual,k));
        if(source==VariableDomain.ITEM&&key.startsWith(com.reality.core.creator.content.CanvasObjectStage.PREFIX))return com.reality.neoforge.holder.ObjectStageData.read(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe(),key);
        if(key.startsWith(com.reality.core.creator.trigger.CanvasTriggerQuota.PREFIX))return com.reality.neoforge.creator.trigger.TriggerQuotaService.read(level.getServer(),key,source==VariableDomain.PLAYER&&player!=null?player.getUUID():null);
        if(source==VariableDomain.PLAYER&&key.startsWith(com.reality.core.creator.player.PlayerIdentity.INPUT_PREFIX))return com.reality.core.creator.player.PlayerIdentity.read(key,player.getUUID(),player.getGameProfile().getName());
        if(source==VariableDomain.ITEM&&key.equals("equipment_active"))return OptionalDouble.of(equipmentSlot!=null&&level!=null&&definition().map(d->d.resolve(this).capabilities().equipment()).filter(e->e.activeIn(equipmentSlot)).isPresent()?1:0);
        Double value=switch(source){
            case PLAYER->switch(key){case "health"->(double)player.getHealth();case "max_health"->(double)player.getMaxHealth();case "food"->(double)player.getFoodData().getFoodLevel();case "saturation"->(double)player.getFoodData().getSaturationLevel();case "experience_level"->(double)player.experienceLevel;case "sneaking"->player.isShiftKeyDown()?1d:0d;case "sprinting"->player.isSprinting()?1d:0d;default->null;};
            case WORLD->switch(key){case "day_time"->(double)Math.floorMod(level.getDayTime(),24000);case "game_time"->(double)level.getGameTime();case "raining"->level.isRaining()?1d:0d;case "thundering"->level.isThundering()?1d:0d;default->null;};
            case ITEM->switch(key){case "count"->(double)stack.getCount();case "damage"->(double)stack.getDamageValue();case "max_damage"->(double)stack.getMaxDamage();default->null;};
            default->null;
        };
        return value==null?OptionalDouble.empty():OptionalDouble.of(value);
    }
}
