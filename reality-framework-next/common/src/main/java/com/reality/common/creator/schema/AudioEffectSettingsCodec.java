package com.reality.common.creator.schema;

import com.google.gson.TypeAdapter;
import com.google.gson.stream.*;
import com.reality.core.creator.media.*;
import java.io.IOException;
import java.util.HashSet;

/** Strict portable profile codec: malformed settings cannot silently become a different sound. */
public final class AudioEffectSettingsCodec extends TypeAdapter<AudioEffectSettings> {
    public static final AudioEffectSettingsCodec INSTANCE=new AudioEffectSettingsCodec();
    @Override public AudioEffectSettings read(JsonReader in)throws IOException{
        if(in.peek()==JsonToken.NULL){in.nextNull();return null;}
        in.beginObject();var seen=new HashSet<String>();Double gain=null,pitch=null;AudioEffectChain chain=null;
        while(in.hasNext()){
            var key=in.nextName();if(!seen.add(key))throw invalid();
            switch(key){case "gain"->gain=number(in);case "pitch"->pitch=number(in);case "chain"->chain=AudioEffectChainCodec.INSTANCE.read(in);default->throw invalid();}
        }
        in.endObject();if(gain==null||pitch==null||chain==null)throw invalid();return new AudioEffectSettings(gain,pitch,chain);
    }
    private static double number(JsonReader in)throws IOException{if(in.peek()!=JsonToken.NUMBER)throw invalid();return in.nextDouble();}
    private static IllegalArgumentException invalid(){return new IllegalArgumentException("音效配置字段无效、缺失或重复");}
    @Override public void write(JsonWriter out,AudioEffectSettings value)throws IOException{
        if(value==null){out.nullValue();return;}
        out.beginObject().name("gain").value(value.gain()).name("pitch").value(value.pitch()).name("chain");AudioEffectChainCodec.INSTANCE.write(out,value.chain());out.endObject();
    }
    private AudioEffectSettingsCodec(){}
}
