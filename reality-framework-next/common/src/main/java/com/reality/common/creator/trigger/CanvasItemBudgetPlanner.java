package com.reality.common.creator.trigger;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.CanvasRandomContext;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasScriptOutput;
import com.reality.core.creator.trigger.CanvasConditionGates;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasSequenceBudget;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;

import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import java.util.*;
import java.util.function.*;

/** One funded physical action, one combined debit/progress/output plan. No underfunded clicks.
 * Paid delays are returned to the platform for its existing durable original-item queue.
 * Conditions before the trigger see funded credit; conditions after it see the planned debit.
 * All branches share an output-card de-duplication pass, including ordinary ungated branches. */
public final class CanvasItemBudgetPlanner {
    private CanvasItemBudgetPlanner(){}
    public record Planned(List<CanvasEffectEngine.Write> writes,Map<UUID,Integer> delayed,List<CanvasScriptOutput> outputs,
            Function<List<List<CanvasEventProgram.Effect>>,List<CanvasEffectEngine.Write>> settlement){
        public Planned(List<CanvasEffectEngine.Write> writes,Map<UUID,Integer> delayed){this(writes,delayed,List.of(),null);}
        public Planned{writes=List.copyOf(writes);delayed=Map.copyOf(delayed);outputs=List.copyOf(outputs);}
        public boolean scripted(){return outputs.stream().anyMatch(o->!o.evaluation().scripts().isEmpty());}
        @Override public List<CanvasEffectEngine.Write> writes(){if(scripted())throw new IllegalStateException("代码提案尚未齐全，不能提交普通效果或扣款");return writes;}
        public List<CanvasEffectEngine.Write> resolve(List<List<CanvasEventProgram.Effect>> effects){
            if(settlement==null)throw new IllegalStateException("此计划没有异步输出");
            if(effects.size()!=outputs.size())throw new IllegalArgumentException("代码结算缺少输出上下文");
            return List.copyOf(settlement.apply(effects.stream().map(List::copyOf).toList()));
        }
    }
    public static List<CanvasEffectEngine.Write> plan(ItemBlueprint item,UUID owner,EventType event,
            UUID actor,long now,StudioDataInput.Context input,CanvasEffectEngine.Holders holders,
            Function<VariableId,Optional<VariableDefinition>> definitions,Predicate<CanvasEventProgram> accepts,
            Map<UUID,CanvasTimeBudgetRuntime> runtimes){
        return plan(item,owner,event,actor,now,input,holders,definitions,accepts,runtimes,UUID.randomUUID().toString());
    }
    public static List<CanvasEffectEngine.Write> plan(ItemBlueprint item,UUID owner,EventType event,
            UUID actor,long now,StudioDataInput.Context input,CanvasEffectEngine.Holders holders,
            Function<VariableId,Optional<VariableDefinition>> definitions,Predicate<CanvasEventProgram> accepts,
            Map<UUID,CanvasTimeBudgetRuntime> runtimes,String token){
        return prepare(item,owner,event,actor,now,input,holders,definitions,p->p.delay()==null&&accepts.test(p),runtimes,token).writes();
    }
    /** Planning is pure. The platform commits these debit/progress writes with its durable
     * original-item delay queue, restoring them if that queue refuses the additions. */
    public static Planned prepare(ItemBlueprint item,UUID owner,EventType event,
            UUID actor,long now,StudioDataInput.Context input,CanvasEffectEngine.Holders holders,
            Function<VariableId,Optional<VariableDefinition>> definitions,Predicate<CanvasEventProgram> accepts,
            Map<UUID,CanvasTimeBudgetRuntime> runtimes,String token){
        return prepare(item,owner,event,actor,now,input,holders,definitions,accepts,runtimes,token,null,Set.of(),Map.of());
    }
    public static Planned prepare(ItemBlueprint item,UUID owner,EventType event,
            UUID actor,long now,StudioDataInput.Context input,CanvasEffectEngine.Holders holders,
            Function<VariableId,Optional<VariableDefinition>> definitions,Predicate<CanvasEventProgram> accepts,
            Map<UUID,CanvasTimeBudgetRuntime> runtimes,String token,CanvasSequenceBudgetPlanner funding,
            Set<UUID> managed,Map<UUID,Integer> priorities){
        return prepare(item,owner,List.of(event),actor,now,input,holders,definitions,accepts,runtimes,ignored->token,funding,managed,priorities);
    }
    public static Planned prepare(ItemBlueprint item,UUID owner,List<EventType> events,
            UUID actor,long now,StudioDataInput.Context input,CanvasEffectEngine.Holders holders,
            Function<VariableId,Optional<VariableDefinition>> definitions,Predicate<CanvasEventProgram> accepts,
            Map<UUID,CanvasTimeBudgetRuntime> runtimes,Function<EventType,String> tokens,CanvasSequenceBudgetPlanner funding,
            Set<UUID> managed,Map<UUID,Integer> priorities){
        events=events.stream().distinct().toList();
        var random=new CanvasRandomContext.Batch();
        var bindings=new HashMap<String,CanvasTimeBudgetBinding>();var clocks=new HashMap<String,CanvasTimeBudgetRuntime>();
        item.budgets().forEach((id,b)->{bindings.put(b.id(),b);var runtime=runtimes.get(id);if(runtime!=null)clocks.put(b.id(),runtime);});
        var before=new HashMap<String,Double>();
        for(var entry:clocks.entrySet())if(actor!=null||bindings.get(entry.getKey()).value().scope().equals("shared"))before.put(entry.getKey(),entry.getValue().balance(actor,now).balance().doubleValue());
        var pre=context(input,bindings,before);var debits=new LinkedHashMap<String,CanvasTimeBudgetRuntime.ImmediateDebit>();
        var gates=new LinkedHashMap<CanvasEventProgram,Integer>();var outputs=new ArrayList<CanvasScriptOutput>();var progress=new ArrayList<CanvasBudgetTarget.Change>();
        for(var p:item.events())if(p.owner().equals(owner)&&events.stream().anyMatch(e->p.acceptsInput(e,input))&&accepts.test(p)){
            if(p.id()!=null&&managed.contains(p.id()))continue;
            if(!CanvasSequenceBudget.of(p).isEmpty())throw new IllegalStateException("连续储量需要步骤结算器，不能只按末卡扣款");
            var binding=p.id()==null?null:item.budgets().get(p.id());
            if(binding==null){if(p.delay()==null)outputs.add(new CanvasScriptOutput(p,p.evaluatePlan(random.wrap(input)),input));continue;}
            // Every item action has an actual holder. Shared credit does not invent an actor.
            var clock=runtimes.get(p.id());if(actor==null||clock==null)continue;
            Integer priority=p.triggerPriority(pre);if(priority==null)continue;
            var action=clock.immediateActions(actor,events,now,tokens);if(action.progress()!=null)progress.add(action.progress());var debit=action.debit();if(debit==null)continue;
            debits.put(binding.id(),debit);gates.put(p,priority);
        }
        var after=new HashMap<>(before);debits.forEach((key,debit)->after.put(key,debit.balance()));
        var delayed=new LinkedHashMap<UUID,Integer>();
        var post=context(input,bindings,after);gates.forEach((p,priority)->{if(p.delay()!=null)delayed.put(p.id(),priority);else outputs.add(new CanvasScriptOutput(p,p.evaluatePlanFromTrigger(random.wrap(post),priority),post));});
        if(funding!=null){var fundedPost=funding.after(post,VariableDomain.ITEM,actor,null);
            for(var p:item.events())if(p.owner().equals(owner)&&events.stream().anyMatch(p::accepts)&&p.id()!=null&&managed.contains(p.id())&&accepts.test(p)){
                var priority=priorities.get(p.id());if(priority==null)continue;
                if(p.delay()!=null)delayed.put(p.id(),priority);else outputs.add(new CanvasScriptOutput(p,p.evaluatePlanFromTrigger(random.wrap(fundedPost),priority),fundedPost));
            }
        }
        Function<List<List<CanvasEventProgram.Effect>>,List<CanvasEffectEngine.Write>> settlement=resolved->{
        var collected=resolved.stream().flatMap(List::stream).toList();var planned=new HashSet<String>();
        var targets=new CanvasEffectEngine.Holders(){
            public com.reality.core.holder.RuleEffectSource statusSource(){return holders.statusSource();}
            public com.reality.core.holder.VariableHolder resolve(StudioDataInput.Subject s){return holders.resolve(s);}
            public com.reality.core.holder.VariableHolder nativeTarget(StudioDataInput.Subject s){return holders.nativeTarget(s);}
            public CanvasBudgetTarget budget(StudioDataInput.Subject s,VariableId id){
                var binding=bindings.get(id.toString());var debit=debits.get(id.toString());
                if(debit==null||!matches(binding,s))return null;
                return new CanvasBudgetTarget(){public String identity(){return debit.identity();}public Change plan(String operation,double value){var change=debit.plan(operation,value);planned.add(id.toString());return change;}};
            }
        };
        var writes=new ArrayList<>(funding==null?new CanvasEffectEngine().planEffectsForSubjects(collected,targets,definitions):funding.writes(collected,targets,VariableDomain.ITEM,actor,null,definitions));
        for(var change:progress)writes.addFirst(new CanvasEffectEngine.Write(null,null,null,null,null,null,List.of(),null,false,null,change));
        for(var entry:debits.entrySet())if(!planned.contains(entry.getKey()))writes.addFirst(new CanvasEffectEngine.Write(null,null,null,null,null,null,List.of(),null,false,null,entry.getValue().consumeOnly()));
        return List.copyOf(writes);
        };
        var ready=List.copyOf(outputs);boolean scripted=ready.stream().anyMatch(o->!o.evaluation().scripts().isEmpty());
        var writes=scripted?List.<CanvasEffectEngine.Write>of():settlement.apply(ready.stream().map(o->o.evaluation().effects()).toList());
        return new Planned(writes,delayed,ready,settlement);
    }
    private static boolean matches(CanvasTimeBudgetBinding binding,StudioDataInput.Subject subject){
        return binding!=null&&(binding.value().scope().equals("player")?subject.domain()==VariableDomain.PLAYER&&Set.of(StudioDataInput.Role.DEFAULT,StudioDataInput.Role.ACTOR).contains(subject.role()):subject.domain()==VariableDomain.ITEM&&subject.role()==StudioDataInput.Role.DEFAULT);
    }
    private static StudioDataInput.Context context(StudioDataInput.Context base,Map<String,CanvasTimeBudgetBinding> bindings,Map<String,Double> values){
        return new StudioDataInput.Context(){
            public CanvasConditionGates.Verdict condition(UUID program,int node){return base.condition(program,node);}
            public boolean eventSource(UUID id){return base.eventSource(id);}
            public CanvasRegion.Position position(String s){return base.position(s);}
            public boolean available(VariableDomain d){return base.available(d);}
            public boolean available(StudioDataInput.Subject s){return base.available(s);}
            public OptionalDouble variable(VariableDomain d,VariableId id){return base.variable(d,id);}
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return base.variable(s,id);}
            public OptionalDouble builtin(VariableDomain d,String key){return base.builtin(d,key);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String key){return base.builtin(s,key);}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){var v=values.get(id.toString());return v!=null&&matches(bindings.get(id.toString()),s)?OptionalDouble.of(v):OptionalDouble.empty();}
        };
    }
}
