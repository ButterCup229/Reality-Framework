package com.reality.neoforge.item.blueprint;

import com.reality.core.creator.content.DefinitionIdentity;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasSequenceBudget;

import com.reality.core.event.EventContext;
import com.reality.core.event.EventType;
import net.minecraft.core.component.DataComponents;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.component.CustomData;
import java.nio.charset.StandardCharsets;
import java.util.*;
import com.reality.neoforge.creator.trigger.BlueprintCausality;
import com.reality.neoforge.creator.trigger.CanvasProgressNbt;

/** Server event-only progress. Planning never writes; effects must succeed before commit. */
public final class BlueprintCombinationRuntime {
    private static final String KEY="reality:canvas_combinations";
    private record Plan(ItemBlueprint definition,Map<UUID,String> signatures,Map<UUID,CanvasBudgetSources.Entry> sources,Set<UUID> funded) {}
    private static final Map<DefinitionIdentity<ItemBlueprint>,Plan> PLANS=new LinkedHashMap<>(16,.75f,true);
    public static void clear(){PLANS.clear();}
    private static Plan plan(ItemBlueprint definition){
        var key=new DefinitionIdentity<>(definition);var previous=PLANS.get(key);if(previous!=null)return previous;
        var signatures=new HashMap<UUID,String>();
        var sources=CanvasBudgetSources.entries(definition.events(),definition.budgets());var funded=new HashSet<UUID>();
        for(var p:definition.events())if(p.id()!=null&&(CanvasBudgetSources.sequential(p,sources)||p.potionInputs()&&definition.budgets().containsKey(p.id())))funded.add(p.id());
        for(var p:definition.events())if(funded.contains(p.id())||p.combination()!=null&&(p.combination().persistent()||p.potionInputs()&&p.changeWatch()!=null)&&!definition.budgets().containsKey(p.id())){
            var binding=p.potionInputs()&&p.id()!=null?definition.budgets().get(p.id()):null;
            signatures.put(p.id(),UUID.nameUUIDFromBytes((p.toString()+(binding==null?"":"|budget:"+binding.privateDefinition())).getBytes(StandardCharsets.UTF_8)).toString());
        }
        var next=new Plan(definition,Map.copyOf(signatures),sources,Set.copyOf(funded));PLANS.put(key,next);
        if(PLANS.size()>128)PLANS.remove(PLANS.keySet().iterator().next());return next;
    }
    public static final class Pending {
        private final ItemStack stack;
        private final Set<UUID> ready;
        private final Map<String,CompoundTag> updates;
        private final Set<UUID> retained;
        private final BlueprintDeferredRuntime.SequenceChanges waits;
        private final com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner funding;
        private final Set<UUID> managed;
        private final Map<UUID,Integer> priorities;
        private final CompoundTag originalRows;
        public final BlueprintCausality causality;
        private boolean committed;
        private Pending(ItemStack stack,Set<UUID> ready,Map<String,CompoundTag> updates,Set<UUID> retained,BlueprintDeferredRuntime.SequenceChanges waits,com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner funding,Set<UUID> managed,Map<UUID,Integer> priorities,BlueprintCausality causality){this.stack=stack;this.ready=Set.copyOf(ready);this.updates=updates;this.retained=retained;this.waits=waits;this.funding=funding;this.managed=managed;this.priorities=Map.copyOf(priorities);this.causality=causality;originalRows=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound(KEY).copy();}
        public boolean current(){return originalRows.equals(stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound(KEY));}
        public boolean allows(CanvasEventProgram p){return managed.contains(p.id())?ready.contains(p.id()):p.combination()==null||!p.combination().persistent()||ready.contains(p.id());}
        public Set<UUID> managed(){return managed;}
        public Map<UUID,Integer> priorities(){return priorities;}
        public com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner funding(){return funding;}
        public void commit(){
            if(committed)return;if(!current())throw new IllegalStateException("物品组合进度已变化，未覆盖原数据");committed=true;if(updates.isEmpty())return;
            waits.commit(()->CustomData.update(DataComponents.CUSTOM_DATA,stack,data->{
                var rows=data.getCompound(KEY);
                for(String key:new HashSet<>(rows.getAllKeys()))if(retained.stream().noneMatch(id->id.toString().equals(key)||key.startsWith(id+":")))rows.remove(key);
                updates.forEach(rows::put);data.put(KEY,rows);
            }));
        }
    }
    public static Pending prepare(ItemStack stack,ItemBlueprint definition,UUID owner,EventContext event,StudioDataInput.Context input){
        return prepare(stack,definition,owner,event,input instanceof BlueprintContext actual?actual:null,input);
    }
    public static Pending prepare(ItemStack stack,ItemBlueprint definition,UUID owner,EventContext event,BlueprintContext actual,StudioDataInput.Context input){
        return prepare(stack,definition,owner,event,actual,input,p->true);
    }
    static Pending prepare(ItemStack stack,ItemBlueprint definition,UUID owner,EventContext event,BlueprintContext actual,StudioDataInput.Context input,java.util.function.Predicate<CanvasEventProgram> eligible){
        return prepare(stack,definition,owner,List.of(event),actual,input,eligible);
    }
    static Pending prepare(ItemStack stack,ItemBlueprint definition,UUID owner,List<EventContext> events,BlueprintContext actual,StudioDataInput.Context input,java.util.function.Predicate<CanvasEventProgram> eligible){
        var plan=plan(definition);var ready=new HashSet<UUID>();var updates=new HashMap<String,CompoundTag>();
        var clocks=plan.funded().isEmpty()||actual==null?Map.<UUID,com.reality.common.creator.trigger.CanvasTimeBudgetRuntime>of():BlueprintItemTimeBudgets.runtimes(stack,actual.runtimeLevel(),definition);
        var funding=new com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner(events.getFirst().gameTime(),clocks::get);var priorities=new HashMap<UUID,Integer>();
        var causality=new BlueprintCausality();var waits=new BlueprintDeferredRuntime.SequenceChanges();var pending=new Pending(stack,ready,updates,plan.signatures().keySet(),waits,funding,plan.funded(),priorities,causality);
        if(stack.getCount()!=1||plan.signatures().isEmpty())return pending;
        var rows=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound(KEY);
        for(var p:definition.events()){
            boolean funded=plan.funded().contains(p.id());if(p.id()!=null&&definition.budgets().containsKey(p.id())&&!funded)continue;
            var combination=p.combination();
            for(var event:events){
            if(ready.contains(p.id()))break;
            String token=event.deduplicationKey().map(k->UUID.nameUUIDFromBytes((event.eventType()+":"+k).getBytes(StandardCharsets.UTF_8)).toString()).orElse(null);
            if(!eligible.test(p)||!funded&&(combination==null||!combination.persistent()&&!(p.potionInputs()&&p.changeWatch()!=null))||!p.owner().equals(owner)||!BlueprintFunctionRuntime.acceptsInput(p,event)||p.timeWindow()!=null&&(actual==null||!actual.acceptsTime(p)))continue;
            UUID participant=actual==null?null:actual.runtimeActorId();
            boolean personal=funded||p.changeWatch()!=null||combination!=null&&combination.requiresParticipant();
            if(personal&&participant==null)continue;
            if(p.delay()!=null&&(actual==null?BlueprintDeferredRuntime.waiting(stack,p.id()):BlueprintDeferredRuntime.waiting(actual,p.id())))continue;
            var potionTarget=actual==null?null:actual.runtimePotionTarget();
            // Ordinary non-budget combinations need the same participant isolation as
            // funded steps. The old unowned row is retained but never attributed to A or B.
            String base=p.id()+":potion:"+participant+":",key=p.potionInputs()?base+(potionTarget==null?"pending":potionTarget.getUUID()):p.id()+(personal?":"+participant:""),signature=plan.signatures().get(p.id());var row=updates.getOrDefault(key,rows.getCompound(key));
            // Pre-delivery real inputs can seed each newly hit recipient, but a recipient's
            // later pulses are never copied to another one. A completed lane is retained.
            boolean seeded=p.potionInputs()&&potionTarget!=null&&!rows.contains(key)&&!updates.containsKey(key);if(seeded)row=rows.getCompound(base+"pending");
            var previous=signature.equals(row.getString("configuration"))?new CanvasEventCombination.State(row.getLong("mask"),row.getInt("cursor"),row.contains("start")?row.getLong("start"):null,row.getLong("time"),row.contains("token")?row.getString("token"):null,row.contains("ready")?row.getLong("ready"):null):CanvasEventCombination.State.empty();
            if(signature.equals(row.getString("configuration")))previous=CanvasProgressNbt.read(row,previous);
            var source=p.sequence()!=null&&p.sequence().stages().stream().anyMatch(s->s.cancellation()!=null)&&actual!=null?BlueprintDeferredRuntime.sequenceSource(actual,definition,p):null;
            var gate=source==null?new BlueprintDeferredRuntime.SequenceGate(false,previous):BlueprintDeferredRuntime.sequenceGate(seeded?BlueprintDeferredRuntime.sequenceSource(actual,definition,p,false):source,p,previous);if(gate.blocked())continue;
            var causalKey=BlueprintEventTransaction.key(p,BlueprintStacks.eventIdentity(stack),participant,potionTarget==null?null:potionTarget.getUUID());
            if(causality.blocked(p,event.gameTime(),gate.state(),causalKey))continue;
            long day=actual!=null?actual.eventDayTime():event.gameTime();CanvasEventCombination.Step step;
            if(funded&&p.sequence()!=null){var result=funding.advance(p,event.eventType(),day,token,gate.state(),input,participant);step=result.step();if(step.fire())priorities.put(p.id(),result.priority());}
            else if(funded){
                var b=new CanvasSequenceBudget(p.id(),plan.sources().get(p.id()).binding());Integer priority=p.triggerPriority(input);
                if(priority==null||!funding.canAfford(b,participant)||token!=null&&token.equals(previous.lastToken()))continue;
                step=combination==null?new CanvasEventCombination.Step(true,new CanvasEventCombination.State(0,0,null,event.gameTime(),token)):p.advanceCombination(event.eventType(),event.gameTime(),day,token,gate.state(),input);
                if(step.fire()){funding.accept(b,participant);priorities.put(p.id(),priority);}
            }else step=p.advanceCombination(event.eventType(),event.gameTime(),day,token,gate.state(),input);
            step=causality.advance(p,event.eventType(),event.gameTime(),gate.state(),step,input,causalKey);
            if(step.fire())ready.add(p.id());
            if(!step.next().equals(previous)){
                if(source!=null)waits.advance(source,p,seeded?new CanvasEventCombination.State(previous.mask(),previous.cursor(),previous.started(),previous.time(),previous.lastToken()):previous,step.next(),input);
                var state=step.next();var next=new CompoundTag();next.putString("configuration",signature);next.putLong("mask",state.mask());next.putInt("cursor",state.cursor());next.putLong("time",state.time());
                if(state.started()!=null)next.putLong("start",state.started());if(state.lastToken()!=null)next.putString("token",state.lastToken());if(state.readyAt()!=null)next.putLong("ready",state.readyAt());
                CanvasProgressNbt.write(next,state);
                if(p.potionInputs()&&potionTarget!=null){next.putUUID("potion_target",potionTarget.getUUID());next.putBoolean("potion_player",potionTarget instanceof net.minecraft.server.level.ServerPlayer);if(participant!=null)next.putUUID("potion_actor",participant);}
                updates.put(key,next);
            }
            }
        }
        if(rows.size()+updates.keySet().stream().filter(k->!rows.contains(k)).count()>4096)throw new IllegalStateException("物品组合参与者记录超过安全容量，未覆盖原数据");
        return new Pending(stack,ready,updates,plan.signatures().keySet(),waits,funding,plan.funded(),priorities,causality);
    }
    record PotionTarget(UUID id,boolean player){}
    static Set<PotionTarget> potionTargets(ItemStack stack,ItemBlueprint definition,UUID actor){
        var known=plan(definition).signatures();var targets=new LinkedHashSet<PotionTarget>();var rows=stack.getOrDefault(DataComponents.CUSTOM_DATA,CustomData.EMPTY).getUnsafe().getCompound(KEY);
        for(String key:rows.getAllKeys()){int split=key.indexOf(":potion:");if(split<0)continue;UUID id;try{id=UUID.fromString(key.substring(0,split));}catch(IllegalArgumentException invalid){continue;}
            var row=rows.getCompound(key);if(!Objects.equals(known.get(id),row.getString("configuration"))||!row.hasUUID("potion_target")||!Objects.equals(actor,row.hasUUID("potion_actor")?row.getUUID("potion_actor"):null))continue;
            targets.add(new PotionTarget(row.getUUID("potion_target"),row.getBoolean("potion_player")));
        }return Set.copyOf(targets);
    }
    /** ALL keeps one accepted occurrence, not a timestamp/token rewrite for every later clock
     * pulse. Let the core normalize expiry/rollback first; any real reset or ordered input still
     * persists normally. The physical timer separately records its due observation. */
    static CanvasEventCombination.Step advance(CanvasEventCombination combination,EventType event,long now,String token,CanvasEventCombination.State previous){
        return event==EventType.INTERVAL?combination.stepClock(now,token,previous):combination.step(event,now,token,previous);
    }
    private BlueprintCombinationRuntime(){}
}
