package com.reality.common.creator.content;

import com.reality.core.creator.content.BlockBlueprint;
import com.reality.core.creator.content.ItemBlueprint;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetView;

import java.util.*;

/** Client selection/use prediction only. No event actions, initial values, author layout,
 * drops or chest contents. Visual conditions/capabilities remain necessary for local views. */
public final class ItemDefinitionProjection {
    private ItemDefinitionProjection(){}
    public static Map<UUID,Set<UUID>> interactions(ItemBlueprint item){
        var result=new LinkedHashMap<UUID,Set<UUID>>();
        for(var block:item.placements().values()){
            var owners=new HashSet<UUID>();block.properties().forEach((id,p)->{if(p.container()!=null)owners.add(id);});
            for(var event:block.events())if(event.program().accepts(com.reality.core.event.EventType.ON_INTERACT))owners.add(event.program().owner());
            if(!owners.isEmpty())result.put(block.id(),Set.copyOf(owners));
        }
        return Map.copyOf(result);
    }
    public static ItemBlueprint create(ItemBlueprint item){
        var placements=new LinkedHashMap<UUID,BlockBlueprint>();
        item.placements().forEach((key,block)->{
            var properties=new LinkedHashMap<UUID,BlockBlueprint.Properties>();
            block.properties().forEach((id,p)->properties.put(id,new BlockBlueprint.Properties(p.visible(),p.interactable(),p.passable(),p.unbreakable(),p.hardness(),"inherit")));
            placements.put(key,new BlockBlueprint(block.id(),CanvasBudgetView.projection(block.canvas()),properties,Map.of(),List.of()));
        });
        return new ItemBlueprint(item.id(),item.name(),item.appearance(),item.description(),item.capabilities(),
                item.states(),Map.of(),Map.of(),CanvasBudgetView.projection(item.canvas()),List.of(),placements,CanvasBudgetView.projection(item.ground()));
    }
    public static boolean isPublic(ItemBlueprint item){
        return item.areas().isEmpty()&&item.budgets().isEmpty()&&item.visualReferences().stream().noneMatch(r->r.kind()==StudioDataInput.Kind.TIMER)&&item.initialValues().isEmpty()&&item.layout().isEmpty()&&item.events().isEmpty()
                &&item.placements().values().stream().allMatch(b->b.initialValues().isEmpty()&&b.events().isEmpty()
                &&b.properties().values().stream().allMatch(p->p.container()==null&&p.drop().equals("inherit")));
    }
}
