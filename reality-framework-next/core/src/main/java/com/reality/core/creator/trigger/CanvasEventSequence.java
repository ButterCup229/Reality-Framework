package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import java.util.*;

/** Authored consecutive triggers. Only event occurrences are durable; every stage
 * requires its prefix gates. Reactive adapters supply cached database verdicts;
 * event-specific positions and other dynamic requirements remain live. */
public record CanvasEventSequence(List<Stage> stages) {
    public record Stage(int node,CanvasTimeWindow window,Long actionInterval,CanvasEventCombination input,Long delayTicks,CanvasTriggerMounts cancellation,CanvasEventSource source,CanvasSequenceBudget budget) {
        public Stage(int node,CanvasTimeWindow window,Long actionInterval,CanvasEventCombination input,Long delayTicks,CanvasTriggerMounts cancellation,CanvasEventSource source){this(node,window,actionInterval,input,delayTicks,cancellation,source,null);}
        public Stage(int node,CanvasTimeWindow window,Long actionInterval,CanvasEventCombination input,Long delayTicks,CanvasTriggerMounts cancellation){this(node,window,actionInterval,input,delayTicks,cancellation,null);}
        public Stage(int node,CanvasTimeWindow window,Long actionInterval,CanvasEventCombination input,Long delayTicks){this(node,window,actionInterval,input,delayTicks,null);}
        public Stage(int node,CanvasTimeWindow window,Long actionInterval){this(node,window,actionInterval,null);}
        public Stage(int node,CanvasTimeWindow window,Long actionInterval,CanvasEventCombination input){this(node,window,actionInterval,input,null);}
        public Stage {
            if(node<0||actionInterval!=null&&(actionInterval<1||actionInterval>9_007_199_254_740_991L))
                throw new IllegalArgumentException("连续触发入口或动作间隔无效");
            if(input!=null&&input.mode().equals("staged"))throw new IllegalArgumentException("触发卡内部不能再次嵌套流程");
            if(budget!=null&&(input==null||source!=null||actionInterval!=null))throw new IllegalArgumentException("计时储量必须属于明确动作步骤，不能叠加另一自动时钟");
            if(source!=null&&(input==null||input.events().contains(com.reality.core.event.EventType.INTERVAL)!=(source.clock()!=null)
                    ||input.events().stream().anyMatch(CanvasEventProgram::spatialEvent)!=(source.range()!=null)
                    ||input.events().contains(com.reality.core.event.EventType.VARIABLE_CHANGED)!=(source.change()!=null)))
                throw new IllegalArgumentException("自动来源必须与本步骤的周期和范围输入一致");
            if(delayTicks!=null&&(delayTicks<1||delayTicks>9_007_199_254_740_991L))throw new IllegalArgumentException("步骤等待需要正整数 tick");
            if(cancellation!=null&&(delayTicks==null||!cancellation.delayed()||cancellation.timer().duration()!=delayTicks||!cancellation.timer().exit().equals("cancel")||cancellation.range()==null||!cancellation.range().enabled()))throw new IllegalArgumentException("步骤取消必须对应启用范围的同一等待");
        }
        public boolean acceptsTime(long gameTime,long dayTime){
            return (window==null||window.contains(dayTime))&&(actionInterval==null||gameTime>0&&gameTime%actionInterval==0);
        }
        public boolean acceptsSource(com.reality.core.event.EventType event,StudioDataInput.Context context){return source==null||context==null||event!=com.reality.core.event.EventType.INTERVAL&&event!=com.reality.core.event.EventType.VARIABLE_CHANGED&&!CanvasEventProgram.spatialEvent(event)||context.eventSource(source.id());}
        @Override public String toString(){return "Stage[node="+node+", window="+window+", actionInterval="+actionInterval+", input="+input+(delayTicks==null?"":", delayTicks="+delayTicks)+(cancellation==null?"":", cancellation="+cancellation)+(source==null?"":", source="+source)+(budget==null?"":", budget="+budget)+"]";}
    }
    public CanvasEventSequence {
        stages=List.copyOf(stages);
        if(stages.size()<2||stages.size()>32)throw new IllegalArgumentException("连续触发需要 2–32 个明确步骤");
        int previous=-1;
        for(var stage:stages){if(stage.node()<=previous)throw new IllegalArgumentException("连续触发步骤必须依次排列");previous=stage.node();}
        if(stages.getLast().delayTicks()!=null)throw new IllegalArgumentException("末步等待由输出队列保存，不能重复放在步骤进度里");
    }
    public int lastNode(){return stages.getLast().node();}
    public CanvasTriggerMounts cancellation(CanvasEventCombination.State state){return state.readyAt()!=null&&state.cursor()>0&&state.cursor()<stages.size()?stages.get(state.cursor()-1).cancellation():null;}
    /** For staged combinations the existing cursor is the card index; mask stores the
     * current card's ALL bitset or ORDERED cursor. No extra unbounded history is needed. */
    public CanvasEventCombination.State normalized(long now,CanvasEventCombination.State previous){
        var old=previous==null?CanvasEventCombination.State.empty():previous;
        if(now<0)throw new IllegalArgumentException("事件时间无效");
        if(now<old.time()||old.cursor()<0||old.cursor()>=stages.size()||old.started()!=null&&(old.started()<0||old.started()>now)||old.readyAt()!=null&&(old.readyAt()<old.time()||old.readyAt()>9_007_199_254_740_991L))return CanvasEventCombination.State.empty();
        var input=stages.get(old.cursor()).input();
        if(input==null||old.mask()<0||old.mask()>(input.mode().equals("all")?(1L<<input.events().size())-1:input.mode().equals("ordered")?input.events().size()-1:0))return CanvasEventCombination.State.empty();
        if(old.started()!=null&&input.windowTicks()>0&&now-old.started()>input.windowTicks()){
            var retained=new TreeMap<Integer,Set<UUID>>();if(old.origins()!=null)for(var entry:old.origins().inputs().entrySet())if(entry.getKey()/32<old.cursor())retained.put(entry.getKey(),entry.getValue());
            return new CanvasEventCombination.State(0,old.cursor(),null,old.time(),old.lastToken(),null,retained.isEmpty()?null:new CanvasEventOrigins(retained));
        }
        return old;
    }
    public int candidate(com.reality.core.event.EventType actual,CanvasEventCombination.State state){
        return candidate(actual,state,null);
    }
    public int candidate(com.reality.core.event.EventType actual,CanvasEventCombination.State state,StudioDataInput.Context context){
        if(stages.get(state.cursor()).input().acceptsInput(actual,context)&&stages.get(state.cursor()).acceptsSource(actual,context))return state.cursor();
        for(int i=0;i<stages.size();i++)if(stages.get(i).input().acceptsInput(actual,context)&&stages.get(i).acceptsSource(actual,context))return i;
        return -1;
    }
    public CanvasEventCombination.Step advance(com.reality.core.event.EventType actual,long now,String token,CanvasEventCombination.State previous){
        return advance(actual,now,token,previous,null);
    }
    public CanvasEventCombination.Step advance(com.reality.core.event.EventType actual,long now,String token,CanvasEventCombination.State previous,StudioDataInput.Context context){
        var old=normalized(now,previous);
        if(token!=null&&token.equals(old.lastToken()))return new CanvasEventCombination.Step(false,old);
        int gate=candidate(actual,old,context);if(gate<0)return new CanvasEventCombination.Step(false,old);
        if(gate!=old.cursor()){
            if(gate!=0)return new CanvasEventCombination.Step(false,new CanvasEventCombination.State(0,0,null,now,token));
            old=CanvasEventCombination.State.empty();
        }
        var input=stages.get(gate).input();boolean ordered=input.mode().equals("ordered");
        var inner=new CanvasEventCombination.State(ordered?0:old.mask(),ordered?(int)old.mask():0,old.started(),old.time(),old.lastToken());
        var step=actual==com.reality.core.event.EventType.INTERVAL?input.stepClock(now,token,inner):input.step(actual,now,token,inner);
        if(!step.fire()&&step.next().equals(inner))return new CanvasEventCombination.Step(false,old);
        if(step.fire()){
            boolean complete=gate==stages.size()-1;
            return new CanvasEventCombination.Step(complete,new CanvasEventCombination.State(0,complete?0:gate+1,null,now,token));
        }
        var next=step.next();return new CanvasEventCombination.Step(false,new CanvasEventCombination.State(ordered?next.cursor():next.mask(),gate,next.started(),next.time(),next.lastToken()));
    }
}
