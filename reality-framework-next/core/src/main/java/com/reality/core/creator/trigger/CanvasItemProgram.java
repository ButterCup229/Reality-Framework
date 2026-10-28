package com.reality.core.creator.trigger;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.content.CanvasObjectStage;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.content.ObjectText;
import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Immutable compiled canvas. Coordinates never affect execution. No events run during resolution. */
public record CanvasItemProgram(List<Node> nodes, Stages stages) {
    public CanvasItemProgram(List<Node> nodes){this(nodes,null);}
    public record Stages(VariableDomain domain,List<UUID> entries){
        public Stages {Objects.requireNonNull(domain);entries=List.copyOf(entries);if(!Set.of(VariableDomain.ITEM,VariableDomain.BLOCK,VariableDomain.ENTITY).contains(domain)||entries.isEmpty()||new HashSet<>(entries).size()!=entries.size())throw new IllegalArgumentException("对象事件阶段无效");}
    }
    public record Test(StudioDataInput left, String operator, StudioDataInput right) {
        public Test { Objects.requireNonNull(left);Objects.requireNonNull(right);
            if(!Set.of("<","<=",">",">=","==","!=","has","missing").contains(operator))throw new IllegalArgumentException("未知比较方式"); }
        boolean matches(StudioDataInput.Context input) {
            var a=left.read(input);if(operator.equals("has"))return a.isPresent();
            if(operator.equals("missing"))return a.isEmpty();var b=right.read(input);
            if(a.isEmpty()||b.isEmpty())return false;
            double x=a.getAsDouble(),y=b.getAsDouble();return switch(operator){case "<"->x<y;case "<="->x<=y;case ">"->x>y;case ">="->x>=y;case "=="->x==y;case "!="->x!=y;default->false;};
        }
        Boolean verdict(StudioDataInput.Context input){
            if(!left.contextAvailable(input)||!Set.of("has","missing").contains(operator)&&!right.contextAvailable(input))return null;
            return matches(input);
        }
    }
    /** Shared tri-state evaluation. Absent actor/target stays unknown and cannot be inverted by a NO edge. */
    public static Boolean test(List<Test> tests,boolean all,StudioDataInput.Context input){
        boolean unknown=false;for(var t:tests){var result=t.verdict(input);if(result==null)unknown=true;else if(result!=all)return !all;}
        return unknown?null:all;
    }
    public record Edge(int target, boolean yes) {}
    public record Node(UUID id, String name, String appearance, ItemBlueprint.Food food,
                       boolean all, List<Test> tests, int priority, List<Edge> outputs,ItemBlueprint.Capabilities extra,String behaviorSignature,String handAppearance,VisualAssetReference visualAsset,ObjectText text) {
        public Node(UUID id,String name,String appearance,ItemBlueprint.Food food,boolean all,List<Test> tests,int priority,List<Edge> outputs,ItemBlueprint.Capabilities extra,String behaviorSignature,String handAppearance,VisualAssetReference visualAsset){this(id,name,appearance,food,all,tests,priority,outputs,extra,behaviorSignature,handAppearance,visualAsset,null);}
        public Node(UUID id,String name,String appearance,ItemBlueprint.Food food,boolean all,List<Test> tests,int priority,List<Edge> outputs,ItemBlueprint.Capabilities extra,String behaviorSignature,String handAppearance){this(id,name,appearance,food,all,tests,priority,outputs,extra,behaviorSignature,handAppearance,null);}
        public Node(UUID id,String name,String appearance,ItemBlueprint.Food food,boolean all,List<Test> tests,int priority,List<Edge> outputs,ItemBlueprint.Capabilities extra,String behaviorSignature){this(id,name,appearance,food,all,tests,priority,outputs,extra,behaviorSignature,appearance);}
        public Node(UUID id,String name,String appearance,ItemBlueprint.Food food,boolean all,List<Test> tests,int priority,List<Edge> outputs){this(id,name,appearance,food,all,tests,priority,outputs,null,null);}
        public Node {Objects.requireNonNull(id);Objects.requireNonNull(name);tests=List.copyOf(tests);outputs=List.copyOf(outputs);handAppearance=handAppearance==null?appearance:handAppearance;if(appearance==null&&visualAsset!=null)throw new IllegalArgumentException("素材只能属于对象卡");}
        public boolean object(){return appearance!=null;}
        public ItemBlueprint.Capabilities capabilities(){return extra==null?new ItemBlueprint.Capabilities(food):extra;}
        public Set<VisualAssetReference> assets(){var result=new HashSet<>(capabilities().visualAssets());if(visualAsset!=null)result.add(visualAsset);return Set.copyOf(result);}
    }
    public CanvasItemProgram {
        nodes=List.copyOf(nodes);if(nodes.isEmpty()||nodes.size()>256||!nodes.getFirst().object())throw new IllegalArgumentException("画板入口或容量无效");
        var ids=new HashSet<UUID>();int edges=0;var incoming=new boolean[nodes.size()];incoming[0]=true;
        if(stages!=null)for(var entry:stages.entries()){
            int index=-1;for(int i=0;i<nodes.size();i++)if(nodes.get(i).id().equals(entry)&&nodes.get(i).object())index=i;
            if(index<1)throw new IllegalArgumentException("事件阶段必须指向后续对象卡");incoming[index]=true;
        }
        for(int i=0;i<nodes.size();i++){
            var n=nodes.get(i);if(!ids.add(n.id())||!incoming[i]||n.tests().size()>32)throw new IllegalArgumentException("重复或未连接卡片");
            for(var e:n.outputs()){if(e.target()<=i||e.target()>=nodes.size())throw new IllegalArgumentException("循环或无效连接");incoming[e.target()]=true;edges++;}
        }
        if(edges>1024)throw new IllegalArgumentException("连线超过容量");
    }
    public List<StudioDataInput> references(){var refs=new LinkedHashSet<StudioDataInput>();for(var n:nodes)for(var t:n.tests()){refs.addAll(t.left.references());refs.addAll(t.right.references());}if(stages!=null)for(var id:stages.entries())refs.add(new CanvasObjectStage(nodes.getFirst().id(),id).input(stages.domain()));return List.copyOf(refs);}
    public record Selection(ItemBlueprint.Resolved value,int priority){}
    public ItemBlueprint.Resolved resolve(String title,String description,StudioDataInput.Context context){return select(title,description,context).value();}
    /** The winning condition priority, shared by rendering and building-layer arbitration. */
    public Selection select(String title,String description,StudioDataInput.Context context){
        // A public projection is not an executable chain of unconditional objects.
        if(CanvasBudgetView.serverSelected(this))return new Selection(context instanceof CanvasBudgetView.Selection selection?selection.selectedObject(this,title,description):CanvasBudgetView.pending(title,description),-1);
        int start=0;
        if(stages!=null)for(int i=1;i<nodes.size();i++)if(stages.entries().contains(nodes.get(i).id())&&new CanvasObjectStage(nodes.getFirst().id(),nodes.get(i).id()).input(stages.domain()).read(context).orElse(0)==1){start=i;break;}
        int[] priorities=new int[nodes.size()];Arrays.fill(priorities,Integer.MIN_VALUE);priorities[start]=-1;
        Node chosen=nodes.get(start);int highest=Integer.MIN_VALUE;boolean conflict=false;
        for(int i=0;i<nodes.size();i++){
            int priority=priorities[i];if(priority==Integer.MIN_VALUE)continue;var n=nodes.get(i);boolean yes=true;
            if(n.object()){
                if(priority>highest){chosen=n;highest=priority;conflict=false;}
                else if(priority==highest&&(!Objects.equals(n.appearance(),chosen.appearance())||!Objects.equals(n.handAppearance(),chosen.handAppearance())||!Objects.equals(n.visualAsset(),chosen.visualAsset())||!Objects.equals(n.text(),chosen.text())||!Objects.equals(n.capabilities(),chosen.capabilities())||!Objects.equals(n.behaviorSignature(),chosen.behaviorSignature())))conflict=true;
            }else{var result=test(n.tests(),n.all(),context);if(result==null)continue;yes=result;priority=n.priority();}
            for(var e:n.outputs())if(n.object()||e.yes()==yes)priorities[e.target()]=Math.max(priorities[e.target()],priority);
        }
        if(conflict)return new Selection(new ItemBlueprint.Resolved(null,"条件冲突",title,nodes.getFirst().appearance(),description,ItemBlueprint.Capabilities.empty(),List.of()),highest);
        return new Selection(new ItemBlueprint.Resolved(chosen.id(),chosen.name(),chosen.text()==null?title:chosen.text().name(),chosen.appearance(),chosen.text()==null?description:chosen.text().description(),chosen.capabilities(),List.of(),chosen.handAppearance(),chosen.visualAsset()),highest);
    }
}
