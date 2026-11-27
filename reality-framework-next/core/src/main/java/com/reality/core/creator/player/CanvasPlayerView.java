package com.reality.core.creator.player;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.appearance.YsmSkin;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTimeWindow;

import com.reality.core.id.VariableId;
import java.util.*;

/** Read-only observer/target projection. No variable writes, events or hidden inputs in output. */
public record CanvasPlayerView(UUID id,String name,boolean enabled,List<Node> nodes, String playerId){
    public CanvasPlayerView(UUID id,String name,boolean enabled,List<Node> nodes) { this(id,name,enabled,nodes,""); }
    public CanvasPlayerView forPlayer(String value) { return new CanvasPlayerView(id,name,enabled,nodes,value); }
    public boolean matchesPlayer(UUID player, String username) { return PlayerIdentity.matches(playerId,player,username); }
    public record Skin(boolean excludeSelf,boolean avoidRepeat,String fallback,VisualAssetReference asset,String model,YsmSkin ysm,String playerId){
        public Skin(boolean excludeSelf,boolean avoidRepeat,String fallback,VisualAssetReference asset,String model,YsmSkin ysm){this(excludeSelf,avoidRepeat,fallback,asset,model,ysm,"");}
        public Skin(boolean excludeSelf,boolean avoidRepeat,String fallback,VisualAssetReference asset,String model){this(excludeSelf,avoidRepeat,fallback,asset,model,null);}
        public Skin(boolean excludeSelf,boolean avoidRepeat,String fallback){this(excludeSelf,avoidRepeat,fallback,null,null);}
        public Skin{
            playerId=PlayerIdentity.normalize(playerId);
            if(!playerId.isEmpty()&&(asset!=null||ysm!=null||model!=null||excludeSelf||avoidRepeat||!"original".equals(fallback)))throw new IllegalArgumentException("指定玩家皮肤不能混用随机皮肤、图片或 YSM");
            if(ysm!=null&&(asset!=null||model!=null||excludeSelf||avoidRepeat||!"original".equals(fallback)))throw new IllegalArgumentException("YSM 外观不能混用随机皮肤或图片素材");
            if(!Set.of("keep","original").contains(fallback))throw new IllegalArgumentException("随机皮肤回退配置无效");
            if(asset==null){if(model!=null)throw new IllegalArgumentException("皮肤臂型缺少自定义素材");}
            else if(!VisualAssetReference.PLAYER_SKIN.equals(asset.category())||!Set.of("wide","slim").contains(model))throw new IllegalArgumentException("自定义皮肤素材或臂型无效");
        }
    }
    public record HideTarget(String playerId,String variable){
        public HideTarget{
            playerId=PlayerIdentity.normalize(playerId);
            if(variable!=null)variable=VariableId.parse(variable).toString();
            if(playerId.isEmpty()==(variable==null))throw new IllegalArgumentException("请为实体隐藏指定一名玩家或一个玩家数值");
        }
        public StudioDataInput binding(){
            return variable==null?null:StudioDataInput.variable(new StudioDataInput.Subject(com.reality.core.variable.VariableDomain.PLAYER,StudioDataInput.Role.TARGET),variable);
        }
    }
    /** Checks the player looking at the target. Each viewer gets an independent result. */
    public record ViewerCheck(List<CanvasItemProgram.Test> tests,boolean all){
        public ViewerCheck{
            tests=List.copyOf(tests);
            if(tests.isEmpty()||tests.size()>32)throw new IllegalArgumentException("可见者条件需要 1 至 32 项");
            for(var test:tests){
                requireViewerVariable(test.left());
                if(test.right().kind()!=StudioDataInput.Kind.CONSTANT)requireViewerVariable(test.right());
            }
        }
        private static void requireViewerVariable(StudioDataInput input){
            if(input.kind()!=StudioDataInput.Kind.VARIABLE||input.role()!=StudioDataInput.Role.OBSERVER||
                    input.source()!=com.reality.core.variable.VariableDomain.PLAYER)throw new IllegalArgumentException("可见者条件只能读取观看者的玩家数值");
        }
    }
    public record Display(String kind,String variable,String label,boolean enabled,int color,String range,double distance,boolean requireSight,Skin skin,HideTarget hideTarget,ViewerCheck visibleWhen){
        public Display(String kind,String variable,String label,boolean enabled,int color,String range,double distance,boolean requireSight,Skin skin,HideTarget hideTarget){this(kind,variable,label,enabled,color,range,distance,requireSight,skin,hideTarget,null);}
        public Display(String kind,String variable,String label,boolean enabled,int color,String range,double distance,boolean requireSight,Skin skin){this(kind,variable,label,enabled,color,range,distance,requireSight,skin,null);}
        public Display(String kind,String variable,String label,boolean enabled,int color,String range,double distance,boolean requireSight){this(kind,variable,label,enabled,color,range,distance,requireSight,null);}
        public List<StudioDataInput> visibilityReferences(){
            var refs=new ArrayList<StudioDataInput>(2);
            if(hideTarget!=null&&hideTarget.variable()!=null)refs.add(hideTarget.binding());
            if(visibleWhen!=null)for(var test:visibleWhen.tests()){
                refs.addAll(test.left().references());refs.addAll(test.right().references());
            }
            return List.copyOf(refs);
        }
        public boolean viewerCanSee(StudioDataInput.Context context){
            return visibleWhen!=null&&Boolean.TRUE.equals(CanvasItemProgram.test(visibleWhen.tests(),visibleWhen.all(),context));
        }
        public Display{
            if(visibleWhen!=null&&!"hide".equals(kind))throw new IllegalArgumentException("可见者条件只适用于实体隐藏");
            if(hideTarget!=null&&!"hide".equals(kind))throw new IllegalArgumentException("只有实体隐藏可以指定隐藏目标");if(kind==null||range==null||!Set.of("glow","value","skin","hide").contains(kind)||!Set.of("view","loaded","distance").contains(range)||!Double.isFinite(distance)||distance<0||color<0||color>0xffffff||label==null||label.length()>128)throw new IllegalArgumentException("玩家显示配置无效");if(kind.equals("value"))variable=VariableId.parse(variable).toString();else if(variable!=null)throw new IllegalArgumentException("非数值显示不引用数值");if(kind.equals("skin")!=(skin!=null)||skin!=null&&(!range.equals("loaded")||requireSight))throw new IllegalArgumentException("皮肤策略与显示类型或范围不匹配");}
    }
    public record Node(List<CanvasItemProgram.Test> tests,boolean all,int priority,CanvasRegion region,Display display,List<CanvasItemProgram.Edge> outputs,String key,CanvasTimeWindow timeWindow){
        public Node(List<CanvasItemProgram.Test> tests,boolean all,int priority,CanvasRegion region,Display display,List<CanvasItemProgram.Edge> outputs,String key){this(tests,all,priority,region,display,outputs,key,null);}
        public Node(List<CanvasItemProgram.Test> tests,boolean all,int priority,CanvasRegion region,Display display,List<CanvasItemProgram.Edge> outputs){this(tests,all,priority,region,display,outputs,null);}
        public Node{
        if(key!=null&&(key.isBlank()||key.length()>256))throw new IllegalArgumentException("玩家显示卡片身份无效");
        tests=List.copyOf(tests);outputs=List.copyOf(outputs);
        if(tests.size()>32||region!=null&&!tests.isEmpty()||timeWindow!=null&&(!tests.isEmpty()||display!=null)||display!=null&&(!tests.isEmpty()||region!=null||!display.kind().equals("skin")&&!outputs.isEmpty()))throw new IllegalArgumentException("玩家显示节点配置无效");
        if(region!=null&&(!Set.of("observer","target").contains(region.subject())||region.shape().equals("sphere")&&!Set.of("observer","target","fixed").contains(region.origin())))throw new IllegalArgumentException("玩家显示范围不允许虚构使用者或自身");
        for(var test:tests){validate(test.left());validate(test.right());}
    }}
    public record Output(Display display,int priority,String source){}
    public CanvasPlayerView{
        playerId = PlayerIdentity.normalize(playerId);
        Objects.requireNonNull(id);if(name==null||name.isBlank()||name.length()>128||nodes==null||nodes.isEmpty()||nodes.size()>256)throw new IllegalArgumentException("玩家显示流程无效");nodes=List.copyOf(nodes);
        int edges=0;boolean[] reached=new boolean[nodes.size()];reached[0]=true;var keys=new HashSet<String>();
        for(int i=0;i<nodes.size();i++){
            if(nodes.get(i).key()!=null&&!keys.add(nodes.get(i).key()))throw new IllegalArgumentException("重复玩家显示卡片身份");
            if(!reached[i])throw new IllegalArgumentException("玩家显示含未连接节点");
            var unique=new HashSet<CanvasItemProgram.Edge>();for(var edge:nodes.get(i).outputs()){
                if(edge.target()<=i||edge.target()>=nodes.size()||!unique.add(edge)||++edges>1024)throw new IllegalArgumentException("玩家显示连线无效");reached[edge.target()]=true;
            }
        }
    }
    private static void validate(StudioDataInput input){for(var ref:input.references()){
        if((ref.kind()!=StudioDataInput.Kind.VARIABLE&&!PlayerIdentity.input(ref)&&!CanvasPlayerObjects.input(ref))||ref.source()!=com.reality.core.variable.VariableDomain.WORLD&&(ref.source()!=com.reality.core.variable.VariableDomain.PLAYER||ref.role()!=StudioDataInput.Role.OBSERVER&&ref.role()!=StudioDataInput.Role.TARGET))throw new IllegalArgumentException("玩家显示只读取观看者、目标玩家和世界的自定义数值");
        if(ref.kind()==StudioDataInput.Kind.VARIABLE&&!ref.key().equals(VariableId.parse(ref.key()).toString()))throw new IllegalArgumentException("玩家显示数值引用必须规范化");
    }}
    public CanvasPlayerView enabled(boolean value){return new CanvasPlayerView(id,name,value,nodes,playerId);}
    public List<StudioDataInput> references(){
        var result=new LinkedHashSet<StudioDataInput>();
        for(var node:nodes){
            for(var t:node.tests()){result.addAll(t.left().references());result.addAll(t.right().references());}
            var display=node.display();if(display==null)continue;
            if(display.kind().equals("value"))result.add(StudioDataInput.variable(new StudioDataInput.Subject(com.reality.core.variable.VariableDomain.PLAYER,StudioDataInput.Role.TARGET),display.variable()));
            result.addAll(display.visibilityReferences());
        }
        return List.copyOf(result);
    }
    public List<Output> evaluate(StudioDataInput.Context context){
        if(nodes.stream().anyMatch(n->n.timeWindow()!=null))throw new IllegalArgumentException("玩家显示时段需要实际世界日内时钟");
        return evaluate(context,0);
    }
    public List<Output> evaluate(StudioDataInput.Context context,long worldDayTime){
        if(!enabled)return List.of();var values=new int[nodes.size()];Arrays.fill(values,Integer.MIN_VALUE);values[0]=-1;var result=new ArrayList<Output>();
        for(int i=0;i<nodes.size();i++){if(values[i]==Integer.MIN_VALUE)continue;var node=nodes.get(i);if(node.timeWindow()!=null&&!node.timeWindow().contains(worldDayTime))continue;if(node.display()!=null){result.add(new Output(node.display(),values[i],id+"/"+(node.key()==null?i:node.key())));if(!node.display().kind().equals("skin"))continue;}
            Boolean yes=node.region()!=null?node.region().contains(context):CanvasItemProgram.test(node.tests(),node.all(),context);if(yes==null)continue;int priority=node.priority()==Integer.MIN_VALUE?values[i]:node.priority();
            for(var edge:node.outputs())if(edge.yes()==yes)values[edge.target()]=Math.max(values[edge.target()],priority);
        }return List.copyOf(result);
    }
}
