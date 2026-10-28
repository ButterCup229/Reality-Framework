package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasPhysicalScripts;

import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** A real event source and an explicit player audience are independent. */
public record CanvasBlockEvent(CanvasEventProgram program, Players players, CanvasTimeBudgetBinding budget) {
    public CanvasBlockEvent(CanvasEventProgram program,Players players){this(program,players,null);}
    @Override public String toString(){return "CanvasBlockEvent[program="+program+", players="+players+(budget==null?"":", budget="+budget)+"]";}
    public record Players(String mode, CanvasRegion region) {
        public Players {
            if(!Set.of("user","range","none").contains(mode))throw new IllegalArgumentException("方块玩家选择无效");
            if(mode.equals("range")!=(region!=null))throw new IllegalArgumentException("范围玩家需要明确范围");
            if(region!=null&&(!region.subject().equals("target")||region.shape().equals("sphere")&&!Set.of("fixed","self").contains(region.origin())))throw new IllegalArgumentException("玩家选择范围检查目标玩家，以方块或固定坐标为中心");
        }
    }
    public CanvasBlockEvent {
        Objects.requireNonNull(program);Objects.requireNonNull(players);
        if(program.nodes().stream().anyMatch(n->n.effect()!=null&&(n.effect().displayAction()!=null||n.effect().behaviorAction()!=null)))throw new IllegalArgumentException("事件玩家显示／行为只用于玩家规则，不可夹带在方块内");
        if(program.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().worldAction()!=null))throw new IllegalArgumentException("世界设置子卡属于世界规则画板，不能夹带在方块配置内");
        if(budget!=null)budget.validateEvent(program,Set.of(EventType.ON_INTERACT,EventType.ON_BREAK_COMPLETE),true,true);
        if(program.sequence()!=null)for(var stage:program.sequence().stages())if(stage.budget()!=null)stage.budget().validate(stage,Set.of(EventType.ON_INTERACT,EventType.ON_BREAK_COMPLETE));
        if(!Set.of(EventType.ON_INTERACT,EventType.ON_BREAK_COMPLETE,EventType.INTERVAL,EventType.VARIABLE_CHANGED,EventType.CONDITION_SUSTAINED,EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE).contains(program.event()))throw new IllegalArgumentException("方块不支持此事件");
        var inputs=program.combination()==null?List.of(program.event()):program.combination().events();
        if(program.combination()!=null&&inputs.stream().anyMatch(e->!Set.of(EventType.ON_INTERACT,EventType.ON_BREAK_COMPLETE,EventType.INTERVAL,EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE,EventType.VARIABLE_CHANGED).contains(e)))throw new IllegalArgumentException("方块累计组合接受实际互动、实际挖掘完成、范围跨越、数值变化及本地周期");
        boolean userEvent=inputs.stream().allMatch(e->Set.of(EventType.ON_INTERACT,EventType.ON_BREAK_COMPLETE).contains(e));
        boolean personalClock=program.combination()!=null&&(program.periodicCombination()||program.spatialCombination()||program.changeWatch()!=null)&&program.combination().persistent()&&program.combination().requiresParticipant();
        CanvasPhysicalScripts.object(program,userEvent,!players.mode().equals("none"),false);
        for(var source:program.eventSources())if(source.range()!=null){var region=source.range().region();validatePosition(region.subject(),false,players);if(region.shape().equals("sphere"))validatePosition(region.origin(),false,players);}
        if(program.delay()!=null&&program.delay().range()!=null&&program.delay().range().enabled()){var region=program.delay().range().region();validatePosition(region.subject(),userEvent,players);if(region.shape().equals("sphere"))validatePosition(region.origin(),userEvent,players);}
        if(program.sequence()!=null)for(var stage:program.sequence().stages())if(stage.cancellation()!=null){var region=stage.cancellation().range().region();validatePosition(region.subject(),userEvent,players);if(region.shape().equals("sphere"))validatePosition(region.origin(),userEvent,players);}
        if(!userEvent&&!personalClock&&players.mode().equals("user"))throw new IllegalArgumentException("自动事件没有使用者，请选择范围内玩家或仅方块 / 世界");
        var refs=new ArrayList<>(program.references());if(program.changeWatch()!=null)refs.addAll(program.changeWatch().references());
        for(var node:program.nodes())if(node.effect()!=null)refs.add(StudioDataInput.builtin(node.effect().subject(),"effect_target"));
        for(var node:program.nodes())if(node.region()!=null){validatePosition(node.region().subject(),userEvent,players);if(node.region().shape().equals("sphere"))validatePosition(node.region().origin(),userEvent,players);}
        for(var ref:refs){
            if(!Set.of(VariableDomain.BLOCK,VariableDomain.WORLD,VariableDomain.PLAYER).contains(ref.source()))throw new IllegalArgumentException("方块不能读写已经离开的手持物品或未选择的实体");
            if(ref.source()!=VariableDomain.PLAYER)continue;
            if(ref.role()==StudioDataInput.Role.OBSERVER)throw new IllegalArgumentException("自动执行不借用观看者");
            if(ref.role()==StudioDataInput.Role.TARGET){if(players.mode().equals("none"))throw new IllegalArgumentException("目标玩家效果需要选择使用者或范围内玩家");}
            else if(!userEvent)throw new IllegalArgumentException("自动事件没有实际使用者；请读取选中的目标玩家");
        }
    }
    private static void validatePosition(String subject,boolean userEvent,Players players){
        if(subject.equals("observer")||subject.equals("actor")&&!userEvent)throw new IllegalArgumentException("自动方块范围不能借用使用者或观看者位置");
        if(subject.equals("target")&&players.mode().equals("none"))throw new IllegalArgumentException("范围检查目标位置需要明确选择玩家");
    }
}
