package com.reality.common.creator.schema;

import com.google.gson.*;
import com.google.gson.stream.*;
import com.reality.core.creator.media.AudioEffectChain;
import com.reality.core.creator.media.AudioAutomation;
import com.reality.core.creator.media.AudioImpulse;
import java.io.IOException;
import java.util.*;

/** Strict shared reader for persisted definitions, authored effects and network policy.
 * Rejects unknown/duplicate fields and coerced strings instead of silently losing effects. */
public final class AudioEffectChainCodec extends TypeAdapter<AudioEffectChain> {
    public static final AudioEffectChainCodec INSTANCE = new AudioEffectChainCodec();
    @Override public AudioEffectChain read(JsonReader in) throws IOException {
        if (in.peek() == JsonToken.NULL) { in.nextNull(); return null; }
        in.beginObject(); var seen = new HashSet<String>(); Integer version = null;
        List<AudioEffectChain.Effect> effects = null;
        while (in.hasNext()) {
            String key = in.nextName(); unique(seen, key);
            switch (key) {
                case "version" -> version = number(in).intValueExact();
                case "effects" -> {
                    effects = new ArrayList<>(); in.beginArray();
                    while (in.hasNext()) {
                        if (effects.size() >= AudioEffectChain.MAX_EFFECTS) throw invalid();
                        effects.add(effect(in));
                    }
                    in.endArray();
                }
                default -> throw invalid();
            }
        }
        in.endObject();
        if (version == null || effects == null) throw invalid();
        return new AudioEffectChain(version, effects);
    }
    private static AudioEffectChain.Effect effect(JsonReader in) throws IOException {
        in.beginObject(); var seen = new HashSet<String>(); String type = null; Map<String, Double> parameters = null;
        AudioImpulse impulse=null;Map<String,List<AudioAutomation.Point>> automation=Map.of();
        while (in.hasNext()) {
            String key = in.nextName(); unique(seen, key);
            switch (key) {
                case "type" -> { if (in.peek() != JsonToken.STRING) throw invalid(); type = in.nextString(); }
                case "parameters" -> {
                    parameters = new LinkedHashMap<>(); in.beginObject();
                    while (in.hasNext()) {
                        String name = in.nextName();
                        if (parameters.containsKey(name) || parameters.size() >= 16) throw invalid();
                        parameters.put(name, number(in).doubleValue());
                    }
                    in.endObject();
                }
                case "impulse" -> impulse=impulse(in);
                case "automation" -> automation=automation(in);
                default -> throw invalid();
            }
        }
        in.endObject(); return new AudioEffectChain.Effect(type, parameters,impulse,automation);
    }
    private static AudioImpulse impulse(JsonReader in)throws IOException{
        in.beginObject();var seen=new HashSet<String>();Integer rate=null;String pcm=null;
        while(in.hasNext()){String key=in.nextName();unique(seen,key);switch(key){
            case "sampleRate" -> rate=number(in).intValueExact();
            case "pcm16" -> {if(in.peek()!=JsonToken.STRING)throw invalid();pcm=in.nextString();if(pcm.length()>87384)throw invalid();}
            default -> throw invalid();
        }}in.endObject();if(rate==null||pcm==null)throw invalid();return new AudioImpulse(rate,pcm);
    }
    private static Map<String,List<AudioAutomation.Point>> automation(JsonReader in)throws IOException{
        var result=new TreeMap<String,List<AudioAutomation.Point>>();in.beginObject();
        while(in.hasNext()){
            String name=in.nextName();if(result.size()>=4||result.containsKey(name))throw invalid();var points=new ArrayList<AudioAutomation.Point>();in.beginArray();
            while(in.hasNext()){
                if(points.size()>=16)throw invalid();Double seconds=null,value=null;var seen=new HashSet<String>();in.beginObject();
                while(in.hasNext()){String key=in.nextName();unique(seen,key);switch(key){case "seconds"->seconds=number(in).doubleValue();case "value"->value=number(in).doubleValue();default->throw invalid();}}
                in.endObject();if(seconds==null||value==null)throw invalid();points.add(new AudioAutomation.Point(seconds,value));
            }in.endArray();result.put(name,points);
        }in.endObject();return result;
    }
    private static java.math.BigDecimal number(JsonReader in) throws IOException {
        if (in.peek() != JsonToken.NUMBER) throw invalid();
        return new java.math.BigDecimal(in.nextString());
    }
    private static void unique(Set<String> seen, String key) { if (!seen.add(key)) throw invalid(); }
    private static IllegalArgumentException invalid() { return new IllegalArgumentException("语音音效格式无效或存在未知／重复字段"); }
    @Override public void write(JsonWriter out, AudioEffectChain chain) throws IOException {
        if (chain == null) { out.nullValue(); return; }
        out.beginObject().name("version").value(chain.version()).name("effects").beginArray();
        for (var effect : chain.effects()) {
            out.beginObject().name("type").value(effect.type()).name("parameters").beginObject();
            for (var entry : effect.parameters().entrySet()) out.name(entry.getKey()).value(entry.getValue());
            out.endObject();
            if(effect.impulse()!=null)out.name("impulse").beginObject().name("sampleRate").value(effect.impulse().sampleRate()).name("pcm16").value(effect.impulse().pcm16()).endObject();
            if(!effect.automation().isEmpty()){
                out.name("automation").beginObject();
                for(var entry:effect.automation().entrySet()){out.name(entry.getKey()).beginArray();for(var point:entry.getValue())out.beginObject().name("seconds").value(point.seconds()).name("value").value(point.value()).endObject();out.endArray();}
                out.endObject();
            }
            out.endObject();
        }
        out.endArray().endObject();
    }
    private AudioEffectChainCodec() {}
}
