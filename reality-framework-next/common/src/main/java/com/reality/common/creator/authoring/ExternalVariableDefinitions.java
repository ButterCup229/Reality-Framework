package com.reality.common.creator.authoring;

import com.google.gson.JsonObject;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableDomain;
import com.reality.core.variable.VariableType;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/** Shared catalog parser for graph publication and the explicit "publish database" operation. */
public final class ExternalVariableDefinitions {
    private ExternalVariableDefinitions() {}

    public static Map<String, VariableDefinition> parse(JsonObject studio) {
        var definitions = new LinkedHashMap<String, VariableDefinition>();
        var mappedIds = new HashSet<VariableId>();
        if (!studio.has("variables")) return definitions;
        for (var element : studio.getAsJsonArray("variables")) {
            var value = element.getAsJsonObject();
            String id = value.get("id").getAsString();
            var canonical = VariableId.parse(id);
            if (definitions.containsKey(id) || !mappedIds.add(canonical))
                throw new IllegalArgumentException("重复数值身份");
            var domain = VariableDomain.valueOf(value.get("domain").getAsString().toUpperCase(Locale.ROOT));
            boolean visible = true;
            if (value.has("playerVisible")) {
                var flag = value.get("playerVisible");
                if (!flag.isJsonPrimitive() || !flag.getAsJsonPrimitive().isBoolean())
                    throw new IllegalArgumentException("允许玩家查看必须为开关值：" + id);
                visible = flag.getAsBoolean();
            }
            Double minimum = bound(value, "min", id), maximum = bound(value, "max", id);
            definitions.put(id, new VariableDefinition(canonical,
                    value.has("name") ? value.get("name").getAsString() : id, VariableType.FLOAT,
                    minimum == null ? 0 : minimum, maximum == null ? 1 : maximum,
                    value.get("initial").getAsDouble(), "外部编辑器数值", domain,
                    minimum != null, maximum != null, visible));
        }
        return definitions;
    }

    private static Double bound(JsonObject value, String key, String id) {
        var bound = value.get(key);
        if (bound == null || bound.isJsonNull()) return null;
        if (!bound.isJsonPrimitive() || !bound.getAsJsonPrimitive().isNumber() || !Double.isFinite(bound.getAsDouble()))
            throw new IllegalArgumentException("数值上下限必须为有限数字或空值：" + id);
        return bound.getAsDouble();
    }
}
