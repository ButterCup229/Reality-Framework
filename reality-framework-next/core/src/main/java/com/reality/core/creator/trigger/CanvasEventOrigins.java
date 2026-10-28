package com.reality.core.creator.trigger;

import java.util.*;

/** Opaque causal input identities, not variable values or cached condition results.
 * A slot is stage * 32 + member. Storage and execution stay outside core. */
public record CanvasEventOrigins(Map<Integer,Set<UUID>> inputs) {
    public CanvasEventOrigins {
        var copy=new TreeMap<Integer,Set<UUID>>();var roots=new HashSet<UUID>();
        inputs.forEach((slot,ids)->{
            if(slot==null||slot<0||slot>=1024||ids==null||ids.isEmpty())throw new IllegalArgumentException("事件来源槽位无效");
            var value=Set.copyOf(ids);copy.put(slot,value);roots.addAll(value);
        });
        if(copy.isEmpty()||roots.size()>64)throw new IllegalArgumentException("事件关联来源超过安全容量");
        inputs=Collections.unmodifiableMap(copy);
    }
    public Set<UUID> roots(){var result=new HashSet<UUID>();inputs.values().forEach(result::addAll);return Set.copyOf(result);}
}
