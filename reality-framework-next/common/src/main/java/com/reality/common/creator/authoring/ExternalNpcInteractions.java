package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.core.creator.content.EntityNpcInteraction.*;
import com.reality.core.variable.*;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.text;

/** Publish-time validation uses the same variable database as the entity's selection graph. */
final class ExternalNpcInteractions {
    private ExternalNpcInteractions(){}
    static List<Choice> choices(JsonObject node,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        var result=new ArrayList<Choice>();
        for(var value:rows(node,"npcChoices")){
            var row=value.getAsJsonObject();
            if(!Set.of("label","reply","gate").containsAll(row.keySet()))throw new IllegalArgumentException("对话选项有未知字段");
            result.add(new Choice(text(row,"label",""),text(row,"reply",""),gate(row,definitions,used)));
        }
        return result;
    }
    static List<Offer> offers(JsonObject node,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        var result=new ArrayList<Offer>();
        for(var value:rows(node,"npcOffers")){
            var row=value.getAsJsonObject();
            if(!Set.of("cost","costCount","result","resultCount","gate").containsAll(row.keySet()))throw new IllegalArgumentException("交易有未知字段");
            result.add(new Offer(text(row,"cost",""),count(row,"costCount"),text(row,"result",""),count(row,"resultCount"),gate(row,definitions,used)));
        }
        if(result.isEmpty())throw new IllegalArgumentException("请至少添加一笔 NPC 交易");
        return result;
    }
    private static int count(JsonObject row,String key){
        if(!row.has(key)||!row.get(key).isJsonPrimitive()||!row.getAsJsonPrimitive(key).isNumber())throw new IllegalArgumentException("交易数量必须是整数");
        try{return row.get(key).getAsBigDecimal().intValueExact();}catch(ArithmeticException e){throw new IllegalArgumentException("交易数量必须是整数",e);}
    }
    private static JsonArray rows(JsonObject node,String key){return node.has(key)?node.getAsJsonArray(key):new JsonArray();}
    private static Gate gate(JsonObject row,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used){
        if(!row.has("gate")||row.get("gate").isJsonNull())return null;
        var gate=row.getAsJsonObject("gate");var def=definitions.get(text(gate,"ref",""));
        if(!Set.of("ref","op","value").containsAll(gate.keySet())||def==null)throw new IllegalArgumentException("互动条件引用的数值不存在");
        used.add(def);return new Gate(def.domain(),def.id().toString(),text(gate,"op","has"),gate.has("value")?gate.get("value").getAsDouble():0);
    }
}
