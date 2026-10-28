package com.reality.common.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventOrigins;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.reality.core.event.EventType;
import java.util.*;
import java.util.function.Supplier;

/** Keeps only the accepted inputs of this round. Repeated ALL members, expired
 * inner steps and an ORDERED restart cannot accumulate unrelated old lineages. */
public final class CanvasChangeProgress {
    public record Result(CanvasEventCombination.Step step,CanvasChangeOrigins.Trace completed){}
    public static CanvasChangeOrigins.Trace trace(CanvasEventCombination.State state){
        return state==null||state.origins()==null?null:new CanvasChangeOrigins.Trace(state.origins().roots());
    }
    public static CanvasChangeOrigins.Trace merge(Collection<CanvasChangeOrigins.Trace> traces){
        var ids=new HashSet<UUID>();for(var trace:traces)if(trace!=null)ids.addAll(trace.roots());
        return ids.isEmpty()?null:new CanvasChangeOrigins.Trace(ids);
    }
    public static Result advance(CanvasEventProgram program,EventType actual,long now,
                                 CanvasEventCombination.State previous,CanvasEventCombination.Step step,
                                 StudioDataInput.Context context,Supplier<CanvasChangeOrigins.Trace> capture){
        var combination=program.combination();if(combination==null)return new Result(step,step.fire()?capture.get():null);
        var original=previous==null?CanvasEventCombination.State.empty():previous;
        boolean staged=combination.mode().equals("staged");
        var old=staged?program.sequence().normalized(now,original):combination.normalized(now,original);
        var slots=new TreeMap<Integer,Set<UUID>>();if(original.origins()!=null)slots.putAll(original.origins().inputs());
        if(old.time()<0)slots.clear();
        else if(staged){int index=old.cursor();slots.keySet().removeIf(k->k/32>index||k/32==index&&old.mask()==0);}
        else if(old.started()==null)slots.clear();
        var bare=step.next().withOrigins(null);
        if(!step.fire()&&bare.equals(old.withOrigins(null))){
            var retained=slots.isEmpty()?null:new CanvasEventOrigins(slots);
            return new Result(new CanvasEventCombination.Step(false,bare.withOrigins(retained)),null);
        }
        int gate=staged?program.sequence().candidate(actual,old,context):0;
        if(gate<0)return new Result(new CanvasEventCombination.Step(false,bare),null);
        if(staged&&gate!=old.cursor())slots.clear();
        var input=staged?program.sequence().stages().get(gate).input():combination;
        long beforeMask=old.mask();
        int beforeCursor=staged?(int)old.mask():old.cursor();
        if(staged&&gate!=old.cursor()){beforeMask=0;beforeCursor=0;}
        int member=input.events().indexOf(actual);boolean accepted=true;
        switch(input.mode()){
            case "all"->{accepted=member>=0&&(beforeMask&(1L<<member))==0;}
            case "ordered"->{
                if(input.events().get(beforeCursor)!=actual){
                    int current=gate;slots.keySet().removeIf(k->k/32>=current);
                    accepted=input.events().getFirst()==actual;member=0;
                }else member=beforeCursor;
            }
            case "any"->member=0;
            default->throw new IllegalArgumentException("来源记录缺少明确事件成员");
        }
        if(staged&&!step.fire()&&bare.cursor()==0&&gate!=0){slots.clear();accepted=false;}
        if(accepted){var incoming=capture.get();int slot=gate*32+member;
            if(incoming==null)slots.remove(slot);else slots.put(slot,incoming.roots());}
        var origins=slots.isEmpty()?null:new CanvasEventOrigins(slots);
        if(step.fire())return new Result(new CanvasEventCombination.Step(true,bare),origins==null?null:new CanvasChangeOrigins.Trace(origins.roots()));
        return new Result(new CanvasEventCombination.Step(false,bare.withOrigins(origins)),null);
    }
    private CanvasChangeProgress(){}
}
