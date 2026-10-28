package com.reality.common.script.javascript;

import java.util.Map;
import java.util.Set;

/** Only readable values cross IPC. Binding names allow write-only set/add without leaking their values. */
public record JavaScriptSnapshot(Map<String, Double> values, Set<String> bindings) {
    public static final JavaScriptSnapshot EMPTY = new JavaScriptSnapshot(Map.of(), Set.of());
    public JavaScriptSnapshot {
        if (values.size() > 512) throw new IllegalArgumentException("SNAPSHOT_LIMIT");
        values = Map.copyOf(values); bindings = JavaScriptAccess.bounded(bindings, 512, false);
        if (!bindings.containsAll(values.keySet())) throw new IllegalArgumentException("UNBOUND_SNAPSHOT_VALUE");
        for (double value : values.values()) if (!Double.isFinite(value)) throw new IllegalArgumentException("NONFINITE_SNAPSHOT");
    }
}
