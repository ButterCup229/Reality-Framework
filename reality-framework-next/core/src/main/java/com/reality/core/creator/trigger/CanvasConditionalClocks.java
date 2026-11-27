package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;
import java.util.*;

/** Conditional periodic inputs shared by physical adapters. No world access, IO or effects.
 * A registry belongs to one physical object/configuration; each recipient has its own lane. */
public final class CanvasConditionalClocks {
    public record Plan(CanvasEventProgram program,long period,List<StudioDataInput> references,boolean cachedPrefix) {
        public boolean open(UUID owner,StudioDataInput.Context input){return program.owner().equals(owner)&&program.reachesTrigger(input);}
    }
    public static Plan plan(CanvasEventProgram p){
        var timer=p.schedule();
        // A function clock was authored BEFORE its downstream checks. Its shared cadence is
        // intentional. Sequential steps have their own accepted-event state machine as well.
        if(p.sequence()!=null||p.functionSource()!=null||timer==null||!timer.timerMode().equals("interval")
                ||!timer.timeUnit().equals("tick")||timer.delay()!=0||timer.repeat()!=0)return null;
        boolean guarded=false;var refs=new LinkedHashSet<StudioDataInput>();
        for(var n:p.nodes()){
            if(n.trigger())return guarded?new Plan(p,timer.interval(),List.copyOf(refs),new CanvasConditionGates(p).conditionalIntervalTicks()>0):null;
            if(n.effect()!=null||n.script()!=null)return null;
            guarded|=!n.tests().isEmpty()||n.region()!=null;
            for(var t:n.tests()){refs.addAll(t.left().references());if(!Set.of("has","missing").contains(t.operator()))refs.addAll(t.right().references());}
        }
        return null;
    }
    private record Key(UUID program,UUID participant,UUID target){}
    private final Map<UUID,Plan> plans;
    private final Map<Key,CanvasConditionalInterval.State> states=new HashMap<>();
    private final Set<Key> seen=new HashSet<>();
    private long observation=Long.MIN_VALUE;
    public CanvasConditionalClocks(Collection<CanvasEventProgram> programs){
        var map=new LinkedHashMap<UUID,Plan>();for(var p:programs){var plan=plan(p);if(plan!=null)map.put(p.id(),plan);}plans=Map.copyOf(map);
    }
    public boolean contains(UUID id){return plans.containsKey(id);}
    public boolean active(){return !plans.isEmpty();}
    public Set<UUID> programs(){return plans.keySet();}
    public boolean begin(long now){if(now==observation)return false;if(now<observation||observation!=Long.MIN_VALUE&&now-observation>1)states.clear();observation=now;seen.clear();return true;}
    public boolean sample(UUID program,UUID participant,UUID target,UUID owner,StudioDataInput.Context input){
        var plan=plans.get(program);if(plan==null)throw new IllegalArgumentException("不是条件周期来源");
        var key=new Key(program,participant,target);if(!seen.add(key))return false;
        var step=CanvasConditionalInterval.sample(plan.open(owner,input),observation,plan.period(),states.get(key));states.put(key,step.next());return step.fire();
    }
    /** Leaving the selected audience or object form cancels the old lane instead of arming it. */
    public void finish(){states.keySet().retainAll(seen);}
}
