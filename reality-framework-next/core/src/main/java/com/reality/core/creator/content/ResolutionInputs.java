package com.reality.core.creator.content;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalDouble;

/** Values already read for a cache key. A miss evaluates that exact view without querying the world again. */
final class ResolutionInputs implements StudioDataInput.Context {
    private final Map<StudioDataInput, OptionalDouble> values = new HashMap<>();
    private final Map<StudioDataInput.Subject, Boolean> availability = new HashMap<>();

    /** Static definitions can use their immutable prefix directly on every cache hit. */
    static List<Object> key(List<Object> prefix, List<StudioDataInput> refs, StudioDataInput.Context live) {
        if (refs.isEmpty()) return prefix;
        var key = new ArrayList<Object>(prefix.size() + 2 * refs.size());
        for (int i = 0; i < prefix.size(); i++) key.add(prefix.get(i));
        for (var ref : refs) {
            key.add(live.available(ref.subject()));
            key.add(ref.read(live));
        }
        return key;
    }

    ResolutionInputs(List<StudioDataInput> refs, List<Object> key, int offset) {
        for (var ref : refs) {
            availability.put(ref.subject(), (Boolean) key.get(offset++));
            values.put(ref, (OptionalDouble) key.get(offset++));
        }
    }

    public boolean available(VariableDomain domain) {
        return available(new StudioDataInput.Subject(domain, null));
    }

    public boolean available(StudioDataInput.Subject subject) {
        return availability.getOrDefault(subject, false);
    }

    public OptionalDouble variable(VariableDomain domain, VariableId id) {
        return value(StudioDataInput.variable(domain, id.toString()));
    }

    public OptionalDouble builtin(VariableDomain domain, String id) {
        return value(StudioDataInput.builtin(domain, id));
    }

    public OptionalDouble variable(StudioDataInput.Subject subject, VariableId id) {
        return value(StudioDataInput.variable(subject, id.toString()));
    }

    public OptionalDouble builtin(StudioDataInput.Subject subject, String id) {
        return value(StudioDataInput.builtin(subject, id));
    }

    public OptionalDouble timer(StudioDataInput.Subject subject, VariableId id) {
        return value(StudioDataInput.timer(subject, id.toString()));
    }

    private OptionalDouble value(StudioDataInput input) {
        return values.getOrDefault(input, OptionalDouble.empty());
    }
}
