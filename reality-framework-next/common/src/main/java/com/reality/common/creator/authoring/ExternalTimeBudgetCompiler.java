package com.reality.common.creator.authoring;


import com.google.gson.*;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;
import com.reality.core.variable.*;
import java.util.*;

/** Explicit source-owned syntax; never registers a timing balance as an ordinary variable. */
final class ExternalTimeBudgetCompiler {
    static CanvasTimeBudgetBinding read(JsonObject node) {
        if (!node.has("mounts") || !node.getAsJsonObject("mounts").has("budget")) return null;
        if (!ExternalCanvasCompiler.text(node,"type","").equals("trigger")) throw new IllegalArgumentException("计时数值只能挂载在触发卡上");
        var raw=node.getAsJsonObject("mounts").getAsJsonObject("budget");
        if (!raw.keySet().containsAll(Set.of("enabled","id","name","value")) || !Set.of("enabled","id","name","value","display").containsAll(raw.keySet()) || !raw.get("enabled").isJsonPrimitive()
                || !raw.getAsJsonPrimitive("enabled").isBoolean()) throw new IllegalArgumentException("计时数值挂载参数不完整或含未知字段");
        if(raw.has("display")&&(!raw.get("display").isJsonPrimitive()||!raw.getAsJsonPrimitive("display").isBoolean()))throw new IllegalArgumentException("储量显示授权须明确开启或关闭");
        var value=raw.getAsJsonObject("value");
        if (!value.keySet().equals(Set.of("mode","scope","unit","interval","increment","threshold","capacity","cost","initial")))
            throw new IllegalArgumentException("计时数值参数不完整或含未知字段");
        try { value.get("interval").getAsBigDecimal().longValueExact(); }
        catch(RuntimeException error){throw new IllegalArgumentException("计时数值间隔须是整数",error);}
        return com.reality.common.creator.schema.CreatorJson.JSON.fromJson(raw,CanvasTimeBudgetBinding.class);
    }
    static VariableDefinition definition(CanvasTimeBudgetBinding binding) {
        return new VariableDefinition(com.reality.core.id.VariableId.parse(binding.id()),binding.name(),VariableType.FLOAT,
                0,binding.value().capacity(),binding.value().initial(),"本对象的计时数值",binding.value().scope().equals("player")?VariableDomain.PLAYER:VariableDomain.ITEM,false,false);
    }
    static void validateUses(JsonElement value,Set<String> ids){
        if(value==null||value.isJsonNull())return;
        if(value.isJsonArray()){for(var v:value.getAsJsonArray())validateUses(v,ids);return;}
        if(!value.isJsonObject())return;var o=value.getAsJsonObject();
        for(String field:List.of("ref","right"))if(o.has(field)&&o.get(field).isJsonPrimitive()&&ids.contains(o.get(field).getAsString()))
            throw new IllegalArgumentException("计时储量必须通过计时引用使用，不能注册为普通数值");
        if(o.has("values")&&o.get("values").isJsonObject()&&o.getAsJsonObject("values").keySet().stream().anyMatch(ids::contains))
            throw new IllegalArgumentException("计时储量的初始值应配置在所属触发挂载中");
        for(var e:o.entrySet())validateUses(e.getValue(),ids);
    }
    static void addSourceDefinition(JsonObject studio,CanvasTimeBudgetBinding binding) {
        addSourceDefinition(studio,binding,VariableDomain.ITEM);
    }
    static void addSourceDefinition(JsonObject studio,CanvasTimeBudgetBinding binding,VariableDomain sharedDomain) {
        if (!studio.has("variables")) studio.add("variables",new JsonArray());
        var variables=studio.getAsJsonArray("variables");
        if(variables.asList().stream().anyMatch(v->binding.id().equals(ExternalCanvasCompiler.text(v.getAsJsonObject(),"id",""))))
            throw new IllegalArgumentException("计时数值 ID 与数据库数值冲突："+binding.name());
        var value=new JsonObject();value.addProperty("id",binding.id());value.addProperty("name",binding.name());
        value.addProperty("domain",binding.value().scope().equals("player")?"player":sharedDomain.name().toLowerCase(Locale.ROOT));value.addProperty("initial",binding.value().initial());variables.add(value);
    }
    private ExternalTimeBudgetCompiler(){}
}
