package com.reality.core.creator.content;

import com.reality.core.creator.trigger.CanvasBlockEvent;
import com.reality.core.creator.trigger.CanvasBudgetReferences;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemProgram;
import java.util.*;
/** Placed flow identity is fixed at placement; each instance owns its block values. */
public record BlockBlueprint(UUID id,CanvasItemProgram canvas,Map<UUID,Properties> properties,Map<String,Double> initialValues,List<CanvasBlockEvent> events){
    public BlockBlueprint(UUID id,CanvasItemProgram canvas,Map<UUID,Properties> properties,Map<String,Double> initialValues){this(id,canvas,properties,initialValues,List.of());}
    public record Container(UUID branch,List<com.reality.core.container.ContainerItem> contents){
        public Container{
            Objects.requireNonNull(branch);contents=List.copyOf(contents);var slots=new HashSet<Integer>();
            for(var item:contents){if(item.slot()>=27||!slots.add(item.slot())||item.customData()!=null)throw new IllegalArgumentException("容器初始格号需要唯一且在 1–27 内");
                if(!item.itemId().matches("[a-z0-9_.-]+:[a-z0-9_./-]+")||item.itemId().equals("minecraft:air"))throw new IllegalArgumentException("容器初始物品 ID 无效");}
        }
    }
    public record Properties(boolean visible,boolean interactable,boolean passable,boolean unbreakable,Double hardness,String drop,Container container){
        public Properties{if(hardness!=null&&!Double.isFinite(hardness))throw new IllegalArgumentException("硬度需要有限数值");Objects.requireNonNull(drop);}
        public Properties(boolean visible,boolean interactable,boolean passable,boolean unbreakable,Double hardness,String drop){this(visible,interactable,passable,unbreakable,hardness,drop,null);}
        public static Properties defaults(){return new Properties(true,true,false,false,null,"inherit");}
    }
    public BlockBlueprint{Objects.requireNonNull(id);Objects.requireNonNull(canvas);if(canvas.nodes().stream().anyMatch(n->n.visualAsset()!=null&&!n.visualAsset().kind("block")))throw new IllegalArgumentException("方块对象只能使用方块贴图资产");properties=Map.copyOf(properties);initialValues=Map.copyOf(initialValues);initialValues.forEach((k,v)->{com.reality.core.id.VariableId.parse(k);if(!Double.isFinite(v))throw new IllegalArgumentException("方块初始值无效");});events=events==null?List.of():List.copyOf(events);if(events.size()>128)throw new IllegalArgumentException("方块事件超过容量");var ids=new HashSet<UUID>();for(var e:events)if(e.program().id()==null||!ids.add(e.program().id())||canvas.nodes().stream().noneMatch(n->n.object()&&n.id().equals(e.program().owner())))throw new IllegalArgumentException("方块事件身份或所属对象无效");
        CanvasEventProgram.validateClocks(events.stream().map(CanvasBlockEvent::program).toList());
        CanvasBudgetReferences.validate(com.reality.core.variable.VariableDomain.BLOCK,canvas,events.stream().map(CanvasBlockEvent::budget).filter(Objects::nonNull).toList(),events.stream().map(CanvasBlockEvent::program).toList());
    }
    public Properties properties(ItemBlueprint.Resolved resolved){return resolved.stateId()==null?new Properties(true,false,false,true,null,"none"):properties.getOrDefault(resolved.stateId(),Properties.defaults());}
}
