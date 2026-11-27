package com.reality.common.creator.schema;

import com.reality.common.creator.trigger.CanvasDeferredStore;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import com.reality.core.creator.trigger.CanvasEventProgram;
import java.io.IOException;

/** Preserve the record codec and old serialized bytes, but never let Gson truncate a
 * fractional action interval or accept a string as a new numeric field. */
final class CanvasEventProgramCodec implements TypeAdapterFactory {
    @Override public <T> TypeAdapter<T> create(Gson gson,TypeToken<T> type){
        if(type.getRawType()!=CanvasEventProgram.class&&type.getRawType()!=CanvasDeferredStore.Task.class&&type.getRawType()!=CanvasEventProgram.Effect.class)return null;
        var delegate=gson.getDelegateAdapter(this,type);
        return new TypeAdapter<>() {
            @Override public void write(JsonWriter out,T value)throws IOException{delegate.write(out,value);}
            @Override public T read(JsonReader in)throws IOException{
                var json=JsonParser.parseReader(in);
                if(json.isJsonObject()){
                    var duration=json.getAsJsonObject().get("attributeDuration");
                    if(duration!=null&&!duration.isJsonNull()){
                        if(!duration.isJsonPrimitive()||!duration.getAsJsonPrimitive().isNumber())throw new JsonParseException("属性时间须为整数 tick");
                        try{duration.getAsBigDecimal().intValueExact();}catch(ArithmeticException error){throw new JsonParseException("属性时间须为精确整数 tick",error);}
                    }
                    var waitStage=json.getAsJsonObject().get("sequenceStage");
                    if(waitStage!=null&&!waitStage.isJsonNull()){
                        if(!waitStage.isJsonPrimitive()||!waitStage.getAsJsonPrimitive().isNumber())throw new JsonParseException("步骤等待索引须为整数");
                        try{waitStage.getAsBigDecimal().intValueExact();}catch(ArithmeticException error){throw new JsonParseException("步骤等待索引须为精确整数",error);}
                    }
                    var sequence=json.getAsJsonObject().get("sequence");
                    if(sequence!=null&&!sequence.isJsonNull()){
                        var stages=sequence.getAsJsonObject().getAsJsonArray("stages");
                        for(var entry:stages){var stage=entry.getAsJsonObject();
                            for(String field:java.util.List.of("node","actionInterval","delayTicks"))if(stage.has(field)&&!stage.get(field).isJsonNull()){
                                var value=stage.get(field);if(!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isNumber())throw new JsonParseException("连续触发索引及间隔须为整数");
                                try{if(field.equals("node"))value.getAsBigDecimal().intValueExact();else value.getAsBigDecimal().longValueExact();}catch(ArithmeticException error){throw new JsonParseException("连续触发索引及间隔须为精确整数",error);}
                            }
                        }
                    }
                    var interval=json.getAsJsonObject().get("actionInterval");
                    if(interval!=null&&!interval.isJsonNull()){
                        if(!interval.isJsonPrimitive()||!interval.getAsJsonPrimitive().isNumber())throw new JsonParseException("动作间隔必须是整数 tick");
                        try{interval.getAsBigDecimal().longValueExact();}catch(ArithmeticException error){throw new JsonParseException("动作间隔必须是整数 tick",error);}
                    }
                }
                return delegate.fromJsonTree(json);
            }
        };
    }
}
