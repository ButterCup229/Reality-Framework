package com.reality.common.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRangeTransition;
import com.reality.core.event.EventType;
import java.util.*;

/** Ephemeral observation only: loading, gaps and form changes cannot manufacture crossings. */
public final class CanvasObjectRangeState {
    private record Key(UUID program,UUID source,UUID target){}
    private record Sample(CanvasRangeTransition.State transition,boolean selected){}
    private final Map<Key,Sample> states=new HashMap<>();
    private final Set<Key> sampled=new HashSet<>();
    private long tick=Long.MIN_VALUE;
    public boolean begin(long now){if(tick==now)return false;tick=now;sampled.clear();return true;}
    public boolean sample(CanvasEventProgram program,UUID target,UUID owner,Boolean inside,boolean selected){
        return sampleEvent(program,target,owner,inside,selected)!=null;
    }
    public EventType sampleEvent(CanvasEventProgram program,UUID target,UUID owner,Boolean inside,boolean selected){
        return sampleEvent(program,program.id(),target,owner,inside,selected);
    }
    public EventType sampleEvent(CanvasEventProgram program,UUID source,UUID target,UUID owner,Boolean inside,boolean selected){
        var key=new Key(program.id(),source,target);if(!sampled.add(key))return null;
        var previous=states.get(key);
        if(previous==null&&states.size()>=4096)throw new IllegalStateException("范围观察记录超过安全容量");
        var step=CanvasRangeTransition.sample(program.owner().equals(owner)?owner:null,target,inside,tick,previous==null?null:previous.transition());
        states.put(key,new Sample(step.next(),selected));
        // A departing player belongs to the audience just before crossing, not after leaving it.
        if(step.enter()&&selected&&program.accepts(EventType.ON_ENTER_RANGE))return EventType.ON_ENTER_RANGE;
        if(step.leave()&&previous!=null&&previous.selected()&&program.accepts(EventType.ON_LEAVE_RANGE))return EventType.ON_LEAVE_RANGE;
        return null;
    }
    public void finish(){states.keySet().retainAll(sampled);}
    public int size(){return states.size();}
}
