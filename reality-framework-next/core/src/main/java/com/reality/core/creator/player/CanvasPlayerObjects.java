package com.reality.core.creator.player;

import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasItemProgram;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Actual player forms, independent of observer-only appearance. No effects run during selection. */
public record CanvasPlayerObjects(UUID flow,List<Node> nodes) {
    public static final String PREFIX="player_form:";
    public static final Set<String> EXPANDED_ATTRIBUTES=Set.of("jump_strength","step_height","gravity","safe_fall_distance","fall_damage_multiplier","sneaking_speed","oxygen_bonus","submerged_mining_speed","water_movement_efficiency","burning_time","explosion_knockback_resistance");
    public static final Set<String> ATTRIBUTES;
    static {
        var attributes=new HashSet<>(Set.of("max_health","attack_damage","attack_speed","armor","armor_toughness","knockback_resistance","entity_interaction_range","block_interaction_range","movement_speed","block_break_speed"));
        attributes.addAll(EXPANDED_ATTRIBUTES);ATTRIBUTES=Set.copyOf(attributes);
    }
    /** New controls match the actual 1.21.1 attribute ranges; old saved baselines retain their contract. */
    public static boolean validAttribute(String key,double value) {
        if(!ATTRIBUTES.contains(key)||!Double.isFinite(value))return false;
        if(key.equals("gravity"))return value>=-1&&value<=1;
        if(value<0||key.equals("max_health")&&value<1)return false;
        return value<=switch(key){
            case "jump_strength"->32;case "step_height"->10;case "safe_fall_distance","oxygen_bonus","burning_time"->1024;
            case "fall_damage_multiplier"->100;case "submerged_mining_speed"->20;
            case "sneaking_speed","water_movement_efficiency","explosion_knockback_resistance"->1;
            default->Double.MAX_VALUE;
        };
    }
    public boolean expandedAttributes(){return nodes.stream().flatMap(n->n.attributes().keySet().stream()).anyMatch(EXPANDED_ATTRIBUTES::contains);}
    public record Node(UUID id,boolean object,List<CanvasItemProgram.Test> tests,boolean all,int priority,
                       CanvasRegion region,List<CanvasItemProgram.Edge> outputs,Map<String,Double> attributes){
        public Node {
            Objects.requireNonNull(id);tests=List.copyOf(tests);outputs=List.copyOf(outputs);attributes=Map.copyOf(attributes);
            if(attributes.entrySet().stream().anyMatch(e->!validAttribute(e.getKey(),e.getValue()))||tests.size()>32||!object&&!attributes.isEmpty())
                throw new IllegalArgumentException("玩家属性无效：数值须在支持范围内且有限；最大生命至少为 1，重力范围 -1～1，其余属性非负");
        }
    }
    public CanvasPlayerObjects {
        Objects.requireNonNull(flow);nodes=List.copyOf(nodes);
        if(nodes.isEmpty()||nodes.size()>256||!nodes.getFirst().object()||!nodes.getFirst().id().equals(flow))throw new IllegalArgumentException("玩家对象入口无效");
        var ids=new HashSet<UUID>();int count=0;
        for(int i=0;i<nodes.size();i++){
            var n=nodes.get(i);if(!ids.add(n.id()))throw new IllegalArgumentException("玩家对象身份重复");
            for(var e:n.outputs())if(e.target()<=i||e.target()>=nodes.size()||++count>1024)throw new IllegalArgumentException("玩家对象连线无效");
            for(var t:n.tests())for(var input:List.of(t.left(),t.right()))for(var ref:input.references())
                if(ref.kind()!=StudioDataInput.Kind.VARIABLE&&!PlayerIdentity.input(ref)||ref.source()!=VariableDomain.WORLD&&(ref.source()!=VariableDomain.PLAYER||!Set.of(StudioDataInput.Role.DEFAULT,StudioDataInput.Role.ACTOR).contains(ref.subject().role())))
                    throw new IllegalArgumentException("实际玩家形态只检查该玩家与世界；观察者条件请连接皮肤显示效果");
            if(n.region()!=null&&(!n.region().subject().equals("actor")||n.region().shape().equals("sphere")&&!Set.of("actor","fixed").contains(n.region().origin())))throw new IllegalArgumentException("玩家形态范围只检查实际玩家的位置");
        }
    }
    public record Selection(UUID node,int priority,Map<String,Double> attributes){}
    public Selection select(StudioDataInput.Context input,UUID saved){
        int start=0;for(int i=0;i<nodes.size();i++)if(nodes.get(i).object()&&nodes.get(i).id().equals(saved))start=i;
        int[] priorities=new int[nodes.size()];Arrays.fill(priorities,Integer.MIN_VALUE);priorities[start]=-1;
        Node selected=null;int highest=Integer.MIN_VALUE;boolean conflict=false;
        for(int i=start;i<nodes.size();i++){
            int priority=priorities[i];if(priority==Integer.MIN_VALUE)continue;var n=nodes.get(i);Boolean yes=true;
            if(n.object()){
                if(priority>highest){selected=n;highest=priority;conflict=false;}
                else if(priority==highest&&!n.id().equals(selected.id()))conflict=true;
            }else{yes=n.region()==null?CanvasItemProgram.test(n.tests(),n.all(),input):n.region().contains(input);priority=n.priority();}
            if(yes==null)continue;
            for(var edge:n.outputs())if(n.object()||edge.yes()==yes)priorities[edge.target()]=Math.max(priorities[edge.target()],priority);
        }
        return selected==null||conflict?new Selection(null,highest,Map.of()):new Selection(selected.id(),highest,selected.attributes());
    }
    public List<StudioDataInput> references(){var refs=new LinkedHashSet<StudioDataInput>();for(var n:nodes)for(var t:n.tests()){refs.addAll(t.left().references());refs.addAll(t.right().references());}return List.copyOf(refs);}
    public String key(UUID node){return PREFIX+flow+":"+node;}
    public static CanvasObjectStage parse(String key){if(key==null||!key.startsWith(PREFIX))throw new IllegalArgumentException("玩家形态引用无效");return CanvasObjectStage.parse(CanvasObjectStage.PREFIX+key.substring(PREFIX.length()));}
    public static boolean input(StudioDataInput input){if(input.kind()!=StudioDataInput.Kind.BUILTIN||!input.key().startsWith(PREFIX))return false;parse(input.key());return input.source()==VariableDomain.PLAYER;}
}
