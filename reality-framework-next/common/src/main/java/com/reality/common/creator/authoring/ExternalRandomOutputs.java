package com.reality.common.creator.authoring;

import com.google.gson.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Lower random result cards into private event-only guards. Saved authoring data stays untouched. */
final class ExternalRandomOutputs {
    private static final Set<String> EVENTS=Set.of("eat","drop","use_air","sneak_use","attack_air","key_press","key_release","jump","sneak_start","sneak_end","sprint_start","sprint_end","sneak_attack_air","use","attack","interact","pickup","hurt","die","tick","equipment","potion","world_event");
    static void board(JsonObject board){
        var source=board.getAsJsonArray("nodes");
        if(source.asList().stream().noneMatch(n->text(n.getAsJsonObject(),"type","").equals("random")))return;
        var lookup=new LinkedHashMap<String,JsonObject>();var inputs=new HashMap<String,List<String>>();var outputs=new HashMap<String,List<String>>();
        for(var raw:source){var n=raw.getAsJsonObject();if(lookup.put(text(n,"id",""),n)!=null)throw new IllegalArgumentException("卡片身份重复");}
        for(var raw:board.getAsJsonArray("edges")){var e=raw.getAsJsonObject();inputs.computeIfAbsent(text(e,"to",""),k->new ArrayList<>()).add(text(e,"from",""));outputs.computeIfAbsent(text(e,"from",""),k->new ArrayList<>()).add(text(e,"to",""));}
        var nodes=new JsonArray();var edges=new JsonArray();var ports=new HashMap<String,Map<String,String>>();var ids=new HashSet<>(lookup.keySet());
        for(var n:lookup.values()){
            if(!text(n,"type","").equals("random")){nodes.add(n);continue;}
            String id=text(n,"id",""),mode=text(n,"randomMode","");
            if(!Set.of("exclusive","independent").contains(mode)||!n.has("results")||!n.get("results").isJsonArray()||n.getAsJsonArray("results").size()>32)throw new IllegalArgumentException("随机卡需要选择抽取方式，最多 32 个结果");
            var parents=inputs.getOrDefault(id,List.of());
            if(!parents.isEmpty()&&!parents.stream().allMatch(p->afterEvent(p,lookup,inputs,new HashSet<>())))throw new IllegalArgumentException("随机卡「"+text(n,"name",id)+"」须连接在真实触发之后，不能用于持续外观检查");
            var seen=new HashSet<String>();var pending=new ArrayDeque<>(outputs.getOrDefault(id,List.of()));
            while(!pending.isEmpty()){String next=pending.remove();if(!seen.add(next))continue;var child=lookup.get(next);if(child==null)continue;String type=text(child,"type","");
                if(Set.of("trigger","object").contains(type)||type.equals("function")&&!Set.of("world_time","world_weather","world_rules").contains(text(child,"ability","")))throw new IllegalArgumentException("随机结果之后请接检查、效果或高级代码；新的触发等待应放在随机卡之前");
                pending.addAll(outputs.getOrDefault(next,List.of()));
            }
            var router=n.deepCopy();router.addProperty("type","check");router.addProperty("mode","all");router.addProperty("priority",Integer.MIN_VALUE);router.addProperty("_randomInternal",true);router.add("conditions",new JsonArray());nodes.add(router);
            var mapping=new HashMap<String,String>();ports.put(id,mapping);double total=0,start=0;
            for(var raw:n.getAsJsonArray("results")){
                if(!raw.isJsonObject())throw new IllegalArgumentException("随机结果无效");var r=raw.getAsJsonObject();String result=text(r,"id",""),name=text(r,"name","");
                if(!result.matches("[A-Za-z0-9_-]{1,80}")||mapping.containsKey("result:"+result)||name.length()>128||!r.has("probability")||!r.get("probability").isJsonPrimitive()||!r.getAsJsonPrimitive("probability").isNumber())throw new IllegalArgumentException("随机结果身份、名称或概率无效");
                double probability=r.get("probability").getAsDouble();if(!Double.isFinite(probability)||probability<0||probability>100)throw new IllegalArgumentException("随机概率须为 0～100 的有限数字");total+=probability;
                String guardId=id+":random:"+result;if(!ids.add(guardId))throw new IllegalArgumentException("随机结果内部身份冲突");mapping.put("result:"+result,guardId);
                String key=identity("reality:random:"+text(board,"id","")+":"+id+(mode.equals("independent")?":"+result:"")).toString();
                double min=mode.equals("exclusive")?start:0,max=Math.min(100,min+probability);start=max;
                var guard=new JsonObject();guard.addProperty("id",guardId);guard.addProperty("name",text(n,"name",id)+" / "+name);guard.addProperty("type","check");guard.addProperty("mode","all");guard.addProperty("priority",Integer.MIN_VALUE);guard.addProperty("_randomInternal",true);
                var conditions=new JsonArray();conditions.add(condition(key,">=",min));conditions.add(condition(key,"<",max));guard.add("conditions",conditions);nodes.add(guard);
                edges.add(edge(guardId+":input",id,guardId,"yes"));
            }
            if(mode.equals("exclusive")&&total>100+1e-9)throw new IllegalArgumentException("互斥抽取的概率总和不能超过 100%");
        }
        for(var raw:board.getAsJsonArray("edges")){var e=raw.getAsJsonObject();var mapping=ports.get(text(e,"from",""));if(mapping==null){edges.add(e);continue;}
            String target=mapping.get(text(e,"port",""));if(target==null)throw new IllegalArgumentException("随机结果出口已不存在");var copy=e.deepCopy();copy.addProperty("from",target);copy.addProperty("port","yes");edges.add(copy);
        }
        board.add("nodes",nodes);board.add("edges",edges);
    }
    private static boolean afterEvent(String id,Map<String,JsonObject> nodes,Map<String,List<String>> inputs,Set<String> seen){
        if(!seen.add(id))return false;var n=nodes.get(id);if(n==null)return false;String type=text(n,"type","");
        if(type.equals("trigger")){if(n.has("events"))return !n.getAsJsonArray("events").isEmpty()&&n.getAsJsonArray("events").asList().stream().allMatch(e->!e.getAsString().isEmpty()&&!e.getAsString().equals("sustain"));return !text(n,"event","").isEmpty()&&!text(n,"event","").equals("sustain");}
        if(type.equals("function"))return EVENTS.contains(text(n,"ability",""));
        if(!Set.of("check","range","random").contains(type))return false;var parents=inputs.getOrDefault(id,List.of());return !parents.isEmpty()&&parents.stream().allMatch(p->afterEvent(p,nodes,inputs,new HashSet<>(seen)));
    }
    private static JsonObject condition(String key,String op,double value){var c=new JsonObject();c.addProperty("source","random");c.addProperty("ref",key);c.addProperty("op",op);c.addProperty("right","number");c.addProperty("value",value);return c;}
    private static JsonObject edge(String id,String from,String to,String port){var e=new JsonObject();e.addProperty("id",id);e.addProperty("from",from);e.addProperty("to",to);e.addProperty("port",port);return e;}
}
