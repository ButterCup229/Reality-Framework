package com.reality.common.creator.authoring;

import com.reality.core.creator.player.CanvasPlayerRecipients;
import com.reality.core.creator.trigger.CanvasEventProgram;

import com.google.gson.*;
import java.util.*;

final class ExternalEffectRecipients {
    static CanvasEventProgram.Effect attach(JsonObject node,CanvasEventProgram.Effect effect){
        if(!node.has("recipients"))return effect;
        var value=node.get("recipients");
        if(!value.isJsonObject())throw new IllegalArgumentException("效果玩家选择须为对象");
        var object=value.getAsJsonObject();
        if(!Set.of("mode","players","excluded").containsAll(object.keySet()))throw new IllegalArgumentException("未知效果玩家选择设置");
        var mode=object.get("mode");if(mode==null||!mode.isJsonPrimitive()||!mode.getAsJsonPrimitive().isString())throw new IllegalArgumentException("缺少效果玩家选择方式");
        if(effect==null)throw new IllegalArgumentException("此卡片没有可选择玩家的实际效果");
        return effect.withRecipients(new CanvasPlayerRecipients(mode.getAsString(),names(object,"players"),names(object,"excluded")));
    }
    private static List<String> names(JsonObject object,String key){
        if(!object.has(key))return List.of();var raw=object.get(key);if(!raw.isJsonArray())throw new IllegalArgumentException("玩家名单须为数组");
        var list=new ArrayList<String>();for(var name:raw.getAsJsonArray()){if(!name.isJsonPrimitive()||!name.getAsJsonPrimitive().isString())throw new IllegalArgumentException("玩家名单只接受用户名或 UUID 文本");list.add(name.getAsString());}return list;
    }
    private ExternalEffectRecipients(){}
}
