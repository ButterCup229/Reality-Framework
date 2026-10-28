package com.reality.common.creator.schema;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import com.reality.core.creator.trigger.CanvasRegion;
import java.io.IOException;
import java.util.Set;

/** Blank editor coordinates are drafts, never an implicit box at the world origin. */
final class CanvasRegionCodec implements TypeAdapterFactory {
    private static final Set<String> BOX=Set.of("minX","minY","minZ","maxX","maxY","maxZ");
    private static final Set<String> CENTER=Set.of("centerX","centerY","centerZ");
    @Override public <T> TypeAdapter<T> create(Gson gson,TypeToken<T> type){
        boolean extra=type.getRawType()==CanvasRegion.Box.class;
        if(!extra&&type.getRawType()!=CanvasRegion.class)return null;
        var delegate=gson.getDelegateAdapter(this,type);
        var treeAdapter=gson.getAdapter(JsonElement.class);
        return new TypeAdapter<>(){
            @Override public void write(JsonWriter out,T value)throws IOException{delegate.write(out,value);}
            @Override public T read(JsonReader in)throws IOException{
                JsonElement tree=treeAdapter.read(in);
                if(tree.isJsonNull())return null;
                var object=tree.getAsJsonObject();
                if(object.has("incomplete")&&!object.get("incomplete").isJsonNull()&&object.get("incomplete").getAsBoolean())throw new IllegalArgumentException("范围尚未填写完整，不能应用到游戏");
                String shape=extra?"box":text(object,"shape"),origin=extra?"fixed":text(object,"origin");
                for(String field:BOX)number(object,field,shape.equals("box")||shape.equals("boxes"),extra);
                if(!extra){
                    for(String field:CENTER)number(object,field,shape.equals("sphere")&&origin.equals("fixed"),false);
                    number(object,"radius",shape.equals("sphere"),false);
                }
                return delegate.fromJsonTree(object);
            }
        };
    }
    private static String text(JsonObject object,String name){return object.has(name)&&!object.get(name).isJsonNull()?object.get(name).getAsString():"";}
    private static void number(JsonObject object,String field,boolean required,boolean rejectMissing){
        var value=object.get(field);
        if(value==null||value.isJsonNull()){
            // Historical documents omitted zero-valued coordinates. Only explicit blank drafts
            // and new extra boxes are rejected; old definitions retain their zero defaults.
            if(required&&(value!=null||rejectMissing))throw new IllegalArgumentException("请填写完整范围坐标／半径："+field);
            object.addProperty(field,0);return;
        }
        if(!value.isJsonPrimitive()||!value.getAsJsonPrimitive().isNumber()||!Double.isFinite(value.getAsDouble()))throw new IllegalArgumentException("范围坐标需要有限数字："+field);
    }
}
