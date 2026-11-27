package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;
import com.reality.common.creator.assets.PublishedAssetStore;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.player.CanvasPlayerBehavior;
import com.reality.core.creator.player.CanvasPlayerDisplayAction;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.rule.ExternalRule;
import com.google.gson.*;
import com.reality.core.variable.VariableDefinition;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** One authored board and identity. Only backwards-reachable branches enter each
 * typed compiler; unsupported/orphan cards are rejected rather than discarded. */
public final class ExternalPlayerRuleCompiler {
    public record Result(ExternalRule rule,CanvasPlayerView view,CanvasPlayerBehavior behavior,List<VariableDefinition> definitions,AssetBundle assets){}
    public static Result compile(JsonObject state,String boardId){
        state=ExternalDraftNormalizer.normalize(state);
        var objects=ExternalPlayerObjects.lower(ExternalCheckIdentity.materialize(state),boardId);state=objects.state();
        var prepared=ExternalAssetCompiler.prepare(state,boardId);var assets=ExternalContentCompiler.assetReferences(prepared,PublishedAssetStore.plan(prepared));
        var copy=state.deepCopy();var studio=copy.getAsJsonObject("privateContent").getAsJsonObject("studio");
        var matches=studio.getAsJsonObject("canvas").getAsJsonArray("boards").asList().stream().map(JsonElement::getAsJsonObject).filter(b->boardId.equals(text(b,"id",""))).toList();
        if(matches.size()!=1)throw new IllegalArgumentException("玩家画板身份不存在或重复");var board=matches.getFirst();
        var nodes=new LinkedHashMap<String,JsonObject>();var parents=new HashMap<String,List<String>>();var children=new HashMap<String,List<String>>();var degree=new HashMap<String,Integer>();
        for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();String id=text(n,"id","");if(id.isBlank()||nodes.put(id,n)!=null)throw new IllegalArgumentException("卡片身份无效或重复");degree.put(id,0);}
        if(nodes.size()>256||board.getAsJsonArray("edges").size()>1024)throw new IllegalArgumentException("玩家画板超过容量");
        var edges=new HashSet<String>();for(var raw:board.getAsJsonArray("edges")){var e=raw.getAsJsonObject();String from=text(e,"from",""),to=text(e,"to",""),port=text(e,"port","");
            if(!nodes.containsKey(from)||!nodes.containsKey(to)||!edges.add(from+"/"+to+"/"+port))throw new IllegalArgumentException("玩家画板连线无效");
            if(Set.of("effect","script").contains(text(nodes.get(from),"type","")))throw new IllegalArgumentException("效果与代码必须是末端输出");
            parents.computeIfAbsent(to,k->new ArrayList<>()).add(from);children.computeIfAbsent(from,k->new ArrayList<>()).add(to);degree.merge(to,1,Integer::sum);
        }
        var roots=nodes.values().stream().filter(n->text(n,"type","").equals("object")).toList();
        if(roots.size()!=1||!text(roots.getFirst(),"kind","").equals("player"))throw new IllegalArgumentException("玩家显示与实际效果需要唯一玩家主卡");
        var root=roots.getFirst();String rootId=text(root,"id","");if(degree.get(rootId)!=0||degree.values().stream().filter(v->v==0).count()!=1)throw new IllegalArgumentException("玩家画板含未连接卡片");
        var q=new ArrayDeque<String>();q.add(rootId);var modes=new HashMap<String,Integer>();modes.put(rootId,1);int visited=0;
        while(!q.isEmpty()){String id=q.remove();visited++;int mode=eventGate(nodes.get(id))?2:modes.getOrDefault(id,1);modes.put(id,mode);for(String child:children.getOrDefault(id,List.of())){modes.merge(child,mode,(a,b)->a|b);if(degree.merge(child,-1,Integer::sum)==0)q.add(child);}}if(visited!=nodes.size())throw new IllegalArgumentException("玩家画板存在循环");
        if(board.has("values")&&!board.getAsJsonObject("values").isEmpty()||root.has("values")&&!root.getAsJsonObject("values").isEmpty())throw new IllegalArgumentException("玩家主卡不初始化数值，请用明确给予效果");
        if(root.has("slots")&&!root.getAsJsonArray("slots").isEmpty())throw new IllegalArgumentException("玩家主卡不能配置容器内容");
        var visual=new LinkedHashSet<String>();var actual=new LinkedHashSet<String>();var controls=new LinkedHashSet<String>();var definitions=definitions(studio);var used=new LinkedHashSet<VariableDefinition>();
        boolean rootSkin=root.has("props")&&(Set.of("online_random","fixed_player","ysm").contains(text(root.getAsJsonObject("props"),"skinSource",""))||ExternalPlayerSkinAssets.custom(root.getAsJsonObject("props")));if(rootSkin)visual.add(rootId);
        for(var n:nodes.values()){
            String id=text(n,"id",""),type=text(n,"type","");if(!Set.of("effect","script").contains(type))continue;
            var branch=ancestors(id,parents);boolean display=ExternalPlayerViewCompiler.displayNode(n);
            boolean hide=display&&text(n,"effect","").equals("hide");
            String hideMode=hide?text(n,"hideMode","condition"):"";
            if(hide&&!Set.of("condition","timed","permanent").contains(hideMode))throw new IllegalArgumentException("未知实体隐藏持续方式");
            if(hide&&hideMode.equals("condition")){
                for(String key:branch){
                    var ancestor=nodes.get(key);String kind=text(ancestor,"type","");
                    if(kind.equals("function")||kind.equals("trigger")&&!ExternalPlayerViewCompiler.refreshTrigger(ancestor))
                        throw new IllegalArgumentException("实体隐藏按观看者与目标的条件更新，触发卡可选数值改变或持续检查");
                }
                visual.addAll(branch);continue;
            }
            boolean behaviorOutput=type.equals("effect")&&text(n,"effect","").equals("behavior");
            if(behaviorOutput){
                String mode=text(n,"behaviorMode","condition");
                if(!Set.of("condition","timed").contains(mode))throw new IllegalArgumentException("未知玩家行为持续方式");
                if(mode.equals("condition")){controls.addAll(branch);continue;}
                if(!Set.of("actor","target").contains(text(n,"target",""))||!Set.of("allow","deny").contains(text(n,"behaviorDecision","")))throw new IllegalArgumentException("定时行为作用于本次规则玩家，需要允许或禁止");
            }
            if(display&&modes.get(id)==3)throw new IllegalArgumentException("同一显示卡不能同时接实时与事件路径，请复制成两张显示卡分别连接");
            boolean event=display&&(hide||modes.get(id)==2);
            if(display&&!event)visual.addAll(branch);
            else{
                requireEventPath(n,rootId,nodes,parents);
                actual.addAll(branch);
                if(behaviorOutput){
                    var action=ExternalTimedPlayerBehavior.read(identity("reality:external-rule:"+boardId),n,definitions,used);
                    n.addProperty("effect","player_behavior");n.add("behaviorOutput",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(action));
                }
                if(display){
                    long duration=ExternalPlayerViewCompiler.eventDuration(n);
                    var action=new CanvasPlayerDisplayAction(identity("reality:external-rule:"+boardId),id,ExternalPlayerViewCompiler.display(n,definitions,used,assets,boardId),duration);
                    n.addProperty("effect","player_display");n.add("displayAction",com.reality.common.creator.schema.CreatorJson.JSON.toJsonTree(action));
                }
            }
        }
        var all=new HashSet<>(visual);all.addAll(actual);all.addAll(controls);if(objects.program()!=null)all.add(rootId);if(all.size()!=nodes.size())throw new IllegalArgumentException("玩家画板含没有输出的卡片；请连接效果或移除未使用分支");
        CanvasPlayerView view=null;ExternalRule rule=null;
        CanvasPlayerBehavior behavior=null;
        if(!controls.isEmpty()){
            var behaviorState=state.deepCopy();var b=ExternalPlayerObjects.board(behaviorState,boardId);filter(b,controls);
            for(var raw:b.getAsJsonArray("nodes"))if(text(raw.getAsJsonObject(),"type","").equals("object"))raw.getAsJsonObject().add("props",new JsonObject());
            var compiled=ExternalPlayerBehaviorCompiler.compile(behaviorState,boardId);behavior=compiled.behavior();used.addAll(compiled.definitions());
        }
        if(!visual.isEmpty()){var viewState=state.deepCopy();var v=ExternalPlayerObjects.board(viewState,boardId);filter(v,visual);var compiled=ExternalPlayerViewCompiler.compile(viewState,boardId,assets);view=compiled.view();used.addAll(compiled.definitions());}
        if(!actual.isEmpty()){
            // Validate root appearance even when every display is event-driven.
            if(root.has("props")&&!root.getAsJsonObject("props").isEmpty()){
                ExternalPlayerSkinAssets.validate(root.getAsJsonObject("props"));
            }
            filter(board,actual);root.add("props",new JsonObject());var compiled=ExternalRuleFlowCompiler.compile(studio,board);rule=compiled.rule();used.addAll(compiled.definitions());
        }
        if(objects.program()!=null){
            used.addAll(objects.definitions());
            if(rule==null){var id=identity("reality:external-rule:"+boardId);String name=text(board,"name","玩家规则");rule=new ExternalRule(id,name,flag(board,"enabled",true),"tick",20,"*","all",new ItemBlueprint(id,name,"minecraft:paper","",ItemBlueprint.Capabilities.empty())).forPlayer(ExternalPlayerIdentity.read(root));}
            rule=rule.withPlayerObjects(objects.program());
        }
        return new Result(rule,view,behavior,List.copyOf(used),prepared);
    }
    private static boolean eventGate(JsonObject n){
        if(text(n,"type","").equals("function"))return true;
        if(!text(n,"type","").equals("trigger"))return false;
        if(n.has("events")||!Set.of("change","sustain").contains(text(n,"event","")))return true;
        return n.has("mounts")&&n.getAsJsonObject("mounts").has("timer")&&flag(n.getAsJsonObject("mounts").getAsJsonObject("timer"),"enabled",false);
    }
    /** Report the unguarded branch, not the existence of triggers elsewhere on the board. */
    private static void requireEventPath(JsonObject output,String root,Map<String,JsonObject> nodes,Map<String,List<String>> parents){
        var seen=new HashSet<String>();var todo=new ArrayDeque<List<String>>();todo.add(List.of(text(output,"id","")));
        while(!todo.isEmpty()){
            var path=todo.remove();String id=path.getLast();if(!seen.add(id))continue;var current=nodes.get(id);
            if(text(current,"type","").equals("trigger")||text(current,"type","").equals("function")&&text(current,"ability","").equals("tick"))continue;
            if(id.equals(root)){
                var labels=new ArrayList<String>();for(String part:path.reversed()){
                    var node=nodes.get(part);String label=text(node,"name",text(node,"type","卡片"));
                    if(text(node,"effect","").equals("status"))label+="（"+text(node,"text","状态")+"）";labels.add(label);
                }
                throw new IllegalArgumentException("这条分支没有经过触发卡："+String.join(" → ",labels)+"。其他分支的触发卡不会触发它；请在这条连线上明确触发方式。");
            }
            for(String parent:parents.getOrDefault(id,List.of())){var next=new ArrayList<>(path);next.add(parent);todo.add(next);}
        }
    }
    private static Set<String> ancestors(String id,Map<String,List<String>> parents){var found=new LinkedHashSet<String>();var todo=new ArrayDeque<String>();todo.add(id);while(!todo.isEmpty()){var at=todo.remove();if(found.add(at))todo.addAll(parents.getOrDefault(at,List.of()));}return found;}

    private static void filter(JsonObject board,Set<String> keep){board.getAsJsonArray("nodes").asList().removeIf(n->!keep.contains(text(n.getAsJsonObject(),"id","")));board.getAsJsonArray("edges").asList().removeIf(e->!keep.contains(text(e.getAsJsonObject(),"from",""))||!keep.contains(text(e.getAsJsonObject(),"to","")));}
    private ExternalPlayerRuleCompiler(){}
}
