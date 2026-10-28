package com.reality.common.creator.authoring;

import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerBehaviorAction;
import com.reality.core.creator.player.CanvasPlayerDisplayAction;
import com.reality.core.creator.rule.CanvasWorldAction;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.google.gson.*;
import com.reality.core.variable.VariableDomain;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Layout mounts are not execution edges for world output capabilities. Operates
 * only on the compiler's private copy; the author's draft is never rewritten. */
final class ExternalWorldFunctions {
    static boolean normalize(JsonObject board){
        var nodes=board.getAsJsonArray("nodes");var edges=board.getAsJsonArray("edges");
        var roots=nodes.asList().stream().map(JsonElement::getAsJsonObject).filter(n->text(n,"type","").equals("object")).toList();
        boolean changed=false;var outputs=new HashSet<String>();
        for(var raw:nodes){var n=raw.getAsJsonObject();if(!text(n,"type","").equals("function")||!text(n,"ability","").startsWith("world_"))continue;
            if(roots.size()!=1||!text(roots.getFirst(),"kind","").equals("world"))throw new IllegalArgumentException("世界功能必须挂载在唯一世界主卡上");
            String id=text(n,"id",""),owner=text(roots.getFirst(),"id",""),ability=text(n,"ability","");
            var mounts=edges.asList().stream().map(JsonElement::getAsJsonObject).filter(e->text(e,"to","").equals(id)&&flag(e,"mount",false)).toList();
            if(mounts.size()!=1||!text(mounts.getFirst(),"from","").equals(owner)||!text(n,"parentId","").equals(owner))throw new IllegalArgumentException("世界功能挂载来源不明确");
            var p=n.has("params")?n.getAsJsonObject("params"):new JsonObject();changed=true;
            if(ability.equals("world_event")){
                if(!Set.of("worldEvent","dimension").containsAll(p.keySet()))throw new IllegalArgumentException("未知世界事件参数");
                String event=text(p,"worldEvent","day");if(!Set.of("day","enter","leave","join","world_load","weather_change").contains(event))throw new IllegalArgumentException("世界事件类型无效");
                if(edges.asList().stream().map(JsonElement::getAsJsonObject).anyMatch(e->text(e,"to","").equals(id)&&!flag(e,"mount",false)))throw new IllegalArgumentException("世界事件子卡是来源，请从它连接检查与效果；后续事件使用触发卡");
                n.addProperty("type","trigger");n.addProperty("event",event);n.addProperty("dimension",text(p,"dimension","*"));n.addProperty("worldEventEnabled",flag(n,"enabled",true));mounts.getFirst().remove("mount");
            }else{
                var action=parse(ability,p);outputs.add(id);
                if(edges.asList().stream().map(JsonElement::getAsJsonObject).noneMatch(e->text(e,"to","").equals(id)&&!flag(e,"mount",false)))throw new IllegalArgumentException("世界设置不会在发布时执行；请从触发卡或条件卡连接到「"+text(n,"name",ability)+"」的输入");
                if(edges.asList().stream().map(JsonElement::getAsJsonObject).anyMatch(e->text(e,"from","").equals(id)))throw new IllegalArgumentException("世界设置是末端输出；多个效果请从同一触发或检查分支并联");
                n.addProperty("type","effect");n.addProperty("effect","world");n.add("worldAction",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(action));
            }
            n.remove("ability");n.remove("params");n.remove("parentId");
        }
        if(changed){var kept=new JsonArray();for(var raw:edges){var e=raw.getAsJsonObject();if(!(outputs.contains(text(e,"to",""))&&flag(e,"mount",false)))kept.add(e);}board.add("edges",kept);}
        for(var raw:nodes)if(text(raw.getAsJsonObject(),"event","").equals("world_apply"))throw new IllegalArgumentException("旧版‘应用世界设置’不是游戏事件；请选择实际触发，再连接世界设置子卡");
        return changed||nodes.asList().stream().map(JsonElement::getAsJsonObject).anyMatch(n->text(n,"effect","").equals("world"));
    }
    private static CanvasWorldAction parse(String ability,JsonObject p){
        Set<String> keys=switch(ability){case "world_time"->Set.of("timeAction","timeValue","cycle");case "world_weather"->Set.of("weather","weatherDuration");case "world_rules"->Set.of("ruleName","ruleEnabled");default->throw new IllegalArgumentException("未知世界功能："+ability);};
        if(!keys.containsAll(p.keySet()))throw new IllegalArgumentException("未知世界设置参数："+ability);
        return switch(ability){
            case "world_time"->new CanvasWorldAction("time",text(p,"timeAction","set"),ExternalFunctions.integer(p,"timeValue",0),flag(p,"cycle",true));
            case "world_weather"->new CanvasWorldAction("weather",text(p,"weather","clear"),ExternalFunctions.integer(p,"weatherDuration",6000),false);
            default->new CanvasWorldAction("rule",text(p,"ruleName","doMobSpawning"),0,flag(p,"ruleEnabled",true));
        };
    }
    static CanvasEventProgram.Node node(JsonObject n,Map<String,com.reality.core.variable.VariableDefinition> definitions,Set<com.reality.core.variable.VariableDefinition> used){
        if(text(n,"type","").equals("effect")&&text(n,"effect","").equals("world")){
            if(n.has("recipients"))throw new IllegalArgumentException("世界设置不能选择玩家名单");
            var action=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(n.get("worldAction"),CanvasWorldAction.class),"世界设置参数缺失");
            var effect=flag(n,"enabled",true)?new CanvasEventProgram.Effect("world",VariableDomain.WORLD,null,0,0,null,text(n,"id",""),null,null,null,null,action):null;
            return new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,effect,List.of());
        }
        var parsed=eventNode(n,definitions,used);
        if(!flag(n,"worldEventEnabled",true))return new CanvasEventProgram.Node(List.of(new CanvasItemProgram.Test(StudioDataInput.constant(0),"==",StudioDataInput.constant(1))),true,parsed.priority(),null,parsed.outputs(),parsed.region(),parsed.trigger());
        return parsed;
    }
    static CanvasEventProgram.Node node(String boardId,JsonObject n,Map<String,com.reality.core.variable.VariableDefinition> definitions,Set<com.reality.core.variable.VariableDefinition> used){
        if(n.has("recipients")&&(text(n,"type","").equals("script")||Set.of("object_stage","player_behavior","player_display").contains(text(n,"effect",""))))throw new IllegalArgumentException("此卡片不支持效果玩家名单");
        if(text(n,"type","").equals("effect")&&text(n,"effect","").equals("object_stage")){
            var stage=CanvasObjectStage.parse(text(n,"ref",""));
            return new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,new CanvasEventProgram.Effect("object_stage",VariableDomain.PLAYER,stage.key(),0,Integer.MIN_VALUE,null,text(n,"id","")),List.of());
        }
        if(text(n,"type","").equals("effect")&&text(n,"effect","").equals("player_behavior")){
            var action=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(n.get("behaviorOutput"),CanvasPlayerBehaviorAction.class));
            if(!action.rule().equals(identity("reality:external-rule:"+boardId))||!action.card().equals(text(n,"id","")))throw new IllegalArgumentException("行为输出不能引用其它规则或卡片");
            return new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,new CanvasEventProgram.Effect("player_behavior",VariableDomain.PLAYER,null,0,0,null,action.card(),null,null,null,null,null,null,action),List.of());
        }
        if(text(n,"type","").equals("effect")&&text(n,"effect","").equals("player_display")){
            var action=Objects.requireNonNull(com.reality.common.creator.schema.CreatorJson.JSON.fromJson(n.get("displayAction"),CanvasPlayerDisplayAction.class));
            if(!action.rule().equals(identity("reality:external-rule:"+boardId))||!action.card().equals(text(n,"id","")))throw new IllegalArgumentException("显示输出不能引用其它规则或卡片");
            if(action.display().variable()!=null){var d=definitions.values().stream().filter(v->v.id().toString().equals(action.display().variable())&&v.domain()==VariableDomain.PLAYER).findFirst().orElseThrow(()->new IllegalArgumentException("显示数值缺少玩家分区定义"));used.add(d);}
            return new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,new CanvasEventProgram.Effect("player_display",VariableDomain.PLAYER,null,0,0,null,action.card(),null,null,null,null,null,action),List.of());
        }
        if(text(n,"type","").equals("script"))return new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of(),null,false,ExternalJavaScriptCompiler.compile(boardId,n,definitions,used,Set.of("actor","world")));
        return node(n,definitions,used);
    }
    private ExternalWorldFunctions(){}
}
