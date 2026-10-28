package com.reality.common.creator.script;

import com.reality.common.creator.authoring.ExternalContentCompiler;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.creator.trigger.CanvasEventProgram;

import java.util.*;

/** Server-private physical programs, including independently linked placement flows. */
public final class PhysicalScriptPrograms {
    public static List<CanvasEventProgram> programs(ExternalContentCompiler.Product product){
        var result=new ArrayList<CanvasEventProgram>();
        if(product.item()!=null){
            result.addAll(product.item().events());
            product.item().placements().values().forEach(block->block.events().forEach(event->result.add(event.program())));
        }
        if(product.entity()!=null)product.entity().events().forEach(event->result.add(event.program()));
        return List.copyOf(result);
    }
    public static List<CanvasJavaScript> scripts(ExternalContentCompiler.Product product){
        var scripts=new LinkedHashMap<UUID,CanvasJavaScript>();
        for(var program:programs(product))for(var node:program.nodes())if(node.script()!=null){
            var script=node.script();var previous=scripts.putIfAbsent(script.id(),script);
            if(previous!=null&&!previous.equals(script))throw new IllegalArgumentException("同一物理内容的代码身份对应不同源码或权限");
        }
        if(scripts.size()>16)throw new IllegalArgumentException("同一物理内容最多 16 张独立代码卡（包括放置流程）");
        return List.copyOf(scripts.values());
    }
    private PhysicalScriptPrograms(){}
}
