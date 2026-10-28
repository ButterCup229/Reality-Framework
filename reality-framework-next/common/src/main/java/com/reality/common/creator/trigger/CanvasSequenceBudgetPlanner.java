package com.reality.common.creator.trigger;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasConditionGates;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasSequenceBudget;

import com.reality.core.event.EventType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;
import java.util.function.Function;

/** Pure, per-input funding plan. Previously committed steps are deliberately absent:
 * cancelling/timing out a later step cannot refund historical successful consumption. */
public final class CanvasSequenceBudgetPlanner {
    public record Result(boolean accepted,Integer priority,CanvasEventCombination.Step step) {}
    private record Key(UUID source,UUID participant) {}
    private record Paid(CanvasSequenceBudget budget,CanvasTimeBudgetRuntime.ImmediateDebit debit) {}
    private final Function<UUID,CanvasTimeBudgetRuntime> runtimes;
    private final Map<Key,CanvasTimeBudgetRuntime.ImmediateDebit> available=new HashMap<>();
    private final Map<Key,Paid> paid=new LinkedHashMap<>();
    private final Set<String> settled=new HashSet<>();
    private final long now;

    public CanvasSequenceBudgetPlanner(long now,Function<UUID,CanvasTimeBudgetRuntime> runtimes) {
        this.now=now;this.runtimes=Objects.requireNonNull(runtimes);
    }
    private Key key(CanvasSequenceBudget budget,UUID participant) {
        return new Key(budget.id(),budget.binding().value().scope().equals("player")?participant:null);
    }
    private CanvasTimeBudgetRuntime.ImmediateDebit debit(CanvasSequenceBudget budget,UUID participant) {
        if(budget.binding().value().scope().equals("player")&&participant==null)return null;
        var key=key(budget,participant);
        if(!available.containsKey(key)){
            var runtime=runtimes.apply(budget.id());
            available.put(key,runtime==null?null:runtime.immediateDebit(participant,now));
        }
        return available.get(key);
    }
    public Result advance(CanvasEventProgram program,EventType actual,long dayTime,String token,
                          CanvasEventCombination.State previous,StudioDataInput.Context input,UUID participant) {
        if(program.sequence()==null||!program.combination().mode().equals("staged"))
            throw new IllegalArgumentException("逐步扣款需要明确的连续触发步骤");
        var sequence=program.sequence();var old=sequence.normalized(now,previous);
        var rejected=new Result(false,null,new CanvasEventCombination.Step(false,old));
        if(token!=null&&token.equals(old.lastToken()))return rejected;
        int gate=sequence.candidate(actual,old,input);if(gate<0)return rejected;
        var budget=sequence.stages().get(gate).budget();
        // Every member of this card's ALL/ORDERED must be funded at its real input.
        // Partial cards consume nothing; insufficient inputs are not retained.
        var debit=budget==null?null:debit(budget,participant);
        if(budget!=null&&debit==null)return rejected;
        Integer priority=program.combinationInputPriority(actual,now,dayTime,old,input,true);
        if(priority==null)return rejected;
        var step=program.advanceAcceptedCombination(actual,now,token,old,input);
        boolean completed=step.fire()||step.next().cursor()==gate+1&&!step.next().equals(old);
        if(completed&&budget!=null)paid.putIfAbsent(key(budget,participant),new Paid(budget,debit));
        return new Result(!step.next().equals(old),priority,step);
    }
    /** Only the current completed card is paid. Call once for a standalone branch of
     * that same card; a shared input cannot debit it again through another terminal. */
    public boolean accept(CanvasSequenceBudget budget,UUID participant) {
        var debit=debit(budget,participant);if(debit==null)return false;
        paid.putIfAbsent(key(budget,participant),new Paid(budget,debit));return true;
    }
    public boolean canAfford(CanvasSequenceBudget budget,UUID participant){return debit(budget,participant)!=null;}
    public Result single(CanvasEventProgram program,CanvasSequenceBudget budget,EventType event,long dayTime,String token,
                         CanvasEventCombination.State previous,StudioDataInput.Context input,UUID participant){
        var old=previous==null?CanvasEventCombination.State.empty():previous;
        var rejected=new Result(false,null,new CanvasEventCombination.Step(false,old));
        if(token!=null&&token.equals(old.lastToken())||!program.accepts(event)||!canAfford(budget,participant))return rejected;
        Integer priority=program.triggerPriority(input);if(priority==null)return rejected;
        var step=program.combination()==null?new CanvasEventCombination.Step(true,new CanvasEventCombination.State(0,0,null,now,token)):
                program.advanceCombination(event,now,dayTime,token,old,input);
        if(step.fire())accept(budget,participant);
        return new Result(!step.next().equals(old),priority,step);
    }
    public boolean isEmpty(){return paid.values().stream().allMatch(p->settled.contains(p.debit().identity()));}
    /** A native range audience is delivered separately. Retain receipts for successful
     * recipients only; a failed recipient must not make a later rejected one pay. */
    public void nextDelivery(){paid.entrySet().removeIf(e->!settled.contains(e.getValue().debit().identity()));}
    private CanvasBudgetTarget.Change receipt(Paid p,CanvasBudgetTarget.Change change){
        return new CanvasBudgetTarget.Change(){
            public void apply(){change.apply();settled.add(p.debit().identity());}
            public void restore(){change.restore();settled.remove(p.debit().identity());}
        };
    }
    public StudioDataInput.Context after(StudioDataInput.Context base,VariableDomain self,UUID actor,UUID target) {
        return new StudioDataInput.Context(){
            public OptionalDouble random(String key){return base.random(key);}
            public CanvasConditionGates.Verdict condition(UUID program,int node){return base.condition(program,node);}
            public boolean eventSource(UUID id){return base.eventSource(id);}
            public CanvasRegion.Position position(String s){return base.position(s);}
            public boolean available(VariableDomain d){return base.available(d);}
            public boolean available(StudioDataInput.Subject s){return base.available(s);}
            public OptionalDouble variable(VariableDomain d,VariableId id){return base.variable(d,id);}
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return base.variable(s,id);}
            public OptionalDouble builtin(VariableDomain d,String k){return base.builtin(d,k);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String k){return base.builtin(s,k);}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){
                var match=find(s,id,self,actor,target);if(match==null)return base.timer(s,id);
                if(settled.contains(match.debit().identity())){var runtime=runtimes.apply(match.budget().id());return runtime==null?OptionalDouble.empty():OptionalDouble.of(runtime.balance(s.role()==StudioDataInput.Role.TARGET?target:actor,now).balance().doubleValue());}
                return OptionalDouble.of(match.debit().balance());
            }
        };
    }
    private Paid find(StudioDataInput.Subject s,VariableId id,VariableDomain self,UUID actor,UUID target) {
        if(s.role()==StudioDataInput.Role.OBSERVER)return null;
        UUID person=s.role()==StudioDataInput.Role.TARGET?target:actor;
        for(var entry:paid.entrySet()){
            var p=entry.getValue();if(!p.budget().binding().id().equals(id.toString()))continue;
            boolean personal=p.budget().binding().value().scope().equals("player");
            if(personal?s.domain()==VariableDomain.PLAYER&&person!=null&&person.equals(entry.getKey().participant())
                    :s.domain()==self&&s.role()==StudioDataInput.Role.DEFAULT)return p;
        }
        return null;
    }
    /** Combine authored balance changes with automatic consumption into a single CAS
     * write. Other effects retain the engine's output deduplication and priority rules. */
    public List<CanvasEffectEngine.Write> writes(List<CanvasEventProgram.Effect> effects,
            CanvasEffectEngine.Holders holders,VariableDomain self,UUID actor,UUID target,
            Function<VariableId,Optional<com.reality.core.variable.VariableDefinition>> definitions) {
        var planned=new HashSet<String>();
        var targets=new CanvasEffectEngine.Holders(){
            public com.reality.core.holder.RuleEffectSource statusSource(){return holders.statusSource();}
            public com.reality.core.holder.VariableHolder resolve(StudioDataInput.Subject s){return holders.resolve(s);}
            public com.reality.core.holder.VariableHolder nativeTarget(StudioDataInput.Subject s){return holders.nativeTarget(s);}
            public CanvasBudgetTarget budget(StudioDataInput.Subject s,VariableId id){
                var p=find(s,id,self,actor,target);if(p==null||settled.contains(p.debit().identity()))return holders.budget(s,id);
                return new CanvasBudgetTarget(){
                    public String identity(){return p.debit().identity();}
                    public Change plan(String operation,double value){planned.add(identity());return receipt(p,p.debit().plan(operation,value));}
                };
            }
        };
        var writes=new ArrayList<>(new CanvasEffectEngine().planEffectsForSubjects(effects,targets,definitions));
        for(var p:paid.values())if(!planned.contains(p.debit().identity())&&!settled.contains(p.debit().identity()))
            writes.addFirst(new CanvasEffectEngine.Write(null,null,null,null,null,null,List.of(),null,false,null,receipt(p,p.debit().consumeOnly())));
        return List.copyOf(writes);
    }
}
