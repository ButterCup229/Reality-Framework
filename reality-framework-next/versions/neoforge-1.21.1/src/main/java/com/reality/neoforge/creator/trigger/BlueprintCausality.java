package com.reality.neoforge.creator.trigger;

import com.reality.common.creator.trigger.CanvasChangeOrigins;
import com.reality.common.creator.trigger.CanvasChangeProgress;
import com.reality.common.creator.trigger.CanvasChangeQueue;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.neoforge.creator.rule.ExternalRuleService;

import com.reality.core.event.EventType;
import java.util.*;

/** Transaction-local provenance shared by the three physical progress adapters. */
public final class BlueprintCausality {
    private final List<CanvasChangeOrigins.Trace> traces=new ArrayList<>();
    private final Set<CanvasChangeQueue.Key> completed=new HashSet<>();
    public static CanvasChangeQueue.Key key(CanvasEventProgram p,String target,UUID participant){return new CanvasChangeQueue.Key(p.id(),target+(p.changeWatch()!=null&&p.combination()!=null&&p.combination().persistent()?":participant:"+participant:""));}
    public boolean blocked(CanvasEventProgram p,long now,CanvasEventCombination.State state,CanvasChangeQueue.Key key){
        if(p.combination()==null)return false;
        var normalized=p.sequence()!=null&&p.combination().mode().equals("staged")?p.sequence().normalized(now,state):p.combination().normalized(now,state);
        return ExternalRuleService.changeSuppressed(CanvasChangeProgress.trace(normalized),key);
    }
    public CanvasEventCombination.Step advance(CanvasEventProgram p,EventType event,long now,CanvasEventCombination.State state,
                                              CanvasEventCombination.Step step,StudioDataInput.Context input,CanvasChangeQueue.Key key){
        var result=CanvasChangeProgress.advance(p,event,now,state,step,input,()->!step.fire()||p.delay()!=null?ExternalRuleService.captureChanges():null);
        var trace=result.completed()!=null?result.completed():CanvasChangeProgress.trace(result.step().next());
        if(trace!=null)traces.add(trace);if(result.step().fire())completed.add(key);return result.step();
    }
    public CanvasChangeQueue.Scope enter(){return ExternalRuleService.resumeChanges(CanvasChangeProgress.merge(traces));}
    public Set<CanvasChangeQueue.Key> completed(){return Set.copyOf(completed);}
    public void commit(Runnable action){commit(List.of(),action);}
    public void commit(Collection<CanvasChangeQueue.Key> additional,Runnable action){var keys=new HashSet<>(completed);keys.addAll(additional);ExternalRuleService.commitChanges(keys,action);}
}
