package com.reality.common.creator.schema;

import com.google.gson.GsonBuilder;
import com.google.gson.JsonDeserializer;
import com.reality.core.creator.trigger.*;
import com.reality.core.event.EventType;
import java.util.List;
import java.util.Set;

/** Stored trigger values retain exact integer widths, explicit defaults and strict field validation. */
final class CanvasTriggerCodecs {
    private CanvasTriggerCodecs() {}

    static void register(GsonBuilder builder) {
        builder
        .registerTypeAdapter(CanvasTimeBudgetBinding.class,
            (JsonDeserializer<CanvasTimeBudgetBinding>)(json,type,context)->{
                var n=json.getAsJsonObject();
                if(!n.keySet().containsAll(Set.of("enabled","id","name","value"))||!Set.of("enabled","id","name","value","display").containsAll(n.keySet()))throw new IllegalArgumentException("计时储量绑定字段无效");
                for(String field:List.of("enabled","display"))if(n.has(field)&&(!n.get(field).isJsonPrimitive()||!n.getAsJsonPrimitive(field).isBoolean()))throw new IllegalArgumentException("计时启用及显示授权须为布尔值");
                return new CanvasTimeBudgetBinding(n.get("enabled").getAsBoolean(),n.get("id").getAsString(),n.get("name").getAsString(),context.deserialize(n.get("value"),CanvasTimeBudget.class),n.has("display")?n.get("display").getAsBoolean():null);
            })
        .registerTypeAdapter(CanvasTimeBudget.class,
            (JsonDeserializer<CanvasTimeBudget>)(json,type,context)->{
                var n=json.getAsJsonObject();if(!n.keySet().equals(Set.of("mode","scope","unit","interval","increment","threshold","capacity","cost","initial")))throw new IllegalArgumentException("计时储量格式无效");
                for(String field:List.of("interval","increment","threshold","capacity","cost","initial"))if(!n.get(field).isJsonPrimitive()||!n.getAsJsonPrimitive(field).isNumber())throw new IllegalArgumentException("计时储量需要数值参数");
                return new CanvasTimeBudget(n.get("mode").getAsString(),n.get("scope").getAsString(),n.get("unit").getAsString(),n.get("interval").getAsBigDecimal().longValueExact(),n.get("increment").getAsDouble(),n.get("threshold").getAsDouble(),n.get("capacity").getAsDouble(),n.get("cost").getAsDouble(),n.get("initial").getAsDouble());
            })
        .registerTypeAdapter(CanvasTimeBudget.State.class,
            (JsonDeserializer<CanvasTimeBudget.State>)(json,type,context)->{
                var n=json.getAsJsonObject();if(!Set.of("balance","nextTick","time").containsAll(n.keySet())||!n.has("balance")||!n.has("time"))throw new IllegalArgumentException("计时储量状态格式无效");
                for(String field:n.keySet())if(!(field.equals("nextTick")&&n.get(field).isJsonNull())&&(!n.get(field).isJsonPrimitive()||!n.getAsJsonPrimitive(field).isNumber()))throw new IllegalArgumentException("计时储量状态须为精确数值");
                return new CanvasTimeBudget.State(n.get("balance").getAsBigDecimal(),n.has("nextTick")&&!n.get("nextTick").isJsonNull()?n.get("nextTick").getAsBigDecimal().longValueExact():null,n.get("time").getAsBigDecimal().longValueExact());
            })
        .registerTypeAdapter(CanvasTimer.class,
            (JsonDeserializer<CanvasTimer>)(json,type,context)->{
                var n=json.getAsJsonObject();
                // Record long/int adapters truncate fractional JSON; authored clock units must remain exact.
                return new CanvasTimer(n.get("timerMode").getAsString(),n.get("timeUnit").getAsString(),
                    n.get("interval").getAsBigDecimal().longValueExact(),n.has("delay")?n.get("delay").getAsBigDecimal().longValueExact():0,
                    n.has("repeat")?n.get("repeat").getAsBigDecimal().longValueExact():0,n.has("dayTime")?n.get("dayTime").getAsBigDecimal().intValueExact():0,
                    n.has("windowStart")?n.get("windowStart").getAsBigDecimal().intValueExact():0,n.has("windowEnd")?n.get("windowEnd").getAsBigDecimal().intValueExact():0);
            })
        .registerTypeAdapter(CanvasEventCombination.class,
            (JsonDeserializer<CanvasEventCombination>)(json,type,context)->{
                var n=json.getAsJsonObject();
                if(!Set.of("mode","events","windowTicks","keyCode").containsAll(n.keySet()))throw new IllegalArgumentException("未知事件组合参数");
                EventType[] events=context.deserialize(n.get("events"),EventType[].class);
                return new CanvasEventCombination(n.get("mode").getAsString(),List.of(events),n.get("windowTicks").getAsBigDecimal().longValueExact(),
                    n.has("keyCode")&&!n.get("keyCode").isJsonNull()?n.get("keyCode").getAsBigDecimal().intValueExact():null);
            })
        .registerTypeAdapter(CanvasTimeWindow.class,
            (JsonDeserializer<CanvasTimeWindow>)(json,type,context)->{
                var n=json.getAsJsonObject();if(!n.keySet().equals(Set.of("startTick","endTick")))throw new IllegalArgumentException("时间窗格式无效");
                return new CanvasTimeWindow(n.get("startTick").getAsBigDecimal().intValueExact(),n.get("endTick").getAsBigDecimal().intValueExact());
            })
        .registerTypeAdapter(CanvasTriggerMounts.Window.class,
            (JsonDeserializer<CanvasTriggerMounts.Window>)(json,type,context)->{
                var n=json.getAsJsonObject();
                if(!n.keySet().equals(Set.of("enabled","startTick","endTick"))||!n.get("enabled").isJsonPrimitive()||!n.getAsJsonPrimitive("enabled").isBoolean()
                        ||!n.get("startTick").isJsonPrimitive()||!n.getAsJsonPrimitive("startTick").isNumber()
                        ||!n.get("endTick").isJsonPrimitive()||!n.getAsJsonPrimitive("endTick").isNumber())throw new IllegalArgumentException("独立时间窗格式无效");
                return new CanvasTriggerMounts.Window(n.get("enabled").getAsBoolean(),n.get("startTick").getAsBigDecimal().intValueExact(),n.get("endTick").getAsBigDecimal().intValueExact());
            })
        .registerTypeAdapter(CanvasTriggerMounts.class,
            (JsonDeserializer<CanvasTriggerMounts>)(json,type,context)->{
                var n=json.getAsJsonObject();if(!Set.of("range","timer","window").containsAll(n.keySet())||n.has("window")&&!n.get("window").isJsonObject())throw new IllegalArgumentException("未知触发挂载字段或无效时间窗");
                return new CanvasTriggerMounts(context.deserialize(n.get("range"),CanvasTriggerMounts.Range.class),
                    context.deserialize(n.get("timer"),CanvasTriggerMounts.Timer.class),context.deserialize(n.get("window"),CanvasTriggerMounts.Window.class));
            })
        .registerTypeAdapter(CanvasTriggerMounts.Timer.class,
            (JsonDeserializer<CanvasTriggerMounts.Timer>)(json,type,context)->{
                var n=json.getAsJsonObject();if(!Set.of("enabled","mode","unit","ticks","exit","windowStart","windowEnd").containsAll(n.keySet())||!n.has("enabled")||!n.get("enabled").isJsonPrimitive()||!n.getAsJsonPrimitive("enabled").isBoolean())throw new IllegalArgumentException("定时挂载格式无效");
                return new CanvasTriggerMounts.Timer(n.get("enabled").getAsBoolean(),n.get("mode").getAsString(),n.get("unit").getAsString(),n.get("ticks").getAsBigDecimal().longValueExact(),n.get("exit").getAsString(),n.has("windowStart")?n.get("windowStart").getAsBigDecimal().intValueExact():null,n.has("windowEnd")?n.get("windowEnd").getAsBigDecimal().intValueExact():null);
            });
    }
}
