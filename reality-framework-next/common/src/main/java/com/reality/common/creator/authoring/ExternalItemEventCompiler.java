package com.reality.common.creator.authoring;

import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSequence;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasInputKeys;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasObjectChangeWatch;
import com.reality.core.creator.trigger.CanvasSequenceBudget;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;
import com.reality.core.creator.trigger.CanvasTimeWindow;
import com.reality.core.creator.trigger.CanvasTimer;
import com.reality.core.creator.trigger.CanvasTriggerMounts;

import com.google.gson.JsonObject;
import com.reality.core.event.EventType;
import java.util.*;
import java.util.function.Function;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Separates event gates from pure form selection without duplicating shared output cards. */
final class ExternalItemEventCompiler {
    record Result(List<CanvasEventProgram> programs, Set<String> consumed,Map<UUID,List<String>> gates) {}
    private record Group(EventType event, CanvasTimer timer, String clock, boolean directClock,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition,CanvasObjectChangeWatch watch,CanvasTimeWindow timeWindow,Long actionInterval,List<String> sequence) {
        Group(EventType event,CanvasTimer timer,String clock,boolean directClock,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition,CanvasObjectChangeWatch watch,CanvasTimeWindow timeWindow,Long actionInterval){this(event,timer,clock,directClock,combination,delay,transition,watch,timeWindow,actionInterval,List.of());}
        Group(EventType event,CanvasTimer timer,String clock,boolean directClock,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition){this(event,timer,clock,directClock,combination,delay,transition,null,null,null);}
    }
    private record Source(String id, Group group, boolean enabled, Set<String> prefix, Set<String> branch) {}

