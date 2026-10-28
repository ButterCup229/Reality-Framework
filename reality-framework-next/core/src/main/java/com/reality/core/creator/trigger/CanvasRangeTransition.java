package com.reality.core.creator.trigger;

import java.util.Objects;
import java.util.UUID;

/** Spatial edge sampling, never a substitute for eat/use. Unobserved intervals, transfer and
 * form changes start a new baseline rather than manufacturing entry/exit events. */
public final class CanvasRangeTransition {
    public record State(UUID owner, UUID carrier, Boolean inside, long tick) {}
    public record Step(boolean enter, boolean leave, State next) {}
    public static Step sample(UUID activeOwner, UUID carrier, Boolean inside, long now, State previous) {
        if(now<0)throw new IllegalArgumentException("invalid tick");
        if(previous!=null&&previous.tick()==now)return new Step(false,false,previous);
        boolean continuous=previous!=null&&previous.tick()==now-1&&activeOwner!=null
                &&Objects.equals(activeOwner,previous.owner())&&Objects.equals(carrier,previous.carrier())
                &&inside!=null&&previous.inside()!=null;
        return new Step(continuous&&!previous.inside()&&inside,continuous&&previous.inside()&&!inside,
                new State(activeOwner,carrier,activeOwner==null?null:inside,now));
    }
    private CanvasRangeTransition(){}
}
