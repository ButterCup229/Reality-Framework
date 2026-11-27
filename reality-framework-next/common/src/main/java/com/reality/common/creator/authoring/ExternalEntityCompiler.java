package com.reality.common.creator.authoring;

import com.reality.common.creator.schema.CreatorJson;
import com.reality.common.creator.assets.AssetBundle;
import com.reality.core.creator.appearance.NativeEntityLayers;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.EntityBlueprint;
import com.reality.core.creator.content.EntityNpcInteraction;
import com.reality.core.creator.content.EntitySharedAbilities;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasEntityEvent;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSequence;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasObjectChangeWatch;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;
import com.reality.core.creator.trigger.CanvasTimeWindow;
import com.reality.core.creator.trigger.CanvasTimer;
import com.reality.core.creator.trigger.CanvasTriggerMounts;
import com.google.gson.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Reuses the read-only selection graph, never a browser result or a fake item entity. */
final class ExternalEntityCompiler {
    static ExternalContentCompiler.Product compile(JsonObject document,JsonObject original){
        return compile(document,original,Map.of());
    }
    static ExternalContentCompiler.Product compile(JsonObject document,JsonObject original,Map<AssetBundle.Reference,VisualAssetReference> assets){
        String boardId=text(original,"id","");
        assets=ExternalVisualAssetBindings.validate(document,boardId,assets);
        var copy=document.deepCopy();var studio=copy.getAsJsonObject("privateContent").getAsJsonObject("studio");JsonObject board=null;
        for(var raw:studio.getAsJsonObject("canvas").getAsJsonArray("boards"))if(boardId.equals(text(raw.getAsJsonObject(),"id","")))board=raw.getAsJsonObject();
        var nodes=new LinkedHashMap<String,JsonObject>();for(var raw:original.getAsJsonArray("nodes")){var node=raw.getAsJsonObject();String id=text(node,"id","");if(id.isBlank()||nodes.put(id,node)!=null)throw new IllegalArgumentException("重复或空生物卡片身份");}
        var edges=original.getAsJsonArray("edges");var removed=new HashSet<String>();var properties=new LinkedHashMap<UUID,EntityBlueprint.Properties>();var appearances=new HashMap<UUID,String>();var textures=new HashMap<UUID,VisualAssetReference>();
        if(nodes.size()>256||edges.size()>1024)throw new IllegalArgumentException("生物画板超过安全容量");
        var interactionDefs=new LinkedHashSet<VariableDefinition>();var authorDefs=definitions(studio);
        EntityBlueprint.SharedBody sharedBody=null;
        EntitySharedAbilities.Attributes sharedAttributes=null;EntitySharedAbilities.Ai sharedAi=null;
        for(var node:nodes.values()){
            String type=text(node,"type",""),id=text(node,"id","");
            if(Set.of("check","range","trigger","effect","script").contains(type))continue;
            if(type.equals("function")){if(!Set.of("tick","attack","interact","hurt","die").contains(text(node,"ability",""))||edges.asList().stream().noneMatch(e->text(e.getAsJsonObject(),"from","").equals(id)))removed.add(id);continue;}
            if(!type.equals("object")||!text(node,"kind","").equals("entity"))throw new IllegalArgumentException("生物事件 / 高级卡尚未接通，不会以基础刷怪蛋冒充完整流程");
            if(node.has("sharedBody")){
                var body=node.getAsJsonObject("sharedBody");if(!Set.of("mode","width","height").containsAll(body.keySet()))throw new IllegalArgumentException("未知共享身体参数");
                String mode=text(body,"mode","inherit");if(mode.equals("custom")&&(!body.has("width")||!body.has("height")))throw new IllegalArgumentException("自定义真实身体必须填写宽度和高度");
                var declared=new EntityBlueprint.SharedBody(mode,number(body,"width",.6),number(body,"height",1.8));
                if(sharedBody!=null&&!sharedBody.equals(declared))throw new IllegalArgumentException("同一实体所有外观必须共用一致的真实碰撞身体，不能按玩家或状态分别设置");
                sharedBody=declared;
            }
            if(node.has("values")&&!node.getAsJsonObject("values").isEmpty())throw new IllegalArgumentException("生物初始数值请绑定到内容本身，不放在后续外观卡");
            if(node.has("slots")&&!node.getAsJsonArray("slots").isEmpty())throw new IllegalArgumentException("生物不能使用物品容器格");
            var p=node.has("props")?node.getAsJsonObject("props"):new JsonObject();
            var allowed=new HashSet<>(Set.of("appearance","handSkin","modelAsset","textureAsset","previewPlace","previewVariant","rotationX","rotationY","rotationZ","visualScale","entityAge","entityBiome","entityProfession","entityProfessionLevel"));
            for(var slot:List.of("head","chest","legs","feet","mainhand","offhand"))allowed.add("entityGear_"+slot);
            NativeEntityLayers.KEYS.forEach(layer->allowed.add("layerTexture_"+layer));
            allowed.addAll(Set.of("modelAnimation","animationRate"));
            if(!allowed.containsAll(p.keySet()))throw new IllegalArgumentException("存在未支持生物主卡属性");
            var texture=ExternalVisualAssetBindings.texture(node,boardId,assets);
            for(var axis:List.of("rotationX","rotationY","rotationZ"))if(p.has(axis)&&p.get(axis).getAsDouble()!=0&&(texture==null||!texture.model()))throw new IllegalArgumentException("原生生物模型固定旋转尚未接通");
            var gear=new LinkedHashMap<String,String>();for(var slot:List.of("head","chest","legs","feet","mainhand","offhand")){
                String value=text(p,"entityGear_"+slot,"none");
                if(value.equals("none"))gear.put(slot,"minecraft:air");
                else if(Set.of("head","chest","legs","feet").contains(slot)&&Set.of("leather","chainmail","iron","gold","diamond","netherite").contains(value))gear.put(slot,"minecraft:"+(value.equals("gold")?"golden":value)+"_"+switch(slot){case "head"->"helmet";case "chest"->"chestplate";case "legs"->"leggings";default->"boots";});
                else gear.put(slot,key(value));
            }
            int professionLevel=switch(text(p,"entityProfessionLevel","stone")){case "stone"->1;case "iron"->2;case "gold"->3;case "emerald"->4;case "diamond"->5;default->throw new IllegalArgumentException("职业等级无效");};
            var layers=new LinkedHashMap<String,VisualAssetReference>();
            for(String layer:new TreeSet<>(NativeEntityLayers.KEYS)){
                String asset=text(p,"layerTexture_"+layer,"");if(asset.isEmpty())continue;
                var ref=assets.get(new AssetBundle.Reference(boardId,id,"layerTexture_"+layer,asset));
                if(ref==null)throw new IllegalArgumentException("附加层贴图尚未验证："+layer);layers.put(layer,ref);
            }
            var visual=new EntityBlueprint.Visual(text(p,"entityAge","adult"),key(text(p,"entityBiome","plains")),key(text(p,"entityProfession","none")),professionLevel,p.has("visualScale")?p.get("visualScale").getAsDouble():1,gear,layers);
            if(texture!=null&&texture.model()&&(!visual.age().equals("adult")||!visual.profession().equals("minecraft:none")||gear.values().stream().anyMatch(v->!v.equals("minecraft:air"))))throw new IllegalArgumentException("静态生物模型没有原生装备／职业／幼年骨骼挂点；请清除这些原生模型专用选项，未静默丢弃");
            Double health=null,damage=null;boolean visible=true,interactable=true,passable=false;String drop="inherit",attitude=null;var abilities=new HashSet<String>();
            String greeting="";List<EntityNpcInteraction.Choice> choices=List.of();List<EntityNpcInteraction.Offer> offers=List.of();
            for(var raw:edges){var edge=raw.getAsJsonObject();if(!text(edge,"from","").equals(id)||!flag(edge,"mount",false))continue;
                var fn=nodes.get(text(edge,"to",""));if(fn==null||!text(fn,"type","").equals("function")||!text(fn,"parentId","").equals(id)||!text(edge,"port","").equals("next"))throw new IllegalArgumentException("生物功能必须实际挂载到所属对象");
                String ability=text(fn,"ability","");if(!abilities.add(ability))throw new IllegalArgumentException("同一生物对象功能重复");
                Set<String> fields=switch(ability){case "name"->Set.of("displayName","description");case "attitude"->Set.of("attitude");case "npc_dialog"->Set.of("greeting");case "npc_trade"->Set.of();case "entity_attributes"->Set.of("movementMultiplier","armorBonus","toughnessBonus","knockbackResistanceBonus","followRangeBonus");case "entity_ai"->Set.of("aiMode","aiRange","stopDistance","aiSpeed","attackIntervalTicks","route","targetPolicy","targetPlayer");case "health"->Set.of("health");case "attack"->Set.of("damage");case "physics"->Set.of("visible","interactable","passable");case "loot"->Set.of("drop");case "tick"->Set.of("timerMode","timeUnit","interval","delay","repeat","dayTime","windowStart","windowEnd");case "interact","hurt","die"->Set.of();default->throw new IllegalArgumentException("生物功能尚未接通："+ability);};
                var params=fn.has("params")?fn.getAsJsonObject("params"):new JsonObject();if(!fields.containsAll(params.keySet()))throw new IllegalArgumentException("生物功能存在未知参数");
                if(ability.equals("npc_dialog")){
                    greeting=text(params,"greeting","");choices=ExternalNpcInteractions.choices(fn,authorDefs,interactionDefs);
                    if(greeting.isBlank()&&choices.isEmpty())throw new IllegalArgumentException("请填写对话或添加选项");
                }
                if(ability.equals("npc_trade"))offers=ExternalNpcInteractions.offers(fn,authorDefs,interactionDefs);
                if(ability.equals("tick"))ExternalFunctions.timer(params);
                if(ability.equals("entity_attributes")){
                    var declared=new EntitySharedAbilities.Attributes(number(params,"movementMultiplier",1),number(params,"armorBonus",0),number(params,"toughnessBonus",0),number(params,"knockbackResistanceBonus",0),number(params,"followRangeBonus",0));
                    if(flag(fn,"enabled",true)){if(sharedAttributes!=null&&!sharedAttributes.equals(declared))throw new IllegalArgumentException("同一生物的共享属性必须一致；外观按玩家变化，但不能给同一真实身体设置多套护甲或速度");sharedAttributes=declared;}
                }
                if(ability.equals("entity_ai")){
                    double interval=number(params,"attackIntervalTicks",20);if(interval!=Math.rint(interval)||interval<1||interval>72000)throw new IllegalArgumentException("主动追击攻击间隔需要 1～72000 的整数 tick");
                    var declared=new EntitySharedAbilities.Ai(text(params,"aiMode","native"),number(params,"aiRange",32),number(params,"stopDistance",2),number(params,"aiSpeed",1),(int)interval,waypoints(params),text(params,"targetPolicy","nearest"),text(params,"targetPlayer",""));
                    if(flag(fn,"enabled",true)){if(sharedAi!=null&&!sharedAi.equals(declared))throw new IllegalArgumentException("同一生物只能共用一套真实 AI；多个 AI 子卡参数需要一致");sharedAi=declared;}
                }
                double h=number(params,"health",20),d=number(params,"damage",2);String loot=text(params,"drop","inherit");if(!Set.of("inherit","none").contains(loot))loot=key(loot);
                String reaction=text(params,"attitude","default");
                new EntityBlueprint.Properties(visual,ability.equals("health")?h:null,ability.equals("attack")?d:null,true,true,ability.equals("loot")?loot:"inherit",ability.equals("attitude")?reaction:null);
                if(flag(fn,"enabled",true))switch(ability){case "attitude"->attitude=reaction;case "health"->health=h;case "attack"->damage=d;case "physics"->{visible=flag(params,"visible",true);interactable=flag(params,"interactable",true);passable=flag(params,"passable",false);}case "loot"->drop=loot;}
            }
            ExternalObjectText.read(original,id);
            UUID owner=identity("reality:canvas-node:"+boardId+":"+id);properties.put(owner,new EntityBlueprint.Properties(visual,health,damage,visible,interactable,drop,attitude,passable,choices.isEmpty()&&offers.isEmpty()&&greeting.isBlank()?null:new EntityNpcInteraction(greeting,choices,offers)));appearances.put(owner,key(text(p,"appearance","")));if(texture!=null)textures.put(owner,texture);
        }
        // Passive properties have exactly one mount and no output; no connected branch is discarded.
        for(String id:removed){var fn=nodes.get(id);String parent=text(fn,"parentId","");var incoming=edges.asList().stream().map(JsonElement::getAsJsonObject).filter(e->text(e,"to","").equals(id)).toList();
            if(incoming.size()!=1||!text(incoming.getFirst(),"from","").equals(parent)||!flag(incoming.getFirst(),"mount",false)||!nodes.containsKey(parent)||!text(nodes.get(parent),"kind","").equals("entity")||edges.asList().stream().anyMatch(e->text(e.getAsJsonObject(),"from","").equals(id)))throw new IllegalArgumentException("生物属性子卡挂载无效；事件出口尚未接通");
        }
        var nextNodes=new JsonArray();for(var raw:board.getAsJsonArray("nodes")){var node=raw.getAsJsonObject();if(removed.contains(text(node,"id","")))continue;if(text(node,"type","").equals("object")){node.addProperty("kind","item");node.add("props",JsonParser.parseString("{\"appearance\":\"minecraft:paper\"}").getAsJsonObject());node.remove("sharedBody");}nextNodes.add(node);}
        var nextEdges=new JsonArray();for(var raw:board.getAsJsonArray("edges")){var edge=raw.getAsJsonObject();if(!removed.contains(text(edge,"to",""))&&!removed.contains(text(edge,"from","")))nextEdges.add(edge);}
        board.add("nodes",nextNodes);board.add("edges",nextEdges);
        var entityRefs=new HashSet<String>();if(studio.has("variables"))for(var raw:studio.getAsJsonArray("variables")){var variable=raw.getAsJsonObject();if(text(variable,"domain","").equals("entity")){entityRefs.add(VariableId.parse(text(variable,"id","")).toString());variable.addProperty("domain","item");}}
        var extracted=ExternalObjectEventCompiler.extract(studio,board,entityRefs,VariableDomain.ENTITY);var events=new ArrayList<CanvasEntityEvent>();
        for(var event:extracted.events()){
            CanvasEntityEvent.Players players;
            if(event.source().has("players")){var raw=event.source().getAsJsonObject("players");if(!Set.of("mode","region").containsAll(raw.keySet()))throw new IllegalArgumentException("未知生物玩家选择参数");players=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,CanvasEntityEvent.Players.class);}
            else players=new CanvasEntityEvent.Players(event.program().periodicCombination()?"none":switch(event.program().event()){case ON_INTERACT,ON_DAMAGED,ON_DEATH->"user";case ON_DAMAGE->"target";default->"none";},null);
            var budget=ExternalTimeBudgetCompiler.read(event.source());events.add(new CanvasEntityEvent(event.program(),players,budget!=null&&budget.enabled()?budget:null));
        }
        var compiled=ExternalCanvasCompiler.compile(copy,board);var item=compiled.item();var defs=new ArrayList<VariableDefinition>();var allDefs=new LinkedHashSet<>(compiled.definitions());allDefs.addAll(extracted.definitions());allDefs.addAll(interactionDefs);
        for(var d:allDefs){if(d.domain()==VariableDomain.ITEM&&!entityRefs.contains(d.id().toString()))throw new IllegalArgumentException("生物自身只能使用生物分区数值");defs.add(entityRefs.contains(d.id().toString())?new VariableDefinition(d.id(),d.displayName(),d.type(),d.min(),d.max(),d.defaultValue(),d.description(),VariableDomain.ENTITY,d.minimumEnabled(),d.maximumEnabled(),d.playerVisible()):d);}
        // Restore references from authored entity identities, never from the temporary item graph.
        var mapped=item.canvas().nodes().stream().map(n->new CanvasItemProgram.Node(n.id(),n.name(),appearances.get(n.id()),null,n.all(),n.tests().stream().map(t->new CanvasItemProgram.Test(remap(t.left(),entityRefs),t.operator(),remap(t.right(),entityRefs))).toList(),n.priority(),n.outputs(),null,n.object()?signature(properties.get(n.id()),events,n.id()):null,appearances.get(n.id()),textures.get(n.id()),original.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).filter(o->text(o,"type","").equals("object")&&identity("reality:canvas-node:"+boardId+":"+text(o,"id","")).equals(n.id())).findFirst().map(o->ExternalObjectText.read(original,text(o,"id",""))).orElse(null))).toList();
        String base=appearances.get(mapped.getFirst().id());var entity=new EntityBlueprint(item.id(),item.name(),base,new CanvasItemProgram(mapped),properties,item.initialValues(),events,sharedBody,new EntitySharedAbilities(sharedAttributes,sharedAi));
        return new ExternalContentCompiler.Product(entity.id(),entity.name(),"entity",base,null,defs,entity);
    }
    private static StudioDataInput remap(StudioDataInput input,Set<String> refs){return ExternalObjectEventCompiler.remap(input,refs,VariableDomain.ENTITY);}
    private record Behavior(com.reality.core.event.EventType event,List<CanvasEventProgram.Node> nodes,CanvasTimer timer,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition,CanvasObjectChangeWatch watch,CanvasEntityEvent.Players players,CanvasTimeWindow timeWindow,CanvasTimeBudgetBinding budget,Long actionInterval,CanvasEventSequence sequence){}
    private static String signature(EntityBlueprint.Properties properties,List<CanvasEntityEvent> events,UUID owner){
        // Map.copyOf iteration can differ across JVM launches. Author sources must recompile to
        // the same signature after a restart; record.toString() is not a canonical representation.
        // Existing stored definitions are never rewritten here; only new compilation uses this form.
        var semantic=new JsonObject();semantic.add("properties",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(properties));
        semantic.add("events",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(events.stream().filter(e->e.program().owner().equals(owner)).map(e->new Behavior(e.program().event(),e.program().semanticNodes(),e.program().schedule(),e.program().combination(),e.program().delay(),e.program().transition(),e.program().changeWatch(),e.players(),e.program().timeWindow(),e.budget(),e.program().actionInterval(),e.program().sequence())).toList()));
        return fingerprint(CreatorJson.canonical(semantic).toString());
    }

    private static List<EntitySharedAbilities.Waypoint> waypoints(JsonObject params){
        if(!"patrol".equals(text(params,"aiMode","native")))return List.of();
        var route=new ArrayList<EntitySharedAbilities.Waypoint>();
        for(String row:text(params,"route","").split("[;；\\r\\n]+")){
            if(row.isBlank())continue;
            String[] xyz=row.trim().split("[\\s,，]+");
            if(xyz.length!=3)throw new IllegalArgumentException("每个巡逻点需要 X、Y、Z 三个整数");
            try{route.add(new EntitySharedAbilities.Waypoint(Integer.parseInt(xyz[0]),Integer.parseInt(xyz[1]),Integer.parseInt(xyz[2])));}
            catch(NumberFormatException invalid){throw new IllegalArgumentException("巡逻点坐标必须是整数",invalid);}
        }
        return route;
    }
    private static String key(String value){return value.contains(":")?value:"minecraft:"+value;}
    private static double number(JsonObject o,String key,double fallback){double value=o.has(key)?o.get(key).getAsDouble():fallback;if(!Double.isFinite(value))throw new IllegalArgumentException("数值需要有限值");return value;}
    private ExternalEntityCompiler(){}
}
