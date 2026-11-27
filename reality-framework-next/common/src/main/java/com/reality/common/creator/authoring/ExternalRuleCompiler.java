package com.reality.common.creator.authoring;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasChangeWatch;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasTriggerMounts;
import com.google.gson.*;
import com.reality.core.variable.VariableDefinition;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;
public final class ExternalRuleCompiler {
    private static boolean hasTriggerPrefixCheck(JsonObject board){
        var upstream=new HashSet<String>();for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(text(n,"type","").equals("trigger"))upstream.add(text(n,"id",""));}
        for(boolean changed=true;changed;){changed=false;for(var raw:board.getAsJsonArray("edges")){var e=raw.getAsJsonObject();if(upstream.contains(text(e,"to","")))changed|=upstream.add(text(e,"from",""));}}
        for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(text(n,"type","").equals("check")&&upstream.contains(text(n,"id","")))return true;}return false;
    }
    private static int exactTicks(JsonElement value){try{return value.getAsBigDecimal().intValueExact();}catch(RuntimeException e){throw new IllegalArgumentException("Tick 间隔必须是正整数",e);}}
    public record Result(ExternalRule rule,List<VariableDefinition> definitions){}
    public static Result compile(JsonObject state,String boardId){
        state=ExternalDraftNormalizer.normalize(state);
        var studio=state.getAsJsonObject("privateContent").getAsJsonObject("studio");JsonObject board=null;
        for(var e:studio.getAsJsonObject("canvas").getAsJsonArray("boards"))if(boardId.equals(text(e.getAsJsonObject(),"id",""))){if(board!=null)throw new IllegalArgumentException("重复规则身份");board=e.getAsJsonObject();}
        if(board==null)throw new IllegalArgumentException("规则不存在");if(ExternalWorldFunctions.normalize(board)||board.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).anyMatch(n->text(n,"type","").equals("function")||Set.of("world_load","weather_change").contains(text(n,"event",""))||n.has("events")&&n.getAsJsonArray("events").asList().stream().anyMatch(e->Set.of("world_load","weather_change").contains(e.getAsString()))))return ExternalRuleFlowCompiler.compile(studio,board);var nodes=board.getAsJsonArray("nodes");JsonObject root=null,trigger=null;
        if(nodes.asList().stream().map(JsonElement::getAsJsonObject).anyMatch(n->text(n,"type","").equals("trigger")&&(Set.of("key_press","key_release","jump","sneak_start","sneak_end","sprint_start","sprint_end").contains(text(n,"event",""))||n.has("events")&&n.getAsJsonArray("events").asList().stream().anyMatch(e->Set.of("key_press","key_release","jump","sneak_start","sneak_end","sprint_start","sprint_end").contains(e.getAsString())))))return ExternalRuleFlowCompiler.compile(studio,board);
        if(nodes.asList().stream().filter(n->text(n.getAsJsonObject(),"type","").equals("trigger")).count()>1||nodes.asList().stream().map(JsonElement::getAsJsonObject).anyMatch(n->text(n,"type","").equals("trigger")&&text(n,"event","").equals("sustain")||n.has("events")&&n.getAsJsonArray("events").asList().stream().anyMatch(e->e.getAsString().equals("change"))))return ExternalRuleFlowCompiler.compile(studio,board);
        if(nodes.asList().stream().anyMatch(n->text(n.getAsJsonObject(),"type","").equals("script"))&&nodes.asList().stream().map(JsonElement::getAsJsonObject).filter(n->text(n,"type","").equals("trigger")).anyMatch(n->n.has("events")||Set.of("change","enter_range","leave_range","leave_server","die","death_intercepted","equipment_tick","block_hit","potion_drink","potion_hit","potion_pulse").contains(text(n,"event",""))||n.has("mounts")&&(n.getAsJsonObject("mounts").has("budget")||n.getAsJsonObject("mounts").has("timer")&&text(n.getAsJsonObject("mounts").getAsJsonObject("timer"),"mode","").equals("delay"))))return ExternalRuleFlowCompiler.compile(studio,board);
        for(var e:nodes){var n=e.getAsJsonObject();String type=text(n,"type","");if(type.equals("object")){if(root!=null||!Set.of("world","player").contains(text(n,"kind","")))throw new IllegalArgumentException("全局规则需要单个世界或玩家主卡");root=n;}if(type.equals("trigger")){if(trigger!=null)throw new IllegalArgumentException("多个触发卡的事件组合尚未接入规则发布");trigger=n;}}
        if(hasTriggerPrefixCheck(board))return ExternalRuleFlowCompiler.compile(studio,board);
        if(root==null||trigger==null)throw new IllegalArgumentException("规则需要主卡和触发卡");
        String playerId=ExternalPlayerIdentity.read(root);
        var budget=ExternalTimeBudgetCompiler.read(trigger);
        if(budget!=null){
            ExternalTimeBudgetCompiler.validateUses(board,Set.of(budget.id()));
            if(budget.enabled())ExternalTimeBudgetCompiler.addSourceDefinition(studio,budget,com.reality.core.variable.VariableDomain.WORLD);
            trigger.getAsJsonObject("mounts").remove("budget");
        }
        boolean hasScripts=nodes.asList().stream().anyMatch(e->text(e.getAsJsonObject(),"type","").equals("script"));
        CanvasEventCombination combination=null;
        if(trigger.has("events")){
            if(!Set.of("any","all","ordered").contains(text(trigger,"eventMode","any")))throw new IllegalArgumentException("触发卡只接受任意、全部或顺序组合；逐卡流程由连线生成");
            var events=new ArrayList<com.reality.core.event.EventType>();for(var e:trigger.getAsJsonArray("events")){
                String name=e.getAsString();var type=ExternalRule.eventType(name);
                if(!ExternalRule.eventName(type).equals(name))throw new IllegalArgumentException("组合需要实际事件，持续状态不能作为周期事件使用");
                events.add(type);
            }
            combination=new CanvasEventCombination(text(trigger,"eventMode","any"),events,ExternalFunctions.integer(trigger,"eventWindow",0));
            if(!text(trigger,"event","").equals(ExternalRule.eventName(events.getFirst())))throw new IllegalArgumentException("组合首事件与触发事件不一致");
            trigger.remove("events");trigger.remove("eventMode");trigger.remove("eventWindow");
        }
        // An output outside the trigger branch must not accidentally run on that trigger's events.
        var lookup=new HashMap<String,JsonObject>();for(var n:nodes)lookup.put(text(n.getAsJsonObject(),"id",""),n.getAsJsonObject());
        var pending=new ArrayDeque<String>();var visited=new HashSet<String>();pending.add(text(root,"id",""));
        while(!pending.isEmpty()){String id=pending.remove();if(!visited.add(id)||id.equals(text(trigger,"id","")))continue;var node=lookup.get(id);if(node==null)throw new IllegalArgumentException("连接目标不存在");if(text(node,"type","").equals("effect"))throw new IllegalArgumentException("规则效果必须经过触发卡");for(var e:board.getAsJsonArray("edges")){var edge=e.getAsJsonObject();if(id.equals(text(edge,"from","")))pending.add(text(edge,"to",""));}}
        if(root.has("values")&&!root.getAsJsonObject("values").isEmpty()||root.has("props")&&!root.getAsJsonObject("props").isEmpty()||root.has("slots")&&!root.getAsJsonArray("slots").isEmpty())throw new IllegalArgumentException("规则主卡不支持附带外观、数值初始化或容器");
        String event=text(trigger,"event","");int ticks=trigger.has("ticks")?exactTicks(trigger.get("ticks")):20;
        CanvasChangeWatch changeWatch=null;var watchDefinitions=new LinkedHashSet<VariableDefinition>();
        if(event.equals("change")){
            String mode=text(trigger,"watchMode","selected");if(!Set.of("all","selected").contains(mode))throw new IllegalArgumentException("监听方式无效");
            var refs=new ArrayList<StudioDataInput>();var defs=definitions(studio);
            if(mode.equals("selected")&&trigger.has("watches"))for(var value:trigger.getAsJsonArray("watches")){var w=value.getAsJsonObject().deepCopy();if(text(w,"source","").equals("target"))w.addProperty("source","actor");refs.add(input(w,"source","ref",defs,watchDefinitions));}
            changeWatch=new CanvasChangeWatch(mode.equals("all"),refs);
        }
        CanvasTriggerMounts mounts=null;
        if(trigger.has("mounts")){
            var raw=trigger.getAsJsonObject("mounts");
            if(!Set.of("range","timer","window").containsAll(raw.keySet()))throw new IllegalArgumentException("未知触发挂载");
            if(raw.has("range")&&raw.getAsJsonObject("range").has("region"))normalizeRegion(raw.getAsJsonObject("range").getAsJsonObject("region"));
            mounts=ExternalItemEventCompiler.parseMounts(raw);
        }
        CanvasTriggerMounts.validateGlobalEvent(event,mounts,combination);
        trigger.remove("mounts");
        String dimension=text(trigger,"dimension","*");String scope=text(board,"scope",combination!=null?"event":Set.of("day","tick","sustain","change").contains(event)?"all":"event");if(!Set.of("day","tick","sustain","change").contains(event)&&!scope.equals("event"))throw new IllegalArgumentException("此事件暂只作用于发起者");
        if(hasScripts)ExternalRule.validateJavaScriptEntry(event,scope,mounts,combination,changeWatch);
        boolean enabled=flag(board,"enabled",true);board.addProperty("enabled",true);board.addProperty("form","held");board.remove("ownerId");board.remove("inheritBoardId");board.add("values",new JsonObject());
        root.addProperty("kind","item");root.addProperty("entry",true);var props=new JsonObject();props.addProperty("appearance","minecraft:paper");root.add("props",props);root.add("values",new JsonObject());root.add("slots",new JsonArray());
        for(var value:nodes){var n=value.getAsJsonObject();if(text(n,"type","").equals("effect")){
            String operation=text(n,"effect","");if(operation.equals("grant")&&event.equals("enter")&&!n.has("temporary"))n.addProperty("temporary",true);
            if((operation.equals("revoke")||operation.equals("grant")&&flag(n,"temporary",false))&&text(n,"grantKey","").isBlank()){
                if(dimension.equals("*"))throw new IllegalArgumentException("跨维度临时给予请填写来源标记");n.addProperty("grantKey",dimension);
            }
        }}
        trigger.addProperty("event","eat");trigger.remove("dimension"); // the rule envelope owns dimension filtering
        for(var value:nodes){var n=value.getAsJsonObject();if(text(n,"type","").equals("check"))for(var cv:n.getAsJsonArray("conditions")){var c=cv.getAsJsonObject();if(text(c,"source","").equals("target"))c.addProperty("source","actor");if(text(c,"rightSource","").equals("target"))c.addProperty("rightSource","actor");}if(text(n,"type","").equals("effect")&&text(n,"target","").equals("target"))n.addProperty("target","actor");if(text(n,"screenSource","").equals("target"))n.addProperty("screenSource","actor");}
        for(var n:nodes)if(text(n.getAsJsonObject(),"type","").equals("range"))normalizeRegion(n.getAsJsonObject().getAsJsonObject("region"));
        var compiled=ExternalCanvasCompiler.compile(state,board,Map.of(),hasScripts);if(compiled.item().events().isEmpty())throw new IllegalArgumentException("规则没有效果");
        if(scope.equals("world")&&compiled.item().events().stream().flatMap(e->e.nodes().stream()).anyMatch(n->n.effect()!=null&&(n.effect().nativeStatus()!=null||n.effect().nativeAttribute())))throw new IllegalArgumentException("生命／属性／药水效果需要实际玩家，请选择玩家执行范围");
        if(scope.equals("world")&&compiled.item().events().stream().flatMap(e->e.nodes().stream()).anyMatch(n->n.effect()!=null&&n.effect().target()!=com.reality.core.variable.VariableDomain.WORLD))throw new IllegalArgumentException("此效果需要实际玩家；世界独立执行没有玩家，请选择所有在线玩家或事件玩家");
        if(scope.equals("world")&&compiled.definitions().stream().anyMatch(d->d.domain()!=com.reality.core.variable.VariableDomain.WORLD))throw new IllegalArgumentException("世界执行规则只能使用世界数值");
        if(compiled.definitions().stream().anyMatch(d->d.domain()!=com.reality.core.variable.VariableDomain.WORLD&&d.domain()!=com.reality.core.variable.VariableDomain.PLAYER))throw new IllegalArgumentException("全局规则目前只能操作玩家与世界数值");
        if(scope.equals("world")&&(mounts!=null&&mounts.range()!=null&&mounts.range().enabled()||compiled.item().events().stream().flatMap(e->e.nodes().stream()).anyMatch(n->n.region()!=null)))throw new IllegalArgumentException("范围判断需要玩家位置，请选择玩家执行范围");
        var allDefinitions=new LinkedHashSet<>(compiled.definitions());allDefinitions.addAll(watchDefinitions);
        return new Result(new ExternalRule(identity("reality:external-rule:"+boardId),text(board,"name","规则"),enabled,event,ticks,dimension,scope,compiled.item(),mounts,combination,0,changeWatch,budget!=null&&budget.enabled()?budget:null).forPlayer(playerId),List.copyOf(allDefinitions));
    }
    /** Global rule target is its selected player, not an item-event victim. */
    static void normalizeRegion(JsonObject region){
        if(region==null)throw new IllegalArgumentException("缺少范围");
        for(String key:List.of("subject","origin")){
            String value=text(region,key,"");if(value.equals("self"))throw new IllegalArgumentException("世界 / 玩家规则请使用执行玩家的位置，世界本身没有 XYZ 位置");
            if(value.equals("target"))region.addProperty(key,"actor");
        }
    }
}
