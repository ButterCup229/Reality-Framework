package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.event.EventType;
import java.util.*;

/** A finite, serializable event accumulator. Reading an object never advances this state. */
public record CanvasEventCombination(String mode,List<EventType> events,long windowTicks,Integer keyCode) {
    public CanvasEventCombination(String mode,List<EventType> events,long windowTicks){this(mode,events,windowTicks,null);}
    public boolean acceptsInput(EventType actual,StudioDataInput.Context context){return events.contains(actual)&&(!CanvasInputKeys.keyEvent(actual)||keyCode!=null&&context!=null&&CanvasInputKeys.REFERENCE.read(context).orElse(-1)==keyCode);}
    @Override public String toString(){return "CanvasEventCombination[mode="+mode+", events="+events+", windowTicks="+windowTicks+(keyCode==null?"":", keyCode="+keyCode)+"]";}
    public CanvasEventCombination {
        events=List.copyOf(events);
        boolean keyboard=events.stream().anyMatch(CanvasInputKeys::keyEvent);
        if(keyCode!=null&&(!keyboard||!CanvasInputKeys.valid(keyCode))||keyboard&&keyCode==null&&!"staged".equals(mode))throw new IllegalArgumentException("按键事件需要有效的指定按键");
        if(!Set.of("any","all","ordered","staged").contains(mode)||events.isEmpty()||events.size()>32
                ||windowTicks<0||windowTicks>9_007_199_254_740_991L)throw new IllegalArgumentException("事件组合参数无效");
        if(!mode.equals("ordered")&&new HashSet<>(events).size()!=events.size())throw new IllegalArgumentException("任意 / 全部模式不能重复列出相同事件");
    }
    public record State(long mask,int cursor,Long started,long time,String lastToken,Long readyAt,CanvasEventOrigins origins){
        public State(long mask,int cursor,Long started,long time,String lastToken,Long readyAt){this(mask,cursor,started,time,lastToken,readyAt,null);}
        public State(long mask,int cursor,Long started,long time,String lastToken){this(mask,cursor,started,time,lastToken,null);}
        public static State empty(){return new State(0,0,null,-1,null);}
        public State withOrigins(CanvasEventOrigins value){return new State(mask,cursor,started,time,lastToken,readyAt,value);}
        @Override public String toString(){return "State[mask="+mask+", cursor="+cursor+", started="+started+", time="+time+", lastToken="+lastToken+(readyAt==null?"":", readyAt="+readyAt)+(origins==null?"":", origins="+origins)+"]";}
    }
    public record Step(boolean fire,State next){}
    public boolean persistent(){return !mode.equals("any");}
    /** A clock is neutral input. Mixed physical combinations keep a separate ledger for
     * every actual participant; a selected effect recipient never supplies that identity. */
    public boolean requiresParticipant(){return events.stream().anyMatch(CanvasEventProgram::actionIntervalEvent);}
    /** Repeated ALL clock pulses cannot accumulate extra credit or dirty a saved ledger
     * which already holds that requirement. Expiry and clock rollback still normalize first. */
    public Step stepClock(long now,String token,State previous){
        var old=previous==null?State.empty():previous;
        var step=step(EventType.INTERVAL,now,token,old);
        if(mode.equals("all")&&!step.fire()&&now>=old.time()&&step.next().mask()==old.mask()
                &&step.next().cursor()==old.cursor()&&Objects.equals(step.next().started(),old.started()))return new Step(false,old);
        return step;
    }
    public Step step(EventType event,long now,String token,State previous){
        if(mode.equals("staged"))throw new IllegalStateException("分步组合须通过事件图检查当前步骤后推进");
        if(now<0)throw new IllegalArgumentException("事件时间无效");
        var old=normalized(now,previous);
        if(token!=null&&token.equals(old.lastToken()))return new Step(false,old);
        if(!events.contains(event))return new Step(false,old);
        long mask=old.mask();int cursor=old.cursor();Long start=old.started();if(start==null)start=now;
        boolean fire;
        switch(mode){
            case "any"->fire=true;
            case "all"->{mask|=1L<<events.indexOf(event);fire=mask==((1L<<events.size())-1);}
            case "ordered"->{
                if(events.get(cursor)==event)cursor++;
                else {cursor=events.getFirst()==event?1:0;start=cursor==0?null:now;}
                fire=cursor==events.size();
            }
            default->throw new IllegalStateException();
        }
        return new Step(fire,new State(fire?0:mask,fire?0:cursor,fire?null:start,now,token));
    }
    /** Shared normalization lets consecutive gates choose the correct live guard before
     * advancing. Expired/corrupt progress must not select a later gate. */
    public State normalized(long now,State previous){
        if(now<0)throw new IllegalArgumentException("事件时间无效");
        var old=previous==null?State.empty():previous;
        if(now<old.time()||old.cursor()<0||old.cursor()>=events.size()||old.mask()<0||old.mask()>((1L<<events.size())-1)||old.readyAt()!=null&&(old.readyAt()<old.time()||old.readyAt()>9_007_199_254_740_991L)
                ||old.started()!=null&&(old.started()>now||windowTicks>0&&now-old.started()>windowTicks))old=State.empty();
        return old;
    }
}
