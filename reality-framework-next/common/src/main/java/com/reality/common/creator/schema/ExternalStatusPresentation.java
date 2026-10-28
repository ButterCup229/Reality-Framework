package com.reality.common.creator.schema;

import com.google.gson.*;
import com.reality.core.creator.effect.CanvasStatusPresentation;
import java.util.Set;

/** Shared authored/runtime JSON codec; missing metadata preserves legacy hidden rows. */
public final class ExternalStatusPresentation {
    private ExternalStatusPresentation(){}
    public static CanvasStatusPresentation read(JsonObject owner){return owner.has("presentation")?parse(owner.get("presentation")):null;}
    public static CanvasStatusPresentation parse(JsonElement element){
        if(element==null||element.isJsonNull())return null;
        if(!element.isJsonObject())throw new IllegalArgumentException("状态展示设置必须是对象");
        var value=element.getAsJsonObject();
        if(value.keySet().stream().anyMatch(k->!Set.of("visible","name","description","icon").contains(k)))throw new IllegalArgumentException("未知状态展示设置");
        boolean visible=false;
        if(value.has("visible")){var p=value.get("visible");if(!p.isJsonPrimitive()||!p.getAsJsonPrimitive().isBoolean())throw new IllegalArgumentException("状态显示开关必须为布尔值");visible=p.getAsBoolean();}
        return new CanvasStatusPresentation(visible,text(value,"name"),text(value,"description"),text(value,"icon"));
    }
    private static String text(JsonObject value,String key){if(!value.has(key))return "";var p=value.get(key);if(!p.isJsonPrimitive()||!p.getAsJsonPrimitive().isString())throw new IllegalArgumentException("状态展示文本格式无效");return p.getAsString();}
    public static JsonObject json(CanvasStatusPresentation presentation){
        var json=new JsonObject();json.addProperty("visible",presentation.visible());json.addProperty("name",presentation.name());json.addProperty("description",presentation.description());json.addProperty("icon",presentation.icon());return json;
    }
}
