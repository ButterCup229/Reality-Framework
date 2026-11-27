package com.reality.common.creator.authoring;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSequence;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasObjectChangeWatch;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;

import com.google.gson.*;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableDomain;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Shared placed-object event graph extraction; block/entity adapters own audience policy. */
final class ExternalObjectEventCompiler {
    record Event(CanvasEventProgram program,JsonObject source) {}
    record Result(List<Event> events,Set<VariableDefinition> definitions) {}
    static Result extract(JsonObject studio,JsonObject board,Set<String> selfRefs,VariableDomain domain){
        for(var raw:board.getAsJsonArray("nodes"))if(raw.getAsJsonObject().has("itemArea"))throw new IllegalArgumentException("箱内物品影响范围请设置在物品主流程；放置方块使用方块玩家范围");
        String boardId=text(board,"id","");var nodes=new LinkedHashMap<String,JsonObject>();var outputs=new HashMap<String,List<JsonObject>>();var degree=new HashMap<String,Integer>();
        for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();String id=text(n,"id","");if(id.isBlank()||nodes.put(id,n)!=null)throw new IllegalArgumentException("对象卡片身份重复或为空");degree.put(id,0);if(n.has("players")&&!Set.of("trigger","function").contains(text(n,"type","")))throw new IllegalArgumentException("玩家选择只能配置在事件入口，不要在条件或效果卡上重复配置");}
        if(nodes.size()>256||board.getAsJsonArray("edges").size()>1024)throw new IllegalArgumentException("对象事件图超过安全容量");
        var unique=new HashSet<String>();
        for(var raw:board.getAsJsonArray("edges")){var edge=raw.getAsJsonObject();String from=text(edge,"from",""),to=text(edge,"to",""),port=text(edge,"port","");
            if(!nodes.containsKey(from)||!nodes.containsKey(to)||!unique.add(from+"/"+to+"/"+port))throw new IllegalArgumentException("对象事件连线无效");
            if(flag(edge,"mount",false)&&(!text(nodes.get(from),"type","").equals("object")||!(domain==VariableDomain.BLOCK?Set.of("tick"):Set.of("tick","attack","interact","hurt","die")).contains(text(nodes.get(to),"ability",""))||!text(nodes.get(to),"parentId","").equals(from)))throw new IllegalArgumentException("事件功能必须实际挂载在所属对象上");
            if(!(Set.of("check","range").contains(text(nodes.get(from),"type",""))?Set.of("yes","no").contains(port):port.equals("next")))throw new IllegalArgumentException("对象事件出口无效");
            outputs.computeIfAbsent(from,k->new ArrayList<>()).add(edge);degree.merge(to,1,Integer::sum);
        }
        var roots=nodes.keySet().stream().filter(k->degree.get(k)==0).toList();if(roots.size()!=1)throw new IllegalArgumentException("对象流程需要一个入口");
        var queue=new ArrayDeque<>(roots);var ordered=new ArrayList<String>();
        while(!queue.isEmpty()){String id=queue.remove();ordered.add(id);for(var e:outputs.getOrDefault(id,List.of()))if(degree.merge(text(e,"to",""),-1,Integer::sum)==0)queue.add(text(e,"to",""));}
        if(ordered.size()!=nodes.size())throw new IllegalArgumentException("对象流程存在循环");
        var definitions=definitions(studio);var used=new LinkedHashSet<VariableDefinition>();
        var compilationNodes=new LinkedHashMap<String,JsonObject>();var budgetIds=new HashSet<String>();var budgetNodes=new HashSet<String>();var budgets=new LinkedHashMap<String,CanvasTimeBudgetBinding>();
        for(var entry:nodes.entrySet()){
            var budget=ExternalTimeBudgetCompiler.read(entry.getValue());var copy=entry.getValue().deepCopy();
            if(budget!=null){
                budgetNodes.add(entry.getKey());
                if(!budgetIds.add(budget.id())||definitions.containsKey(budget.id()))throw new IllegalArgumentException("计时数值 ID 重复或与数据库冲突");
                if(budget.enabled()){definitions.put(budget.id(),ExternalTimeBudgetCompiler.definition(budget));ExternalTimeBudgetCompiler.addSourceDefinition(studio,budget);budgets.put(entry.getKey(),budget);}
                copy.getAsJsonObject("mounts").remove("budget");
            }
            compilationNodes.put(entry.getKey(),copy);
        }
        ExternalTimeBudgetCompiler.validateUses(board,budgetIds);
        for(var n:nodes.values())if(text(n,"type","").equals("function")){
            String id=text(n,"id",""),parent=text(n,"parentId","");
            if(!nodes.containsKey(parent)||!text(nodes.get(parent),"type","").equals("object")||board.getAsJsonArray("edges").asList().stream().filter(raw->text(raw.getAsJsonObject(),"to","").equals(id)).count()!=1||outputs.getOrDefault(parent,List.of()).stream().noneMatch(e->text(e,"to","").equals(id)&&flag(e,"mount",false)))throw new IllegalArgumentException("定时功能没有实际挂载到对象");
            var downstream=new ArrayDeque<String>();var visited=new HashSet<String>();downstream.add(id);while(!downstream.isEmpty()){String next=downstream.remove();if(!visited.add(next))continue;var target=nodes.get(next);if(!next.equals(id)&&target.has("players"))throw new IllegalArgumentException("定时子卡出口的玩家选择请配置在定时子卡上，不要在下游重复配置");for(var edge:outputs.getOrDefault(next,List.of()))downstream.add(text(edge,"to",""));}
        }
        var result=ExternalItemEventCompiler.compile(boardId,ordered,compilationNodes,outputs,id->{var node=compilationNodes.get(id);return text(node,"type","").equals("script")?new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of(),null,false,ExternalJavaScriptCompiler.compile(boardId,node,definitions,used)):eventNode(node,definitions,used,domain==VariableDomain.ENTITY);},id->changeWatch(compilationNodes.get(id),definitions,used),true,budgetNodes,budgets);
        var events=new ArrayList<Event>();
        for(var program:result.programs()){
            JsonObject trigger=null;
            for(String owner:ordered)if(identity("reality:canvas-node:"+boardId+":"+owner).equals(program.owner()))for(String candidate:ordered)if(identity("reality:canvas-trigger:"+boardId+":"+owner+":"+candidate).equals(program.id()))trigger=nodes.get(candidate);
            if(trigger==null)for(String candidate:ordered)if(text(nodes.get(candidate),"type","").equals("function")&&identity("reality:canvas-function:"+boardId+":"+candidate).equals(program.id()))trigger=nodes.get(candidate);
            if(trigger==null)throw new IllegalArgumentException("找不到对象事件入口");
            if(program.sequence()!=null&&trigger.has("mounts")){trigger=trigger.deepCopy();trigger.getAsJsonObject("mounts").remove("budget");}
            if(program.functionSource()!=null){
                final UUID source=program.functionSource();var origin=nodes.values().stream().filter(n->text(n,"type","").equals("function")&&identity("reality:canvas-function:"+boardId+":"+text(n,"id","")).equals(source)).findFirst().orElseThrow(()->new IllegalArgumentException("找不到功能来源"));
                trigger=trigger.deepCopy();if(origin.has("players"))trigger.add("players",origin.get("players").deepCopy());
            }
            var mapped=program.nodes().stream().map(n->{var e=n.effect();if(e!=null&&e.target()==VariableDomain.ITEM){if(!e.timingValue()&&!selfRefs.contains(e.variable()))throw new IllegalArgumentException("对象只能修改对象自身分区");e=new CanvasEventProgram.Effect(e.operation(),domain,e.variable(),e.value(),e.priority(),e.grantSource(),e.sourceId(),e.role(),e.status(),e.nativeStatus(),e.timing());}
                if(e!=null&&e.mediaAction()!=null)e=new CanvasEventProgram.Effect(e.operation(),e.target(),e.variable(),e.value(),e.priority(),e.grantSource(),e.sourceId(),e.role(),e.status(),e.nativeStatus(),e.timing(),e.worldAction(),e.displayAction(),e.behaviorAction(),e.mediaAction().mapScreenInput(r->remap(r,selfRefs,domain)),e.recipients());
                return new CanvasEventProgram.Node(n.tests().stream().map(t->new CanvasItemProgram.Test(remap(t.left(),selfRefs,domain),t.operator(),remap(t.right(),selfRefs,domain))).toList(),n.all(),n.priority(),e,n.outputs(),n.region(),n.trigger(),remapScript(n.script(),selfRefs,domain));}).toList();
            var watch=program.changeWatch()==null?null:new CanvasObjectChangeWatch(program.changeWatch().all(),program.changeWatch().references().stream().map(r->remap(r,selfRefs,domain)).toList());
            var sequence=program.sequence()==null?null:new CanvasEventSequence(program.sequence().stages().stream().map(s->{var source=s.source();
                if(source!=null&&source.change()!=null)source=new CanvasEventSource(source.id(),source.clock(),source.range(),new CanvasObjectChangeWatch(source.change().all(),source.change().references().stream().map(r->remap(r,selfRefs,domain)).toList()));
                return new CanvasEventSequence.Stage(s.node(),s.window(),s.actionInterval(),s.input(),s.delayTicks(),s.cancellation(),source,s.budget());}).toList());
            events.add(new Event(new CanvasEventProgram(program.owner(),program.event(),mapped,program.id(),program.schedule(),program.combination(),program.delay(),program.transition(),watch,program.timeWindow(),program.actionInterval(),program.functionSource(),sequence),trigger.deepCopy()));
        }
        // Keep the independent read-only appearance graph; discard only compiled event branches.
        var visual=new HashSet<String>();queue.add(roots.getFirst());
        while(!queue.isEmpty()){String id=queue.remove();if(!visual.add(id))continue;for(var e:outputs.getOrDefault(id,List.of()))if(Set.of("object","check").contains(text(nodes.get(text(e,"to","")),"type","")))queue.add(text(e,"to",""));}
        for(String id:ordered)if(!visual.contains(id)&&!result.consumed().contains(id))throw new IllegalArgumentException("对象存在未执行卡片："+id);
        var keptNodes=new JsonArray();var keptEdges=new JsonArray();for(String id:ordered)if(visual.contains(id))keptNodes.add(nodes.get(id));
        for(var raw:board.getAsJsonArray("edges")){var edge=raw.getAsJsonObject();if(visual.contains(text(edge,"from",""))&&visual.contains(text(edge,"to","")))keptEdges.add(edge);}
        board.add("nodes",keptNodes);board.add("edges",keptEdges);
        return new Result(List.copyOf(events),Set.copyOf(used));
    }
    static StudioDataInput remap(StudioDataInput input,Set<String> refs,VariableDomain domain){
        if(!input.inputs().isEmpty())return new StudioDataInput(input.kind(),input.source(),input.key(),input.constant(),input.inputs().stream().map(i->remap(i,refs,domain)).toList(),input.role());
        return input.source()==VariableDomain.ITEM&&input.kind()==StudioDataInput.Kind.TIMER?StudioDataInput.timer(new StudioDataInput.Subject(domain,null),input.key()):input.kind()==StudioDataInput.Kind.VARIABLE&&input.source()==VariableDomain.ITEM&&refs.contains(input.key())?StudioDataInput.variable(domain,input.key()):input;
    }
    /** Temporary ITEM-domain compilation never leaks into BLOCK/ENTITY code rights. */
    static CanvasJavaScript remapScript(CanvasJavaScript script,Set<String> refs,VariableDomain domain){
        if(script==null)return null;
        var permissions=new LinkedHashMap<String,CanvasJavaScript.Access>();
        script.permissions().forEach((role,access)->{
            var variables=new LinkedHashMap<String,CanvasJavaScript.Binding>();
            access.variables().forEach((raw,binding)->{
                if(role.equals("self")){
                    if(!refs.contains(binding.canonicalId())||binding.domain()!=VariableDomain.ITEM&&binding.domain()!=domain)throw new IllegalArgumentException("代码自身权限不属于本对象分区");
                    binding=new CanvasJavaScript.Binding(binding.canonicalId(),domain);
                }
                variables.put(raw,binding);
            });
            permissions.put(role,new CanvasJavaScript.Access(variables,access.read(),access.write(),access.nativeStatuses(),access.buffs()));
        });
        return new CanvasJavaScript(script.id(),script.source(),permissions);
    }
    private ExternalObjectEventCompiler(){}
}
