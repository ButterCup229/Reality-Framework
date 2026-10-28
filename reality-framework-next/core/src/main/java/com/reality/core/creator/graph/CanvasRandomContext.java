package com.reality.core.creator.graph;

import com.reality.core.creator.trigger.CanvasConditionGates;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;

/** One accepted event evaluation owns its samples. Rendering and preflight never create this view. */
public final class CanvasRandomContext implements StudioDataInput.Context {
    private final StudioDataInput.Context base;
    private final Batch batch;
    /** One dispatcher invocation can have multiple accepted entrances into the same card. */
    public static final class Batch {
        private Map<String,Double> samples;
        public StudioDataInput.Context wrap(StudioDataInput.Context base){return new CanvasRandomContext(base,this);}
    }
    private CanvasRandomContext(StudioDataInput.Context base,Batch batch){this.base=base;this.batch=batch;}
    public static StudioDataInput.Context event(StudioDataInput.Context base){return base instanceof CanvasRandomContext?base:new Batch().wrap(base);}
    @Override public OptionalDouble random(String key){if(batch.samples==null)batch.samples=new HashMap<>();return OptionalDouble.of(batch.samples.computeIfAbsent(key,k->{
        double value=base.random(k).orElseGet(()->ThreadLocalRandom.current().nextDouble()*100);
        if(!Double.isFinite(value)||value<0||value>=100)throw new IllegalArgumentException("随机源必须返回 [0,100)");
        return value;
    }));}
    @Override public boolean available(VariableDomain source){return base.available(source);}
    @Override public boolean available(StudioDataInput.Subject source){return base.available(source);}
    @Override public OptionalDouble variable(VariableDomain source,VariableId id){return base.variable(source,id);}
    @Override public OptionalDouble variable(StudioDataInput.Subject source,VariableId id){return base.variable(source,id);}
    @Override public OptionalDouble builtin(VariableDomain source,String key){return base.builtin(source,key);}
    @Override public OptionalDouble builtin(StudioDataInput.Subject source,String key){return base.builtin(source,key);}
    @Override public OptionalDouble timer(StudioDataInput.Subject source,VariableId id){return base.timer(source,id);}
    @Override public CanvasConditionGates.Verdict condition(UUID program,int node){return base==null?null:base.condition(program,node);}
    @Override public boolean eventSource(UUID id){return base.eventSource(id);}
    @Override public CanvasRegion.Position position(String subject){return base.position(subject);}
}
