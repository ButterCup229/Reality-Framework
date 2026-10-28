package com.reality.common.creator.authoring;

import com.google.gson.*;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.variable.VariableDefinition;
import java.util.*;
import static com.reality.common.creator.authoring.ExternalCanvasCompiler.*;

/** Pure compilation only. The server validates syntax in its isolated engine before publishing. */
final class ExternalJavaScriptCompiler {
    static CanvasJavaScript compile(String boardId,JsonObject node,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used) {
        return compile(boardId,node,definitions,used,CanvasJavaScript.ROLES);
    }
    static CanvasJavaScript compile(String boardId,JsonObject node,Map<String,VariableDefinition> definitions,Set<VariableDefinition> used,Set<String> roles) {
        if(!text(node,"language","javascript").equals("javascript"))throw new IllegalArgumentException("高级卡仅支持 JavaScript");
        var permissions=new LinkedHashMap<String,CanvasJavaScript.Access>();
        if(node.has("permissions")) {
            var raw=node.getAsJsonObject("permissions");
            if(!roles.containsAll(raw.keySet()))throw new IllegalArgumentException("此代码上下文没有这些角色；全局规则使用 actor/world，物理对象使用真实事件中可用角色");
            for(var entry:raw.entrySet()) {
                var access=entry.getValue().getAsJsonObject();
                if(!Set.of("read","write","nativeStatuses","buffs").containsAll(access.keySet()))throw new IllegalArgumentException("未知代码权限字段");
                var read=ids(access,"read");var write=ids(access,"write");var variables=new LinkedHashMap<String,CanvasJavaScript.Binding>();
                var refs=new LinkedHashSet<>(read);refs.addAll(write);
                for(String id:refs){if(id.startsWith("timer:"))throw new IllegalArgumentException("代码权限目前只使用数据库数值；计时储量请用检查卡／普通增减效果，不能作为数据库数值授权");var definition=definitions.get(id);if(definition==null)throw new IllegalArgumentException("代码授权的数值不在数据库："+id);used.add(definition);variables.put(id,new CanvasJavaScript.Binding(definition.id().toString(),definition.domain()));}
                permissions.put(entry.getKey(),new CanvasJavaScript.Access(variables,read,write,ids(access,"nativeStatuses"),ids(access,"buffs")));
            }
        }
        if(node.has("published")&&(!node.get("published").isJsonPrimitive()||!node.getAsJsonPrimitive("published").isString()))throw new IllegalArgumentException("JavaScript 启用版本必须是源码字符串");
        String source=text(node,"published","");boolean enabled=flag(node,"enabled",true);
        var script=new CanvasJavaScript(identity("reality:canvas-script:"+boardId+":"+text(node,"id","")),source.isBlank()&&!enabled?"// disabled":source,permissions);
        return enabled?script:null;
    }
    private static Set<String> ids(JsonObject raw,String key) {
        var result=new LinkedHashSet<String>();if(!raw.has(key))return Set.of();
        for(var value:raw.getAsJsonArray(key)){if(!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isString()||!result.add(value.getAsString()))throw new IllegalArgumentException("代码权限必须是无重复的 ID 列表");}
        return Set.copyOf(result);
    }
    private ExternalJavaScriptCompiler(){}
}
