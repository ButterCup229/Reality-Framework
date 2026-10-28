package com.reality.core.creator.trigger;

import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import java.util.*;

/** Public view contains a selected node, never another player's private clock. */
public final class CanvasBudgetView {
    private static final String MARKER="reality:server_budget_view:v1";
    private CanvasBudgetView(){}
    public interface Selection extends StudioDataInput.Context {
        ItemBlueprint.Resolved selectedObject(CanvasItemProgram canvas,String title,String description);
    }
    public static boolean needed(CanvasItemProgram canvas){return canvas!=null&&canvas.references().stream().anyMatch(r->r.kind()==StudioDataInput.Kind.TIMER);}
    public static boolean serverSelected(CanvasItemProgram canvas){return canvas!=null&&MARKER.equals(canvas.nodes().getFirst().behaviorSignature());}
    public static CanvasItemProgram canvas(ItemBlueprint item,ItemBlueprint.Form form){return form==ItemBlueprint.Form.GROUND&&item.ground()!=null?item.ground():item.canvas();}
    public static CanvasItemProgram projection(CanvasItemProgram canvas){
        if(!needed(canvas))return canvas;
        var nodes=new ArrayList<CanvasItemProgram.Node>();
        // Keep public objects/properties and their IDs. Server owns all conditional selection.
        var objects=canvas.nodes().stream().filter(CanvasItemProgram.Node::object).toList();
        for(int i=0;i<objects.size();i++){var n=objects.get(i);nodes.add(new CanvasItemProgram.Node(n.id(),n.name(),n.appearance(),n.food(),true,List.of(),n.priority(),i+1<objects.size()?List.of(new CanvasItemProgram.Edge(i+1,true)):List.of(),n.extra(),i==0?MARKER:null,n.handAppearance(),n.visualAsset(),n.text()));}
        return new CanvasItemProgram(nodes);
    }
    public static ItemBlueprint.Resolved selected(CanvasItemProgram canvas,UUID selected){
        return selected(canvas,selected,"放置对象","");
    }
    public static ItemBlueprint.Resolved selected(CanvasItemProgram canvas,UUID selected,String title,String description){
        if(selected==null)return new ItemBlueprint.Resolved(null,"条件冲突",title,canvas.nodes().getFirst().appearance(),description,ItemBlueprint.Capabilities.empty(),List.of());
        var n=canvas.nodes().stream().filter(x->x.id().equals(selected)&&x.object()).findFirst().orElse(null);
        return n==null?pending(title,description):new ItemBlueprint.Resolved(n.id(),n.name(),n.text()==null?title:n.text().name(),n.appearance(),n.text()==null?description:n.text().description(),n.capabilities(),List.of(),n.handAppearance(),n.visualAsset());
    }
    public static ItemBlueprint.Resolved pending(){return pending("放置对象","");}
    public static ItemBlueprint.Resolved pending(String title,String description){return new ItemBlueprint.Resolved(null,"正在同步",title,"minecraft:barrier",description,ItemBlueprint.Capabilities.empty(),List.of());}
}
