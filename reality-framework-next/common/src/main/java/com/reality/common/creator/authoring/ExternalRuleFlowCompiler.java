package com.reality.common.creator.authoring;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.rule.ExternalRuleFlow;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasSequenceBudget;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;

import com.google.gson.*;
import com.reality.core.variable.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Uses the same gate splitter as physical objects, without a fake eat envelope. */
final class ExternalRuleFlowCompiler {
    static ExternalRuleCompiler.Result compile(JsonObject studio,JsonObject board){
        String boardId=text(board,"id","");var nodes=new LinkedHashMap<String,JsonObject>();var degree=new HashMap<String,Integer>();
        var outputs=new HashMap<String,List<JsonObject>>();var dims=new HashMap<String,String>();
        var budgets=new LinkedHashMap<String,CanvasTimeBudgetBinding>();var budgetNames=new HashSet<String>();
        for(var value:board.getAsJsonArray("nodes")){
            var n=value.getAsJsonObject().deepCopy();String id=text(n,"id",""),type=text(n,"type","");
            if(id.isBlank()||nodes.put(id,n)!=null)throw new IllegalArgumentException("规则卡片身份重复或为空");degree.put(id,0);
            if(!Set.of("object","trigger","check","range","effect","function","script").contains(type))throw new IllegalArgumentException("此全局多入口卡片尚未接通："+text(n,"name",type));
            if(n.has("players"))throw new IllegalArgumentException("全局规则按执行范围选择本次玩家，不借用物理对象的接收者选择");
            if(type.equals("function")){
                if(!text(n,"ability","").equals("tick"))throw new IllegalArgumentException("全局功能仅接通定时和明确的世界功能："+text(n,"ability",""));
                ExternalFunctions.capabilities(List.of(n));dims.put(id,"*");
            }
            if(type.equals("trigger")){
                String event=text(n,"event","");ExternalRule.eventType(event);
                if(n.has("events")&&n.getAsJsonArray("events").asList().stream().anyMatch(e->e.getAsString().equals("sustain")))
                    throw new IllegalArgumentException("持续状态不是已完成的事件输入，不能放在累计流程内");
                if(n.has("watches"))for(var raw:n.getAsJsonArray("watches")){var w=raw.getAsJsonObject();if(text(w,"source","").equals("target"))w.addProperty("source","actor");}
                if(n.has("ticks")&&(ExternalFunctions.integer(n,"ticks",20)<1||ExternalFunctions.integer(n,"ticks",20)>Integer.MAX_VALUE))throw new IllegalArgumentException("全局 Tick 间隔必须为正整数");
                dims.put(id,text(n,"dimension","*"));n.remove("dimension");
                var b=ExternalTimeBudgetCompiler.read(n);
                if(b!=null){
                    if(!budgetNames.add(b.id()))throw new IllegalArgumentException("重复计时数值身份");
                    if(b.enabled()){ExternalTimeBudgetCompiler.addSourceDefinition(studio,b,VariableDomain.WORLD);budgets.put(id,b);}
                    n.getAsJsonObject("mounts").remove("budget");
                }
                if(n.has("mounts")&&n.getAsJsonObject("mounts").has("range"))ExternalRuleCompiler.normalizeRegion(n.getAsJsonObject("mounts").getAsJsonObject("range").getAsJsonObject("region"));
            }
            if(type.equals("range"))ExternalRuleCompiler.normalizeRegion(n.getAsJsonObject("region"));
            if(type.equals("check"))for(var raw:n.getAsJsonArray("conditions"))for(String key:List.of("source","rightSource")){var c=raw.getAsJsonObject();if(text(c,key,"").equals("target"))c.addProperty(key,"actor");}
            if(type.equals("effect")&&text(n,"target","").equals("target"))n.addProperty("target","actor");
            if(text(n,"screenSource","").equals("target"))n.addProperty("screenSource","actor");
        }
        if(nodes.size()>256||board.getAsJsonArray("edges").size()>1024)throw new IllegalArgumentException("规则画板超过安全容量");
        ExternalTimeBudgetCompiler.validateUses(board,budgetNames);
        var unique=new HashSet<String>();
        for(var raw:board.getAsJsonArray("edges")){
            var e=raw.getAsJsonObject();String from=text(e,"from",""),to=text(e,"to",""),port=text(e,"port","");
            if(!nodes.containsKey(from)||!nodes.containsKey(to)||!unique.add(from+"/"+to+"/"+port))throw new IllegalArgumentException("规则事件连接无效");
            if(flag(e,"mount",false)&&(!text(nodes.get(from),"type","").equals("object")||!text(nodes.get(to),"type","").equals("function")||!text(nodes.get(to),"parentId","").equals(from)))throw new IllegalArgumentException("全局定时挂载来源无效");
            if(!(Set.of("check","range").contains(text(nodes.get(from),"type",""))?Set.of("yes","no").contains(port):port.equals("next")))throw new IllegalArgumentException("规则出口无效");
            outputs.computeIfAbsent(from,k->new ArrayList<>()).add(e);degree.merge(to,1,Integer::sum);
        }
        var roots=nodes.keySet().stream().filter(k->degree.get(k)==0).toList();
        if(roots.size()!=1||!text(nodes.get(roots.getFirst()),"type","").equals("object")||nodes.values().stream().filter(n->text(n,"type","").equals("object")).count()!=1)
            throw new IllegalArgumentException("全局规则需要一个世界或玩家主卡，其余卡片须连接");
        var root=nodes.get(roots.getFirst());
        for(var n:nodes.values())if(text(n,"type","").equals("function")){
            String id=text(n,"id","");if(degree.get(id)!=1||!text(n,"parentId","").equals(roots.getFirst())||board.getAsJsonArray("edges").asList().stream().map(JsonElement::getAsJsonObject).noneMatch(e->text(e,"from","").equals(roots.getFirst())&&text(e,"to","").equals(id)&&flag(e,"mount",false)))throw new IllegalArgumentException("定时功能必须直接挂在主卡上，检查与后续流程从其出口连接");
        }
        if(!Set.of("world","player").contains(text(root,"kind",""))||!flag(root,"entry",true)||flag(root,"phaseStart",false))throw new IllegalArgumentException("全局规则主卡无效");
        if(root.has("values")&&!root.getAsJsonObject("values").isEmpty()||root.has("props")&&!root.getAsJsonObject("props").isEmpty()||root.has("slots")&&!root.getAsJsonArray("slots").isEmpty()||board.has("values")&&!board.getAsJsonObject("values").isEmpty())
            throw new IllegalArgumentException("规则主卡不承载物品外观、初始数值或库存");
        var pending=new ArrayDeque<>(roots);var ordered=new ArrayList<String>();
        while(!pending.isEmpty()){String id=pending.remove();ordered.add(id);for(var e:outputs.getOrDefault(id,List.of()))if(degree.merge(text(e,"to",""),-1,Integer::sum)==0)pending.add(text(e,"to",""));}
        if(ordered.size()!=nodes.size())throw new IllegalArgumentException("规则画板存在循环");
        // A default temporary grant can only inherit one unambiguous dimension source.
        var entries=nodes.values().stream().filter(n->text(n,"type","").equals("trigger")).toList();
        boolean enterOnly=entries.stream().allMatch(n->text(n,"event","").equals("enter")&&!n.has("events"));
        String oneDimension=new HashSet<>(dims.values()).size()==1?dims.values().iterator().next():"*";
        for(var n:nodes.values())if(text(n,"type","").equals("effect")){
            String op=text(n,"effect","");if(op.equals("grant")&&enterOnly&&!n.has("temporary"))n.addProperty("temporary",true);
            if((op.equals("revoke")||op.equals("grant")&&flag(n,"temporary",false))&&text(n,"grantKey","").isBlank()){
                if(oneDimension.equals("*"))throw new IllegalArgumentException("多来源临时给予／撤回请填写明确的来源标记");n.addProperty("grantKey",oneDimension);
            }
        }
        var definitions=definitions(studio);var used=new LinkedHashSet<VariableDefinition>();
        var compiled=ExternalItemEventCompiler.compile(boardId,ordered,nodes,outputs,id->ExternalWorldFunctions.node(boardId,nodes.get(id),definitions,used),id->changeWatch(nodes.get(id),definitions,used),true,budgets.keySet(),budgets);
        for(String id:ordered)if(!id.equals(roots.getFirst())&&!compiled.consumed().contains(id))throw new IllegalArgumentException("规则存在未执行卡片："+id);
        var bindings=new LinkedHashMap<UUID,CanvasTimeBudgetBinding>();var routes=new ArrayList<ExternalRuleFlow.Route>();var clocks=new HashSet<UUID>();
        for(var n:nodes.values())if(text(n,"type","").equals("function"))clocks.add(identity("reality:canvas-function:"+boardId+":"+text(n,"id","")));
        for(var p:compiled.programs()){
            var gates=compiled.gates().get(p.id());
            if(p.nodes().stream().noneMatch(CanvasEventProgram.Node::trigger)){
                var adjusted=new ArrayList<>(p.nodes());var source=adjusted.get(1);adjusted.set(1,new CanvasEventProgram.Node(source.tests(),source.all(),source.priority(),source.effect(),source.outputs(),source.region(),true,source.script()));
                p=new CanvasEventProgram(p.owner(),p.event(),adjusted,p.id(),p.schedule(),p.combination(),p.delay(),p.transition(),p.changeWatch(),p.timeWindow(),p.actionInterval(),p.functionSource(),p.sequence());
            }
            routes.add(new ExternalRuleFlow.Route(p,gates.stream().map(dims::get).toList()));
            for(var b:CanvasSequenceBudget.of(p))bindings.put(b.id(),b.binding());
            if(p.sequence()==null&&budgets.containsKey(gates.getFirst()))bindings.put(p.id(),budgets.get(gates.getFirst()));
        }
        if(bindings.size()!=budgets.size())throw new IllegalArgumentException("计时要求没有有效输出或流程来源");
        var usedClocks=routes.stream().flatMap(r->r.program().eventSources().stream()).map(CanvasEventSource::id).collect(java.util.stream.Collectors.toSet());clocks.retainAll(usedClocks);
        var flow=new ExternalRuleFlow(routes,bindings,clocks);
        boolean personal=flow.programs().stream().anyMatch(p->p.combination()!=null||ExternalRule.PLAYER_EVENTS.stream().map(ExternalRule::eventType).anyMatch(p::accepts));
        String scope=text(board,"scope",personal?"event":"all"),name=text(board,"name","规则");
        var identity=identity("reality:external-rule:"+boardId);
        var empty=new ItemBlueprint(identity,name,"minecraft:paper","",ItemBlueprint.Capabilities.empty());
        var rule=new ExternalRule(identity,name,flag(board,"enabled",true),"tick",20,"*",scope,empty,null,null,0,null,null,flow).forPlayer(ExternalPlayerIdentity.read(root));
        return new ExternalRuleCompiler.Result(rule,List.copyOf(used));
    }
}
