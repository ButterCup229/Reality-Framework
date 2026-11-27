package com.reality.common.creator.authoring;

import com.reality.common.resource.ContentHash;
import com.reality.common.creator.assets.AssetBundle;
import com.reality.common.creator.schema.ExternalStatusPresentation;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerObjects;
import com.reality.core.creator.player.PlayerIdentity;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSequence;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasObjectChangeWatch;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasSequenceBudget;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;
import com.reality.core.creator.trigger.CanvasTimeWindow;
import com.reality.core.creator.trigger.CanvasTimer;
import com.reality.core.creator.trigger.CanvasTriggerMounts;
import com.reality.core.creator.trigger.CanvasTriggerQuota;
import com.google.gson.*;
import com.reality.core.variable.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** Validates the whole graph before compiling pure object selection. Never executes a preview. */
final class ExternalCanvasCompiler {
    static String text(JsonObject o,String k,String fallback){return com.reality.common.creator.graph.DraftFields.text(o,k,fallback);}
    static boolean flag(JsonObject o,String k,boolean fallback){return o.has(k)?o.get(k).getAsBoolean():fallback;}
    static UUID identity(String text){return UUID.nameUUIDFromBytes(text.getBytes(StandardCharsets.UTF_8));}
    static String fingerprint(String data) {
        return ContentHash.sha256Utf8(data);
    }
    private record Behavior(com.reality.core.event.EventType event,List<CanvasEventProgram.Node> nodes,CanvasTimer schedule,CanvasEventCombination combination,CanvasTriggerMounts delay,CanvasTriggerMounts.Range transition,CanvasObjectChangeWatch changeWatch,CanvasTimeWindow timeWindow,CanvasTimeBudgetBinding budget,Long actionInterval,CanvasEventSequence sequence){}
    static ExternalContentCompiler.Product compile(JsonObject state,JsonObject board){
        return compile(state,board,Map.of());
    }
    static ExternalContentCompiler.Product compile(JsonObject state,JsonObject board,Map<AssetBundle.Reference,VisualAssetReference> assets){
        return compile(state,board,assets,true);
    }
    static ExternalContentCompiler.Product compile(JsonObject state,JsonObject board,Map<AssetBundle.Reference,VisualAssetReference> assets,boolean allowScript){
        var studio=state.getAsJsonObject("privateContent").getAsJsonObject("studio");String boardId=text(board,"id","");
        var nodes=new LinkedHashMap<String,JsonObject>();var incoming=new HashMap<String,Integer>();
        for(var value:board.getAsJsonArray("nodes")){var n=value.getAsJsonObject();String id=text(n,"id","");if(id.isBlank()||nodes.put(id,n)!=null)throw new IllegalArgumentException("卡片身份无效或重复");incoming.put(id,0);}
        if(nodes.size()>256)throw new IllegalArgumentException("画板超过 256 张卡片");
        var edges=board.getAsJsonArray("edges");if(edges.size()>1024)throw new IllegalArgumentException("画板连线超过容量");
        var unique=new HashSet<String>();var outputs=new HashMap<String,List<JsonObject>>();
        for(var value:edges){var e=value.getAsJsonObject();String from=text(e,"from",""),to=text(e,"to",""),port=text(e,"port","");
            if(!nodes.containsKey(from)||!nodes.containsKey(to)||!unique.add(from+"/"+to+"/"+port))throw new IllegalArgumentException("无效或重复连线");
            String type=text(nodes.get(from),"type","");boolean equipment=type.equals("function")&&text(nodes.get(from),"ability","").equals("equipment");if(!(Set.of("check","range").contains(type)?Set.of("yes","no").contains(port):equipment?Set.of("next","block").contains(port):port.equals("next")))throw new IllegalArgumentException("卡片出口无效");
            outputs.computeIfAbsent(from,k->new ArrayList<>()).add(e);incoming.merge(to,1,Integer::sum);
        }
        var roots=nodes.keySet().stream().filter(k->incoming.get(k)==0).toList();
        if(roots.size()!=1||!text(nodes.get(roots.getFirst()),"type","").equals("object"))throw new IllegalArgumentException("需要一个物品入口，其他卡片必须连接或挂载");
        String rootId=roots.getFirst();var root=nodes.get(rootId);if(!flag(root,"entry",true)||flag(root,"phaseStart",false))throw new IllegalArgumentException("找不到手持物品入口");
        String group=text(root,"groupId",rootId);
        var ordered=new ArrayList<String>();var queue=new ArrayDeque<String>(roots);var degree=new HashMap<>(incoming);
        while(!queue.isEmpty()){String id=queue.remove();ordered.add(id);for(var e:outputs.getOrDefault(id,List.of())){String to=text(e,"to","");if(degree.merge(to,-1,Integer::sum)==0)queue.add(to);}}
        if(ordered.size()!=nodes.size())throw new IllegalArgumentException("画板存在循环");
        var definitions=definitions(studio);
        var compilationNodes=new LinkedHashMap<String,JsonObject>();var budgetSources=new LinkedHashMap<String,CanvasTimeBudgetBinding>();var budgetNames=new HashSet<String>();
        for(var entry:nodes.entrySet()){
            var binding=ExternalTimeBudgetCompiler.read(entry.getValue());var copy=entry.getValue().deepCopy();
            if(binding!=null){
                if(!budgetNames.add(binding.id())||definitions.containsKey(binding.id()))throw new IllegalArgumentException("计时数值 ID 重复或与数据库冲突");
                if(binding.enabled()){definitions.put(binding.id(),ExternalTimeBudgetCompiler.definition(binding));budgetSources.put(entry.getKey(),binding);}
                copy.getAsJsonObject("mounts").remove("budget");
            }
            compilationNodes.put(entry.getKey(),copy);
        }
        ExternalTimeBudgetCompiler.validateUses(board,budgetNames);
        var used=new LinkedHashSet<VariableDefinition>();var values=new LinkedHashMap<String,Double>();
        if(board.has("values"))for(var e:board.getAsJsonObject("values").entrySet()){
            var d=definition(definitions,e.getKey(),used);if(d.domain()!=VariableDomain.ITEM)throw new IllegalArgumentException("物品自身只能绑定物品分区数值");
            double number=e.getValue().getAsDouble();if(!Double.isFinite(number))throw new IllegalArgumentException("自身数值无效");values.put(d.id().toString(),number);
        }
        // Each object's appearance and mounts go through the existing strict single-object validator.
        var stateNodes=new LinkedHashSet<String>();var stateQueue=new ArrayDeque<String>();ordered.stream().filter(id->text(nodes.get(id),"type","").equals("object")).forEach(stateQueue::add);
        while(!stateQueue.isEmpty()){String id=stateQueue.remove();if(!stateNodes.add(id))continue;
            for(var e:outputs.getOrDefault(id,List.of()))if(Set.of("object","check").contains(text(nodes.get(text(e,"to","")),"type","")))stateQueue.add(text(e,"to",""));
        }
        var products=new HashMap<String,ExternalContentCompiler.Product>();
        for(String id:ordered){var n=nodes.get(id);String type=text(n,"type","");
            if(n.has("players"))throw new IllegalArgumentException("玩家范围选择目前用于方块事件；物品事件使用真实持有人或命中目标");
            if(type.equals("object")){
                
                if(!text(n,"kind","").equals("item"))throw new IllegalArgumentException("放置及非物品对象尚未接入本发布器");
                // Ownership follows the connected item flow; users never edit hidden group IDs.
                var copy=state.deepCopy();var boards=copy.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards");
                JsonObject b=null;for(var entry:boards)if(boardId.equals(text(entry.getAsJsonObject(),"id","")))b=entry.getAsJsonObject();
                var one=n.deepCopy();one.addProperty("entry",true);one.addProperty("phaseStart",false);
                var subnodes=new JsonArray();subnodes.add(one);var subedges=new JsonArray();
                for(var e:outputs.getOrDefault(id,List.of()))if(flag(e,"mount",false)){subnodes.add(nodes.get(text(e,"to","")).deepCopy());subedges.add(e.deepCopy());}
                b.add("nodes",subnodes);b.add("edges",subedges);b.add("values",new JsonObject());
                products.put(id,ExternalContentCompiler.compileSingle(copy,boardId,assets));
                used.addAll(products.get(id).definitions());
            }else if(type.equals("function")){
                String owner=text(n,"parentId","");if(!ExternalFunctions.SUPPORTED.contains(text(n,"ability",""))||!nodes.containsKey(owner)||!text(nodes.get(owner),"type","").equals("object")||incoming.get(id)!=1
                    ||outputs.getOrDefault(owner,List.of()).stream().noneMatch(e->text(e,"to","").equals(id)&&flag(e,"mount",false)))throw new IllegalArgumentException("此功能或效果链尚未接通："+text(n,"name",id));
            }else if(!Set.of("check","range","trigger","effect").contains(type)&&!(allowScript&&type.equals("script")))throw new IllegalArgumentException("此卡片尚未接通游戏发布："+text(n,"name",type));
        }
        var events=ExternalItemEventCompiler.compile(boardId,ordered,compilationNodes,outputs,id->{var n=compilationNodes.get(id);if(text(n,"type","").equals("script")){if(!allowScript)throw new IllegalArgumentException("代码卡仅支持明确的全局即时事件");return new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of(),null,false,ExternalJavaScriptCompiler.compile(boardId,n,definitions,used));}var playerEffect=ExternalItemPlayerEffects.node(boardId,n,definitions,used,assets);return playerEffect!=null?playerEffect:eventNode(n,definitions,used,false,identity("reality:external-content:"+boardId));},id->changeWatch(compilationNodes.get(id),definitions,used),false,budgetSources.keySet(),budgetSources);
        var eventPrograms=events.programs();
        var budgets=new LinkedHashMap<UUID,CanvasTimeBudgetBinding>();
        for(var p:eventPrograms){
            for(var b:CanvasSequenceBudget.of(p))budgets.put(b.id(),b.binding());
            if(p.sequence()==null)for(String owner:ordered)if(identity("reality:canvas-node:"+boardId+":"+owner).equals(p.owner()))for(var entry:budgetSources.entrySet())if(identity("reality:canvas-trigger:"+boardId+":"+owner+":"+entry.getKey()).equals(p.id()))budgets.put(p.id(),entry.getValue());
        }
        if(budgets.size()!=budgetSources.size())throw new IllegalArgumentException("计时要求必须直接连接所属对象，不能放在功能出口后或共用多个对象入口");
        for(String id:ordered)if(!stateNodes.contains(id)&&!events.consumed().contains(id)&&!text(nodes.get(id),"type","").equals("function"))throw new IllegalArgumentException("存在未执行的卡片："+id);
        // Event-only guards need not be polled during appearance resolution. Keep only pure paths
        // that lead to another object; event compilation keeps its own before/after trigger guards.
        var visualNodes=new HashSet<String>();
        for(int i=ordered.size()-1;i>=0;i--){String id=ordered.get(i);if(stateNodes.contains(id)&&(products.containsKey(id)||outputs.getOrDefault(id,List.of()).stream().anyMatch(e->visualNodes.contains(text(e,"to","")))))visualNodes.add(id);}
        stateNodes.retainAll(visualNodes);
        var runtimeIds=ordered.stream().filter(stateNodes::contains).toList();var positions=new HashMap<String,Integer>();for(int i=0;i<runtimeIds.size();i++)positions.put(runtimeIds.get(i),i);
        var program=new ArrayList<CanvasItemProgram.Node>();
        for(String id:runtimeIds){var n=nodes.get(id);var tests=new ArrayList<CanvasItemProgram.Test>();boolean all=true;int priority=0;
            var product=products.get(id);
            if(product==null){String mode=text(n,"mode","");if(!Set.of("all","any").contains(mode))throw new IllegalArgumentException("检查方式无效");all=mode.equals("all");
                double raw=n.get("priority").getAsDouble();if(!Double.isFinite(raw)||raw!=Math.rint(raw)||raw<=Integer.MIN_VALUE||raw>Integer.MAX_VALUE)throw new IllegalArgumentException("检查优先级无效");priority=(int)raw;
                for(var value:n.getAsJsonArray("conditions")){var c=value.getAsJsonObject();var left=input(c,"source","ref",definitions,used);String op=text(c,"op","");
                    var right=Set.of("has","missing").contains(op)||text(c,"right","number").equals("number")?StudioDataInput.constant(c.has("value")?c.get("value").getAsDouble():0):input(c,"rightSource","right",definitions,used);
                    tests.add(new CanvasItemProgram.Test(left,op,right));
                }
            }
            var next=new ArrayList<CanvasItemProgram.Edge>();for(var e:outputs.getOrDefault(id,List.of())){String target=text(e,"to","");if(positions.containsKey(target)){if(flag(e,"mount",false))throw new IllegalArgumentException("只能挂载功能子卡");next.add(new CanvasItemProgram.Edge(positions.get(target),!text(e,"port","").equals("no")));}}
            UUID owner=identity("reality:canvas-node:"+boardId+":"+id);
            String signature=product==null?null:fingerprint(com.reality.common.creator.schema.CreatorJson.JSON.toJson(eventPrograms.stream().filter(p->p.owner().equals(owner)).map(p->new Behavior(p.event(),p.semanticNodes(),p.schedule(),p.combination(),p.delay(),p.transition(),p.changeWatch(),p.timeWindow(),p.id()==null?null:budgets.get(p.id()),p.actionInterval(),p.sequence())).toList()));
            String hand=product==null?null:text(n.getAsJsonObject("props"),"handSkin",product.appearance());if(hand!=null&&!hand.contains(":"))hand="minecraft:"+hand;
            program.add(new CanvasItemProgram.Node(owner,text(n,"name","对象"),product==null?null:product.appearance(),product==null?null:product.item().capabilities().food(),all,tests,priority,next,product==null?null:clickCapabilities(product.item().capabilities(),owner,eventPrograms),signature,hand,product==null?null:ExternalVisualAssetBindings.texture(n,boardId,assets),product==null?null:ExternalObjectText.read(board,id)));
        }
        var areas=ExternalItemAreas.compile(boardId,nodes,eventPrograms);
        var base=products.get(rootId);var item=new ItemBlueprint(base.id(),base.name(),base.appearance(),"",base.item().capabilities(),List.of(),values,Map.of(),new CanvasItemProgram(program,objectStages(eventPrograms,program)),eventPrograms,Map.of(),null,budgets,areas);
        return new ExternalContentCompiler.Product(base.id(),base.name(),"item",base.appearance(),item,List.copyOf(used));
    }
    private static CanvasItemProgram.Stages objectStages(List<CanvasEventProgram> events,List<CanvasItemProgram.Node> nodes){
        var targets=new LinkedHashSet<>(events.stream().flatMap(p->p.nodes().stream()).map(CanvasEventProgram.Node::effect).filter(Objects::nonNull).filter(e->e.operation().equals("object_stage")).map(e->CanvasObjectStage.parse(e.variable()).node()).toList());
        // A disabled action keeps its saved result card, but contributes no executable output.
        var linked=new HashSet<Integer>();for(var n:nodes)for(var edge:n.outputs())linked.add(edge.target());
        for(int i=1;i<nodes.size();i++)if(!linked.contains(i)&&nodes.get(i).object())targets.add(nodes.get(i).id());
        return targets.isEmpty()?null:new CanvasItemProgram.Stages(VariableDomain.ITEM,List.copyOf(targets));
    }
    /** A real click trigger is itself an input contract; it must not require a duplicate use subcard. */
    private static ItemBlueprint.Capabilities clickCapabilities(ItemBlueprint.Capabilities base,UUID owner,List<CanvasEventProgram> programs){
        var actions=new HashSet<>(base.actions());
        for(String action:List.of("use","use_air","sneak_use","attack_air","sneak_attack_air"))
            if(programs.stream().anyMatch(p->p.owner().equals(owner)&&p.accepts(ExternalFunctions.event(action))))actions.add(action);
        return new ItemBlueprint.Capabilities(base.food(),base.attackDamage(),base.durability(),actions,base.equipment(),base.potion(),base.peek(),base.book(),base.visuals(),base.maxStackSize());
    }
    static CanvasObjectChangeWatch changeWatch(JsonObject node,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        String mode=text(node,"watchMode","selected");if(!Set.of("all","selected").contains(mode))throw new IllegalArgumentException("监听方式无效");
        var refs=new ArrayList<StudioDataInput>();
        if(mode.equals("selected")&&node.has("watches"))for(var raw:node.getAsJsonArray("watches"))refs.add(input(raw.getAsJsonObject(),"source","ref",definitions,used));
        return new CanvasObjectChangeWatch(mode.equals("all"),refs);
    }
    static CanvasEventProgram.Node eventNode(JsonObject n,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        return eventNode(n,definitions,used,false);
    }
    static CanvasEventProgram.Node eventNode(JsonObject n,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used,boolean entitySelf){
        return eventNode(n,definitions,used,entitySelf,null);
    }
    private static CanvasEventProgram.Node eventNode(JsonObject n,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used,boolean entitySelf,UUID behaviorSource){
        String type=text(n,"type","");var tests=new ArrayList<CanvasItemProgram.Test>();boolean all=true;int priority=Integer.MIN_VALUE;CanvasEventProgram.Effect effect=null;CanvasRegion region=null;
        if(type.equals("script"))throw new IllegalArgumentException("代码卡仅支持明确的全局即时事件，物品 / 方块 / 生物尚未接通");
        if(type.equals("check")){all=text(n,"mode","").equals("all");if(!all&&!text(n,"mode","").equals("any"))throw new IllegalArgumentException("检查模式无效");priority=flag(n,"_randomInternal",false)?Integer.MIN_VALUE:priority(n);
            for(var v:n.getAsJsonArray("conditions"))tests.add(test(v.getAsJsonObject(),definitions,used));}
        if(type.equals("range")){region=com.reality.common.creator.schema.CreatorJson.JSON.fromJson(n.get("region"),CanvasRegion.class);if(region==null)throw new IllegalArgumentException("缺少范围");priority=priority(n);}
        if(type.equals("function")&&text(n,"ability","").equals("equipment"))tests.add(new CanvasItemProgram.Test(StudioDataInput.builtin(VariableDomain.ITEM,"equipment_active"),">",StudioDataInput.constant(0)));
        if(type.equals("trigger")&&n.has("quota")){var q=CanvasTriggerQuota.parse(n.get("quota").getAsString());tests.add(new CanvasItemProgram.Test(StudioDataInput.builtin(q.subject(),q.key()),">",StudioDataInput.constant(q.minimum())));}
        if(type.equals("trigger")){var mounts=ExternalItemEventCompiler.mounts(n);if(mounts!=null&&mounts.range()!=null&&mounts.range().enabled()&&!mounts.spatialTransition())region=mounts.range().region();}
        if(type.equals("effect")&&Set.of("quota_restore","quota_reset").contains(text(n,"effect",""))){var q=CanvasTriggerQuota.parse(text(n,"quota",""));effect=q.effect(text(n,"effect",""),n.get("value").getAsBigDecimal().intValueExact(),text(n,"id",""));}
        else if(type.equals("effect")&&Set.of("audio","video","animation","scene_entry","image","bgm","media_control","screen","voice","game_sound").contains(text(n,"effect",""))){
            String target=text(n,"target","actor");if(!Set.of("actor","target").contains(target))throw new IllegalArgumentException("音视频需选择事件发起者或实际目标玩家");
            var action=text(n,"effect","").equals("game_sound")?ExternalAudioEffects.game(n):text(n,"effect","").equals("voice")?ExternalVoiceEffects.action(n):text(n,"effect","").equals("screen")?ExternalScreenEffects.action(n,definitions,used):ExternalMediaActions.action(n);
            effect=new CanvasEventProgram.Effect("media",VariableDomain.PLAYER,null,0,0,null,text(n,"id",""),target.equals("target")?StudioDataInput.Role.TARGET:null,null,null,null,null,null,null,action);
        }else if(type.equals("effect")&&text(n,"effect","").equals("behavior")){
            if(behaviorSource==null||!text(n,"target","actor").equals("actor"))
                throw new IllegalArgumentException("物品玩家行为作用于实际操作玩家，请选择事件发起者");
            var action=ExternalTimedPlayerBehavior.read(behaviorSource,n,definitions,used);
            effect=new CanvasEventProgram.Effect("player_behavior",VariableDomain.PLAYER,null,0,0,null,action.card(),null,null,null,null,null,null,action);
        }else if(type.equals("effect")&&Set.of("damage","heal","native_value","attribute").contains(text(n,"effect",""))){
            String target=text(n,"target","actor"),kind=text(n,"effect","");
            if(!Set.of("actor","target").contains(target)&&!(entitySelf&&target.equals("self")))throw new IllegalArgumentException("属性效果请选择实际操作玩家／事件目标，只有生物可选择自身");
            String operation=kind.equals("attribute")?"attribute_"+text(n,"attributeMode","set"):kind.equals("native_value")?text(n,"nativeOperation","damage"):kind;
            if(kind.equals("native_value")&&!Set.of("damage","heal","food_add","food_set").contains(operation))throw new IllegalArgumentException("未知原版数值操作");
            effect=new CanvasEventProgram.Effect(operation,entitySelf&&target.equals("self")?VariableDomain.ENTITY:VariableDomain.PLAYER,kind.equals("attribute")?text(n,"attribute","max_health"):null,n.has("value")?n.get("value").getAsDouble():kind.equals("attribute")?20:1,0,null,text(n,"id",""),target.equals("target")?StudioDataInput.Role.TARGET:null);
            if(kind.equals("attribute")){
                String mode=text(n,"attributeDurationMode","permanent");
                if(!Set.of("permanent","timed").contains(mode))throw new IllegalArgumentException("属性时长模式无效");
                if(mode.equals("timed"))effect=effect.withAttributeDuration(n.has("duration")?n.get("duration").getAsBigDecimal().intValueExact():200);
            }
        }else if(type.equals("effect")&&text(n,"effect","").equals("status")){
            String target=text(n,"target","");if(!Set.of("actor","target").contains(target)&&!(entitySelf&&target.equals("self")))throw new IllegalArgumentException("药水状态目前支持事件发起者或命中生物；观察者需要明确观察范围，物品与世界请用自定义数值状态");
            var status=new CanvasEventProgram.NativeStatus(text(n,"text",""),n.has("duration")?n.get("duration").getAsBigDecimal().intValueExact():200,n.has("value")?n.get("value").getAsBigDecimal().intValueExact():1,flag(n,"enabled",true),ExternalStatusPresentation.read(n));
            effect=new CanvasEventProgram.Effect("status",entitySelf&&target.equals("self")?VariableDomain.ENTITY:VariableDomain.PLAYER,null,0,0,null,text(n,"id",""),target.equals("target")?StudioDataInput.Role.TARGET:null,null,status);
        }else if(type.equals("effect")){String operation=text(n,"effect","");if(!Set.of("add","set","grant","remove","revoke","buff").contains(operation))throw new IllegalArgumentException("尚未接入此效果："+operation);
            var status=operation.equals("buff")?new CanvasEventProgram.Status(text(n,"text",""),n.has("duration")?n.get("duration").getAsBigDecimal().longValueExact():200,flag(n,"enabled",true),ExternalStatusPresentation.read(n)):null;
            var ref=input(n,"target","ref",definitions,used);if(ref.role()==StudioDataInput.Role.OBSERVER)throw new IllegalArgumentException("观察者效果需要明确观察范围，当前请使用事件发起者或目标");effect=new CanvasEventProgram.Effect(operation,ref.source(),ref.key(),n.has("value")?n.get("value").getAsDouble():0,0,grantSource(n,operation),text(n,"id",""),ref.role(),status,null,ref.kind()==StudioDataInput.Kind.TIMER?Boolean.TRUE:null);}
        effect=ExternalEffectRecipients.attach(n,effect);
        return new CanvasEventProgram.Node(tests,all,priority,effect,List.of(),region,type.equals("trigger"));
    }
    private static double mediaNumber(JsonObject n,String key,double fallback){return n.has(key)?n.get(key).getAsDouble():fallback;}
    private static String grantSource(JsonObject n,String operation){if(!operation.equals("revoke")&&!(operation.equals("grant")&&flag(n,"temporary",false)))return null;String key=text(n,"grantKey","");if(key.isBlank())throw new IllegalArgumentException("临时给予 / 撤回需要填写相同来源标记");return key;}
    private static int priority(JsonObject n){if(!n.has("priority")||!n.get("priority").isJsonPrimitive()||!n.getAsJsonPrimitive("priority").isNumber())throw new IllegalArgumentException("检查／范围卡缺少数值优先级");double raw=n.get("priority").getAsDouble();if(!Double.isFinite(raw)||raw!=Math.rint(raw)||raw<=Integer.MIN_VALUE||raw>Integer.MAX_VALUE)throw new IllegalArgumentException("检查优先级无效");return (int)raw;}
    private static CanvasItemProgram.Test test(JsonObject c,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){var left=input(c,"source","ref",definitions,used);String op=text(c,"op","");var right=Set.of("has","missing").contains(op)||text(c,"right","number").equals("number")?StudioDataInput.constant(c.has("value")?c.get("value").getAsDouble():0):input(c,"rightSource","right",definitions,used);return new CanvasItemProgram.Test(left,op,right);}
    private static VariableDefinition definition(Map<String,VariableDefinition> defs,String id,Set<VariableDefinition> used){var d=defs.get(id);if(d==null)throw new IllegalArgumentException("数据库未定义数值："+id);used.add(d);return d;}
    static Map<String,VariableDefinition> definitions(JsonObject studio){return ExternalVariableDefinitions.parse(studio);}
    static StudioDataInput input(JsonObject c,String sourceKey,String refKey,Map<String,VariableDefinition> defs,Set<VariableDefinition> used){
        String key=text(c,refKey,"");if(text(c,sourceKey,"").equals("random"))return StudioDataInput.random(key);if(key.startsWith(PlayerIdentity.INPUT_PREFIX)||key.startsWith(CanvasPlayerObjects.PREFIX)){String role=text(c,sourceKey,"");if(!Set.of("actor","target","observer").contains(role))throw new IllegalArgumentException("玩家 ID 只用于玩家分区");return StudioDataInput.builtin(new StudioDataInput.Subject(VariableDomain.PLAYER,StudioDataInput.Role.valueOf(role.toUpperCase(java.util.Locale.ROOT))),key);}
        boolean timing=key.startsWith("timer:");
        var d=timing?defs.get(key.substring(6)):definition(defs,key,used);if(d==null)throw new IllegalArgumentException("没有绑定所选计时数值："+key);String source=text(c,sourceKey,"");
        VariableDomain expected=switch(source){case "actor","observer"->VariableDomain.PLAYER;case "target"->{if(d.domain()!=VariableDomain.PLAYER&&d.domain()!=VariableDomain.ENTITY)throw new IllegalArgumentException("命中目标只接受玩家或生物分区");yield d.domain();}case "world"->VariableDomain.WORLD;case "self"->VariableDomain.ITEM;default->throw new IllegalArgumentException("此物品条件未接入的数据来源："+source);};
        if(d.domain()!=expected)throw new IllegalArgumentException("数值分区与读取来源不符："+d.displayName());
        var subject=new StudioDataInput.Subject(expected,source.equals("target")?StudioDataInput.Role.TARGET:source.equals("observer")?StudioDataInput.Role.OBSERVER:null);
        return timing?StudioDataInput.timer(subject,d.id().toString()):StudioDataInput.variable(subject,d.id().toString());
    }
}
