package com.reality.common.creator.rule;

import com.reality.common.creator.trigger.CanvasChangeOrigins;
import com.reality.common.creator.trigger.CanvasChangeProgress;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.common.creator.trigger.CanvasSequenceBudgetPlanner;
import com.reality.core.creator.graph.CanvasRandomContext;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.script.CanvasScriptOutput;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventOrigins;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasSequenceBudget;

import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Pure input/wait planning. File markers and game writes belong to one adapter commit. */
public final class ExternalRuleFlowPlanner {
    public record Plan(List<ExternalRuleProgressStore.Entry> entries,List<CanvasEventProgram.Effect> effects,CanvasChangeOrigins.Trace trace,Set<CanvasChangeQueue.Key> completed,List<CanvasScriptOutput> outputs){
        public Plan(List<ExternalRuleProgressStore.Entry> entries,List<CanvasEventProgram.Effect> effects){this(entries,effects,null,Set.of(),List.of());}
        public Plan{entries=List.copyOf(entries);effects=List.copyOf(effects);completed=Set.copyOf(completed);outputs=List.copyOf(outputs);}
        public boolean scripted(){return outputs.stream().anyMatch(o->!o.evaluation().scripts().isEmpty());}
    }
    public static CanvasChangeQueue.Key causalKey(ExternalRule rule,CanvasEventProgram p,UUID participant){return new CanvasChangeQueue.Key(p.id(),"global:"+rule.id()+":"+(participant==null?"world":participant));}
    private record Output(CanvasEventProgram program,int priority,boolean whole){}
    private static boolean durable(CanvasEventProgram p,ExternalRule rule){return p.sequence()!=null||p.delay()!=null||p.combination()!=null&&p.combination().persistent()||rule.flow().budgets().containsKey(p.id());}
    public static Plan accept(ExternalRule rule,List<ExternalRuleProgressStore.Entry> saved,EventType event,String token,
                              long now,long dayTime,String dimension,StudioDataInput.Context input,UUID participant,CanvasSequenceBudgetPlanner funding){
        return accept(rule,saved,event,token,now,dayTime,dimension,input,participant,funding,null,p->true);
    }
    public static Plan accept(ExternalRule rule,List<ExternalRuleProgressStore.Entry> saved,EventType event,String token,
                              long now,long dayTime,String dimension,StudioDataInput.Context input,UUID participant,CanvasSequenceBudgetPlanner funding,
                              CanvasChangeQueue queue,java.util.function.Predicate<CanvasEventProgram> eligible){
        check(saved);var next=index(saved);var outputs=new ArrayList<Output>();
        var traces=new ArrayList<CanvasChangeOrigins.Trace>();var completed=new HashSet<CanvasChangeQueue.Key>();
        for(var route:rule.flow().routes()){
            var p=route.program();if(!eligible.test(p))continue;var old=next.get(p.id());
            if(old!=null&&old.pending()!=null)continue;
            var state=old==null?null:old.state();
            if(!route.accepts(event,now,state,input,dimension)||!p.acceptsTime(dayTime)||!p.acceptsActionTime(now)
                    ||p.sequence()==null&&(event==EventType.INTERVAL||event==EventType.VARIABLE_CHANGED||CanvasEventProgram.spatialEvent(event))&&!input.eventSource(p.clockIdentity()))continue;
            var causalKey=causalKey(rule,p,participant);
            var normalized=p.combination()==null?state:p.sequence()!=null&&p.combination().mode().equals("staged")?p.sequence().normalized(now,state):p.combination().normalized(now,state);
            var previousTrace=CanvasChangeProgress.trace(normalized);
            if(previousTrace!=null&&queue==null)throw new IllegalStateException("累计来源未接入受控队列，未当作新输入");
            if(queue!=null&&queue.suppresses(previousTrace,causalKey))continue;
            if(state!=null&&Objects.equals(token,state.lastToken()))continue;
            CanvasEventCombination.Step step;Integer priority;
            if(!CanvasSequenceBudget.of(p).isEmpty()){
                var result=funding.advance(p,event,dayTime,token,state,input,participant);if(!result.accepted())continue;priority=result.priority();step=result.step();
            }else if(p.sequence()==null&&rule.flow().budgets().containsKey(p.id())){
                var result=funding.single(p,new CanvasSequenceBudget(p.id(),rule.flow().budgets().get(p.id())),event,dayTime,token,state,input,participant);
                if(!result.accepted())continue;priority=result.priority();step=result.step();
            }else if(p.combination()!=null){
                priority=p.combinationInputPriority(event,now,dayTime,state,input);if(priority==null)continue;
                step=p.advanceAcceptedCombination(event,now,token,state,input);
            }else{
                priority=p.triggerPriority(input);if(priority==null)continue;
                step=new CanvasEventCombination.Step(true,new CanvasEventCombination.State(0,0,null,now,token));
            }
            boolean persist=!step.fire()||p.delay()!=null;
            boolean asynchronous=p.nodes().stream().anyMatch(n->n.script()!=null);
            var lineage=CanvasChangeProgress.advance(p,event,now,state,step,input,()->queue==null||!persist&&!asynchronous?null:queue.capture());step=lineage.step();
            var contribution=lineage.completed()!=null?lineage.completed():CanvasChangeProgress.trace(step.next());if(contribution!=null)traces.add(contribution);
            if(!step.fire()&&Objects.equals(state,step.next()))continue;
            ExternalRuleProgressStore.Wait wait=null;
            if(step.fire()){
                completed.add(causalKey);
                if(p.delay()!=null){
                    var range=p.delay().range();Boolean inside=range!=null&&range.enabled()?range.region().contains(input):null;
                    wait=new ExternalRuleProgressStore.Wait(Math.addExact(now,p.delay().timer().duration()),priority,inside);
                }else outputs.add(new Output(p,priority,false));
            }else if(p.sequence()!=null&&step.next().readyAt()!=null){
                int gate=step.next().cursor()-1;var cancel=p.sequence().stages().get(gate).cancellation();
                wait=new ExternalRuleProgressStore.Wait(step.next().readyAt(),priority,cancel==null?null:cancel.range().region().contains(input),gate);
            }
            var savedState=step.next();if(wait!=null&&step.fire()&&lineage.completed()!=null)savedState=savedState.withOrigins(new CanvasEventOrigins(Map.of(0,lineage.completed().roots())));
            if(durable(p,rule))next.put(p.id(),new ExternalRuleProgressStore.Entry(rule.id(),rule.generation(),savedState,wait==null?"READY":"WAITING",wait,p.id()));
        }
        var after=funding.after(input,VariableDomain.WORLD,participant,null);
        var ready=outputs(outputs,after);return new Plan(List.copyOf(next.values()),effects(ready),CanvasChangeProgress.merge(traces),completed,ready);
    }
    /** Cancellation is sampled even before due; successful historical consumption is absent here. */
    public static Plan waits(ExternalRule rule,List<ExternalRuleProgressStore.Entry> saved,long now,StudioDataInput.Context input){
        return waits(rule,saved,now,input,null,false);
    }
    /** A batch resumes one original input, so overdue unrelated clocks are not merged. */
    public static Plan waits(ExternalRule rule,List<ExternalRuleProgressStore.Entry> saved,long now,StudioDataInput.Context input,String token,boolean cancellationOnly){
        check(saved);var next=index(saved);var outputs=new ArrayList<Output>();var traces=new ArrayList<CanvasChangeOrigins.Trace>();
        for(var route:rule.flow().routes()){
            var p=route.program();var old=next.get(p.id());if(old==null||old.pending()==null)continue;var wait=old.pending();
            if(token!=null&&!token.equals(old.state().lastToken()))continue;
            var mounts=wait.stage()==null?p.delay():p.sequence()==null||wait.stage()>=p.sequence().stages().size()?null:p.sequence().stages().get(wait.stage()).cancellation();
            if(mounts!=null&&mounts.timer().exit().equals("cancel")&&mounts.range()!=null&&mounts.range().enabled()){
                Boolean inside=mounts.range().region().contains(input);if(inside==null)continue;
                if(!inside.equals(wait.rangeInside()==null?Boolean.TRUE:wait.rangeInside())){
                    next.put(p.id(),new ExternalRuleProgressStore.Entry(rule.id(),rule.generation(),new CanvasEventCombination.State(0,0,null,now,old.state().lastToken()),"READY",null,p.id()));continue;
                }
            }
            if(now<wait.due()||cancellationOnly&&wait.stage()==null)continue;
            var s=old.state();var ready=new CanvasEventCombination.State(s.mask(),s.cursor(),s.started(),now,s.lastToken()).withOrigins(wait.stage()==null?null:s.origins());
            next.put(p.id(),new ExternalRuleProgressStore.Entry(rule.id(),rule.generation(),ready,"READY",null,p.id()));
            if(wait.stage()==null){var trace=CanvasChangeProgress.trace(s);if(trace!=null)traces.add(trace);outputs.add(new Output(p,wait.priority(),p.combination()==null&&p.changeWatch()==null&&!rule.flow().budgets().containsKey(p.id())));}
        }
        var ready=outputs(outputs,input);return new Plan(List.copyOf(next.values()),effects(ready),CanvasChangeProgress.merge(traces),Set.of(),ready);
    }
    public static long nextWake(ExternalRule rule,List<ExternalRuleProgressStore.Entry> entries,long now){
        long wake=Long.MAX_VALUE;var programs=new HashMap<UUID,CanvasEventProgram>();rule.flow().programs().forEach(p->programs.put(p.id(),p));
        for(var e:entries)if(e.status().equals("WAITING")){
            var p=programs.get(e.route());if(p==null)continue;var wait=e.pending();
            var mounts=wait.stage()==null?p.delay():p.sequence().stages().get(wait.stage()).cancellation();
            boolean sample=mounts!=null&&mounts.timer().exit().equals("cancel")&&mounts.range()!=null&&mounts.range().enabled();
            wake=Math.min(wake,sample?Math.addExact(now,1):wait.due());
        }return wake;
    }
    private static Map<UUID,ExternalRuleProgressStore.Entry> index(List<ExternalRuleProgressStore.Entry> entries){var map=new LinkedHashMap<UUID,ExternalRuleProgressStore.Entry>();entries.forEach(e->map.put(e.route(),e));return map;}
    /** Consume only terminal waits actually attempted in a failed async batch. Other
     * routes keep their original progress, including future waits and new inputs. */
    public static List<ExternalRuleProgressStore.FlowChange> failedWaits(List<ExternalRuleProgressStore.FlowChange> changes){
        var result=new ArrayList<ExternalRuleProgressStore.FlowChange>();
        for(var change:changes){
            var proposed=index(change.after());var retained=index(change.before());boolean consumed=false;
            for(var old:change.before())if(old.pending()!=null&&old.pending().stage()==null){
                var next=proposed.get(old.route());
                if(next==null||next.pending()==null){
                    if(next==null)retained.remove(old.route());else retained.put(old.route(),next);
                    consumed=true;
                }
            }
            if(consumed)result.add(new ExternalRuleProgressStore.FlowChange(change.player(),change.before(),List.copyOf(retained.values())));
        }
        return List.copyOf(result);
    }
    private static void check(List<ExternalRuleProgressStore.Entry> entries){if(entries.stream().anyMatch(e->e.status().equals("EXECUTING")))throw new IllegalStateException("本玩家的多入口规则结算不确定，未自动重放");}
    private static List<CanvasScriptOutput> outputs(List<Output> outputs,StudioDataInput.Context context){var sampled=new CanvasRandomContext.Batch().wrap(context);return outputs.stream().map(out->new CanvasScriptOutput(out.program(),out.whole()?out.program().evaluatePlan(sampled):out.program().evaluatePlanFromTrigger(sampled,out.priority()),context)).toList();}
    private static List<CanvasEventProgram.Effect> effects(List<CanvasScriptOutput> outputs){return outputs.stream().flatMap(o->o.evaluation().effects().stream()).toList();}
    private ExternalRuleFlowPlanner(){}
}
