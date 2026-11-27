package com.reality.common.creator.authoring;

import com.reality.core.creator.player.CanvasPlayerInventory;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;

import com.google.gson.*;
import com.reality.core.variable.VariableDefinition;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** The same check/range cards as other graphs, with inventory selection as a terminal output. */
public final class ExternalPlayerInventoryCompiler {
    public record Result(CanvasPlayerInventory inventory, List<VariableDefinition> definitions) {}
    private static JsonObject board(JsonObject state, String id) {
        var matches = state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas")
                .getAsJsonArray("boards").asList().stream().map(JsonElement::getAsJsonObject).filter(b -> id.equals(text(b,"id",""))).toList();
        if (matches.size() != 1) throw new IllegalArgumentException("背包画板不存在或身份重复");
        return matches.getFirst();
    }
    public static boolean applies(JsonObject state, String id) {
        return board(state,id).getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject)
                .anyMatch(n -> text(n,"type","").equals("effect") && text(n,"effect","").equals("inventory"));
    }
    public static Result compile(JsonObject state, String boardId) {
        state=ExternalCheckIdentity.materialize(state);
        var b = board(state,boardId); var defs = definitions(state.getAsJsonObject("privateContent").getAsJsonObject("studio"));
        var used = new LinkedHashSet<VariableDefinition>(); var nodes = new LinkedHashMap<String,JsonObject>();
        var outputs = new HashMap<String,List<JsonObject>>(); var degree = new HashMap<String,Integer>(); String root = null;
        if (b.has("values") && !b.getAsJsonObject("values").isEmpty()) throw new IllegalArgumentException("背包检查不自动给予数值");
        for (var raw : b.getAsJsonArray("nodes")) {
            var n = raw.getAsJsonObject(); String id = text(n,"id",""), type = text(n,"type","");
            if(type.equals("check"))for(var value:n.getAsJsonArray("conditions"))for(String key:List.of("source","rightSource")){var c=value.getAsJsonObject();if(text(c,key,"").equals("target"))c.addProperty(key,"actor");}
            if (id.isBlank() || nodes.put(id,n) != null) throw new IllegalArgumentException("背包卡片身份重复或为空"); degree.put(id,0);
            if (type.equals("object")) {
                if (root != null || !text(n,"kind","").equals("player")) throw new IllegalArgumentException("背包切换需要唯一玩家主卡"); root = id;
                if (n.has("values") && !n.getAsJsonObject("values").isEmpty() || n.has("slots") && !n.getAsJsonArray("slots").isEmpty()
                        || n.has("props") && (!text(n.getAsJsonObject("props"),"skinSource","original").equals("original")
                        || n.getAsJsonObject("props").keySet().stream().anyMatch(k -> !Set.of("skinSource","skinExcludeSelf","skinAvoidRepeat","skinFallback").contains(k))))
                    throw new IllegalArgumentException("背包切换主卡不混用外观、数值给予或初始库存");
            } else if (type.equals("effect")) {
                if (!text(n,"effect","").equals("inventory") || !text(n,"target","").equals("actor"))
                    throw new IllegalArgumentException("背包流程只切换该玩家的背包；其它效果请保留独立流程");
                selection(n);
            } else if (type.equals("trigger")) {
                if (!text(n,"event","").equals("sustain") || n.has("events") || n.has("mounts") && !n.getAsJsonObject("mounts").isEmpty())
                    throw new IllegalArgumentException("背包按当前条件自动切换，仅接受持续检查标记，不累积历史事件");
            } else if (!Set.of("check","range").contains(type)) throw new IllegalArgumentException("背包流程只使用玩家、检查、范围及背包效果卡");
        }
        if (root == null || nodes.size() > 256 || b.getAsJsonArray("edges").size() > 1024) throw new IllegalArgumentException("背包流程主卡或容量无效");
        var unique = new HashSet<String>();
        for (var raw : b.getAsJsonArray("edges")) {
            var e = raw.getAsJsonObject(); String from = text(e,"from",""), to = text(e,"to",""), port = text(e,"port","");
            if (!nodes.containsKey(from) || !nodes.containsKey(to) || flag(e,"mount",false) || !unique.add(from+"/"+to+"/"+port)) throw new IllegalArgumentException("背包连线无效");
            String type = text(nodes.get(from),"type","");
            if (type.equals("effect") || !(Set.of("check","range").contains(type) ? Set.of("yes","no").contains(port) : port.equals("next"))) throw new IllegalArgumentException("背包效果是末端，检查卡使用满足／不满足出口");
            outputs.computeIfAbsent(from,k -> new ArrayList<>()).add(e); degree.merge(to,1,Integer::sum);
        }
        if (degree.get(root) != 0 || degree.values().stream().filter(v -> v == 0).count() != 1) throw new IllegalArgumentException("请连接到唯一玩家主卡");
        var queue = new ArrayDeque<String>(); queue.add(root); var order = new ArrayList<String>();
        while (!queue.isEmpty()) { String id = queue.remove(); order.add(id); for (var e : outputs.getOrDefault(id,List.of())) if (degree.merge(text(e,"to",""),-1,Integer::sum) == 0) queue.add(text(e,"to","")); }
        if (order.size() != nodes.size()) throw new IllegalArgumentException("背包流程不能有循环");
        var indexes = new HashMap<String,Integer>(); for (int i=0; i<order.size(); i++) indexes.put(order.get(i),i);
        var compiled = new ArrayList<CanvasPlayerInventory.Node>();
        for (String id : order) {
            var n = nodes.get(id); String type = text(n,"type","");
            var parsed = Set.of("check","range").contains(type) ? eventNode(n,defs,used) : new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of());
            var edges = outputs.getOrDefault(id,List.of()).stream().map(e -> new CanvasItemProgram.Edge(indexes.get(text(e,"to","")),!text(e,"port","").equals("no"))).toList();
            compiled.add(new CanvasPlayerInventory.Node(parsed.tests(),parsed.all(),parsed.priority(),parsed.region(),type.equals("effect") ? selection(n) : null,edges,id));
        }
        return new Result(new CanvasPlayerInventory(identity("reality:external-rule:"+boardId),text(b,"name","背包切换"),flag(b,"enabled",true),compiled).forPlayer(ExternalPlayerIdentity.read(nodes.get(root))),List.copyOf(used));
    }
    static CanvasPlayerInventory.Selection selection(JsonObject n) {
        var death = CanvasPlayerInventory.Death.VANILLA;
        if (n.has("inventoryDeath")) {
            var d = n.getAsJsonObject("inventoryDeath");
            if (d.keySet().stream().anyMatch(k -> !Set.of("mode","scope","profiles","slots","respectKeepInventory").contains(k))) throw new IllegalArgumentException("未知背包死亡设置");
            var profiles = new HashSet<String>(); if (d.has("profiles")) for (var p : d.getAsJsonArray("profiles")) if (!profiles.add(p.getAsString())) throw new IllegalArgumentException("重复掉落方案");
            var slots = new HashSet<Integer>(); if (d.has("slots")) for (var s : d.getAsJsonArray("slots")) {
                int slot = s.getAsBigDecimal().intValueExact(); if (!slots.add(slot)) throw new IllegalArgumentException("重复掉落栏位");
            }
            death = new CanvasPlayerInventory.Death(text(d,"mode","vanilla"),text(d,"scope","active"),profiles,slots,flag(d,"respectKeepInventory",true));
        }
        return new CanvasPlayerInventory.Selection(text(n,"inventoryProfile",""),death);
    }
    private ExternalPlayerInventoryCompiler() {}
}
