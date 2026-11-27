package com.reality.core.creator.rule;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerObjects;
import com.reality.core.creator.player.PlayerIdentity;
import com.reality.core.creator.trigger.CanvasBudgetReferences;
import com.reality.core.creator.trigger.CanvasChangeWatch;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;
import com.reality.core.creator.trigger.CanvasTriggerMounts;
import com.reality.core.event.EventType;
import java.util.*;
/** Persisted external rule, independent from a deliverable item. Progress belongs to each player. */
public record ExternalRule(UUID id,String name,boolean enabled,String event,int ticks,String dimension,String scope,
        ItemBlueprint program,CanvasTriggerMounts mounts,CanvasEventCombination combination,long generation,CanvasChangeWatch changeWatch,CanvasTimeBudgetBinding budget,ExternalRuleFlow flow,String playerId,CanvasPlayerObjects playerObjects){
    public ExternalRule(UUID id,String name,boolean enabled,String event,int ticks,String dimension,String scope,ItemBlueprint program,CanvasTriggerMounts mounts,CanvasEventCombination combination,long generation,CanvasChangeWatch changeWatch,CanvasTimeBudgetBinding budget,ExternalRuleFlow flow,String playerId){this(id,name,enabled,event,ticks,dimension,scope,program,mounts,combination,generation,changeWatch,budget,flow,playerId,null);}
    public ExternalRule withPlayerObjects(CanvasPlayerObjects objects){return new ExternalRule(id,name,enabled,event,ticks,dimension,scope,program,mounts,combination,generation,changeWatch,budget,flow,playerId,objects);}
    public ExternalRule(UUID id,String name,boolean enabled,String event,int ticks,String dimension,String scope,ItemBlueprint program,CanvasTriggerMounts mounts,CanvasEventCombination combination,long generation,CanvasChangeWatch changeWatch,CanvasTimeBudgetBinding budget,ExternalRuleFlow flow){this(id,name,enabled,event,ticks,dimension,scope,program,mounts,combination,generation,changeWatch,budget,flow,"");}
    public ExternalRule forPlayer(String value){return new ExternalRule(id,name,enabled,event,ticks,dimension,scope,program,mounts,combination,generation,changeWatch,budget,flow,value,playerObjects);}
    public boolean matchesPlayer(UUID player,String username){return PlayerIdentity.matches(playerId,player,username);}
    public ExternalRule(UUID id,String name,boolean enabled,String event,int ticks,String dimension,String scope,ItemBlueprint program,CanvasTriggerMounts mounts,CanvasEventCombination combination,long generation,CanvasChangeWatch changeWatch,CanvasTimeBudgetBinding budget){this(id,name,enabled,event,ticks,dimension,scope,program,mounts,combination,generation,changeWatch,budget,null);}
    public static final Set<String> JAVASCRIPT_EVENTS=Set.of("eat","attack","hurt","pickup","break","place","use","use_air","sneak_use","attack_air","key_press","key_release","jump","sneak_start","sneak_end","sprint_start","sprint_end","sneak_attack_air","drop","interact","equip","unequip","join","enter","leave");
    public static final Set<String> PLAYER_EVENTS=Set.of("eat","attack","hurt","pickup","break","place","use","use_air","sneak_use","attack_air","key_press","key_release","jump","sneak_start","sneak_end","sprint_start","sprint_end","sneak_attack_air","drop","interact","equip","unequip","join","enter","leave","leave_server","die","death_intercepted","equipment_tick","block_hit","potion_drink","potion_hit","potion_pulse");
    public static boolean worldEvent(EventType type){return type==EventType.WORLD_LOAD||type==EventType.WEATHER_CHANGED;}
    public ExternalRule(UUID id,String name,boolean enabled,String event,int ticks,String dimension,String scope,ItemBlueprint program,CanvasTriggerMounts mounts,CanvasEventCombination combination,long generation,CanvasChangeWatch changeWatch){this(id,name,enabled,event,ticks,dimension,scope,program,mounts,combination,generation,changeWatch,null);}
    public ExternalRule(UUID id,String name,boolean enabled,String event,int ticks,String dimension,String scope,ItemBlueprint program,CanvasTriggerMounts mounts,CanvasEventCombination combination,long generation){this(id,name,enabled,event,ticks,dimension,scope,program,mounts,combination,generation,null);}
    public ExternalRule(UUID id,String name,boolean enabled,String event,int ticks,String dimension,String scope,ItemBlueprint program){this(id,name,enabled,event,ticks,dimension,scope,program,null);}
    public ExternalRule(UUID id,String name,boolean enabled,String event,int ticks,String dimension,String scope,ItemBlueprint program,CanvasTriggerMounts mounts){this(id,name,enabled,event,ticks,dimension,scope,program,mounts,null,0);}
    public ExternalRule{
        playerId=PlayerIdentity.normalize(playerId);
        if(playerObjects!=null&&"world".equals(scope))throw new IllegalArgumentException("玩家属性需要按玩家执行");
        if(!playerId.isEmpty()&&"world".equals(scope))throw new IllegalArgumentException("指定玩家的规则不能使用无玩家的世界独立执行范围");
        Objects.requireNonNull(id);Objects.requireNonNull(name);Objects.requireNonNull(program);eventType(event);
        if(!program.areas().isEmpty())throw new IllegalArgumentException("物品影响范围需要实际物品来源");
        if(name.isBlank()||name.length()>128||ticks<1||generation<0||dimension==null||!Set.of("event","all","world").contains(scope))throw new IllegalArgumentException("规则配置无效");
        if(flow!=null){
            if(mounts!=null||combination!=null||changeWatch!=null||budget!=null||!dimension.equals("*")||!event.equals("tick")||!program.events().isEmpty())
                throw new IllegalArgumentException("多入口规则不能夹带第二套旧入口执行程序");
            flow.validateScope(scope);
        }else{
        CanvasTriggerMounts.validateGlobalEvent(event,mounts,combination);
        if(budget!=null){
            if(!scope.equals("event")||!ExternalRuleFlow.actualEvents().contains(eventType(event))
                    ||combination!=null&&!ExternalRuleFlow.actualEvents().containsAll(combination.events())
                    ||program.events().size()!=1||mounts!=null&&(mounts.spatialTransition()||mounts.timer()!=null&&mounts.timer().enabled()&&!mounts.delayed())
                    ||changeWatch!=null)
                throw new IllegalArgumentException("全局计时储量需要实际玩家动作入口；可叠加动作组合、范围内检查、每日时段和完成后延迟，不能混用另一周期或自动事件");
            budget.validateEvent(program.events().getFirst(),Set.of(EventType.ON_EAT_COMPLETE));
            CanvasBudgetReferences.validate(com.reality.core.variable.VariableDomain.WORLD,program.canvas(),List.of(budget),program.events());
            var subjects=new ArrayList<StudioDataInput.Subject>();
            program.events().forEach(p->{p.references().forEach(r->subjects.add(r.subject()));p.nodes().stream().filter(n->n.effect()!=null).forEach(n->subjects.add(n.effect().subject()));});
            if(subjects.stream().anyMatch(s->!Set.of(com.reality.core.variable.VariableDomain.PLAYER,com.reality.core.variable.VariableDomain.WORLD).contains(s.domain())||!Set.of(StudioDataInput.Role.DEFAULT,StudioDataInput.Role.ACTOR).contains(s.role())))
                throw new IllegalArgumentException("全局储量只使用原实际玩家与世界，不借用观察者或其它对象");
        }else if(program.events().stream().anyMatch(p->p.references().stream().anyMatch(r->r.kind()==StudioDataInput.Kind.TIMER)||p.nodes().stream().anyMatch(n->n.effect()!=null&&n.effect().timingValue())))
            throw new IllegalArgumentException("全局计时引用必须绑定本规则的计时储量");
        if(program.events().stream().anyMatch(p->p.singlePeriodicWindow()||p.reactiveWindow()||p.actionInterval()!=null))throw new IllegalArgumentException("全局周期／变化／持续时段由规则入口持有，不能夹带物理对象时间条件");
        if(program.events().stream().anyMatch(p->p.sequence()!=null||p.functionSource()!=null))throw new IllegalArgumentException("全局规则尚未接入对象逐卡进度，不能在规则入口内部夹带连续流程");
        if(program.events().stream().flatMap(p->p.nodes().stream()).anyMatch(n->n.script()!=null)){
            validateJavaScriptEntry(event,scope,mounts,combination,changeWatch);
            if(mounts!=null&&mounts.range()!=null)validateJavaScriptRegion(mounts.range().region());
            validateJavaScriptProgram(program);
            for(var p:program.events()){
                if(p.schedule()!=null||p.combination()!=null||p.delay()!=null||p.transition()!=null||p.changeWatch()!=null||p.timeWindow()!=null)throw new IllegalArgumentException("代码卡不支持异步事件图；时间窗由规则入口持有");
                for(var n:p.nodes()){if(n.region()!=null)validateJavaScriptRegion(n.region());if(n.script()!=null&&!Set.of("actor","world").containsAll(n.script().permissions().keySet()))throw new IllegalArgumentException("全局代码只支持发起者与世界权限");}
                if(scope.equals("world")&&(p.references().stream().anyMatch(r->r.source()!=com.reality.core.variable.VariableDomain.WORLD)
                        ||p.nodes().stream().anyMatch(n->n.region()!=null||n.effect()!=null&&n.effect().target()!=com.reality.core.variable.VariableDomain.WORLD
                        ||n.script()!=null&&n.script().permissions().containsKey("actor"))
                        ||mounts!=null&&mounts.range()!=null&&mounts.range().enabled()))
                    throw new IllegalArgumentException("世界独立代码只能使用世界数据，不能借用玩家、位置或发起者权限");
            }
        }
        if(event.equals("change")){
            if(program.events().size()!=1||program.events().getFirst().schedule()!=null||program.events().getFirst().delay()!=null||program.events().getFirst().combination()!=null)throw new IllegalArgumentException("数值改变需要单个无组合和延迟的入口");
            if(changeWatch==null||!Set.of("all","world").contains(scope)||combination!=null||mounts!=null&&(mounts.spatialTransition()||mounts.timer()!=null&&mounts.timer().enabled()&&!mounts.delayed()))throw new IllegalArgumentException("数值改变按本玩家 / 世界监听，可挂范围内检查及保留原连锁的延迟；不能以另一周期代替变化");
            if(scope.equals("world")&&changeWatch.references().stream().anyMatch(r->r.source()!=com.reality.core.variable.VariableDomain.WORLD))throw new IllegalArgumentException("世界独立执行只能监听世界数值");
        }else if(changeWatch!=null)throw new IllegalArgumentException("只有数值改变事件可使用监听配置");
        if(event.equals("sustain")){
            if(!scope.equals("all")||combination!=null||mounts!=null&&(mounts.delayed()||mounts.spatialTransition()||mounts.timer()!=null&&mounts.timer().enabled()))throw new IllegalArgumentException("持续状态按在线玩家检查，可挂范围内检查，不使用组合或定时挂载");
            if(program.events().size()!=1||program.events().getFirst().schedule()!=null||program.events().getFirst().delay()!=null||program.events().getFirst().combination()!=null)throw new IllegalArgumentException("持续状态需要一个无组合和延迟的检查入口");
            for(var p:program.events())for(var n:p.nodes())if(n.effect()!=null){var e=n.effect();if(!e.sustainedMedia()&&e.nativeStatus()==null&&e.status()==null||e.nativeStatus()!=null&&!e.nativeStatus().enabled()||e.status()!=null&&!e.status().enabled()||e.target()!=com.reality.core.variable.VariableDomain.PLAYER||e.role()!=null&&e.role()!=StudioDataInput.Role.ACTOR)throw new IllegalArgumentException("持续检查只续加本玩家的药水 / 临时数值状态；清除与普通数值操作请用实际事件或间隔 tick");}
        }
        if(combination!=null){
            if(combination.mode().equals("staged"))throw new IllegalArgumentException("全局规则入口不能直接声明内部逐卡组合");
            if(!scope.equals("event")||combination.events().getFirst()!=eventType(event))throw new IllegalArgumentException("全局组合按各玩家独立累计，完成效果属于该玩家");
            for(var e:combination.events())if(e==EventType.VARIABLE_CHANGED)throw new IllegalArgumentException("数值改变需要保留同一连锁，请先使用独立触发卡");else eventName(e);
            if(mounts!=null&&mounts.timer()!=null&&mounts.timer().enabled()&&mounts.timer().mode().equals("interval"))throw new IllegalArgumentException("全局组合可挂完成后延迟、范围和时间窗；周期请在组合事件中配置，不能再挂第二个周期定时");
        }
    }
    }
    public List<CanvasEventProgram> eventPrograms(){return flow==null?program.events():flow.programs();}
    public static void validateJavaScriptEntry(String event,String scope,CanvasTriggerMounts mounts,CanvasEventCombination combination,CanvasChangeWatch changeWatch){
        boolean clock=Set.of("tick","day").contains(event);
        boolean supported=clock?Set.of("all","world").contains(scope):scope.equals("event")&&JAVASCRIPT_EVENTS.contains(event);
        if(!supported||combination!=null||changeWatch!=null||mounts!=null&&(mounts.delayed()||mounts.spatialTransition()
                ||mounts.timer()!=null&&mounts.timer().enabled()&&!mounts.timer().mode().equals("window")
                &&!(event.equals("tick")&&mounts.timer().mode().equals("interval"))))
            throw new IllegalArgumentException("代码卡支持全局即时动作或单个周期／每日入口；组合、延迟、变化、持续、范围跨越和另一时钟尚未接通");
    }
    public boolean scheduledJavaScript(){return combination==null&&Set.of("tick","day").contains(event)
            &&program.events().stream().flatMap(p->p.nodes().stream()).anyMatch(n->n.script()!=null);}
    /** Filter code clocks before any player walk or async request; opening a window never catches up. */
    public boolean javaScriptClockDue(long now,boolean dayChanged){
        if(!enabled||!scheduledJavaScript()||now<=0)return false;
        long interval=mounts!=null&&mounts.timer()!=null&&mounts.timer().enabled()&&mounts.timer().mode().equals("interval")?mounts.timer().duration():ticks;
        return event.equals("day")?dayChanged:now%interval==0;
    }
    /** Spatial guards read the event actor, never infer an observer or borrow another player. */
    private static void validateJavaScriptRegion(CanvasRegion region){
        if(!region.subject().equals("actor")||region.shape().equals("sphere")&&!Set.of("fixed","actor").contains(region.origin()))
            throw new IllegalArgumentException("全局代码范围只检查发起者位置；球心可选固定坐标或发起者");
    }
    /** Persisted JSON must obey the same envelope as editor compilation; runtime does not filter inner event types. */
    private static void validateJavaScriptProgram(ItemBlueprint program){
        if(program.events().size()!=1)throw new IllegalArgumentException("代码规则需要唯一事件图，不能绕过规则入口另加事件");
        var event=program.events().getFirst();
        if(event.event()!=EventType.ON_EAT_COMPLETE||event.id()==null||event.nodes().stream().filter(CanvasEventProgram.Node::trigger).count()!=1)
            throw new IllegalArgumentException("代码规则需要一个合成事件图和唯一触发入口；实际事件由规则配置决定");
        if(event.nodes().stream().filter(n->n.script()!=null).count()>16)throw new IllegalArgumentException("同一规则最多 16 张代码卡");
        for(var node:event.nodes()){
            if(node.effect()!=null&&(!node.tests().isEmpty()||node.region()!=null||node.trigger()||!node.outputs().isEmpty()))
                throw new IllegalArgumentException("代码规则的效果卡必须是独立末端，不能合并范围、条件或触发入口");
            if(node.trigger()&&(!node.tests().isEmpty()||node.region()!=null)||node.region()!=null&&!node.tests().isEmpty())
                throw new IllegalArgumentException("代码规则的触发、范围和数值检查必须分为独立节点");
        }
        for(var ref:event.references())if(!Set.of(com.reality.core.variable.VariableDomain.PLAYER,com.reality.core.variable.VariableDomain.WORLD).contains(ref.source())||ref.role()!=null&&ref.role()!=StudioDataInput.Role.ACTOR)
            throw new IllegalArgumentException("全局代码条件只支持发起者与世界");
        for(var node:event.nodes())if(node.effect()!=null){var effect=node.effect();if(!Set.of(com.reality.core.variable.VariableDomain.PLAYER,com.reality.core.variable.VariableDomain.WORLD).contains(effect.target())||effect.role()!=null&&effect.role()!=StudioDataInput.Role.ACTOR)
            throw new IllegalArgumentException("全局代码输出只支持发起者与世界");}
        var prefix=new ArrayDeque<Integer>();var visited=new HashSet<Integer>();prefix.add(0);boolean trigger=false;
        while(!prefix.isEmpty()){
            int index=prefix.remove();if(!visited.add(index))continue;var node=event.nodes().get(index);
            if(node.trigger()){trigger=true;continue;}
            if(node.effect()!=null||node.script()!=null)throw new IllegalArgumentException("代码规则的所有输出必须经过触发入口");
            for(var edge:node.outputs())prefix.add(edge.target());
        }
        if(!trigger)throw new IllegalArgumentException("代码规则的触发入口不可达");
    }
    public List<String> listenedEvents(){if(playerObjects!=null&&eventPrograms().isEmpty())return List.of();return flow!=null?flow.programs().stream().flatMap(p->(p.combination()==null?List.of(p.event()):p.combination().events()).stream()).map(ExternalRule::eventName).distinct().toList():combination==null?List.of(event):combination.events().stream().map(ExternalRule::eventName).distinct().toList();}
    public boolean singlePeriodicWindow(){return combination==null&&event.equals("tick")&&mounts!=null&&mounts.window()!=null&&mounts.window().enabled();}
    public boolean singlePeriodicWindowDelayed(){return singlePeriodicWindow()&&mounts.delayed();}
    public boolean reactiveWindow(){return Set.of("change","sustain").contains(event)&&mounts!=null&&mounts.timeWindow()!=null;}
    /** Filter before player iteration or condition snapshots; opening a window never resets this clock. */
    public boolean singlePeriodicWindowDue(long now){
        if(!enabled||!singlePeriodicWindow()||now<=0)return false;
        long interval=mounts.timer()!=null&&mounts.timer().enabled()&&mounts.timer().mode().equals("interval")?mounts.timer().duration():ticks;
        return now%interval==0;
    }
    /** One pulse per actual clock sample, never catch-up/replay for ticks missed while offline.
     * Simultaneous sources keep day-before-tick order regardless of the author's ordered list. */
    public List<String> scheduledInputs(long now,boolean dayChanged){
        if(combination==null||!enabled||now<0)return List.of();
        boolean day=dayChanged&&combination.events().contains(EventType.DAY_CHANGED);
        boolean tick=now>0&&now%ticks==0&&combination.events().contains(EventType.INTERVAL);
        return day?(tick?List.of("day","tick"):List.of("day")):(tick?List.of("tick"):List.of());
    }
    public ExternalRule enabled(boolean value){return new ExternalRule(id,name,value,event,ticks,dimension,scope,program,mounts,combination,generation,changeWatch,budget,flow,playerId,playerObjects);}
    public ExternalRule generation(long value){return new ExternalRule(id,name,enabled,event,ticks,dimension,scope,program,mounts,combination,value,changeWatch,budget,flow,playerId,playerObjects);}
    public static EventType eventType(String event){return switch(event){
        case "eat"->EventType.ON_EAT_COMPLETE;case "attack"->EventType.ON_DAMAGE;case "hurt"->EventType.ON_DAMAGED;
        case "pickup"->EventType.ON_PICKUP;case "break"->EventType.ON_BREAK_COMPLETE;case "place"->EventType.ON_PLACE_COMPLETE;
        case "key_press"->EventType.ON_KEY_PRESS;case "key_release"->EventType.ON_KEY_RELEASE;case "jump"->EventType.ON_JUMP;case "sneak_start"->EventType.ON_SNEAK_START;case "sneak_end"->EventType.ON_SNEAK_END;case "sprint_start"->EventType.ON_SPRINT_START;case "sprint_end"->EventType.ON_SPRINT_END;case "use"->EventType.ON_USE_COMPLETE;case "use_air"->EventType.ON_USE_AIR;case "sneak_use"->EventType.ON_SNEAK_USE;case "attack_air"->EventType.ON_ATTACK_AIR;case "sneak_attack_air"->EventType.ON_SNEAK_ATTACK_AIR;case "drop"->EventType.ON_DROP;
        case "interact"->EventType.ON_INTERACT;case "equip"->EventType.ON_EQUIP;case "unequip"->EventType.ON_UNEQUIP;
        case "death_intercepted"->EventType.PLAYER_DEATH_INTERCEPTED;case "die"->EventType.ON_DEATH;case "equipment_tick"->EventType.ON_EQUIPMENT_TICK;case "block_hit"->EventType.ON_BLOCK;
        case "potion_drink"->EventType.ON_POTION_DRINK;case "potion_hit"->EventType.ON_POTION_HIT;case "potion_pulse"->EventType.ON_POTION_PULSE;
        case "world_load"->EventType.WORLD_LOAD;case "weather_change"->EventType.WEATHER_CHANGED;
        case "change"->EventType.VARIABLE_CHANGED;case "tick","sustain"->EventType.INTERVAL;case "day"->EventType.DAY_CHANGED;case "join"->EventType.PLAYER_JOIN;case "leave_server"->EventType.PLAYER_LEAVE;
        case "enter"->EventType.ON_ENTER_DIMENSION;case "leave"->EventType.ON_LEAVE_DIMENSION;
        case "enter_range"->EventType.ON_ENTER_RANGE;case "leave_range"->EventType.ON_LEAVE_RANGE;
        default->throw new IllegalArgumentException("未接入全局事件："+event);
    };}
    public static String eventName(EventType event){return switch(event){
        case ON_EAT_COMPLETE->"eat";case ON_DAMAGE->"attack";case ON_DAMAGED->"hurt";case ON_PICKUP->"pickup";
        case ON_BREAK_COMPLETE->"break";case ON_PLACE_COMPLETE->"place";case ON_KEY_PRESS->"key_press";case ON_KEY_RELEASE->"key_release";case ON_JUMP->"jump";case ON_SNEAK_START->"sneak_start";case ON_SNEAK_END->"sneak_end";case ON_SPRINT_START->"sprint_start";case ON_SPRINT_END->"sprint_end";case ON_USE_COMPLETE->"use";case ON_USE_AIR->"use_air";case ON_SNEAK_USE->"sneak_use";case ON_ATTACK_AIR->"attack_air";case ON_SNEAK_ATTACK_AIR->"sneak_attack_air";
        case ON_DROP->"drop";case ON_INTERACT->"interact";case ON_EQUIP->"equip";case ON_UNEQUIP->"unequip";
        case PLAYER_DEATH_INTERCEPTED->"death_intercepted";case ON_DEATH->"die";case ON_EQUIPMENT_TICK->"equipment_tick";case ON_BLOCK->"block_hit";
        case ON_POTION_DRINK->"potion_drink";case ON_POTION_HIT->"potion_hit";case ON_POTION_PULSE->"potion_pulse";
        case WORLD_LOAD->"world_load";case WEATHER_CHANGED->"weather_change";
        case VARIABLE_CHANGED->"change";case INTERVAL->"tick";case CONDITION_SUSTAINED->"sustain";case DAY_CHANGED->"day";case PLAYER_JOIN->"join";case PLAYER_LEAVE->"leave_server";
        case ON_ENTER_DIMENSION->"enter";case ON_LEAVE_DIMENSION->"leave";case ON_ENTER_RANGE->"enter_range";case ON_LEAVE_RANGE->"leave_range";
        default->throw new IllegalArgumentException("未接入全局事件："+event);
    };}
}
