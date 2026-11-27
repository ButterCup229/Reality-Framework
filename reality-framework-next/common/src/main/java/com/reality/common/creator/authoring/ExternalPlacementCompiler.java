package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.trigger.CanvasBlockEvent;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.google.gson.*;
import com.reality.core.variable.*;
import com.reality.core.id.VariableId;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;
/** Separate placement roots are compiled independently, never merged with held conditions. */
final class ExternalPlacementCompiler {
    /** A block library entry gets a generated inventory carrier; authored graph remains untouched. */
    static ExternalContentCompiler.Product compileStandalone(JsonObject document,JsonObject original){
        return compileStandalone(document,original,Map.of());
    }
    static ExternalContentCompiler.Product compileStandalone(JsonObject document,JsonObject original,Map<AssetBundle.Reference,VisualAssetReference> assets){
        var copy=document.deepCopy();JsonObject board=null;String id=text(original,"id","");
        for(var b:copy.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards"))if(id.equals(text(b.getAsJsonObject(),"id","")))board=b.getAsJsonObject();
        var incoming=new HashSet<String>();for(var e:board.getAsJsonArray("edges"))incoming.add(text(e.getAsJsonObject(),"to",""));
        var roots=new ArrayList<JsonObject>();for(var n:board.getAsJsonArray("nodes")){var node=n.getAsJsonObject();String nid=text(node,"id","");if(nid.equals("__block_carrier")||nid.equals("__block_place"))throw new IllegalArgumentException("保留卡片身份冲突");if(!incoming.contains(nid))roots.add(node);}
        if(roots.size()!=1||!text(roots.getFirst(),"kind","").equals("block"))throw new IllegalArgumentException("独立方块需要单个方块入口");
        var root=roots.getFirst();if(board.has("values")&&!board.getAsJsonObject("values").isEmpty()){var values=board.getAsJsonObject("values").deepCopy();if(root.has("values"))for(var v:root.getAsJsonObject("values").entrySet()){if(values.has(v.getKey())&&!values.get(v.getKey()).equals(v.getValue()))throw new IllegalArgumentException("方块初始数值冲突");values.add(v.getKey(),v.getValue());}root.add("values",values);}
        board.add("values",new JsonObject());
        var carrier=new JsonObject();carrier.addProperty("id","__block_carrier");carrier.addProperty("type","object");carrier.addProperty("kind","item");carrier.addProperty("entry",true);var props=new JsonObject();props.addProperty("appearance",text(root.getAsJsonObject("props"),"appearance","minecraft:stone"));carrier.add("props",props);
        var place=new JsonObject();place.addProperty("id","__block_place");place.addProperty("type","function");place.addProperty("ability","place");place.addProperty("parentId","__block_carrier");place.addProperty("enabled",true);place.add("params",new JsonObject());
        board.getAsJsonArray("nodes").add(carrier);board.getAsJsonArray("nodes").add(place);
        var mount=new JsonObject();mount.addProperty("from","__block_carrier");mount.addProperty("to","__block_place");mount.addProperty("port","next");mount.addProperty("mount",true);board.getAsJsonArray("edges").add(mount);
        var route=new JsonObject();route.addProperty("from","__block_place");route.addProperty("to",text(root,"id",""));route.addProperty("port","next");board.getAsJsonArray("edges").add(route);
        var product=compile(copy,board,assets);
        // The carrier is internal, not an authored object. Derive its look only from this
        // validated standalone block entry; never fabricate a reference for a reserved node ID.
        var texture=ExternalVisualAssetBindings.texture(root,id,assets);
        if(texture==null)return product;
        var item=product.item();UUID carrierId=identity("reality:canvas-node:"+id+":__block_carrier");
        var canvas=new CanvasItemProgram(item.canvas().nodes().stream().map(n->n.id().equals(carrierId)
            ?new CanvasItemProgram.Node(n.id(),n.name(),n.appearance(),n.food(),n.all(),n.tests(),n.priority(),n.outputs(),n.extra(),n.behaviorSignature(),n.handAppearance(),texture,n.text()):n).toList(),item.canvas().stages());
        item=new ItemBlueprint(item.id(),item.name(),item.appearance(),item.description(),item.capabilities(),item.states(),item.initialValues(),item.layout(),canvas,item.events(),item.placements(),item.ground(),item.budgets(),item.areas());
        return new ExternalContentCompiler.Product(product.id(),product.name(),product.kind(),product.appearance(),item,product.definitions(),product.entity());
    }
    static ExternalContentCompiler.Product compile(JsonObject document,JsonObject board){
        return compile(document,board,Map.of());
    }
    static ExternalContentCompiler.Product compile(JsonObject document,JsonObject board,Map<AssetBundle.Reference,VisualAssetReference> assets){
        String boardId=text(board,"id","");var nodes=new LinkedHashMap<String,JsonObject>();for(var n:board.getAsJsonArray("nodes")){var o=n.getAsJsonObject();if(nodes.put(text(o,"id",""),o)!=null)throw new IllegalArgumentException("重复卡片");}
        var edges=new ArrayList<JsonObject>();for(var e:board.getAsJsonArray("edges"))edges.add(e.getAsJsonObject());
        var place=nodes.values().stream().filter(n->text(n,"type","").equals("function")&&text(n,"ability","").equals("place")).toList();
        var removed=new HashSet<String>();var blocks=new LinkedHashMap<UUID,BlockBlueprint>();var defs=new LinkedHashMap<VariableId,VariableDefinition>();
        for(var p:place){String id=text(p,"id",""),owner=text(p,"parentId","");
            if(!nodes.containsKey(owner)||!text(nodes.get(owner),"kind","").equals("item")||edges.stream().filter(e->text(e,"to","").equals(id)).count()!=1||edges.stream().noneMatch(e->text(e,"from","").equals(owner)&&text(e,"to","").equals(id)&&flag(e,"mount",false)))throw new IllegalArgumentException("放置功能必须实际挂载到物品对象");
            var outgoing=edges.stream().filter(e->text(e,"from","").equals(id)).toList();
            if(!flag(p,"enabled",true)){if(!outgoing.isEmpty())throw new IllegalArgumentException("停用放置分支仍有连接，请启用或移除后发布");removed.add(id);continue;}
            if(outgoing.isEmpty()){removed.add(id);continue;} // Unconnected placement is inert, never inferred from item look.
            for(var edge:outgoing)if(!text(edge,"port","").equals("next")||flag(edge,"mount",false)||!nodes.containsKey(text(edge,"to","")))throw new IllegalArgumentException("放置出口连接无效");
            var targets=outgoing.stream().filter(e->text(nodes.get(text(e,"to","")),"type","").equals("object")&&text(nodes.get(text(e,"to","")),"kind","").equals("block")).toList();
            String choice=text(p,"routeChoice","");if(targets.size()!=1)throw new IllegalArgumentException("放置成功效果需要一条明确方块连接");
            String entry=text(targets.getFirst(),"to","");if(!choice.isEmpty()&&!choice.equals(entry))throw new IllegalArgumentException("放置目标已失效");
            if(!text(targets.getFirst(),"port","").equals("next")||!nodes.containsKey(entry)||!text(nodes.get(entry),"kind","").equals("block"))throw new IllegalArgumentException("放置出口需要连接方块卡");
            var reached=new LinkedHashSet<String>();var pending=new ArrayDeque<String>();pending.add(entry);
            while(!pending.isEmpty()){String current=pending.remove();if(!reached.add(current))continue;if(!nodes.containsKey(current))throw new IllegalArgumentException("方块连接已失效");for(var e:edges)if(text(e,"from","").equals(current))pending.add(text(e,"to",""));}
            for(var e:edges)if(reached.contains(text(e,"to",""))&&!reached.contains(text(e,"from",""))&&!text(e,"from","").equals(id)){
                // Multiple held forms may deliberately reuse exactly the same placed entry.
                // Entering a descendant still changes the meaning of that flow and is rejected.
                String source=text(e,"from","");boolean shared=entry.equals(text(e,"to",""))&&place.stream().anyMatch(other->source.equals(text(other,"id","")));
                if(!shared)throw new IllegalArgumentException("方块流程有外部交叉入口；共用流程请连接同一方块入口");
            }
            removed.addAll(reached);var copy=document.deepCopy();var studio=copy.getAsJsonObject("privateContent").getAsJsonObject("studio");JsonObject sub=null;for(var b:studio.getAsJsonObject("canvas").getAsJsonArray("boards"))if(boardId.equals(text(b.getAsJsonObject(),"id","")))sub=b.getAsJsonObject();
            sub.remove("ownerId");sub.remove("inheritBoardId");sub.addProperty("form","held");sub.addProperty("placementOnly",false);sub.addProperty("inlineArchive",false);
            var subnodes=new JsonArray();var subedges=new JsonArray();var properties=new LinkedHashMap<UUID,BlockBlueprint.Properties>();var components=new HashSet<String>();
            for(String current:reached){var node=nodes.get(current);String type=text(node,"type","");
                if(type.equals("function")){if(!Set.of("physics","mining","loot","container","tick","peek").contains(text(node,"ability","")))throw new IllegalArgumentException("方块功能尚未接通："+text(node,"ability",""));if(!Set.of("tick","peek").contains(text(node,"ability",""))){components.add(current);continue;}}
                var n=node.deepCopy();if(type.equals("object")){
                    if(!text(n,"kind","").equals("block"))throw new IllegalArgumentException("方块流程不能变成物品或生物");n.addProperty("kind","item");n.addProperty("entry",current.equals(entry));n.addProperty("phaseStart",false);n.addProperty("groupId",entry);n.add("values",new JsonObject());
                    boolean visible=true,interactable=true,passable=false,unbreakable=false;Double hardness=null;String drop="inherit";BlockBlueprint.Container container=null;
                    var abilities=new HashSet<String>();
                    for(var e:edges)if(text(e,"from","").equals(current)&&flag(e,"mount",false)){
                        var f=nodes.get(text(e,"to",""));if(f==null||!text(f,"parentId","").equals(current)||edges.stream().filter(x->text(x,"to","").equals(text(f,"id",""))).count()!=1||!text(f,"ability","").equals("tick")&&edges.stream().anyMatch(x->text(x,"from","").equals(text(f,"id",""))))throw new IllegalArgumentException("方块子卡挂载或出口无效");
                        String ability=text(f,"ability","");if(!abilities.add(ability))throw new IllegalArgumentException("方块功能重复");
                        if(ability.equals("tick")){ExternalFunctions.capabilities(List.of(f));ExternalFunctions.timer(f.has("params")?f.getAsJsonObject("params"):new JsonObject());continue;}
                        if(ability.equals("peek"))continue; // Strict profile/model validation runs with its object's prepared asset below.
                        // Validate disabled seeds as well: toggling must not reveal a silently lossy configuration.
                        var seed=ability.equals("container")?container(f,boardId):null;
                        if(!flag(f,"enabled",true))continue;var params=f.getAsJsonObject("params");
                        if(params==null)throw new IllegalArgumentException("缺少方块功能参数");
                        Set<String> allowed=switch(ability){case "physics"->Set.of("visible","interactable","passable");case "mining"->Set.of("hardness","unbreakable");case "loot"->Set.of("drop");case "container"->Set.of("container");default->throw new IllegalArgumentException("方块功能未接入");};
                        if(!allowed.containsAll(params.keySet()))throw new IllegalArgumentException("方块功能存在未支持参数");
                        if(ability.equals("physics")){visible=flag(params,"visible",true);interactable=flag(params,"interactable",true);passable=flag(params,"passable",false);}
                        if(ability.equals("mining")){unbreakable=flag(params,"unbreakable",false);if(params.has("hardness"))hardness=params.get("hardness").getAsDouble();}
                        if(ability.equals("loot"))drop=text(params,"drop","inherit");
                        if(ability.equals("container")&&flag(params,"container",true))container=seed;
                    }
                    properties.put(identity("reality:canvas-node:"+boardId+":"+current),new BlockBlueprint.Properties(visible,interactable,passable,unbreakable,hardness,drop,container));
                }else if(!Set.of("check","range","trigger","effect","function","script").contains(type))throw new IllegalArgumentException("方块卡片尚未接通："+type);
                subnodes.add(n);
            }
            for(String component:components){var f=nodes.get(component);if(!reached.contains(text(f,"parentId",""))||edges.stream().noneMatch(e->text(e,"to","").equals(component)&&flag(e,"mount",false)))throw new IllegalArgumentException("方块功能没有实际挂载");}
            for(var e:edges)if(reached.contains(text(e,"from",""))&&reached.contains(text(e,"to",""))&&!components.contains(text(e,"from",""))&&!components.contains(text(e,"to","")))subedges.add(e.deepCopy());
            sub.add("nodes",subnodes);sub.add("edges",subedges);sub.add("values",nodes.get(entry).has("values")?nodes.get(entry).get("values").deepCopy():new JsonObject());
            // Reuse comparison graph compiler, then restore the true BLOCK domain.
            if(studio.has("variables"))for(var v:studio.getAsJsonArray("variables"))if(text(v.getAsJsonObject(),"domain","").equals("block"))v.getAsJsonObject().addProperty("domain","item");
            var blockRefs=new HashSet<String>();var original=document.getAsJsonObject("privateContent").getAsJsonObject("studio");
            if(original.has("variables"))for(var v:original.getAsJsonArray("variables"))if(text(v.getAsJsonObject(),"domain","").equals("block"))blockRefs.add(VariableId.parse(text(v.getAsJsonObject(),"id","")).toString());
            // Peek is a read-only mounted capability, not an event source. Keep it outside event extraction.
            var peekNodes=new JsonArray();var peekIds=new HashSet<String>();var eventNodes=new JsonArray();
            for(var raw:sub.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();if(text(n,"type","").equals("function")&&text(n,"ability","").equals("peek")){peekNodes.add(n);peekIds.add(text(n,"id",""));}else eventNodes.add(n);}
            var peekEdges=new JsonArray();var eventEdges=new JsonArray();for(var raw:sub.getAsJsonArray("edges")){var e=raw.getAsJsonObject();if(peekIds.contains(text(e,"to","")))peekEdges.add(e);else eventEdges.add(e);}
            sub.add("nodes",eventNodes);sub.add("edges",eventEdges);
            var eventResult=ExternalBlockEventCompiler.extract(studio,sub,blockRefs);
            sub.getAsJsonArray("nodes").addAll(peekNodes);sub.getAsJsonArray("edges").addAll(peekEdges);
            var compiled=ExternalCanvasCompiler.compile(copy,sub,assets);
            for(var d:java.util.stream.Stream.concat(compiled.definitions().stream(),eventResult.definitions().stream()).toList())defs.put(d.id(),blockRefs.contains(d.id().toString())?new VariableDefinition(d.id(),d.displayName(),d.type(),d.min(),d.max(),d.defaultValue(),d.description(),VariableDomain.BLOCK,d.minimumEnabled(),d.maximumEnabled(),d.playerVisible()):d);
            for(String key:compiled.item().initialValues().keySet())if(!blockRefs.contains(key))throw new IllegalArgumentException("方块入口只能初始化方块分区数值");
            // Non-peek blocks keep their previous serialized shape and author-source digest.
            // Adding an empty item capability group would invalidate old private author sources.
var mapped=compiled.item().canvas().nodes().stream().map(n->new CanvasItemProgram.Node(n.id(),n.name(),n.appearance(),null,n.all(),n.tests().stream().map(t->new CanvasItemProgram.Test(remap(t.left(),blockRefs),t.operator(),remap(t.right(),blockRefs))).toList(),n.priority(),n.outputs(),peekCapabilities(n,blockRefs),n.object()?fingerprint(properties.get(n.id()).toString()+eventResult.events().stream().filter(e->e.program().owner().equals(n.id())).map(ExternalPlacementCompiler::behavior).toList()):null,n.appearance(),n.visualAsset())).toList();
            var block=new BlockBlueprint(identity("reality:placed-flow:"+boardId+":"+entry),new CanvasItemProgram(mapped),properties,compiled.item().initialValues(),eventResult.events());
            if(blocks.put(identity("reality:canvas-node:"+boardId+":"+owner),block)!=null)throw new IllegalArgumentException("同一手持对象有多个放置功能");
        }
        var held=document.deepCopy();JsonObject heldBoard=null;for(var b:held.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards"))if(boardId.equals(text(b.getAsJsonObject(),"id","")))heldBoard=b.getAsJsonObject();
        var heldNodes=new JsonArray();var heldEdges=new JsonArray();for(var n:nodes.values())if(!removed.contains(text(n,"id","")))heldNodes.add(n.deepCopy());for(var e:edges)if(!removed.contains(text(e,"from",""))&&!removed.contains(text(e,"to","")))heldEdges.add(e.deepCopy());heldBoard.add("nodes",heldNodes);heldBoard.add("edges",heldEdges);
        var product=ExternalCanvasCompiler.compile(held,heldBoard,assets);product.definitions().forEach(d->defs.put(d.id(),d));var item=product.item();
        var heldCanvas=new CanvasItemProgram(item.canvas().nodes().stream().map(n->new CanvasItemProgram.Node(n.id(),n.name(),n.appearance(),n.food(),n.all(),n.tests(),n.priority(),n.outputs(),n.extra(),n.object()?fingerprint(n.behaviorSignature()+":"+(blocks.containsKey(n.id())?blocks.get(n.id()).id():"no-placement")):null,n.handAppearance(),n.visualAsset(),n.text())).toList(),item.canvas().stages());
        item=new ItemBlueprint(item.id(),item.name(),item.appearance(),item.description(),item.capabilities(),item.states(),item.initialValues(),item.layout(),heldCanvas,item.events(),blocks,item.ground(),item.budgets(),item.areas());
        return new ExternalContentCompiler.Product(product.id(),product.name(),product.kind(),product.appearance(),item,List.copyOf(defs.values()));
    }
    private static List<Object> behavior(CanvasBlockEvent e){var p=e.program();var values=new ArrayList<Object>(List.of(p.event(),p.semanticNodes(),e.players(),String.valueOf(p.schedule()),String.valueOf(p.changeWatch()),String.valueOf(p.combination()),String.valueOf(p.delay()),String.valueOf(p.transition())));if(e.budget()!=null)values.add(e.budget());if(p.timeWindow()!=null)values.add(p.timeWindow());if(p.actionInterval()!=null)values.add(p.actionInterval());if(p.sequence()!=null)values.add(p.sequence());return values;}
    static StudioDataInput remap(StudioDataInput input,Set<String> blockRefs){
        if(!input.inputs().isEmpty())return new StudioDataInput(input.kind(),input.source(),input.key(),input.constant(),input.inputs().stream().map(i->remap(i,blockRefs)).toList(),input.role());
        if(input.source()==VariableDomain.ITEM&&input.kind()==StudioDataInput.Kind.TIMER)
            return StudioDataInput.timer(new StudioDataInput.Subject(VariableDomain.BLOCK,input.role()),input.key());
        return input.kind()==StudioDataInput.Kind.VARIABLE&&input.source()==VariableDomain.ITEM&&blockRefs.contains(input.key())?StudioDataInput.variable(VariableDomain.BLOCK,input.key()):input;
    }
    private static ItemBlueprint.Capabilities peekCapabilities(CanvasItemProgram.Node node,Set<String> blockRefs){
        var c=node.capabilities();var peek=c.peek();if(peek==null)return null;
        var values=peek.values().stream().map(v->v.domain()==VariableDomain.ITEM&&blockRefs.contains(v.variable())?new CanvasPeek.Value(VariableDomain.BLOCK,v.variable(),v.value()):v).toList();
        return new ItemBlueprint.Capabilities(c.food(),c.attackDamage(),c.durability(),c.actions(),c.equipment(),c.potion(),new CanvasPeek(values,peek.surface()));
    }
    private static BlockBlueprint.Container container(JsonObject function,String board){
        var items=new ArrayList<com.reality.core.container.ContainerItem>();
        if(function.has("slots"))for(var raw:function.getAsJsonArray("slots")){
            var slot=raw.getAsJsonObject();if(!Set.of("slot","item","count").containsAll(slot.keySet()))throw new IllegalArgumentException("箱内物品存在未支持参数");
            try{items.add(new com.reality.core.container.ContainerItem(slot.get("slot").getAsBigDecimal().intValueExact(),text(slot,"item",""),slot.get("count").getAsBigDecimal().intValueExact(),null));}
            catch(ArithmeticException|NullPointerException error){throw new IllegalArgumentException("箱内格号与数量需要整数",error);}
        }
        return new BlockBlueprint.Container(identity("reality:canvas-container:"+board+":"+text(function,"id","")),items);
    }
}
