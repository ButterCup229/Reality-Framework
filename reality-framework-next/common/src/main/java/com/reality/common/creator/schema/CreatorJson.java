package com.reality.common.creator.schema;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonElement;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import java.util.*;

/** Canonical codecs shared by feature stores and network snapshots; performs no IO. */
public final class CreatorJson {
    private CreatorJson() {}

    /** Sort object members recursively for stored fingerprints. Array order is significant. */
    public static JsonElement canonical(JsonElement value) {
        if (value.isJsonObject()) {
            var object = value.getAsJsonObject();
            var sorted = new JsonObject();
            for (String key : new TreeSet<>(object.keySet())) {
                sorted.add(key, canonical(object.get(key)));
            }
            return sorted;
        }
        if (value.isJsonArray()) {
            var array = new JsonArray();
            for (var item : value.getAsJsonArray()) array.add(canonical(item));
            return array;
        }
        return value;
    }

    public static final Gson JSON = create();

    private static Gson create() {
        var builder = new GsonBuilder().setPrettyPrinting()
        .registerTypeAdapter(com.reality.core.creator.media.AudioEffectChain.class, AudioEffectChainCodec.INSTANCE)
        .registerTypeAdapter(com.reality.core.creator.media.AudioEffectSettings.class, AudioEffectSettingsCodec.INSTANCE)
        .registerTypeAdapterFactory(new CanvasRegionCodec())
        .registerTypeAdapterFactory(CanvasMediaActionCodec.FACTORY)
        .registerTypeAdapterFactory(new CanvasEventProgramCodec());
        CanvasTriggerCodecs.register(builder);
        return builder
        .registerTypeAdapter(com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus.class,
            (com.google.gson.JsonDeserializer<com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus>)(json,type,context)->{
                var n=json.getAsJsonObject();if(!n.keySet().containsAll(Set.of("id","duration","level","enabled"))||!Set.of("id","duration","level","enabled","presentation").containsAll(n.keySet())||!n.get("enabled").isJsonPrimitive()||!n.getAsJsonPrimitive("enabled").isBoolean())throw new IllegalArgumentException("药水状态格式无效");
                return new com.reality.core.creator.trigger.CanvasEventProgram.NativeStatus(n.get("id").getAsString(),n.get("duration").getAsBigDecimal().intValueExact(),n.get("level").getAsBigDecimal().intValueExact(),n.get("enabled").getAsBoolean(),ExternalStatusPresentation.read(n));
            }).create();
    }
}
