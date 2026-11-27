package com.reality.core.creator.trigger;

import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.effect.CanvasNativeAttributes;
import com.reality.core.creator.effect.CanvasStatusPresentation;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.media.CanvasMediaAction;
import com.reality.core.creator.player.CanvasPlayerBehaviorAction;
import com.reality.core.creator.player.CanvasPlayerDisplayAction;
import com.reality.core.creator.player.CanvasPlayerRecipients;
import com.reality.core.creator.player.CanvasPlayerInventoryAction;
import com.reality.core.creator.rule.CanvasWorldAction;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.variable.VariableDomain;
import com.reality.core.id.VariableId;
import com.reality.core.event.EventType;
import java.util.*;
/** Event branches are separate from read-only visual evaluation and frozen to the selected owner. */
public record CanvasEventProgram(UUID owner,EventType event,List<Node> nodes,UUID id,CanvasTimer schedule,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition,CanvasObjectChangeWatch changeWatch,CanvasTimeWindow timeWindow,Long actionInterval,UUID functionSource,CanvasEventSequence sequence){
    public CanvasEventProgram(UUID owner,EventType event,List<Node> nodes,UUID id,CanvasTimer schedule,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition,CanvasObjectChangeWatch changeWatch,CanvasTimeWindow timeWindow,Long actionInterval,UUID functionSource){this(owner,event,nodes,id,schedule,combination,delay,transition,changeWatch,timeWindow,actionInterval,functionSource,null);}
    public CanvasEventProgram(UUID owner,EventType event,List<Node> nodes,UUID id,CanvasTimer schedule,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition,CanvasObjectChangeWatch changeWatch,CanvasTimeWindow timeWindow,Long actionInterval){this(owner,event,nodes,id,schedule,combination,delay,transition,changeWatch,timeWindow,actionInterval,null);}
    public CanvasEventProgram(UUID owner,EventType event,List<Node> nodes,UUID id,CanvasTimer schedule,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition,CanvasObjectChangeWatch changeWatch,CanvasTimeWindow timeWindow){this(owner,event,nodes,id,schedule,combination,delay,transition,changeWatch,timeWindow,null);}
    public CanvasEventProgram(UUID owner,EventType event,List<Node> nodes,UUID id,CanvasTimer schedule,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition,CanvasObjectChangeWatch changeWatch){this(owner,event,nodes,id,schedule,combination,delay,transition,changeWatch,null);}
    public CanvasEventProgram(UUID owner,EventType event,List<Node> nodes,UUID id,CanvasTimer schedule,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition){this(owner,event,nodes,id,schedule,combination,delay,transition,null);}
    public CanvasEventProgram(UUID owner,EventType event,List<Node> nodes,UUID id,CanvasTimer schedule,CanvasEventCombination combination,CanvasTriggerMounts delay){this(owner,event,nodes,id,schedule,combination,delay,null);}
    public CanvasEventProgram(UUID owner,EventType event,List<Node> nodes,UUID id,CanvasTimer schedule,CanvasEventCombination combination){this(owner,event,nodes,id,schedule,combination,null);}
    public CanvasEventProgram(UUID owner,EventType event,List<Node> nodes,UUID id,CanvasTimer schedule){this(owner,event,nodes,id,schedule,null);}
    public CanvasEventProgram(UUID owner,EventType event,List<Node> nodes){this(owner,event,nodes,null,null);}
    public record Status(String id,long duration,boolean enabled,CanvasStatusPresentation presentation){public Status(String id,long duration,boolean enabled){this(id,duration,enabled,null);}public Status{VariableId.parse(id);if(duration<=0)throw new IllegalArgumentException("状态持续 tick 必须为正整数");}}
    /** Displayed levels are one-based. Bounds are native serialization limits, never silent clamps. */
    public record NativeStatus(String id,int duration,int level,boolean enabled,CanvasStatusPresentation presentation){public NativeStatus(String id,int duration,int level,boolean enabled){this(id,duration,level,enabled,null);}public NativeStatus{VariableId.parse(id);if(duration<=0||level<1||level>256)throw new IllegalArgumentException("药水状态需要正整数 tick，等级为 1–256（原生格式范围）");}}
    public record Rotation(float yaw, float pitch) {
        public Rotation {
            if (!Float.isFinite(yaw) || !Float.isFinite(pitch) || Math.abs(pitch)>90)
                throw new IllegalArgumentException("Invalid player rotation");
        }
    }
    public record Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus,Boolean timing,CanvasWorldAction worldAction,CanvasPlayerDisplayAction displayAction,CanvasPlayerBehaviorAction behaviorAction,CanvasMediaAction mediaAction,CanvasPlayerRecipients recipients,Integer attributeDuration,CanvasPlayerInventoryAction inventoryAction, Rotation rotation) {
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus,Boolean timing,CanvasWorldAction worldAction,CanvasPlayerDisplayAction displayAction,CanvasPlayerBehaviorAction behaviorAction,CanvasMediaAction mediaAction,CanvasPlayerRecipients recipients,Integer attributeDuration,CanvasPlayerInventoryAction inventoryAction) {
            this(operation, target, variable, value, priority, grantSource, sourceId, role, status, nativeStatus, timing, worldAction, displayAction, behaviorAction, mediaAction, recipients, attributeDuration, inventoryAction, null);
        }
        public static Effect rotateActor(Rotation rotation, int priority, String source) {
            return new Effect("rotation", VariableDomain.PLAYER, null, 0, priority, null, source,
                    StudioDataInput.Role.ACTOR, null, null, null, null, null, null, null, null, null, null, rotation);
        }
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus,Boolean timing,CanvasWorldAction worldAction,CanvasPlayerDisplayAction displayAction,CanvasPlayerBehaviorAction behaviorAction,CanvasMediaAction mediaAction,CanvasPlayerRecipients recipients,Integer attributeDuration){this(operation,target,variable,value,priority,grantSource,sourceId,role,status,nativeStatus,timing,worldAction,displayAction,behaviorAction,mediaAction,recipients,attributeDuration,null);}
        public Effect withInventoryAction(CanvasPlayerInventoryAction action){return new Effect("player_inventory",target,null,0,priority,null,sourceId,role,null,null,null,null,null,null,null,recipients,null,action);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus,Boolean timing,CanvasWorldAction worldAction,CanvasPlayerDisplayAction displayAction,CanvasPlayerBehaviorAction behaviorAction,CanvasMediaAction mediaAction,CanvasPlayerRecipients recipients){this(operation,target,variable,value,priority,grantSource,sourceId,role,status,nativeStatus,timing,worldAction,displayAction,behaviorAction,mediaAction,recipients,null);}
        public Effect withAttributeDuration(Integer ticks){return new Effect(operation,target,variable,value,priority,grantSource,sourceId,role,status,nativeStatus,timing,worldAction,displayAction,behaviorAction,mediaAction,recipients,ticks,inventoryAction);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus,Boolean timing,CanvasWorldAction worldAction,CanvasPlayerDisplayAction displayAction,CanvasPlayerBehaviorAction behaviorAction,CanvasMediaAction mediaAction){this(operation,target,variable,value,priority,grantSource,sourceId,role,status,nativeStatus,timing,worldAction,displayAction,behaviorAction,mediaAction,null);}
        public Effect withRecipients(CanvasPlayerRecipients value){return new Effect(operation,target,variable,this.value,priority,grantSource,sourceId,role,status,nativeStatus,timing,worldAction,displayAction,behaviorAction,mediaAction,value,attributeDuration,inventoryAction);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus,Boolean timing,CanvasWorldAction worldAction,CanvasPlayerDisplayAction displayAction,CanvasPlayerBehaviorAction behaviorAction){this(operation,target,variable,value,priority,grantSource,sourceId,role,status,nativeStatus,timing,worldAction,displayAction,behaviorAction,null);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus,Boolean timing,CanvasWorldAction worldAction,CanvasPlayerDisplayAction displayAction){this(operation,target,variable,value,priority,grantSource,sourceId,role,status,nativeStatus,timing,worldAction,displayAction,null);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus,Boolean timing,CanvasWorldAction worldAction){this(operation,target,variable,value,priority,grantSource,sourceId,role,status,nativeStatus,timing,worldAction,null);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus,Boolean timing){this(operation,target,variable,value,priority,grantSource,sourceId,role,status,nativeStatus,timing,null);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status,NativeStatus nativeStatus){this(operation,target,variable,value,priority,grantSource,sourceId,role,status,nativeStatus,null);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role,Status status){this(operation,target,variable,value,priority,grantSource,sourceId,role,status,null);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId,StudioDataInput.Role role){this(operation,target,variable,value,priority,grantSource,sourceId,role,null);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource,String sourceId){this(operation,target,variable,value,priority,grantSource,sourceId,null);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority,String grantSource){this(operation,target,variable,value,priority,grantSource,null);}
        public Effect(String operation,VariableDomain target,String variable,double value,int priority){this(operation,target,variable,value,priority,null);}
        public StudioDataInput.Subject subject(){return new StudioDataInput.Subject(target,role);}
        public boolean sustainedMedia(){return mediaAction!=null&&mediaAction.sustained();}
        public boolean quotaAction(){return operation.startsWith("quota_");}
        public boolean nativeAttribute(){return CanvasNativeAttributes.operation(operation);}
        public boolean databaseValue(){return Set.of("add","set","grant","remove","revoke","buff").contains(operation);}
        public boolean timingValue(){return Boolean.TRUE.equals(timing);}
        @Override public String toString(){return "Effect[operation="+operation+", target="+target+", variable="+variable+", value="+value+", priority="+priority+", grantSource="+grantSource+", sourceId="+sourceId+(role==null?"":", role="+role)+(status==null?"":", status="+status)+(nativeStatus==null?"":", nativeStatus="+nativeStatus)+(timing==null?"":", timing="+timing)+(worldAction==null?"":", worldAction="+worldAction)+(displayAction==null?"":", displayAction="+displayAction)+(behaviorAction==null?"":", behaviorAction="+behaviorAction)+(mediaAction==null?"":", mediaAction="+mediaAction)+(recipients==null?"":", recipients="+recipients)+(attributeDuration==null?"":", attributeDuration="+attributeDuration)+(inventoryAction==null?"":", inventoryAction="+inventoryAction)+"]";}
        public Effect{if(attributeDuration!=null){if(!Set.of("attribute_set","attribute_add").contains(operation)||attributeDuration<=0)throw new IllegalArgumentException("限时属性需要正整数 tick");}if(recipients!=null&&recipients.unchanged())recipients=null;if(recipients!=null&&(target!=VariableDomain.PLAYER||role==StudioDataInput.Role.OBSERVER||Boolean.TRUE.equals(timing)||operation.equals("object_stage")||operation.startsWith("quota_")||displayAction!=null||behaviorAction!=null||inventoryAction!=null))throw new IllegalArgumentException("玩家名单用于数值、Buff、属性和视听效果，不用于世界、自身、次数、阶段或持续玩家表现");if(Boolean.FALSE.equals(timing))timing=null;if(timing!=null&&(!Set.of("add","set").contains(operation)||grantSource!=null||status!=null||nativeStatus!=null))throw new IllegalArgumentException("计时数值由所属触发卡绑定，只支持增减或设置");if(role==StudioDataInput.Role.DEFAULT)role=null;new StudioDataInput.Subject(target,role);if(grantSource!=null&&(grantSource.isBlank()||grantSource.length()>256))throw new IllegalArgumentException("给予来源标记无效");if(operation.equals("revoke")&&grantSource==null)throw new IllegalArgumentException("撤回需要给予来源");if(!Set.of("rotation","add","set","grant","remove","revoke","buff","status","world","player_display","player_behavior","player_inventory","media","object_stage","quota_use","quota_restore","quota_reset","damage","heal","food_add","food_set","attribute_set","attribute_add").contains(operation)||!Double.isFinite(value)||operation.equals("buff")!=(status!=null)||operation.equals("status")!=(nativeStatus!=null)||operation.equals("rotation")!=(rotation!=null)||operation.equals("world")!=(worldAction!=null)||operation.equals("player_display")!=(displayAction!=null)||operation.equals("player_behavior")!=(behaviorAction!=null)||operation.equals("media")!=(mediaAction!=null)||operation.equals("player_inventory")!=(inventoryAction!=null))throw new IllegalArgumentException("数值或状态效果无效");if(operation.startsWith("quota_")){var q=CanvasTriggerQuota.parse(variable);if(!new StudioDataInput.Subject(target,role).equals(q.subject())||value<0||value!=Math.rint(value)||value>Integer.MAX_VALUE||grantSource!=null||timing!=null)throw new IllegalArgumentException("触发次数输出无效");}if(CanvasNativeAttributes.operation(operation)){CanvasNativeAttributes.validate(operation,variable,value);if(target!=VariableDomain.PLAYER&&target!=VariableDomain.ENTITY||role==StudioDataInput.Role.OBSERVER||grantSource!=null||timing!=null)throw new IllegalArgumentException("原版属性效果只作用于事件提供的玩家或生物");}else if(rotation!=null){if(role!=StudioDataInput.Role.ACTOR||target!=VariableDomain.PLAYER||variable!=null||value!=0||grantSource!=null||timing!=null||recipients!=null)throw new IllegalArgumentException("转向仅作用于触发玩家");}else if(mediaAction!=null){if(target!=VariableDomain.PLAYER||role!=null&&role!=StudioDataInput.Role.ACTOR&&role!=StudioDataInput.Role.TARGET||variable!=null||value!=0||grantSource!=null||timing!=null)throw new IllegalArgumentException("媒体只能播放给本次实际玩家");}else if(displayAction!=null||behaviorAction!=null||inventoryAction!=null){if(variable!=null||value!=0||grantSource!=null||target!=VariableDomain.PLAYER||role!=null&&role!=StudioDataInput.Role.ACTOR||timing!=null)throw new IllegalArgumentException("事件显示作用于本次规则玩家，不借用观看者或世界");}else if(worldAction!=null){if(variable!=null||value!=0||grantSource!=null||target!=VariableDomain.WORLD||role!=null||timing!=null)throw new IllegalArgumentException("世界设置不引用数值或玩家角色");}else if(operation.equals("object_stage")){CanvasObjectStage.parse(variable);if(!Set.of(VariableDomain.ITEM,VariableDomain.BLOCK,VariableDomain.ENTITY,VariableDomain.PLAYER).contains(target)||role!=null||value!=0||grantSource!=null||timing!=null)throw new IllegalArgumentException("阶段切换只作用于本次实际对象");}else if(operation.startsWith("quota_")){/* Private trigger counts are not database IDs. */}else if(nativeStatus==null)VariableId.parse(variable);else if(variable!=null||value!=0||grantSource!=null||target!=VariableDomain.PLAYER&&target!=VariableDomain.ENTITY)throw new IllegalArgumentException("药水状态仅支持玩家或生物，不引用数值定义");Objects.requireNonNull(target);}
    }
    public record Node(List<CanvasItemProgram.Test> tests,boolean all,int priority,Effect effect,List<CanvasItemProgram.Edge> outputs,CanvasRegion region,boolean trigger,CanvasJavaScript script){
        public Node(List<CanvasItemProgram.Test> tests,boolean all,int priority,Effect effect,List<CanvasItemProgram.Edge> outputs,CanvasRegion region,boolean trigger){this(tests,all,priority,effect,outputs,region,trigger,null);}
        public Node(List<CanvasItemProgram.Test> tests,boolean all,int priority,Effect effect,List<CanvasItemProgram.Edge> outputs){this(tests,all,priority,effect,outputs,null,false);}
        public Node(List<CanvasItemProgram.Test> tests,boolean all,int priority,Effect effect,List<CanvasItemProgram.Edge> outputs,CanvasRegion region){this(tests,all,priority,effect,outputs,region,false);}
        public Node{tests=List.copyOf(tests);outputs=List.copyOf(outputs);if(script!=null&&(effect!=null||!outputs.isEmpty()||!tests.isEmpty()||region!=null||trigger))throw new IllegalArgumentException("代码卡必须是独立末端输出");}
        @Override public String toString(){return "Node[tests="+tests+", all="+all+", priority="+priority+", effect="+effect+", outputs="+outputs+", region="+region+", trigger="+trigger+(script==null?"":", script="+script)+"]";}
    }
    public record ScriptCall(CanvasJavaScript script,int priority){public ScriptCall{Objects.requireNonNull(script);}}
    public record Evaluation(List<Effect> effects,List<ScriptCall> scripts){public Evaluation{effects=List.copyOf(effects);scripts=List.copyOf(scripts);}}
    public CanvasEventProgram{Objects.requireNonNull(owner);Objects.requireNonNull(event);nodes=List.copyOf(nodes);
        if (sequence != null) CanvasSequenceValidation.validate(sequence, combination, nodes, timeWindow,
                actionInterval, changeWatch, schedule, transition);
        if(CanvasInputKeys.keyEvent(event)&&combination==null)throw new IllegalArgumentException("按键入口缺少指定按键");
        if(combination!=null&&combination.mode().equals("staged")&&sequence==null)throw new IllegalArgumentException("分步组合缺少逐卡入口");
        if(actionInterval!=null&&(actionInterval<1||actionInterval>9_007_199_254_740_991L||id==null||schedule!=null||combination!=null&&!(combination.keyCode()!=null&&combination.events().size()==1&&combination.mode().equals("any"))||delay!=null||transition!=null||changeWatch!=null
                ||!actionIntervalEvent(event)||nodes.stream().filter(Node::trigger).count()!=1))
            throw new IllegalArgumentException("动作间隔门控需要独立真实动作触发卡，不与周期、组合、延迟、变化、持续或代码混用");
        boolean periodicCombination=combination!=null&&combination.events().contains(EventType.INTERVAL);
        if(functionSource!=null&&(id==null||sequence==null&&(combination!=null||transition!=null||changeWatch!=null)))throw new IllegalArgumentException("功能出口需要单一实际来源，不能冒充组合或自动跨越");
        boolean singlePeriodic=combination==null&&event==EventType.INTERVAL&&(plainInterval(schedule)||functionSource!=null&&schedule!=null);
        if(timeWindow!=null&&(id==null||schedule!=null&&!periodicCombination&&!singlePeriodic||event==EventType.INTERVAL&&!periodicCombination&&!singlePeriodic
                ||combination!=null&&combination.events().contains(EventType.CONDITION_SUSTAINED)))
            throw new IllegalArgumentException("时间窗需要独立事件或已接通的间隔时钟，不能夹带变化／持续组合或另一种定时模式");
        if(delay!=null&&delay.timeWindow()!=null&&!delay.timeWindow().equals(sequence==null?timeWindow:sequence.stages().getLast().window()))
            throw new IllegalArgumentException("延迟配置与事件入口的时间窗不一致");
        if(event==EventType.CONDITION_SUSTAINED){
            if(id==null||schedule!=null||combination!=null||delay!=null||transition!=null||changeWatch!=null)throw new IllegalArgumentException("持续状态使用独立检查入口，不使用组合、延迟或另一个时钟");
            for(var node:nodes)if(node.effect()!=null){var e=node.effect();if(!e.sustainedMedia()&&e.status()==null&&e.nativeStatus()==null||e.status()!=null&&!e.status().enabled()||e.nativeStatus()!=null&&!e.nativeStatus().enabled())throw new IllegalArgumentException("持续检查只续加状态；普通数值修改及主动清除请使用事件或间隔 tick");}
        }
        var inputEvents=combination==null?List.of(event):combination.events();
        if(inputEvents.contains(EventType.VARIABLE_CHANGED)!=(changeWatch!=null)||changeWatch!=null&&id==null)throw new IllegalArgumentException("数值改变需要明确监听配置及来源");
        if(combination!=null&&inputEvents.contains(EventType.CONDITION_SUSTAINED))throw new IllegalArgumentException("持续状态不能当作已完成的组合事件");
        boolean potion=inputEvents.stream().anyMatch(e->Set.of(EventType.ON_POTION_DRINK,EventType.ON_POTION_HIT,EventType.ON_POTION_PULSE).contains(e));
        if(combination!=null&&(id==null||!combination.events().contains(event)||schedule!=null&&!periodicCombination))throw new IllegalArgumentException("事件组合需要稳定身份；定时源只能属于含周期输入的组合");
        if(periodicCombination){
            if(event!=combination.events().getFirst())throw new IllegalArgumentException("周期组合首事件必须一致");
            if(schedule==null||functionSource==null&&(!schedule.timerMode().equals("interval")||!schedule.timeUnit().equals("tick")||schedule.interval()>Integer.MAX_VALUE
                    ||schedule.delay()!=0||schedule.repeat()!=0||schedule.dayTime()!=0||schedule.windowStart()!=0||schedule.windowEnd()!=23999))
                throw new IllegalArgumentException("物品周期组合需要独立的正整数 tick 间隔，不使用次数上限、每日时段或初始延迟");
            if(!Set.of(EventType.INTERVAL,EventType.ON_EAT_COMPLETE,EventType.ON_DAMAGE,EventType.ON_DAMAGED,EventType.ON_USE_COMPLETE,EventType.ON_USE_AIR,EventType.ON_SNEAK_USE,EventType.ON_ATTACK_AIR,EventType.ON_SNEAK_ATTACK_AIR,EventType.ON_KEY_PRESS,EventType.ON_KEY_RELEASE,EventType.ON_JUMP,EventType.ON_SNEAK_START,EventType.ON_SNEAK_END,EventType.ON_SPRINT_START,EventType.ON_SPRINT_END,
                    EventType.ON_DROP,EventType.ON_PICKUP,EventType.ON_EQUIP,EventType.ON_UNEQUIP,EventType.ON_INTERACT,EventType.ON_PLACE_COMPLETE,EventType.ON_BREAK_COMPLETE,EventType.ON_DEATH,EventType.PLAYER_DEATH_INTERCEPTED,EventType.ON_ENTER_RANGE,EventType.ON_LEAVE_RANGE,EventType.DAY_CHANGED,EventType.PLAYER_JOIN,EventType.PLAYER_LEAVE,EventType.ON_ENTER_DIMENSION,EventType.ON_LEAVE_DIMENSION,EventType.ON_POTION_DRINK,EventType.ON_POTION_HIT,EventType.ON_POTION_PULSE,EventType.VARIABLE_CHANGED,EventType.ON_BLOCK,EventType.ON_EQUIPMENT_TICK,EventType.WORLD_LOAD,EventType.WEATHER_CHANGED).containsAll(combination.events()))
                throw new IllegalArgumentException("周期只能组合已接通的动作与范围事件；持续、变化尚未接通");
        }
        if(schedule!=null&&(id==null||event!=EventType.INTERVAL&&!periodicCombination))throw new IllegalArgumentException("定时事件必须有稳定身份并使用间隔事件");
        if(delay!=null&&(id==null||!delay.delayed()||delay.spatialTransition()&&transition==null||schedule!=null&&!periodicCombination&&!singlePeriodic||sequence==null&&nodes.stream().filter(Node::trigger).count()!=1))throw new IllegalArgumentException("延迟分支必须有唯一触发入口及稳定身份；周期延迟只支持独立间隔输入");
        boolean spatial=inputEvents.stream().anyMatch(CanvasEventProgram::spatialEvent);
        if(spatial!=(transition!=null)||spatial&&(id==null||!transition.enabled()||!transition.mode().equals(combination!=null?"events":event==EventType.ON_ENTER_RANGE?"enter":"leave")))throw new IllegalArgumentException("进入 / 离开范围需要有效范围；组合的方向由事件列表决定");
        if(sequence==null&&spatial&&delay!=null&&!transition.equals(delay.range()))throw new IllegalArgumentException("范围事件及其延迟必须使用同一个范围");
        CanvasEventGraphValidation.validate(nodes);
    }
    public List<StudioDataInput> references(){var refs=new LinkedHashSet<StudioDataInput>();if(combination!=null&&combination.keyCode()!=null||sequence!=null&&sequence.stages().stream().anyMatch(s->s.input()!=null&&s.input().keyCode()!=null))refs.add(CanvasInputKeys.REFERENCE);for(var n:nodes){for(var t:n.tests()){refs.addAll(t.left().references());refs.addAll(t.right().references());}if(n.script()!=null)refs.addAll(n.script().references());if(n.effect()!=null&&n.effect().mediaAction()!=null&&n.effect().mediaAction().screen()!=null&&n.effect().mediaAction().screen().input()!=null)refs.addAll(n.effect().mediaAction().screen().input().references());}return List.copyOf(refs);}
    public boolean accepts(EventType actual){return combination==null?event==actual:combination.events().contains(actual);}
    public boolean acceptsInput(EventType actual,StudioDataInput.Context context){return accepts(actual)&&(combination==null||combination.keyCode()==null||combination.acceptsInput(actual,context));}
    public static boolean potionEvent(EventType event){return event==EventType.ON_POTION_DRINK||event==EventType.ON_POTION_HIT||event==EventType.ON_POTION_PULSE;}
    public boolean potionInputs(){return combination==null?potionEvent(event):combination.events().stream().anyMatch(CanvasEventProgram::potionEvent);}
    public static boolean spatialEvent(EventType event){return event==EventType.ON_ENTER_RANGE||event==EventType.ON_LEAVE_RANGE;}
    public boolean spatialCombination(){return combination!=null&&transition!=null;}
    public Boolean acceptedRangeInside(StudioDataInput.Context context){
        if(!spatialCombination()||delay==null)return null;
        var range=sequence!=null?delay.range():transition;if(range==null||!range.enabled())return null;
        var inside=range.region().contains(context);
        if(inside==null&&delay.timer().exit().equals("cancel"))throw new IllegalArgumentException("无法确认组合完成时的范围位置，未新建取消型等待");
        return inside;
    }
    public boolean spatialParticipantTarget(){return eventSources().stream().anyMatch(CanvasEventSource::spatialParticipantTarget);}
    public List<CanvasEventSource> eventSources(){
        if(sequence!=null){var sources=sequence.stages().stream().map(CanvasEventSequence.Stage::source).filter(Objects::nonNull).distinct().toList();if(!sources.isEmpty())return sources;}
        return schedule==null&&transition==null&&changeWatch==null?List.of():List.of(new CanvasEventSource(clockIdentity(),schedule,transition,changeWatch));
    }
    public Set<UUID> changeSources(java.util.function.Predicate<CanvasObjectChangeWatch> matches){return eventSources().stream().filter(s->s.change()!=null&&matches.test(s.change())).map(CanvasEventSource::id).collect(java.util.stream.Collectors.toUnmodifiableSet());}
    public static boolean actionIntervalEvent(EventType event){return Set.of(EventType.ON_EAT_COMPLETE,EventType.ON_DAMAGE,EventType.ON_DAMAGED,EventType.ON_USE_COMPLETE,EventType.ON_USE_AIR,EventType.ON_SNEAK_USE,EventType.ON_ATTACK_AIR,EventType.ON_SNEAK_ATTACK_AIR,EventType.ON_KEY_PRESS,EventType.ON_KEY_RELEASE,EventType.ON_JUMP,EventType.ON_SNEAK_START,EventType.ON_SNEAK_END,EventType.ON_SPRINT_START,EventType.ON_SPRINT_END,
            EventType.ON_DROP,EventType.ON_PICKUP,EventType.ON_EQUIP,EventType.ON_UNEQUIP,EventType.ON_INTERACT,EventType.ON_PLACE_COMPLETE,EventType.ON_BREAK_COMPLETE,EventType.ON_BLOCK,
            EventType.ON_POTION_DRINK,EventType.ON_POTION_HIT,EventType.ON_POTION_PULSE,EventType.ON_DEATH,EventType.PLAYER_DEATH_INTERCEPTED,EventType.PLAYER_JOIN,EventType.PLAYER_LEAVE,EventType.ON_ENTER_DIMENSION,EventType.ON_LEAVE_DIMENSION).contains(event);}
    /** Stateless input gate, anchored to the source world's cumulative game time. This is
     * not a cooldown, a stored action, or a periodic input. Daylight commands do not reset it. */
    public boolean acceptsActionTime(long gameTime){return actionInterval==null||gameTime>0&&gameTime%actionInterval==0;}
    public boolean periodicCombination(){return combination!=null&&combination.events().contains(EventType.INTERVAL);}
    private static boolean plainInterval(CanvasTimer timer){return timer!=null&&timer.timerMode().equals("interval")&&timer.timeUnit().equals("tick")&&timer.interval()<=9_007_199_254_740_991L
            &&timer.delay()==0&&timer.repeat()==0&&timer.dayTime()==0&&timer.windowStart()==0&&timer.windowEnd()==23999;}
    public boolean singlePeriodicWindow(){return timeWindow!=null&&combination==null&&event==EventType.INTERVAL&&(plainInterval(schedule)||functionSource!=null&&schedule!=null);}
    public boolean singlePeriodicDelay(){return delay!=null&&combination==null&&event==EventType.INTERVAL&&(plainInterval(schedule)||functionSource!=null&&schedule!=null);}
    public UUID clockIdentity(){return functionSource==null?id:functionSource;}
    public static void validateClocks(Collection<CanvasEventProgram> programs){
        record Clock(UUID owner,CanvasTimer schedule,CanvasTriggerMounts.Range range,CanvasObjectChangeWatch change){}
        var clocks=new HashMap<UUID,Clock>();
        for(var p:programs)for(var source:p.eventSources()){var clock=new Clock(p.owner(),source.clock(),source.range(),source.change());var prior=clocks.putIfAbsent(source.id(),clock);if(prior!=null&&!prior.equals(clock))throw new IllegalArgumentException("同一自动来源的所属对象、时钟、范围及监听必须一致");}
    }
    /** Capability clocks keep one shared cadence even when a downstream gate is closed. */
    public boolean clockInputDue(long elapsed,long worldDayTime,long count,Long last,Long lastDay){
        return schedule!=null&&schedule.due(elapsed,worldDayTime,count,last,lastDay)&&(functionSource!=null||acceptsTime(worldDayTime));
    }
    public boolean clockInputDue(CanvasEventSource source,long elapsed,long worldDayTime,long count,Long last,Long lastDay){return source.clock()!=null&&source.clock().due(elapsed,worldDayTime,count,last,lastDay)&&(functionSource!=null||acceptsTime(worldDayTime));}
    public boolean reactiveWindow(){return timeWindow!=null&&Set.of(EventType.VARIABLE_CHANGED,EventType.CONDITION_SUSTAINED).contains(event);}
    /** Shared by item, block and entity schedulers before selecting audiences or reading holders. */
    public boolean timerInputDue(long elapsed,long worldDayTime,long count,Long last,Long lastDay){
        return schedule!=null&&schedule.due(elapsed,worldDayTime,count,last,lastDay)&&acceptsTime(worldDayTime);
    }
    /** Check before collecting an actual input; never re-check a previously accepted delayed output. */
    public boolean acceptsTime(long worldDayTime){return timeWindow==null||timeWindow.contains(worldDayTime);}
    /** Existing durable combination signatures must not change merely because an optional gate was added. */
    @Override public String toString(){return "CanvasEventProgram[owner="+owner+", event="+event+", nodes="+nodes+", id="+id+", schedule="+schedule+", combination="+combination+", delay="+delay+", transition="+transition+", changeWatch="+changeWatch+(timeWindow==null?"":", timeWindow="+timeWindow)+(actionInterval==null?"":", actionInterval="+actionInterval)+(functionSource==null?"":", functionSource="+functionSource)+(sequence==null?"":", sequence="+sequence)+"]";}
    /** Selected block audiences are not transient item hit targets. Enforce this only at item boundaries. */
    public void validateItemTargets(){
        if(references().stream().anyMatch(r->r.kind()==StudioDataInput.Kind.TIMER)||nodes.stream().anyMatch(n->n.effect()!=null&&n.effect().timingValue()))throw new IllegalArgumentException("物品事件尚未接入计时储量，请在方块或生物对象入口配置");
        validateItemRoles();
    }
    /** The same role shape is used by the non-deliverable global rule graph. Actual item
     * publication/storage additionally validates supported physical runtime capabilities. */
    public void validateItemRoles(){
        var unavailableRoles=potionInputs()?Set.of("observer"):Set.of("target","observer");
        for(var source:eventSources())if(source.range()!=null){var region=source.range().region();if(unavailableRoles.contains(region.subject())||region.shape().equals("sphere")&&unavailableRoles.contains(region.origin()))throw new IllegalArgumentException("物品自动范围不能借用瞬时命中目标或观看者");}
        if(sequence!=null)for(var stage:sequence.stages())if(stage.cancellation()!=null){var region=stage.cancellation().range().region();if(unavailableRoles.contains(region.subject())||region.shape().equals("sphere")&&unavailableRoles.contains(region.origin()))throw new IllegalArgumentException("物品步骤等待不能借用瞬时命中目标或观看者；药剂可以保存原命中目标");}
        if(accepts(EventType.CONDITION_SUSTAINED)){
            var subjects=new ArrayList<StudioDataInput.Subject>();references().forEach(r->subjects.add(r.subject()));nodes.stream().filter(n->n.effect()!=null).forEach(n->subjects.add(n.effect().subject()));
            if(subjects.stream().anyMatch(s->s.role()==StudioDataInput.Role.TARGET||s.role()==StudioDataInput.Role.OBSERVER||!Set.of(VariableDomain.PLAYER,VariableDomain.ITEM,VariableDomain.WORLD).contains(s.domain()))
                    ||nodes.stream().map(Node::region).filter(Objects::nonNull).anyMatch(r->Set.of("target","observer").contains(r.subject())||r.shape().equals("sphere")&&Set.of("target","observer").contains(r.origin())))
                throw new IllegalArgumentException("物品持续状态只使用实际持有人、自身与世界，不制造命中目标或观看者");
        }
        if(accepts(EventType.PLAYER_DEATH_INTERCEPTED))throw new IllegalArgumentException("死亡已拦截需要玩家事件规则");
        if(accepts(EventType.ON_DEATH))throw new IllegalArgumentException("死亡事件仅用于生物对象；物品不会以销毁冒充生物死亡");
        boolean target=references().stream().anyMatch(r->r.role()==StudioDataInput.Role.TARGET)||nodes.stream().anyMatch(n->n.effect()!=null&&n.effect().role()==StudioDataInput.Role.TARGET||n.script()!=null&&n.script().permissions().containsKey("target"));
        if(target&&!potionInputs()&&(delay!=null||combination!=null&&combination.persistent()||schedule!=null||transition!=null))throw new IllegalArgumentException("非药剂瞬时命中目标的延迟 / 组合尚未接通，请先使用即时命中检查与效果");
        if(!potionInputs()&&periodicCombination()&&nodes.stream().map(Node::region).filter(Objects::nonNull).anyMatch(r->r.subject().equals("target")||r.shape().equals("sphere")&&r.origin().equals("target")))
            throw new IllegalArgumentException("物品周期没有瞬时命中目标；范围请使用持有人、自身或固定坐标");
    }
    /** UI card identities are output provenance, not differences in authored behavior. */
    public List<Node> semanticNodes(){return nodes.stream().map(n->new Node(n.tests(),n.all(),n.priority(),n.effect()==null?null:new Effect(n.effect().operation(),n.effect().target(),n.effect().variable(),n.effect().value(),n.effect().priority(),n.effect().grantSource(),null,n.effect().role(),n.effect().status(),n.effect().nativeStatus(),n.effect().timing(),n.effect().worldAction(),n.effect().displayAction(),n.effect().behaviorAction(),n.effect().mediaAction(),n.effect().recipients(),n.effect().attributeDuration(),n.effect().inventoryAction()),n.outputs(),n.region(),n.trigger(),n.script())).toList();}
    /** Checks before the trigger gate starting a timer; they never execute an effect. */
    public boolean reachesTrigger(StudioDataInput.Context context){
        return triggerPriority(context)!=null;
    }
    public Integer triggerPriority(StudioDataInput.Context context){
        return triggerPriority(context,sequence==null?-1:sequence.lastNode());
    }
    private Integer triggerPriority(StudioDataInput.Context context,int stop){
        return CanvasEventEvaluator.triggerPriority(this, context, stop);
    }
    /** A failed later input does not arm a future output. Re-read all preceding checks,
     * not a saved boolean; only an explicitly authored event occurrence is accumulated. */
    public CanvasEventCombination.Step advanceCombination(EventType actual,long now,long dayTime,String token,CanvasEventCombination.State previous,StudioDataInput.Context context){
        if(combination==null)throw new IllegalStateException("缺少事件组合");
        var old=combination.mode().equals("staged")?sequence.normalized(now,previous):combination.normalized(now,previous);
        if(token!=null&&token.equals(old.lastToken())||combinationInputPriority(actual,now,dayTime,old,context)==null)return new CanvasEventCombination.Step(false,old);
        return advanceAcceptedCombination(actual,now,token,old,context);
    }
    /** Called only after combinationInputPriority accepted the current event snapshot. */
    public CanvasEventCombination.Step advanceAcceptedCombination(EventType actual,long now,String token,CanvasEventCombination.State previous){
        return advanceAcceptedCombination(actual,now,token,previous,null);
    }
    public CanvasEventCombination.Step advanceAcceptedCombination(EventType actual,long now,String token,CanvasEventCombination.State previous,StudioDataInput.Context context){
        var old=combination.mode().equals("staged")?sequence.normalized(now,previous):combination.normalized(now,previous);
        if(sequence!=null&&old.readyAt()!=null&&now<old.readyAt())return new CanvasEventCombination.Step(false,old);
        var step=combination.mode().equals("staged")?sequence.advance(actual,now,token,old,context):actual==EventType.INTERVAL?combination.stepClock(now,token,old):combination.step(actual,now,token,old);
        if(sequence!=null&&!step.fire()&&!step.next().equals(old)){
            int gate=combination.mode().equals("staged")?sequence.candidate(actual,old,context):sequenceCandidate(actual,old);var next=step.next();
            if(gate>=0&&gate<sequence.stages().size()-1&&next.cursor()==gate+1&&sequence.stages().get(gate).delayTicks()!=null){
                long ready=Math.addExact(now,sequence.stages().get(gate).delayTicks());if(ready>9_007_199_254_740_991L)throw new IllegalArgumentException("步骤等待时间超出安全范围");
                return new CanvasEventCombination.Step(false,new CanvasEventCombination.State(next.mask(),next.cursor(),next.started(),next.time(),next.lastToken(),ready));
            }
        }
        return step;
    }
    private int sequenceCandidate(EventType actual,CanvasEventCombination.State state){return combination.mode().equals("staged")?sequence.candidate(actual,state):combination.events().get(state.cursor())==actual?state.cursor():combination.events().getFirst()==actual?0:combination.events().indexOf(actual);}
    /** Also used by native interaction adapters so a failed guard does not claim the click. */
    public Integer combinationInputPriority(EventType actual,long now,long dayTime,CanvasEventCombination.State previous,StudioDataInput.Context context){
        return combinationInputPriority(actual,now,dayTime,previous,context,false);
    }
    /** Funding planners alone pass funded=true, after checking the current card's
     * source account. Legacy combination paths must fail closed on new paid stages. */
    public Integer combinationInputPriority(EventType actual,long now,long dayTime,CanvasEventCombination.State previous,StudioDataInput.Context context,boolean funded){
        if(combination==null||!combination.events().contains(actual))return null;
        if(!combination.mode().equals("staged")&&!combination.acceptsInput(actual,context))return null;
        if(sequence==null)return triggerPriority(context);
        var waiting=combination.mode().equals("staged")?sequence.normalized(now,previous):combination.normalized(now,previous);
        if(waiting.readyAt()!=null&&now<waiting.readyAt())return null;
        if(combination.mode().equals("staged")){
            var old=sequence.normalized(now,previous);int index=sequence.candidate(actual,old,context);if(index<0)return null;
            var stage=sequence.stages().get(index);return (stage.budget()==null||funded)&&stage.acceptsTime(now,dayTime)?triggerPriority(context,stage.node()):null;
        }
        var old=combination.normalized(now,previous);
        int cursor=combination.events().get(old.cursor())==actual?old.cursor():combination.events().getFirst()==actual?0:-1;
        // A qualifying out-of-order input retains ORDERED's established reset behavior.
        int gate=cursor<0?combination.events().indexOf(actual):cursor;var stage=sequence.stages().get(gate);
        return stage.acceptsTime(now,dayTime)?triggerPriority(context,stage.node()):null;
    }
    public List<Effect> evaluate(StudioDataInput.Context context){
        return evaluate(context,null);
    }
    /** Delay resumes AFTER the accepted trigger, retaining its incoming priority. */
    public List<Effect> evaluateFromTrigger(StudioDataInput.Context context,int priority){return evaluate(context,priority);}
    private List<Effect> evaluate(StudioDataInput.Context context,Integer resumePriority){
        var evaluation=evaluatePlan(context,resumePriority);if(!evaluation.scripts().isEmpty())throw new IllegalStateException("代码输出需要受控异步执行，旧效果接口不能静默忽略代码卡");return evaluation.effects();
    }
    public Evaluation evaluatePlan(StudioDataInput.Context context){return evaluatePlan(context,null);}
    /** Proposal-only counterpart of a paid or delayed suffix. No script executes here. */
    public Evaluation evaluatePlanFromTrigger(StudioDataInput.Context context,int priority){return evaluatePlan(context,priority);}
    private Evaluation evaluatePlan(StudioDataInput.Context context,Integer resumePriority){
        return CanvasEventEvaluator.evaluatePlan(this, context, resumePriority);
    }
}
