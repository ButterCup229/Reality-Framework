package com.reality.common.creator.authoring;
import com.reality.common.creator.assets.AssetBundle;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.appearance.YsmSkin;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.player.CanvasPlayerView;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasTimeWindow;

import com.google.gson.*;
import com.reality.core.variable.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Compiles conditional display graphs separately from gameplay output transactions. */
public final class ExternalPlayerViewCompiler {
    public record Result(CanvasPlayerView view,List<VariableDefinition> definitions){}
    public static boolean applies(JsonObject state,String boardId){var board=find(state,boardId);return board.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).anyMatch(n->text(n,"type","").equals("effect")&&(Set.of("glow","value","hide").contains(text(n,"effect",""))||randomSkin(n))||text(n,"type","").equals("object")&&text(n,"kind","").equals("player")&&n.has("props")&&randomSkin(n.getAsJsonObject("props")));}
    private static boolean randomSkin(JsonObject n){return Set.of("online_random","fixed_player","ysm").contains(text(n,"skinSource",""))||ExternalPlayerSkinAssets.custom(n);}
    static boolean displayNode(JsonObject n){return text(n,"type","").equals("effect")&&(Set.of("glow","value","hide").contains(text(n,"effect",""))||text(n,"effect","").equals("appearance")&&randomSkin(n));}
    static boolean refreshTrigger(JsonObject n){
        if(!n.has("events"))return Set.of("change","sustain").contains(text(n,"event",""));
        var events=n.getAsJsonArray("events");
        return events.size()==1&&Set.of("change","sustain").contains(events.get(0).getAsString());
    }
    private static CanvasPlayerView.HideTarget hideTarget(JsonObject node,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        return switch(text(node,"hideTargetMode","target")){
            case "target" -> null;
            case "player" -> new CanvasPlayerView.HideTarget(text(node,"hidePlayer",""),null);
            case "value" -> {
                var ref=input(node,"target","hideVariable",definitions,used);
                if(ref.source()!=VariableDomain.PLAYER)throw new IllegalArgumentException("实体隐藏的目标数值须来自玩家");
                yield new CanvasPlayerView.HideTarget("",ref.key());
            }
            default -> throw new IllegalArgumentException("未知的实体隐藏目标");
        };
    }
    private static CanvasPlayerView.ViewerCheck visibleWhen(JsonObject node,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        if(!node.has("hideViewerCheck"))return null;
        var group=node.getAsJsonObject("hideViewerCheck");
        var rows=group.getAsJsonArray("conditions");
        if(rows==null)throw new IllegalArgumentException("可见者条件缺少列表");
        if(rows.isEmpty())return null;
        String mode=text(group,"mode","all");
        if(!Set.of("all","any").contains(mode)||rows.size()>32)throw new IllegalArgumentException("可见者条件组合无效");
        var check=group.deepCopy();check.addProperty("type","check");check.addProperty("priority",0);
        var parsed=eventNode(check,definitions,used);
        return new CanvasPlayerView.ViewerCheck(parsed.tests(),parsed.all());
    }
    static long eventDuration(JsonObject node){
        String mode=text(node,"effect","").equals("hide")?text(node,"hideMode","condition"):"";
        if(text(node,"effect","").equals("hide")&&!Set.of("condition","timed","permanent").contains(mode))throw new IllegalArgumentException("未知的实体隐藏持续方式");
        if(mode.equals("permanent"))return 0;
        long ticks=ExternalFunctions.integer(node,"displayTicks",200);
        if(mode.equals("timed")&&ticks<=0)throw new IllegalArgumentException("触发后计时需要正整数 tick");
        return ticks;
    }
    static CanvasPlayerView.Display display(JsonObject n,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){return display(n,definitions,used,Map.of(),"");}
    static CanvasPlayerView.Display display(JsonObject n,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used,Map<AssetBundle.Reference,VisualAssetReference> assets,String board){
        if(!displayNode(n)||!text(n,"target","").equals("target"))throw new IllegalArgumentException("玩家显示效果作用于目标玩家；事件流程中的目标就是本次规则玩家");
        String kind=text(n,"effect",""),variable=null,label="";
        if(kind.equals("value")){var ref=input(n,"target","ref",definitions,used);if(ref.source()!=VariableDomain.PLAYER)throw new IllegalArgumentException("显示数值须来自目标玩家");variable=ref.key();label=definitions.values().stream().filter(d->d.id().toString().equals(ref.key())).findFirst().orElseThrow().displayName();}
        String color=text(n,"color","#ffffff");if(!color.matches("#[0-9a-fA-F]{6}")||!Set.of("observer","all").contains(text(n,"audience","observer")))throw new IllegalArgumentException("显示颜色或观看者选项无效");
        return kind.equals("appearance")?skin(n,assets,board,text(n,"id","")):new CanvasPlayerView.Display(kind,variable,label,kind.equals("hide")||flag(n,"enabled",true),kind.equals("hide")?0xffffff:Integer.parseInt(color.substring(1),16),text(n,"range","loaded"),n.has("distance")?n.get("distance").getAsDouble():32,flag(n,"requireSight",false),null,kind.equals("hide")?hideTarget(n,definitions,used):null,kind.equals("hide")?visibleWhen(n,definitions,used):null);
    }
    private static CanvasPlayerView.Display skin(JsonObject n,Map<AssetBundle.Reference,VisualAssetReference> assets,String board,String node){
        if(!text(n,"skinSource","").equals("fixed_player")&&!text(n,"skinPlayer","").isEmpty())throw new IllegalArgumentException("皮肤来源玩家只能用于指定玩家皮肤");
        if(text(n,"skinSource","").equals("fixed_player")){
            var props=new JsonObject();for(String key:List.of("skinSource","skinPlayer","textureAsset","skinModel","ysmModel","ysmTexture","modelAsset","visualScale","rotationX","rotationY","rotationZ"))if(n.has(key))props.add(key,n.get(key));
            ExternalPlayerSkinAssets.validate(props);
            if(!text(n,"range","loaded").equals("loaded")||flag(n,"requireSight",false))throw new IllegalArgumentException("指定玩家皮肤请用前置检查或范围卡决定观看资格");
            return new CanvasPlayerView.Display("skin",null,"",flag(n,"enabled",true),0xffffff,"loaded",0,false,new CanvasPlayerView.Skin(false,false,"original",null,null,null,text(n,"skinPlayer","")));
        }
        if(text(n,"skinSource","").equals("ysm")){
            var props=new JsonObject();for(String key:List.of("skinSource","ysmModel","ysmTexture","textureAsset","skinModel","modelAsset","rotationX","rotationY","rotationZ","visualScale"))if(n.has(key))props.add(key,n.get(key));
            ExternalPlayerSkinAssets.validate(props);
            if(!text(n,"range","loaded").equals("loaded")||flag(n,"requireSight",false))throw new IllegalArgumentException("YSM 外观请用前置检查／范围卡决定观看资格");
            return new CanvasPlayerView.Display("skin",null,"",flag(n,"enabled",true),0xffffff,"loaded",0,false,new CanvasPlayerView.Skin(false,false,"original",null,null,new YsmSkin(text(n,"ysmModel",""),text(n,"ysmTexture","default"))));
        }
        if(!text(n,"range","loaded").equals("loaded")||flag(n,"requireSight",false))throw new IllegalArgumentException("随机皮肤请用前置检查／范围卡决定资格，皮肤效果本身不使用视锥或遮挡开关");
        return new CanvasPlayerView.Display("skin",null,"",flag(n,"enabled",true),0xffffff,"loaded",0,false,ExternalPlayerSkinAssets.custom(n)?new CanvasPlayerView.Skin(false,false,"original",ExternalPlayerSkinAssets.resolve(assets,board,node,n),text(n,"skinModel","wide")):new CanvasPlayerView.Skin(flag(n,"skinExcludeSelf",true),flag(n,"skinAvoidRepeat",true),text(n,"skinFallback","keep")));
    }
    private static void validateProps(JsonObject props){
        ExternalPlayerSkinAssets.validate(props);
    }
    private static JsonObject find(JsonObject state,String boardId){JsonObject found=null;for(var raw:state.getAsJsonObject("privateContent").getAsJsonObject("studio").getAsJsonObject("canvas").getAsJsonArray("boards")){var board=raw.getAsJsonObject();if(boardId.equals(text(board,"id",""))){if(found!=null)throw new IllegalArgumentException("重复画板身份");found=board;}}if(found==null)throw new IllegalArgumentException("找不到玩家显示画板");return found;}
    public static Result compile(JsonObject state,String boardId){return compile(state,boardId,ExternalPlayerSkinAssets.prepare(state,boardId));}
    static Result compile(JsonObject state,String boardId,Map<AssetBundle.Reference,VisualAssetReference> assets){
        state=ExternalCheckIdentity.materialize(state);var board=find(state,boardId);if(board.has("values")&&!board.getAsJsonObject("values").isEmpty())throw new IllegalArgumentException("玩家显示只读，不会初始化画板数值");var definitions=definitions(state.getAsJsonObject("privateContent").getAsJsonObject("studio"));var used=new LinkedHashSet<VariableDefinition>();var nodes=new LinkedHashMap<String,JsonObject>();var outputs=new HashMap<String,List<JsonObject>>();var degree=new HashMap<String,Integer>();String root=null;
        for(var raw:board.getAsJsonArray("nodes")){var n=raw.getAsJsonObject();String id=text(n,"id","");if(id.isBlank()||nodes.put(id,n)!=null)throw new IllegalArgumentException("卡片身份无效");degree.put(id,0);if(text(n,"type","").equals("object")){if(root!=null||!text(n,"kind","").equals("player"))throw new IllegalArgumentException("玩家显示需要一个玩家主卡");root=id;if(n.has("values")&&!n.getAsJsonObject("values").isEmpty())throw new IllegalArgumentException("显示主卡初始化配置尚未接通，不会忽略这些内容");if(n.has("props")&&!n.getAsJsonObject("props").isEmpty())validateProps(n.getAsJsonObject("props"));}}
        if(root==null||nodes.size()>256||board.getAsJsonArray("edges").size()>1024)throw new IllegalArgumentException("玩家显示画板容量或主卡无效");
        if(nodes.get(root).has("slots")&&!nodes.get(root).getAsJsonArray("slots").isEmpty())throw new IllegalArgumentException("玩家显示主卡不能配置容器内容");
        var unique=new HashSet<String>();for(var raw:board.getAsJsonArray("edges")){var e=raw.getAsJsonObject();String from=text(e,"from",""),to=text(e,"to",""),port=text(e,"port","");if(!nodes.containsKey(from)||!nodes.containsKey(to)||!unique.add(from+"/"+to+"/"+port)||flag(e,"mount",false))throw new IllegalArgumentException("玩家显示连线无效");String type=text(nodes.get(from),"type","");if(!(Set.of("check","range").contains(type)?Set.of("yes","no").contains(port):port.equals("next"))||type.equals("effect"))throw new IllegalArgumentException("玩家显示出口无效");outputs.computeIfAbsent(from,k->new ArrayList<>()).add(e);degree.merge(to,1,Integer::sum);}
        if(degree.get(root)!=0||degree.values().stream().filter(v->v==0).count()!=1)throw new IllegalArgumentException("玩家显示需要唯一相连入口");var queue=new ArrayDeque<String>();queue.add(root);var order=new ArrayList<String>();while(!queue.isEmpty()){String id=queue.remove();order.add(id);for(var e:outputs.getOrDefault(id,List.of()))if(degree.merge(text(e,"to",""),-1,Integer::sum)==0)queue.add(text(e,"to",""));}if(order.size()!=nodes.size())throw new IllegalArgumentException("玩家显示不能有循环");
        var indexes=new HashMap<String,Integer>();for(int i=0;i<order.size();i++)indexes.put(order.get(i),i);var compiled=new ArrayList<CanvasPlayerView.Node>();boolean hasDisplay=false;
        for(String id:order){var n=nodes.get(id);String type=text(n,"type","");CanvasPlayerView.Display display=null;CanvasEventProgram.Node parsed;CanvasTimeWindow window=null;
            if(type.equals("effect")){
                String kind=text(n,"effect","");if(!(Set.of("glow","value","hide").contains(kind)||kind.equals("appearance")&&randomSkin(n))||!text(n,"target","").equals("target"))throw new IllegalArgumentException("此玩家显示流程只输出目标玩家的隐藏／发光／数值／皮肤；实际数值或药水输出请保留独立事件流程");
                display=display(n,definitions,used,assets,boardId);hasDisplay=true;parsed=new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of());
            }else if(type.equals("object")||type.equals("trigger")){
                if(type.equals("object")&&n.has("props")&&randomSkin(n.getAsJsonObject("props"))){display=skin(n.getAsJsonObject("props"),assets,boardId,id);hasDisplay=true;}
                parsed=new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of());
                if(type.equals("trigger")){
                    if(!refreshTrigger(n))throw new IllegalArgumentException("条件显示实时更新，请选择单个数值改变或持续检查事件");
                    var mounts=n.has("mounts")?ExternalItemEventCompiler.parseMounts(n.getAsJsonObject("mounts")):null;
                    if(mounts!=null){
                        if(n.getAsJsonObject("mounts").has("budget")||mounts.timer()!=null&&mounts.timer().enabled()||mounts.spatialTransition())throw new IllegalArgumentException("条件显示支持每日时段与范围内检查；次数限制、延迟或空间转换需要事件流程");
                        window=mounts.timeWindow();
                        if(mounts.range()!=null&&mounts.range().enabled())parsed=new CanvasEventProgram.Node(List.of(),true,Integer.MIN_VALUE,null,List.of(),mounts.range().region());
                    }
                }
            }else if(Set.of("check","range").contains(type))parsed=eventNode(n,definitions,used);
            else throw new IllegalArgumentException("玩家显示尚未接通卡片："+type);
            var edges=outputs.getOrDefault(id,List.of()).stream().map(e->new CanvasItemProgram.Edge(indexes.get(text(e,"to","")),text(e,"port","").equals("next")||text(e,"port","").equals("yes"))).toList();compiled.add(new CanvasPlayerView.Node(parsed.tests(),parsed.all(),parsed.priority(),parsed.region(),display,edges,id,window));
        }
        if(!hasDisplay)throw new IllegalArgumentException("没有玩家显示输出");var view=new CanvasPlayerView(identity("reality:external-rule:"+boardId),text(board,"name","玩家显示"),flag(board,"enabled",true),compiled).forPlayer(ExternalPlayerIdentity.read(nodes.get(root)));
        for(var ref:view.references())if(ref.source()!=VariableDomain.WORLD&&(ref.source()!=VariableDomain.PLAYER||ref.role()!=StudioDataInput.Role.TARGET&&ref.role()!=StudioDataInput.Role.OBSERVER))throw new IllegalArgumentException("条件显示只读取观看者、目标玩家和世界；不存在历史发起者");
        for(var node:view.nodes())if(node.region()!=null){var region=node.region();if(!Set.of("observer","target").contains(region.subject())||region.shape().equals("sphere")&&!Set.of("observer","target","fixed").contains(region.origin()))throw new IllegalArgumentException("条件显示范围只能引用观看者或目标位置");}
        return new Result(view,List.copyOf(used));
    }
    private ExternalPlayerViewCompiler(){}
}
