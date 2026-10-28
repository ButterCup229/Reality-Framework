package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasPhysicalScripts;

import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Entity self is never a player actor. A selected recipient is never an observer. */
public record CanvasEntityEvent(CanvasEventProgram program,Players players,CanvasTimeBudgetBinding budget){
    public CanvasEntityEvent(CanvasEventProgram program,Players players){this(program,players,null);}
    @Override public String toString(){return "CanvasEntityEvent[program="+program+", players="+players+(budget==null?"":", budget="+budget)+"]";}
    public record Players(String mode,CanvasRegion region){
        public Players{
            if(!Set.of("user","target","range","none").contains(mode)||mode.equals("range")!=(region!=null))throw new IllegalArgumentException("生物玩家选择无效");
            if(region!=null&&(!region.subject().equals("target")||region.shape().equals("sphere")&&!Set.of("self","fixed").contains(region.origin())))throw new IllegalArgumentException("选择玩家的范围须检查目标，以本实体或固定位置为中心");
        }
    }
    public CanvasEntityEvent{
        Objects.requireNonNull(program);Objects.requireNonNull(players);
        if(program.nodes().stream().anyMatch(n->n.effect()!=null&&(n.effect().displayAction()!=null||n.effect().behaviorAction()!=null)))throw new IllegalArgumentException("事件玩家显示／行为只用于玩家规则，不可夹带在生物内");
        if(program.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().worldAction()!=null))throw new IllegalArgumentException("世界设置子卡属于世界规则画板，不能夹带在生物配置内");
        if(budget!=null)budget.validateEvent(program,Set.of(EventType.ON_INTERACT,EventType.ON_DAMAGE,EventType.ON_DAMAGED,EventType.ON_DEATH),true,true);
        if(program.sequence()!=null)for(var stage:program.sequence().stages())if(stage.budget()!=null)stage.budget().validate(stage,Set.of(EventType.ON_INTERACT,EventType.ON_DAMAGE,EventType.ON_DAMAGED,EventType.ON_DEATH));
        if(!Set.of(EventType.ON_INTERACT,EventType.ON_DAMAGE,EventType.ON_DAMAGED,EventType.ON_DEATH,EventType.INTERVAL,EventType.VARIABLE_CHANGED,EventType.CONDITION_SUSTAINED,EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE).contains(program.event()))throw new IllegalArgumentException("尚未接通此生物事件");
        if(program.combination()!=null&&program.combination().events().stream().anyMatch(e->!Set.of(EventType.ON_INTERACT,EventType.ON_DAMAGE,EventType.ON_DAMAGED,EventType.ON_DEATH,EventType.INTERVAL,EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE,EventType.VARIABLE_CHANGED).contains(e)))throw new IllegalArgumentException("生物累计组合接受互动、攻击命中、受伤、死亡、范围跨越、数值变化及本地周期");
        var events=program.combination()==null?List.of(program.event()):program.combination().events();
        boolean actor=events.stream().allMatch(e->Set.of(EventType.ON_INTERACT,EventType.ON_DAMAGED,EventType.ON_DEATH).contains(e));
        CanvasPhysicalScripts.object(program,actor,!players.mode().equals("none"),true);
        boolean personalClock=program.combination()!=null&&(program.periodicCombination()||program.spatialCombination()||program.changeWatch()!=null)&&program.combination().persistent()&&program.combination().requiresParticipant();
        for(var source:program.eventSources())if(source.range()!=null){var region=source.range().region();position(region.subject(),false,players);if(region.shape().equals("sphere"))position(region.origin(),false,players);}
        if(players.mode().equals("user")&&!actor&&!(personalClock&&events.stream().allMatch(e->Set.of(EventType.INTERVAL,EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE,EventType.VARIABLE_CHANGED,EventType.ON_INTERACT,EventType.ON_DAMAGED,EventType.ON_DEATH).contains(e))))throw new IllegalArgumentException("实体主动攻击及自动事件没有玩家使用者；攻击请选本次命中玩家，自动事件选范围或仅实体与世界");
        if(players.mode().equals("target")&&events.stream().anyMatch(e->e!=EventType.ON_DAMAGE&&!(personalClock&&(e==EventType.INTERVAL||e==EventType.VARIABLE_CHANGED||CanvasEventProgram.spatialEvent(e)))))throw new IllegalArgumentException("本次命中玩家仅用于实体攻击命中或攻击与自动输入的累计组合");
        var refs=new ArrayList<>(program.references());
        if(program.changeWatch()!=null)refs.addAll(program.changeWatch().references());
        for(var n:program.nodes()){
            if(n.effect()!=null)refs.add(StudioDataInput.builtin(n.effect().subject(),"effect_target"));
            if(n.region()!=null){position(n.region().subject(),actor,players);if(n.region().shape().equals("sphere"))position(n.region().origin(),actor,players);}
        }
        if(program.delay()!=null&&program.delay().range()!=null&&program.delay().range().enabled()){
            var region=program.delay().range().region();position(region.subject(),actor,players);if(region.shape().equals("sphere"))position(region.origin(),actor,players);
        }
        if(program.sequence()!=null)for(var stage:program.sequence().stages())if(stage.cancellation()!=null){var region=stage.cancellation().range().region();position(region.subject(),actor,players);if(region.shape().equals("sphere"))position(region.origin(),actor,players);}
        for(var ref:refs){
            if(!Set.of(VariableDomain.ENTITY,VariableDomain.PLAYER,VariableDomain.WORLD).contains(ref.source())||ref.role()==StudioDataInput.Role.OBSERVER||ref.source()==VariableDomain.ENTITY&&ref.role()==StudioDataInput.Role.TARGET)throw new IllegalArgumentException("生物事件只使用自身、世界及明确玩家，不借用观看者或别的实体");
            if(ref.source()==VariableDomain.PLAYER){if(ref.role()==StudioDataInput.Role.TARGET){if(players.mode().equals("none"))throw new IllegalArgumentException("目标玩家需要明确选择");}else if(!actor)throw new IllegalArgumentException("此事件没有玩家发起者；请使用明确选中的目标玩家");}
        }
    }
    private static void position(String subject,boolean actor,Players players){
        if(subject.equals("observer")||subject.equals("actor")&&!actor||subject.equals("target")&&players.mode().equals("none"))throw new IllegalArgumentException("范围引用了此事件不存在的角色");
    }
}
