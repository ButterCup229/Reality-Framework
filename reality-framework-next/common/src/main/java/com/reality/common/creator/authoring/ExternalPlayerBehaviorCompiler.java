package com.reality.common.creator.authoring;
import com.reality.common.creator.schema.ExternalStatusPresentation;

import com.reality.core.creator.player.CanvasBehaviorTargets;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.google.gson.*;
import com.reality.core.variable.VariableDefinition;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Separate authorization graph; display reads and event side effects never run during a permission check. */
public final class ExternalPlayerBehaviorCompiler {
    public record Result(CanvasPlayerBehavior behavior, List<VariableDefinition> definitions) {}
    private static JsonObject board(JsonObject state, String id) {
        var matches = state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas")
                .getAsJsonArray("boards").asList().stream().map(JsonElement::getAsJsonObject).filter(b -> id.equals(text(b,"id",""))).toList();
        if (matches.size() != 1) throw new IllegalArgumentException("玩家行为画板不存在或身份重复");
        return matches.getFirst();
    }
    public static boolean applies(JsonObject state, String id) {
        return board(state,id).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject)
                .anyMatch(n -> text(n,"type","").equals("effect") && text(n,"effect","").equals("behavior"));
    }
    public static Result compile(JsonObject state, String boardId) {
        state=ExternalCheckIdentity.materialize(state);
        var b=board(state,boardId); var defs=definitions(state.getAsJsonObject("privateContent").getAsJsonObject("studio"));
        var used=new LinkedHashSet<VariableDefinition>(); var nodes=new LinkedHashMap<String,JsonObject>();
        var outputs=new HashMap<String,List<JsonObject>>(); var degree=new HashMap<String,Integer>(); String root=null;
        if(b.has("values")&&!b.getAsJsonObject("values").isEmpty())throw new IllegalArgumentException("玩家行为检查不会初始化或给予数值");
        for(var raw:b.getAsJsonArray("nodes")){
            var n=raw.getAsJsonObject().deepCopy();String id=text(n,"id",""),type=text(n,"type","");
            // In a player permission graph, target means this rule player, not the
            // whitelist victim. Normalize only graph inputs; target lists stay distinct.
            if(type.equals("check"))for(var value:n.getAsJsonArray("conditions"))for(String key:List.of("source","rightSource")){var c=value.getAsJsonObject();if(text(c,key,"").equals("target"))c.addProperty(key,"actor");}
            if(type.equals("range"))ExternalRuleCompiler.normalizeRegion(n.getAsJsonObject("region"));
            if(type.equals("effect")&&text(n,"target","").equals("target"))n.addProperty("target","actor");
            if(id.isBlank()||nodes.put(id,n)!=null)throw new IllegalArgumentException("玩家行为卡片身份重复或为空");degree.put(id,0);
            if(type.equals("object")){
                if(root!=null||!text(n,"kind","").equals("player"))throw new IllegalArgumentException("玩家行为需要唯一玩家主卡");root=id;
                if(n.has("values")&&!n.getAsJsonObject("values").isEmpty()||n.has("slots")&&!n.getAsJsonArray("slots").isEmpty()
                        ||n.has("props")&&(!text(n.getAsJsonObject("props"),"skinSource","original").equals("original")
                        ||n.getAsJsonObject("props").keySet().stream().anyMatch(k->!Set.of("skinSource","skinExcludeSelf","skinAvoidRepeat","skinFallback").contains(k))))
                    throw new IllegalArgumentException("玩家行为主卡不改变外观、给予数值或配置库存");
            }else if(type.equals("effect")){
                if(!text(n,"effect","").equals("behavior")||!text(n,"target","").equals("actor"))throw new IllegalArgumentException("行为流程只决定实际操作玩家的能力；实际增减或显示请保留独立流程");
                if(!text(n,"behaviorMode","condition").equals("condition"))throw new IllegalArgumentException("定时玩家行为需要事件入口和持续时间");
                CanvasPlayerBehavior.Action.parse(text(n,"behaviorAction",""));
                if(!Set.of("allow","deny").contains(text(n,"behaviorDecision","")))throw new IllegalArgumentException("请选择允许或禁止该行为");
            }else if(type.equals("trigger")){
                if(!text(n,"event","").equals("sustain")||n.has("events")||n.has("mounts")&&!n.getAsJsonObject("mounts").isEmpty())
                    throw new IllegalArgumentException("玩家行为按每次真实操作检查，只接受无挂载的持续检查标记；范围请使用范围卡");
            }else if(!Set.of("check","range").contains(type))throw new IllegalArgumentException("玩家行为不能混用代码、功能或其它事件卡");
        }
        if(root==null||nodes.size()>256||b.getAsJsonArray("edges").size()>1024)throw new IllegalArgumentException("玩家行为主卡或容量无效");
        var unique=new HashSet<String>();
        for(var raw:b.getAsJsonArray("edges")){
            var e=raw.getAsJsonObject();String from=text(e,"from",""),to=text(e,"to",""),port=text(e,"port","");
            if(!nodes.containsKey(from)||!nodes.containsKey(to)||flag(e,"mount",false)||!unique.add(from+"/"+to+"/"+port))throw new IllegalArgumentException("玩家行为连线无效");
            String type=text(nodes.get(from),"type","");
            if(type.equals("effect")||!(Set.of("check","range").contains(type)?Set.of("yes","no").contains(port):port.equals("next")))throw new IllegalArgumentException("玩家行为输出是末端；检查卡使用满足／不满足出口");
            outputs.computeIfAbsent(from,k->new ArrayList<>()).add(e);degree.merge(to,1,Integer::sum);
        }
        if(degree.get(root)!=0||degree.values().stream().filter(v->v==0).count()!=1)throw new IllegalArgumentException("请将玩家行为卡片连接到唯一主卡");
        var queue=new ArrayDeque<String>();queue.add(root);var order=new ArrayList<String>();
        while(!queue.isEmpty()){String id=queue.remove();order.add(id);for(var e:outputs.getOrDefault(id,List.of()))if(degree.merge(text(e,"to",""),-1,Integer::sum)==0)queue.add(text(e,"to",""));}
        if(order.size()!=nodes.size())throw new IllegalArgumentException("玩家行为不能有循环");
        var indexes=new HashMap<String,Integer>();for(int i=0;i<order.size();i++)indexes.put(order.get(i),i);
        var compiled=new ArrayList<CanvasPlayerBehavior.Node>();
        for(String id:order){
            var n=nodes.get(id);String type=text(n,"type","");var parsed=Set.of("check","range").contains(type)?eventNode(n,defs,used):new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of());
            var edges=outputs.getOrDefault(id,List.of()).stream().map(e->new CanvasItemProgram.Edge(indexes.get(text(e,"to","")),!text(e,"port","").equals("no"))).toList();
            compiled.add(new CanvasPlayerBehavior.Node(parsed.tests(),parsed.all(),parsed.priority(),parsed.region(),type.equals("effect")?CanvasPlayerBehavior.Action.parse(text(n,"behaviorAction","")):null,text(n,"behaviorDecision","").equals("allow"),edges,id,targets(n,defs,used),ExternalStatusPresentation.read(n)));
        }
        return new Result(new CanvasPlayerBehavior(identity("reality:external-rule:"+boardId),text(b,"name","玩家行为"),flag(b,"enabled",true),compiled).forPlayer(ExternalPlayerIdentity.read(nodes.get(root))),List.copyOf(used));
    }
    static CanvasBehaviorTargets targets(JsonObject node,Map<String,VariableDefinition> defs,Set<VariableDefinition> used){
        if(!node.has("behaviorTargets"))return CanvasBehaviorTargets.NONE;
        var t=node.getAsJsonObject("behaviorTargets");
        if(t.keySet().stream().anyMatch(k->!Set.of("whitelist","blacklist").contains(k)))throw new IllegalArgumentException("未知目标名单设置");
        return new CanvasBehaviorTargets(group(t,"whitelist",defs,used),group(t,"blacklist",defs,used));
    }
    private static CanvasBehaviorTargets.Group group(JsonObject targets,String key,Map<String,VariableDefinition> defs,Set<VariableDefinition> used){
        if(!targets.has(key))return CanvasBehaviorTargets.EMPTY;
        var group=targets.getAsJsonObject(key);var ids=new ArrayList<String>();
        // Disabled lists stay in the authoring draft, never in executable dependencies.
        if(!flag(group,"enabled",false))return CanvasBehaviorTargets.EMPTY;
        if(group.has("ids"))for(var raw:group.getAsJsonArray("ids"))ids.add(raw.getAsString());
        var check=new JsonObject();check.addProperty("type","check");check.addProperty("priority",0);check.addProperty("mode",text(group,"mode","all"));
        check.add("conditions",group.has("conditions")?group.getAsJsonArray("conditions"):new JsonArray());
        var parsed=eventNode(check,defs,used);
        return new CanvasBehaviorTargets.Group(flag(group,"enabled",false),ids,parsed.tests(),parsed.all());
    }
    private ExternalPlayerBehaviorCompiler() {}
}
