package com.reality.common.creator.schema;

import com.google.gson.*;
import com.google.gson.reflect.TypeToken;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonWriter;
import com.reality.core.creator.media.CanvasMediaAction;
import java.io.IOException;

/** Default-only additions must not rewrite the canonical identity of old content snapshots. */
public final class CanvasMediaActionCodec implements TypeAdapterFactory {
    public static final CanvasMediaActionCodec FACTORY=new CanvasMediaActionCodec();
    @Override public <T> TypeAdapter<T> create(Gson gson,TypeToken<T> type){
        if(type.getRawType()!=CanvasMediaAction.class)return null;
        TypeAdapter<T> delegate=gson.getDelegateAdapter(this,type);var treeAdapter=gson.getAdapter(JsonElement.class);
        return new TypeAdapter<>(){
            @Override public void write(JsonWriter writer,T value)throws IOException{
                if(value==null){writer.nullValue();return;}
                var action=(CanvasMediaAction)value;var tree=delegate.toJsonTree(value).getAsJsonObject();
                if(action.group().isEmpty())tree.remove("group");if(action.repeat().equals("restart"))tree.remove("repeat");
                if(action.fadeIn()==0)tree.remove("fadeIn");if(action.fadeOut()==0)tree.remove("fadeOut");
                treeAdapter.write(writer,tree);
            }
            @Override public T read(JsonReader reader)throws IOException{return delegate.read(reader);}
        };
    }
    private CanvasMediaActionCodec(){}
}
