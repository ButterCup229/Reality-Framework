package com.reality.common.storage;
import com.reality.common.creator.schema.ExternalStatusPresentation;

import com.google.gson.*;
import com.reality.core.holder.TemporaryModifier;
import java.util.*;

/** Optional, independently versioned extension; old base-only saves remain readable. */
public final class TemporaryModifierJson {
    private TemporaryModifierJson() {}
    public static List<TemporaryModifier> read(JsonObject root) {
        if (!root.has("temporaryModifiers")) return List.of();
        var data=root.getAsJsonObject("temporaryModifiers");
        if (!data.has("format") || data.get("format").getAsBigDecimal().intValueExact()!=1) throw new IllegalArgumentException("Unsupported temporary modifier format");
        var result=new ArrayList<TemporaryModifier>();
        for(var e:data.getAsJsonArray("entries")) {
            var value=e.getAsJsonObject();
            long until=value.get("expiresAt").getAsBigDecimal().longValueExact();
            com.reality.core.holder.RuleEffectSource source=null;
            if(value.has("source")){var s=value.getAsJsonObject("source");source=new com.reality.core.holder.RuleEffectSource(UUID.fromString(s.get("rule").getAsString()),s.get("generation").getAsBigDecimal().longValueExact());}
            result.add(new TemporaryModifier(value.get("id").getAsString(),value.get("variable").getAsString(),value.get("amount").getAsDouble(),until,source,com.reality.common.creator.schema.ExternalStatusPresentation.read(value)));
        }
        return TemporaryModifier.validate(result);
    }
    public static void write(JsonObject root,List<TemporaryModifier> entries) {
        if(entries.isEmpty()) return;
        var data=new JsonObject();data.addProperty("format",1);var values=new JsonArray();
        for(var entry:TemporaryModifier.validate(entries)) {
            var value=new JsonObject();value.addProperty("id",entry.id());value.addProperty("variable",entry.variable());value.addProperty("amount",entry.amount());value.addProperty("expiresAt",entry.expiresAt());values.add(value);
            if(entry.source()!=null){var s=new JsonObject();s.addProperty("rule",entry.source().rule().toString());s.addProperty("generation",entry.source().generation());value.add("source",s);}
            if(entry.presentation()!=null)value.add("presentation",com.reality.common.creator.schema.ExternalStatusPresentation.json(entry.presentation()));
        }
        data.add("entries",values);root.add("temporaryModifiers",data);
    }
}
