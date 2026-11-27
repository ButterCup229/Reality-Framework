package com.reality.core.creator.trigger;

/** Session-local clock for a continuously open prerequisite. Owned by one rule/source/player.
 * Observing another true value does not restart it; false cancels, rollback starts a full wait. */
public final class CanvasConditionalInterval {
    public record State(Long started,long time,Long last) {}
    public record Step(boolean fire,State next) {}
    public static State observe(boolean open,long now,State before){
        if(before==null||now<before.time())return new State(open?now:null,now,null);
        return new State(open?(before.started()==null?Long.valueOf(now):before.started()):null,now,before.last());
    }
    public static Step sample(boolean open,long now,long period,State before){
        if(period<1)throw new IllegalArgumentException("条件定时间隔必须为正数");
        var state=observe(open,now,before);
        boolean due=state.started()!=null&&now-state.started()>=period&&(state.last()==null||now-state.last()>=period);
        return new Step(due,due?new State(state.started(),now,now):state);
    }
    private CanvasConditionalInterval(){}
}
