package com.reality.common.creator.authoring;
import com.google.gson.*;
import com.reality.core.creator.media.CanvasPeek;
import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.variable.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

final class ExternalPeekCompiler {
    /** A physical object owns the window. Only the compiler's private board is lowered. */
    static void lowerEffects(JsonObject board){
        var nodes=board.getAsJsonArray("nodes").asList().stream().map(JsonElement::getAsJsonObject).toList();
        var edges=board.getAsJsonArray("edges").asList().stream().map(JsonElement::getAsJsonObject).toList();
        for(var node:nodes){
            if(!"effect".equals(text(node,"type",""))||!"peek".equals(text(node,"effect","")))continue;
            String id=text(node,"id","");
            var inputs=edges.stream().filter(e->id.equals(text(e,"to",""))).toList();
            if(inputs.size()!=1||edges.stream().anyMatch(e->id.equals(text(e,"from",""))))
                throw new IllegalArgumentException("窥视效果需要连接一个物品或方块对象");
            var edge=inputs.getFirst();String owner=text(edge,"from","");
            if(!"next".equals(text(edge,"port",""))||nodes.stream().noneMatch(n->owner.equals(text(n,"id",""))
                    &&"object".equals(text(n,"type",""))&&Set.of("item","block").contains(text(n,"kind",""))))
                throw new IllegalArgumentException("请从需要透视的物品或方块对象连接到窥视效果");
            node.addProperty("type","function");node.addProperty("ability","peek");node.addProperty("enabled",true);
            node.addProperty("parentId",owner);node.remove("effect");edge.addProperty("mount",true);
        }
    }
    static CanvasPeek parse(JsonObject function){
        return parse(function,Map.of());
    }
    static CanvasPeek parse(JsonObject function,Map<String,VariableDefinition> definitions){
        return parse(function,definitions,null,"");
    }
    static CanvasPeek parse(JsonObject function,Map<String,VariableDefinition> definitions,VisualAssetReference model,String modelId){
        CanvasPeek.Surface binding=null;
        if(function.has("peekSurface")&&!function.get("peekSurface").isJsonNull()){
            var surface=function.getAsJsonObject("peekSurface");
            if(!surface.keySet().equals(Set.of("mode","modelAsset","parts"))||!text(surface,"mode","").equals("model")
                    ||model==null||!model.model()||!text(surface,"modelAsset","").equals(modelId))throw new IllegalArgumentException("模型镜片必须绑定所属对象当前已验证的模型；请重新选择");
            var parts=new ArrayList<String>();for(var part:surface.getAsJsonArray("parts"))parts.add(part.getAsString());
            binding=new CanvasPeek.Surface(model.hash(),parts);
        }
        var values=new ArrayList<CanvasPeek.Value>();
        if(function.has("peekOverrides"))for(var raw:function.getAsJsonArray("peekOverrides")){
            var v=raw.getAsJsonObject();if(!v.keySet().equals(Set.of("source","ref","value")))throw new IllegalArgumentException("窥视覆盖字段无效");
            String ref=text(v,"ref","");var definition=definitions.get(ref);
            var domain=switch(text(v,"source","")){case "observer"->VariableDomain.PLAYER;case "world"->VariableDomain.WORLD;case "self"->{
                if(definition==null||!Set.of(VariableDomain.ITEM,VariableDomain.BLOCK,VariableDomain.ENTITY).contains(definition.domain()))throw new IllegalArgumentException("被观察对象自身覆盖需要物品／方块／生物分区数值："+ref);
                yield definition.domain();
            }default->throw new IllegalArgumentException("窥视覆盖来源无效");};
            if(!definitions.isEmpty()&&(definition==null||definition.domain()!=domain))throw new IllegalArgumentException("窥视覆盖数值不存在或分区不符："+ref);
            values.add(new CanvasPeek.Value(domain,definition==null?ref:definition.id().toString(),v.get("value").getAsDouble()));
        }
        return new CanvasPeek(values,binding);
    }
    static void validate(JsonObject function,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        validate(function,definitions,used,null,"");
    }
    static void validate(JsonObject function,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used,VisualAssetReference model,String modelId){
        parse(function,definitions,model,modelId);
        if(function.has("peekOverrides"))for(var raw:function.getAsJsonArray("peekOverrides")){
            String ref=text(raw.getAsJsonObject(),"ref","");var definition=definitions.get(ref);
            if(definition==null)throw new IllegalArgumentException("数据库未定义窥视数值："+ref);
            used.add(definition);
        }
    }
}