    static Result compile(String boardId, List<String> ordered, Map<String,JsonObject> nodes,
                          Map<String,List<JsonObject>> outputs,
                          Function<String,CanvasEventProgram.Node> parse,Function<String,CanvasObjectChangeWatch> watchParser) {
        return compile(boardId,ordered,nodes,outputs,parse,watchParser,false);
    }
    static Result compile(String boardId,List<String> ordered,Map<String,JsonObject> nodes,Map<String,List<JsonObject>> outputs,
                          Function<String,CanvasEventProgram.Node> parse,Function<String,CanvasObjectChangeWatch> watchParser,boolean separateTriggers) {
        return compile(boardId,ordered,nodes,outputs,parse,watchParser,separateTriggers,Set.of());
    }
    static Result compile(String boardId,List<String> ordered,Map<String,JsonObject> nodes,Map<String,List<JsonObject>> outputs,
                          Function<String,CanvasEventProgram.Node> parse,Function<String,CanvasObjectChangeWatch> watchParser,boolean separateTriggers,Set<String> dedicatedTriggers) {
        return compile(boardId,ordered,nodes,outputs,parse,watchParser,separateTriggers,dedicatedTriggers,Map.of());
    }
    static Result compile(String boardId,List<String> ordered,Map<String,JsonObject> nodes,Map<String,List<JsonObject>> outputs,
                          Function<String,CanvasEventProgram.Node> parse,Function<String,CanvasObjectChangeWatch> watchParser,boolean separateTriggers,Set<String> dedicatedTriggers,Map<String,CanvasTimeBudgetBinding> budgets) {
        var programs=new ArrayList<CanvasEventProgram>();var gates=new LinkedHashMap<UUID,List<String>>();
        var consumed=new HashSet<String>();
        var functionOrigins=new HashMap<String,String>();
        // Disabled branches are still validated, so turning a function off cannot hide bad data.
        var parsedNodes=new HashMap<String,CanvasEventProgram.Node>();
        for(String id:ordered){
            var n=nodes.get(id);
            if(!type(nodes,id).equals("trigger")&&n.has("mounts")&&(!n.get("mounts").isJsonObject()||!n.getAsJsonObject("mounts").isEmpty()))
                throw new IllegalArgumentException("定时／范围／储量挂载必须放在触发卡上，不能静默忽略："+text(n,"name",id));
            parsedNodes.put(id,parse.apply(id));
        }
        for(String owner:ordered)if(type(nodes,owner).equals("object")){
            // A new object card is a form boundary. A default form must not own its successor's events.
            var pre=new HashSet<String>();var triggers=new LinkedHashSet<String>();
            var pending=new ArrayDeque<String>();pending.add(owner);
            while(!pending.isEmpty()){
                String current=pending.remove();if(!pre.add(current))continue;
                for(var edge:outputs.getOrDefault(current,List.of())){
                    String next=text(edge,"to",""),kind=type(nodes,next);
                    if(Set.of("object","function").contains(kind))continue;
                    if(kind.equals("trigger")){triggers.add(next);continue;}
                    if(!Set.of("check","range").contains(kind))throw new IllegalArgumentException("对象的效果必须经过触发卡或功能出口："+text(nodes.get(next),"name",next));
                    pending.add(next);
                }
            }
            var sources=new ArrayList<Source>();
            for(String trigger:triggers){
                var n=nodes.get(trigger);String event=text(n,"event","");validateTrigger(n,event);
                var combination=combination(n);var mounts=mounts(n);var delay=mounts!=null&&mounts.delayed()?mounts:null;
                boolean periodic=combination!=null&&combination.events().contains(EventType.INTERVAL);
                var schedule=periodic?combinationTimer(n):combination==null?directTimer(n):null;
                var transition=mounts!=null&&mounts.spatialTransition()?mounts.range():null;
                var timeWindow=mounts==null?null:mounts.timeWindow();
                Long actionInterval=mounts!=null&&mounts.timer()!=null&&mounts.timer().enabled()&&mounts.timer().mode().equals("interval")&&!event.equals("tick")?mounts.timer().duration():null;
                var watch=event.equals("change")||combination!=null&&combination.events().contains(EventType.VARIABLE_CHANGED)?watchParser.apply(trigger):null;
                boolean dedicated=separateTriggers||dedicatedTriggers.contains(trigger)||actionInterval!=null;
                var group=new Group(combination==null?ExternalFunctions.event(event):combination.events().getFirst(),schedule,!dedicated&&schedule==null&&combination==null&&delay==null&&transition==null&&watch==null&&timeWindow==null?null:trigger,dedicated||schedule!=null||combination!=null||delay!=null||transition!=null||watch!=null||timeWindow!=null,combination,delay,transition,watch,timeWindow,actionInterval);
                var prefix=new HashSet<String>();prefix.add(trigger);
                for(int i=ordered.size()-1;i>=0;i--){String id=ordered.get(i);if(pre.contains(id)&&outputs.getOrDefault(id,List.of()).stream().anyMatch(e->prefix.contains(text(e,"to",""))))prefix.add(id);}
                sources.add(new Source(trigger,group,true,prefix,branch(trigger,event,nodes,outputs)));
            }
            for(var edge:outputs.getOrDefault(owner,List.of())){
                String id=text(edge,"to","");if(!type(nodes,id).equals("function")||outputs.getOrDefault(id,List.of()).isEmpty())continue;
                var n=nodes.get(id);String ability=text(n,"ability","");
                if(ability.equals("equipment")){
                    for(String event:List.of("equip","unequip","equipment_tick","block_hit")){
                        if(event.equals("block_hit")&&outputs.getOrDefault(id,List.of()).stream().noneMatch(e->text(e,"port","").equals("block")))continue;
                        var group=new Group(ExternalFunctions.event(event),null,null,false,null,null,null);
                        functionSources(sources,owner,id,event,group,flag(n,"enabled",true),ordered,nodes,outputs,functionOrigins);
                    }
                    continue;
                }
                if(ability.equals("potion")){
                    var p=n.has("params")?n.getAsJsonObject("params"):new JsonObject();String event=switch(text(p,"delivery","splash")){case "drink"->"potion_drink";case "splash"->"potion_hit";case "lingering"->"potion_pulse";default->throw new IllegalArgumentException("药剂使用方式无效");};
                    functionSources(sources,owner,id,event,new Group(ExternalFunctions.event(event),null,null,false,null,null,null),flag(n,"enabled",true),ordered,nodes,outputs,functionOrigins);continue;
                }
                var timer=ability.equals("tick")?ExternalFunctions.timer(n.has("params")?n.getAsJsonObject("params"):new JsonObject()):null;
                var group=new Group(ExternalFunctions.event(ability),timer,timer==null&&!separateTriggers?null:id,false,null,null,null);
                functionSources(sources,owner,id,ability,group,flag(n,"enabled",true),ordered,nodes,outputs,functionOrigins);
            }
            sources=expandSequences(sources,ordered,nodes,outputs,budgets.keySet(),functionOrigins,watchParser);
            var groups=new LinkedHashMap<Group,Set<String>>();
            if(triggers.stream().anyMatch(functionOrigins::containsKey))throw new IllegalArgumentException("时间触发卡同时连接对象入口与功能出口，来源不明确；请分别连接后共享效果");
            for(var source:sources){
                consumed.addAll(source.prefix());consumed.addAll(source.branch());
                if(source.enabled()){
                    var included=groups.computeIfAbsent(source.group(),k->new HashSet<>());
                    included.addAll(source.prefix());included.addAll(source.branch());
                }
            }
            // Each output retains its authored card identity; runtime de-duplicates clock fan-in.
            for(var entry:groups.entrySet()){
                var ids=ordered.stream().filter(entry.getValue()::contains).toList();
                var indexes=new HashMap<String,Integer>();for(int i=0;i<ids.size();i++)indexes.put(ids.get(i),i);
                boolean scripted=ids.stream().anyMatch(id->parsedNodes.get(id).script()!=null);
                // A function's implicit completion gate is needed only for a direct code
                // outlet. A real same-event trigger already owns delay/window semantics;
                // marking both creates two gates and makes a valid delayed graph reject.
                boolean implicitFunctionGate=scripted&&ids.stream().noneMatch(id->parsedNodes.get(id).trigger());
                var compiled=new ArrayList<CanvasEventProgram.Node>();
                for(String id:ids){
                    var parsed=parsedNodes.get(id);var edges=new ArrayList<CanvasItemProgram.Edge>();
                    if(!id.equals(owner)&&type(nodes,id).equals("object")){
                        if(!text(nodes.get(owner),"kind","").equals("item")||!text(nodes.get(id),"kind","").equals("item"))throw new IllegalArgumentException("事件后的对象必须是同一实物的后续形态");
                        var stage=new CanvasObjectStage(identity("reality:canvas-node:"+boardId+":"+ordered.getFirst()),identity("reality:canvas-node:"+boardId+":"+id));
                        compiled.add(new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,new CanvasEventProgram.Effect("object_stage",com.reality.core.variable.VariableDomain.ITEM,stage.key(),0,Integer.MIN_VALUE,null,boardId+":"+id),List.of()));continue;
                    }
                    for(var e:outputs.getOrDefault(id,List.of()))if(indexes.containsKey(text(e,"to",""))){
                        if(type(nodes,id).equals("function")&&text(nodes.get(id),"ability","").equals("equipment")&&text(e,"port","").equals("block")!=(entry.getKey().event()==EventType.ON_BLOCK))continue;
                        if(flag(e,"mount",false)&&!id.equals(owner))throw new IllegalArgumentException("事件不能使用挂载连线");
                        edges.add(new CanvasItemProgram.Edge(indexes.get(text(e,"to","")),!text(e,"port","").equals("no")));
                    }
                    compiled.add(new CanvasEventProgram.Node(parsed.tests(),parsed.all(),parsed.priority(),parsed.effect(),edges,parsed.region(),parsed.trigger()||entry.getKey().sequence().contains(id)||implicitFunctionGate&&type(nodes,id).equals("function"),parsed.script()));
                }
                if(compiled.stream().noneMatch(n->n.effect()!=null||n.script()!=null))continue;
                var group=entry.getKey();String key=group.clock()==null?"reality:canvas-event:"+boardId+":"+owner+":"+group.event():group.directClock()?"reality:canvas-trigger:"+boardId+":"+owner+":"+group.clock():"reality:canvas-function:"+boardId+":"+group.clock();
                CanvasEventSequence sequence=null;
                if(!group.sequence().isEmpty()){
                    var stages=new ArrayList<CanvasEventSequence.Stage>();
                    for(String gate:group.sequence()){
                        boolean function=type(nodes,gate).equals("function");var m=function?null:mounts(nodes.get(gate));Long interval=m!=null&&m.timer()!=null&&m.timer().enabled()&&m.timer().mode().equals("interval")&&!text(nodes.get(gate),"event","").equals("tick")?m.timer().duration():null;
                        var input=function?null:combination(nodes.get(gate));
                        boolean inherited=gate.equals(group.sequence().getFirst())&&functionOrigins.containsKey(group.clock());
                        var originNode=function||inherited?nodes.get(function?gate:functionOrigins.get(group.clock())):null;
                        var clock=originNode!=null?text(originNode,"ability","").equals("tick")?ExternalFunctions.timer(originNode.has("params")?originNode.getAsJsonObject("params"):new JsonObject()):null:input!=null&&input.events().contains(EventType.INTERVAL)?combinationTimer(nodes.get(gate)):directTimer(nodes.get(gate));
                        var range=m!=null&&m.spatialTransition()?m.range():null;
                        var watch=!function&&(text(nodes.get(gate),"event","").equals("change")||input!=null&&input.events().contains(EventType.VARIABLE_CHANGED))?watchParser.apply(gate):null;
                        var source=clock==null&&range==null&&watch==null?null:new CanvasEventSource(identity(function||inherited?"reality:canvas-function:"+boardId+":"+(function?gate:functionOrigins.get(group.clock())):"reality:canvas-trigger:"+boardId+":"+owner+":"+gate),clock,range,watch);
                        if(group.combination().mode().equals("staged")&&input==null)input=new CanvasEventCombination("any",List.of(function?group.event():ExternalFunctions.event(text(nodes.get(gate),"event",""))),0);
                        Long wait=!gate.equals(group.sequence().getLast())&&m!=null&&m.delayed()?m.timer().duration():null;
                        var budget=budgets.containsKey(gate)?new CanvasSequenceBudget(identity("reality:canvas-trigger:"+boardId+":"+owner+":"+gate),budgets.get(gate)):null;
                        stages.add(new CanvasEventSequence.Stage(indexes.get(gate),m==null?null:m.timeWindow(),interval,input,wait,wait!=null&&m.range()!=null&&m.range().enabled()&&m.timer().exit().equals("cancel")?m:null,source,budget));
                    }
                    sequence=new CanvasEventSequence(stages);
                }
                programs.add(new CanvasEventProgram(identity("reality:canvas-node:"+boardId+":"+owner),group.event(),compiled,
                    identity(key),group.timer(),group.combination(),group.delay(),group.transition(),group.watch(),group.timeWindow(),group.actionInterval(),
                    functionOrigins.containsKey(group.clock())?identity("reality:canvas-function:"+boardId+":"+functionOrigins.get(group.clock())):null,sequence));
                gates.put(identity(key),group.sequence().isEmpty()?group.clock()==null?List.of():List.of(group.clock()):group.sequence());
            }
        }
        return new Result(List.copyOf(programs),Set.copyOf(consumed),Map.copyOf(gates));
    }

    /** Split consecutive gates at real input boundaries. A terminal branch owns one
     * ordered ledger; guards stay in the graph and are re-read at every later input. */
    private static ArrayList<Source> expandSequences(List<Source> initial,List<String> ordered,Map<String,JsonObject> nodes,
                                                    Map<String,List<JsonObject>> outputs,Set<String> budgetSources,Map<String,String> origins,Function<String,CanvasObjectChangeWatch> watchParser){
        var result=new ArrayList<Source>();var pending=new ArrayDeque<>(initial);var paths=new HashMap<String,List<String>>();
        for(var source:initial)if(type(nodes,source.id()).equals("trigger"))paths.put(source.id(),List.of(source.id()));
        while(!pending.isEmpty()){
            var source=pending.remove();result.add(source);
            var next=new LinkedHashSet<String>();
            for(String id:source.branch())if(!type(nodes,id).equals("object"))for(var edge:outputs.getOrDefault(id,List.of())){
                String target=text(edge,"to","");if(type(nodes,target).equals("trigger")&&!source.branch().contains(target))next.add(target);
            }
            if(next.isEmpty())continue;
            boolean function=type(nodes,source.id()).equals("function");
            String origin=function?source.id():origins.get(source.id());
            var previous=source.group().sequence().isEmpty()?List.of(source.id()):source.group().sequence();
            for(String gate:next){
                if(function&&text(nodes.get(source.id()),"ability","").equals("equipment")&&!sameFunctionInput(nodes.get(gate),source.group().event()))continue; // Another explicit equipment outlet belongs to its own source pass.
                if(function&&sameFunctionInput(nodes.get(gate),source.group().event()))continue; // Same-input filter is already compiled by functionSources.
                var chain=new ArrayList<>(previous);chain.add(gate);if(chain.size()>32)throw new IllegalArgumentException("单条连续触发最多 32 步，请拆分流程");
                var existing=paths.putIfAbsent(gate,List.copyOf(chain));
                if(existing!=null&&!existing.equals(chain))throw new IllegalArgumentException("同一触发卡合并了不同先后流程，请分别使用触发卡后共享效果："+gate);
                if(existing!=null)continue;
                var originNode=origin==null?null:nodes.get(origin);var originClock=originNode!=null&&text(originNode,"ability","").equals("tick")?ExternalFunctions.timer(originNode.has("params")?originNode.getAsJsonObject("params"):new JsonObject()):null;
                var events=new ArrayList<EventType>();var watches=new ArrayList<CanvasObjectChangeWatch>();CanvasTimer clock=originClock;CanvasTriggerMounts.Range transition=null;CanvasTriggerMounts wait=null;boolean nested=clock!=null;
                for(int i=0;i<chain.size();i++){
                    String id=chain.get(i);var node=nodes.get(id);
                    if(type(nodes,id).equals("function")){events.add(source.group().event());continue;}
                    String event=text(node,"event","");validateTrigger(node,event);
                    if(origin==null&&!Objects.equals(nodes.get(chain.getFirst()).get("players"),node.get("players")))throw new IllegalArgumentException("连续触发的玩家选择须一致，不能把不同接收者的步骤合并："+id);
                    nested|=budgetSources.contains(id);
                    var type=ExternalFunctions.event(event);var input=combination(node);nested|=input!=null;events.addAll(input==null?List.of(type):input.events());var mount=mounts(node);
                    if(type==EventType.VARIABLE_CHANGED||input!=null&&input.events().contains(EventType.VARIABLE_CHANGED)){nested=true;watches.add(watchParser.apply(id));}
                    if(mount!=null&&mount.delayed()){
                        if(i==chain.size()-1)wait=mount;
                    }
                    var timer=origin!=null&&i==0?originClock:input!=null&&input.events().contains(EventType.INTERVAL)?combinationTimer(node):directTimer(node);
                    if(timer!=null){nested=true;if(clock==null)clock=timer;}
                    if(mount!=null&&mount.spatialTransition()){
                        nested=true;if(transition==null)transition=new CanvasTriggerMounts.Range(true,"events",mount.range().region());
                    }
                }
                var prefix=new HashSet<>(source.prefix());prefix.add(gate);
                for(int i=ordered.size()-1;i>=0;i--){String id=ordered.get(i);if(source.branch().contains(id)&&outputs.getOrDefault(id,List.of()).stream().anyMatch(e->prefix.contains(text(e,"to",""))))prefix.add(id);}
                var group=new Group(events.getFirst(),clock,gate,true,new CanvasEventCombination(nested?"staged":"ordered",nested?events.stream().distinct().toList():events,0),wait,transition,CanvasObjectChangeWatch.union(watches),null,null,List.copyOf(chain));
                if(origin!=null){var old=origins.putIfAbsent(gate,origin);if(old!=null&&!old.equals(origin))throw new IllegalArgumentException("连续触发不能合并不同功能来源");}
                pending.add(new Source(gate,group,source.enabled(),Set.copyOf(prefix),branch(gate,text(nodes.get(gate),"event",""),nodes,outputs)));
            }
        }
        return result;
    }

    /** A capability outlet supplies the actual input, not an implicit second trigger.
     * Split its independently timed branches without losing prefix checks or duplicating
     * untimed siblings. Old outlets keep their original grouping and identities. */
    private static void functionSources(List<Source> result,String owner,String start,String event,Group base,boolean enabled,
                                        List<String> ordered,Map<String,JsonObject> nodes,Map<String,List<JsonObject>> outputs,Map<String,String> origins){
        boolean equipment=text(nodes.get(start),"ability","").equals("equipment");
        var pre=new HashSet<String>();var gates=new LinkedHashSet<String>();var pending=new ArrayDeque<String>();pending.add(start);
        while(!pending.isEmpty()){
            String id=pending.remove();if(pre.contains(id)||gates.contains(id))continue;String kind=type(nodes,id);var node=nodes.get(id);
            if(kind.equals("trigger")){
                String actual=text(node,"event","");validateTrigger(node,actual);
                if(equipment&&combination(node)!=null&&combination(node).events().size()!=1)throw new IllegalArgumentException("装备功能请先明确一个实际事件出口，再连接后续事件组合");
                if(!actual.equals(event)&&equipment){
                    if(Set.of("equip","unequip","equipment_tick").contains(actual)&&!event.equals("block_hit"))continue;
                    throw new IllegalArgumentException("装备功能有多个事件出口；请先用穿上、卸下、装备 tick 或格挡卡明确本次来源，再连接后续事件");
                }
                gates.add(id);continue;
            }
            if(!id.equals(start)&&kind.equals("object")){pre.add(id);continue;}
            if(!id.equals(start)&&!Set.of("check","range","effect","script").contains(kind))throw new IllegalArgumentException("事件分支不能重新进入对象变化或其他功能");
            if(Set.of("effect","script").contains(kind)&&!outputs.getOrDefault(id,List.of()).isEmpty())throw new IllegalArgumentException("效果卡 / 代码卡必须是末端");
            pre.add(id);
            for(var edge:outputs.getOrDefault(id,List.of())){
                if(equipment&&id.equals(start)&&text(edge,"port","").equals("block")!=event.equals("block_hit"))continue;
                if(flag(edge,"mount",false))throw new IllegalArgumentException("事件不能使用挂载连线");
                pending.add(text(edge,"to",""));
            }
        }
        boolean timed=gates.stream().map(nodes::get).map(ExternalItemEventCompiler::mounts)
                .anyMatch(m->m!=null&&(m.timeWindow()!=null||m.timer()!=null&&m.timer().enabled()));
        boolean sequential=gates.stream().anyMatch(id->combination(nodes.get(id))!=null||!text(nodes.get(id),"event","").equals(event)||branch(id,event,nodes,outputs).stream().anyMatch(x->outputs.getOrDefault(x,List.of()).stream().anyMatch(e->type(nodes,text(e,"to","")).equals("trigger"))));
        if(!timed&&!sequential){result.add(new Source(start,base,enabled,Set.of(owner,start),branch(start,event,nodes,outputs)));return;}
        result.add(new Source(start,base,enabled,Set.of(owner,start),Set.copyOf(pre)));
        for(String gate:gates){
            var node=nodes.get(gate);if(!sameFunctionInput(node,base.event()))continue; // A different input starts the next explicit step.
            String previous=origins.putIfAbsent(gate,start);if(previous!=null&&!previous.equals(start))throw new IllegalArgumentException("带时间要求的触发卡不能合并两个不同功能时钟；请分别连接后共享效果");
            var mount=mounts(node);var wait=mount!=null&&mount.delayed()?mount:null;var window=mount==null?null:mount.timeWindow();
            var timer=base.timer();Long interval=null;
            if(mount!=null&&mount.timer()!=null&&mount.timer().enabled()&&mount.timer().mode().equals("interval")){
                if(timer!=null)throw new IllegalArgumentException("功能子卡已经定义周期；第二个周期请用另一张触发卡表达，不能覆盖来源时钟");
                interval=mount.timer().duration();
            }
            var prefix=new HashSet<String>();prefix.add(gate);prefix.add(owner);
            for(int i=ordered.size()-1;i>=0;i--){String id=ordered.get(i);if(pre.contains(id)&&outputs.getOrDefault(id,List.of()).stream().anyMatch(e->prefix.contains(text(e,"to",""))))prefix.add(id);}
            var group=new Group(base.event(),timer,gate,true,null,wait,null,null,window,interval);
            result.add(new Source(gate,group,enabled,Set.copyOf(prefix),branch(gate,event,nodes,outputs)));
        }
    }

    private static String type(Map<String,JsonObject> nodes,String id){return text(nodes.get(id),"type","");}
    private static boolean sameFunctionInput(JsonObject node,EventType event){var input=combination(node);return input==null?ExternalFunctions.event(text(node,"event",""))==event:input.events().size()==1&&input.events().getFirst()==event;}
    private static void validateTrigger(JsonObject node,String event){
        ExternalFunctions.event(event);
        combination(node);
        mounts(node);
        if(node.has("dimension")&&!text(node,"dimension","*").equals("*"))throw new IllegalArgumentException("物品事件维度请用范围卡明确检查");
    }
    private static CanvasEventCombination combination(JsonObject node){
        if(!node.has("events")){var event=ExternalFunctions.event(text(node,"event",""));return CanvasInputKeys.keyEvent(event)?new CanvasEventCombination("any",List.of(event),0,inputKey(node)):null;}
        if(!Set.of("any","all","ordered").contains(text(node,"eventMode","any")))throw new IllegalArgumentException("触发卡只接受任意、全部或顺序组合；逐卡流程由连线生成");
        var events=new ArrayList<EventType>();for(var e:node.getAsJsonArray("events"))events.add(ExternalFunctions.event(e.getAsString()));
        var result=new CanvasEventCombination(text(node,"eventMode","any"),events,ExternalFunctions.integer(node,"eventWindow",0),events.stream().anyMatch(CanvasInputKeys::keyEvent)?inputKey(node):null);
        if(ExternalFunctions.event(text(node,"event",""))!=events.getFirst())throw new IllegalArgumentException("组合首事件与触发事件不一致");
        if(events.contains(EventType.INTERVAL))combinationTimer(node);
        var m=mounts(node);if(m!=null&&m.timer()!=null&&m.timer().enabled()&&m.timer().mode().equals("interval"))throw new IllegalArgumentException("周期请在事件列表设置，组合可挂完成后延迟和时间窗，不能再挂第二个间隔");
        return result;
    }
    private static int inputKey(JsonObject node){return Math.toIntExact(ExternalFunctions.integer(node,"keyCode",71));}
    private static CanvasTimer combinationTimer(JsonObject node){
        long interval=ExternalFunctions.integer(node,"ticks",20);
        if(interval<1||interval>Integer.MAX_VALUE)throw new IllegalArgumentException("物品组合周期需要 1–2147483647 的整数 tick");
        return new CanvasTimer("interval","tick",interval,0,0,0,0,23999);
    }
    /** Stateless spatial gates share the event snapshot. Transition/delay mounts need a real
     * item-local state machine and must not silently degrade to an inside-only check. */
    static CanvasTriggerMounts mounts(JsonObject node){
        boolean spatial=Set.of("enter_range","leave_range").contains(text(node,"event",""));
        if(!node.has("mounts")){if(spatial)throw new IllegalArgumentException("范围事件需要指定范围");return null;}
        var mounts=parseMounts(node.getAsJsonObject("mounts"));
        boolean periodic=node.has("events")&&node.getAsJsonArray("events").asList().stream().anyMatch(e->e.getAsString().equals("tick"));
        boolean spatialCombination=node.has("events")&&node.getAsJsonArray("events").asList().stream().anyMatch(e->Set.of("enter_range","leave_range").contains(e.getAsString()));
        if(spatialCombination)CanvasTriggerMounts.validateSpatialCombination(mounts);
        else CanvasTriggerMounts.validateObjectEvent(text(node,"event",""),mounts,periodic);
        if(mounts.timer()!=null&&mounts.timer().enabled()&&mounts.timer().mode().equals("interval")&&!text(node,"event","").equals("tick")
                &&(!CanvasEventProgram.actionIntervalEvent(ExternalFunctions.event(text(node,"event","")))||node.has("events")))
            throw new IllegalArgumentException("间隔门控只用于独立真实动作；自动周期请选择间隔 tick，不能夹带变化、持续或事件组合");
        return mounts;
    }
    /** Shared strict parser: Gson integer adapters alone would silently truncate fractional ticks. */
    static CanvasTriggerMounts parseMounts(JsonObject raw){
        if(!Set.of("range","timer","window").containsAll(raw.keySet()))throw new IllegalArgumentException("未知物品触发挂载");
        if(raw.has("range")&&!Set.of("enabled","mode","region").containsAll(raw.getAsJsonObject("range").keySet()))throw new IllegalArgumentException("未知范围挂载参数");
        if(raw.has("timer")){
            var timer=raw.getAsJsonObject("timer");
            if(!Set.of("enabled","mode","unit","ticks","exit","windowStart","windowEnd").containsAll(timer.keySet()))throw new IllegalArgumentException("未知定时挂载参数");
            ExternalFunctions.integer(timer,"ticks",0); // Gson's long adapter alone truncates fractions.
            for(String key:List.of("windowStart","windowEnd"))if(timer.has(key))try{timer.get(key).getAsBigDecimal().intValueExact();}catch(RuntimeException error){throw new IllegalArgumentException("时间窗坐标必须是整数",error);}
        }
        final CanvasTriggerMounts mounts;
        try{mounts=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,CanvasTriggerMounts.class);}
        catch(RuntimeException error){throw new IllegalArgumentException("物品触发挂载参数无效",error);}
        return mounts;
    }
    private static CanvasTimer directTimer(JsonObject node){
        if(!text(node,"event","").equals("tick"))return null;
        var mounts=mounts(node);var timer=mounts==null?null:mounts.timer();
        // Explicit mount is the modern UI path. Legacy raw tick cards retain their ticks field.
        long interval=timer!=null&&timer.enabled()&&timer.mode().equals("interval")?timer.duration():ExternalFunctions.integer(node,"ticks",20);
        if(interval>9_007_199_254_740_991L)throw new IllegalArgumentException("物品 tick 间隔超出可表示范围");
        return new CanvasTimer("interval","tick",interval,0,0,0,0,23999);
    }
    private static Set<String> branch(String start,String event,Map<String,JsonObject> nodes,Map<String,List<JsonObject>> outputs){
        record Visit(String id,boolean explicit) {}
        var reached=new HashSet<String>();var visits=new HashSet<Visit>();var pending=new ArrayDeque<Visit>();boolean equipment=text(nodes.get(start),"ability","").equals("equipment");
        pending.add(new Visit(start,type(nodes,start).equals("trigger")));
        while(!pending.isEmpty()){
            var visit=pending.remove();if(!visits.add(visit))continue;
            String id=visit.id(),kind=type(nodes,id);var node=nodes.get(id);boolean explicit=visit.explicit();
            if(!id.equals(start)){
                if(kind.equals("object")){reached.add(id);continue;}
                if(!Set.of("check","range","trigger","effect","script").contains(kind))throw new IllegalArgumentException("事件分支不能重新进入对象变化或其他功能");
                if(kind.equals("trigger")){
                    if(explicit)continue; // A later real input is compiled as a separate stage.
                    if(equipment&&!text(node,"event","").equals(event)){
                        String other=text(node,"event","");if(!Set.of("equip","unequip","equipment_tick").contains(other)||event.equals("block_hit"))throw new IllegalArgumentException("装备事件出口仅接受穿上、卸下、装备 tick；格挡出口只接受格挡成功");
                        validateTrigger(node,other);continue;
                    }
                    if(!text(node,"event","").equals(event))throw new IllegalArgumentException("功能后触发卡必须匹配该功能");
                    validateTrigger(node,event);explicit=true;
                    if(combination(node)!=null)throw new IllegalArgumentException("多事件组合请从对象卡连接，不能放在单一功能出口之后");
                    var mounts=mounts(node);
                    if(mounts!=null&&(mounts.timeWindow()!=null||mounts.timer()!=null&&mounts.timer().enabled()))throw new IllegalArgumentException("功能出口后的触发卡尚不支持额外时间条件，请从对象卡连接独立触发卡");
                }
            }
            reached.add(id);
            if(Set.of("effect","script").contains(kind)&&!outputs.getOrDefault(id,List.of()).isEmpty())throw new IllegalArgumentException("效果卡 / 代码卡必须是末端");
            for(var edge:outputs.getOrDefault(id,List.of())){
                if(equipment&&id.equals(start)&&text(edge,"port","").equals("block")!=event.equals("block_hit"))continue;
                if(flag(edge,"mount",false))throw new IllegalArgumentException("事件不能使用挂载连线");
                pending.add(new Visit(text(edge,"to",""),explicit));
            }
        }
        return reached;
    }
}
