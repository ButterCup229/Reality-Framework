package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import java.util.*;

/** One authored clock/range input. Its identity is the source card, not a terminal
 * branch, so fan-out cannot consume a clock twice or merge unrelated regions. */
public record CanvasEventSource(UUID id,CanvasTimer clock,CanvasTriggerMounts.Range range,CanvasObjectChangeWatch change) {
    public CanvasEventSource(UUID id,CanvasTimer clock,CanvasTriggerMounts.Range range){this(id,clock,range,null);}
    public CanvasEventSource{Objects.requireNonNull(id);if(clock==null&&range==null&&change==null||range!=null&&!range.enabled())throw new IllegalArgumentException("自动事件来源无效");}
    @Override public String toString(){return "CanvasEventSource[id="+id+", clock="+clock+", range="+range+(change==null?"":", change="+change)+"]";}
    public boolean spatialParticipantTarget(){return range!=null&&(range.region().subject().equals("target")||range.region().shape().equals("sphere")&&range.region().origin().equals("target"));}
    public static StudioDataInput.Context routed(StudioDataInput.Context base,Set<UUID> sources){
        var accepted=Set.copyOf(sources);
        return new StudioDataInput.Context(){
            public CanvasConditionGates.Verdict condition(UUID program,int node){return base.condition(program,node);}
            public boolean eventSource(UUID id){return accepted.contains(id);}
            public CanvasRegion.Position position(String s){return base.position(s);}
            public boolean available(com.reality.core.variable.VariableDomain d){return base.available(d);}
            public boolean available(StudioDataInput.Subject s){return base.available(s);}
            public OptionalDouble variable(com.reality.core.variable.VariableDomain d,com.reality.core.id.VariableId id){return base.variable(d,id);}
            public OptionalDouble variable(StudioDataInput.Subject s,com.reality.core.id.VariableId id){return base.variable(s,id);}
            public OptionalDouble builtin(com.reality.core.variable.VariableDomain d,String key){return base.builtin(d,key);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String key){return base.builtin(s,key);}
            public OptionalDouble timer(StudioDataInput.Subject s,com.reality.core.id.VariableId id){return base.timer(s,id);}
        };
    }
}
