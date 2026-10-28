package com.reality.common.creator.authoring;

import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.player.CanvasPlayerObjects;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.google.gson.*;
import com.reality.core.variable.VariableDefinition;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Lowers player forms into a pure selector plus isolated, selected-owner event branches. */
public final class ExternalPlayerObjects {
    public static final Map<String,Map<String,String>> FIELDS=Map.of(
        "health",Map.of("health","max_health"),"attack",Map.of("damage","attack_damage"),
        "player_attributes",Map.of("maxHealth","max_health","attackDamage","attack_damage","attackSpeed","attack_speed","armor","armor","toughness","armor_toughness","knockbackResistance","knockback_resistance","attackRange","entity_interaction_range","blockRange","block_interaction_range","movementSpeed","movement_speed","miningSpeed","block_break_speed"),
        "player_mobility",Map.of("jumpStrength","jump_strength","stepHeight","step_height","gravity","gravity","safeFallDistance","safe_fall_distance","fallDamageMultiplier","fall_damage_multiplier","sneakingSpeed","sneaking_speed"),
        "player_survival",Map.of("oxygenBonus","oxygen_bonus","submergedMiningSpeed","submerged_mining_speed","waterMovementEfficiency","water_movement_efficiency","burningTime","burning_time","explosionKnockbackResistance","explosion_knockback_resistance"));
    public static boolean applies(JsonObject state,String id){var b=board(state,id);var nodes=b.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).toList();return nodes.stream().anyMatch(n->text(n,"type","").equals("object")&&text(n,"kind","").equals("player"))&&(nodes.stream().filter(n->text(n,"type","").equals("object")).count()>1||nodes.stream().anyMatch(n->text(n,"type","").equals("function")&&FIELDS.containsKey(text(n,"ability",""))));}
    static JsonObject board(JsonObject state,String id){return state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards").asList().stream().map(JsonElement::getAsJsonObject).filter(b->id.equals(text(b,"id",""))).findFirst().orElseThrow();}
    record Result(JsonObject state,CanvasPlayerObjects program,List<VariableDefinition> definitions){}
    static Result lower(JsonObject input,String boardId){
        if(!applies(input,boardId))return new Result(input,null,List.of());
        var state=input.deepCopy();var board=board(state,boardId);var studio=state.getAsJsonObject("privateContent").getAsJsonObject("studio");
        var nodes=new LinkedHashMap<String,JsonObject>();var out=new HashMap<String,List<JsonObject>>();var degree=new HashMap<String,Integer>();
        for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();String id=text(n,"id","");if(id.isBlank()||nodes.put(id,n)!=null)throw new IllegalArgumentException("玩家对象卡片身份重复");degree.put(id,0);}
        if(nodes.size()>256||board.getAsJsonArray("edges").size()>1024)throw new IllegalArgumentException("玩家画板超过容量");
        var uniqueEdges=new HashSet<String>();
        for(var raw:board.getAsJsonArray("edges")){
            var e=raw.getAsJsonObject();String from=text(e,"from",""),to=text(e,"to",""),port=text(e,"port","");if(!nodes.containsKey(from)||!nodes.containsKey(to))throw new IllegalArgumentException("玩家对象连线丢失");
            String sourceType=text(nodes.get(from),"type",""),targetType=text(nodes.get(to),"type","");
            if(!uniqueEdges.add(from+"/"+to+"/"+port)||!(Set.of("check","range").contains(sourceType)?Set.of("yes","no").contains(port):port.equals("next")))throw new IllegalArgumentException("玩家对象重复连线或出口无效");
            if(flag(e,"mount",false)!=targetType.equals("function")||targetType.equals("function")&&(!sourceType.equals("object")||!from.equals(text(nodes.get(to),"parentId",""))))throw new IllegalArgumentException("玩家功能子卡挂载来源无效");
            out.computeIfAbsent(from,k->new ArrayList<>()).add(e);degree.merge(to,1,Integer::sum);
        }
        var roots=nodes.keySet().stream().filter(id->degree.get(id)==0).toList();if(roots.size()!=1||!text(nodes.get(roots.getFirst()),"type","").equals("object"))throw new IllegalArgumentException("玩家对象需要唯一相连入口");String rootId=roots.getFirst();
        var ordered=new ArrayList<String>();var queue=new ArrayDeque<>(roots);while(!queue.isEmpty()){String id=queue.remove();ordered.add(id);for(var e:out.getOrDefault(id,List.of()))if(degree.merge(text(e,"to",""),-1,Integer::sum)==0)queue.add(text(e,"to",""));}if(ordered.size()!=nodes.size())throw new IllegalArgumentException("玩家对象图存在循环");
        var objects=ordered.stream().filter(id->text(nodes.get(id),"type","").equals("object")).toList();
        var attrs=new HashMap<String,Map<String,Double>>();var used=new LinkedHashSet<VariableDefinition>();var defs=definitions(studio);var consumed=new HashSet<String>();
        for(String id:objects){var n=nodes.get(id);if(!text(n,"kind","").equals("player"))throw new IllegalArgumentException("玩家形态只能切换到玩家对象");if(n.has("values")&&!n.getAsJsonObject("values").isEmpty()||n.has("slots")&&!n.getAsJsonArray("slots").isEmpty())throw new IllegalArgumentException("玩家对象不初始化数值或库存，请使用给予效果或背包方案");
            if(!id.equals(rootId)&&!ExternalPlayerIdentity.read(n).isEmpty()&&!ExternalPlayerIdentity.read(n).equals(ExternalPlayerIdentity.read(nodes.get(rootId))))throw new IllegalArgumentException("后续玩家对象属于原玩家，不会切换为另一个账号");
            var values=new LinkedHashMap<String,Double>();for(var edge:out.getOrDefault(id,List.of())){var f=nodes.get(text(edge,"to",""));var fields=FIELDS.get(text(f,"ability",""));if(!text(f,"type","").equals("function")||fields==null)continue;
                if(!flag(edge,"mount",false)||!id.equals(text(f,"parentId","")))throw new IllegalArgumentException("玩家属性必须挂在所属对象上");var p=f.has("params")?f.getAsJsonObject("params"):new JsonObject();if(!fields.keySet().containsAll(p.keySet()))throw new IllegalArgumentException("未知玩家属性参数");
                if(flag(f,"enabled",true))for(var field:fields.entrySet())if(p.has(field.getKey())){double v=p.get(field.getKey()).getAsDouble();if(values.put(field.getValue(),v)!=null)throw new IllegalArgumentException("同一玩家对象重复设置属性："+field.getValue());}consumed.add(text(f,"id",""));
            }attrs.put(id,values);consumed.add(id);
        }
        // Retain only pure paths ending at an object, not checks owned solely by an event branch.
        var pure=new HashSet<String>(objects);for(int i=ordered.size()-1;i>=0;i--){String id=ordered.get(i);if(Set.of("check","range").contains(text(nodes.get(id),"type",""))&&out.getOrDefault(id,List.of()).stream().anyMatch(e->pure.contains(text(e,"to",""))))pure.add(id);}
        var reachable=new HashSet<String>(objects);for(String id:ordered)if(reachable.contains(id))for(var e:out.getOrDefault(id,List.of()))if(pure.contains(text(e,"to","")))reachable.add(text(e,"to",""));pure.retainAll(reachable);consumed.addAll(pure);
        var ids=ordered.stream().filter(pure::contains).toList();var positions=new HashMap<String,Integer>();for(int i=0;i<ids.size();i++)positions.put(ids.get(i),i);var compiled=new ArrayList<CanvasPlayerObjects.Node>();
        for(String id:ids){var n=nodes.get(id).deepCopy();boolean object=objects.contains(id);if(!object&&text(n,"type","").equals("check"))for(var raw:n.getAsJsonArray("conditions"))for(String key:List.of("source","rightSource"))if(text(raw.getAsJsonObject(),key,"").equals("target"))raw.getAsJsonObject().addProperty(key,"actor");if(!object&&text(n,"type","").equals("range"))ExternalRuleCompiler.normalizeRegion(n.getAsJsonObject("region"));var parsed=object?null:eventNode(n,defs,used);
            var edges=new ArrayList<CanvasItemProgram.Edge>();for(var e:out.getOrDefault(id,List.of()))if(positions.containsKey(text(e,"to","")))edges.add(new CanvasItemProgram.Edge(positions.get(text(e,"to","")),!text(e,"port","").equals("no")));
            compiled.add(new CanvasPlayerObjects.Node(identity("reality:canvas-node:"+boardId+":"+id),object,object?List.of():parsed.tests(),object||parsed.all(),object?Integer.MIN_VALUE:parsed.priority(),object?null:parsed.region(),edges,attrs.getOrDefault(id,Map.of())));
        }
        var program=new CanvasPlayerObjects(compiled.getFirst().id(),compiled);var loweredNodes=new JsonArray();var loweredEdges=new JsonArray();var root=nodes.get(rootId).deepCopy();root.add("props",new JsonObject());loweredNodes.add(root);
        for(String owner:objects){
            String guard="__form_"+owner;var g=new JsonObject();g.addProperty("id",guard);g.addProperty("type","check");g.addProperty("mode","all");g.addProperty("priority",0);var tests=new JsonArray();var test=new JsonObject();test.addProperty("source","target");test.addProperty("ref",program.key(identity("reality:canvas-node:"+boardId+":"+owner)));test.addProperty("op","==");test.addProperty("right","number");test.addProperty("value",1);tests.add(test);g.add("conditions",tests);
            var branchNodes=new LinkedHashMap<String,JsonObject>();var branchEdges=new ArrayList<JsonObject>();var visiting=new HashMap<String,String>();
            for(var e:out.getOrDefault(owner,List.of())){String dest=branch(owner,text(e,"to",""),false,boardId,program,nodes,out,branchNodes,branchEdges,visiting,consumed);if(dest!=null)branchEdges.add(edge(guard,dest,"yes"));}
            var props=nodes.get(owner).has("props")?nodes.get(owner).getAsJsonObject("props"):new JsonObject();ExternalPlayerSkinAssets.validate(props);
            if(Set.of("fixed_player","online_random","ysm").contains(text(props,"skinSource",""))||ExternalPlayerSkinAssets.custom(props)){
                var skin=props.deepCopy();String id="__skin_"+owner;skin.addProperty("id",id);skin.addProperty("type","effect");skin.addProperty("effect","appearance");skin.addProperty("target","target");skin.addProperty("name","玩家形态皮肤");branchNodes.put(id,skin);branchEdges.add(edge(guard,id,"yes"));
            }
            // Old clock capabilities retain their native schedule/count semantics. The clock
            // stays on the root; a form guard after its pulse owns the selected object's output.
            for(var timer:List.copyOf(branchNodes.values()))if(text(timer,"type","").equals("function")&&text(timer,"ability","").equals("tick")){
                String id=text(timer,"id",""),gateId=id+"_form";var gate=g.deepCopy();gate.addProperty("id",gateId);branchNodes.put(gateId,gate);timer.addProperty("parentId",rootId);
                branchEdges.removeIf(e->text(e,"to","").equals(id));for(var e:branchEdges)if(text(e,"from","").equals(id)){e.addProperty("from",gateId);e.addProperty("port","yes");}
                var mount=edge(rootId,id,"next");mount.addProperty("mount",true);branchEdges.add(mount);branchEdges.add(edge(id,gateId,"next"));
            }
            if(!branchNodes.isEmpty()){if(branchEdges.stream().anyMatch(e->text(e,"from","").equals(guard))){loweredNodes.add(g);loweredEdges.add(edge(rootId,guard,"next"));}branchNodes.values().forEach(loweredNodes::add);branchEdges.forEach(loweredEdges::add);}
        }
        if(consumed.size()!=nodes.size())throw new IllegalArgumentException("玩家画板含未使用或不支持的分支");board.add("nodes",loweredNodes);board.add("edges",loweredEdges);return new Result(state,program,List.copyOf(used));
    }
    private static String branch(String owner,String id,boolean event,String boardId,CanvasPlayerObjects program,Map<String,JsonObject> nodes,Map<String,List<JsonObject>> out,Map<String,JsonObject> result,List<JsonObject> edges,Map<String,String> cache,Set<String> consumed){
        String cacheKey=id+":"+event;if(cache.containsKey(cacheKey))return cache.get(cacheKey);var n=nodes.get(id);String type=text(n,"type",""),key="__branch_"+owner+"_"+id+(event?"_event":"");
        if(type.equals("object")){if(!event){cache.put(cacheKey,null);return null;}var effect=new JsonObject();effect.addProperty("id",key);effect.addProperty("type","effect");effect.addProperty("effect","object_stage");effect.addProperty("target","actor");effect.addProperty("ref",new CanvasObjectStage(program.flow(),identity("reality:canvas-node:"+boardId+":"+id)).key());result.put(key,effect);cache.put(cacheKey,key);return key;}
        var copy=n.deepCopy();copy.addProperty("id",key);boolean gate=type.equals("trigger");
        if(type.equals("function")){
            String ability=text(n,"ability","");if(FIELDS.containsKey(ability)&&out.getOrDefault(id,List.of()).isEmpty()){cache.put(cacheKey,null);return null;}
            if(FIELDS.containsKey(ability)&&!ability.equals("attack"))throw new IllegalArgumentException("玩家属性随形态生效，没有事件出口");
            ExternalRule.eventType(ability);if(!ability.equals("tick")){copy.addProperty("type","trigger");copy.addProperty("event",ability);copy.remove("params");copy.remove("parentId");copy.remove("ability");if(!flag(n,"enabled",true))copy.addProperty("worldEventEnabled",false);}gate=true;
        }
        boolean terminal=Set.of("effect","script").contains(type);var links=new ArrayList<JsonObject>();
        for(var e:out.getOrDefault(id,List.of())){String target=branch(owner,text(e,"to",""),event||gate,boardId,program,nodes,out,result,edges,cache,consumed);if(target!=null)links.add(edge(key,target,text(e,"port","next")));}
        if(!terminal&&links.isEmpty()){cache.put(cacheKey,null);return null;}if(terminal&&!out.getOrDefault(id,List.of()).isEmpty())throw new IllegalArgumentException("效果与代码必须为末端");
        result.put(key,copy);edges.addAll(links);cache.put(cacheKey,key);consumed.add(id);return key;
    }
    private static JsonObject edge(String from,String to,String port){var e=new JsonObject();e.addProperty("from",from);e.addProperty("to",to);e.addProperty("port",port);return e;}
    private ExternalPlayerObjects(){}
}
