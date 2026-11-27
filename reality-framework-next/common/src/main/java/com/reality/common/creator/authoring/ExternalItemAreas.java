package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasItemArea;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Resolve each authored proximity selector to its actual compiled event identity. */
final class ExternalItemAreas {
    static Map<UUID,CanvasItemArea> compile(String board,Map<String,JsonObject> nodes,List<CanvasEventProgram> events){
        var result=new LinkedHashMap<UUID,CanvasItemArea>();
        for(var node:nodes.values()){
            if(!node.has("itemArea"))continue;
            if(!text(node,"type","").equals("trigger"))throw new IllegalArgumentException("物品影响范围请设置在触发卡上");
            if(!node.get("itemArea").isJsonObject())throw new IllegalArgumentException("物品影响范围配置为空");
            var settings=node.getAsJsonObject("itemArea");
            if(!Set.of("radius","scope","building","card").containsAll(settings.keySet())||!settings.has("radius")
                    ||!settings.get("radius").isJsonPrimitive()||!settings.getAsJsonPrimitive("radius").isNumber())throw new IllegalArgumentException("物品影响范围字段无效");
            var area=new CanvasItemArea(settings.get("radius").getAsDouble(),text(settings,"scope","global"),text(settings,"building",""),text(settings,"card",""));
            boolean found=false;
            for(var owner:nodes.values())if(text(owner,"type","").equals("object")){
                UUID id=identity("reality:canvas-trigger:"+board+":"+text(owner,"id","")+":"+text(node,"id",""));
                for(var event:events)if(id.equals(event.id())){area.validate(event);result.put(id,area);found=true;}
            }
            if(!found)throw new IllegalArgumentException("物品影响范围没有对应的独立触发入口");
        }
        return Map.copyOf(result);
    }
    private ExternalItemAreas(){}
}
