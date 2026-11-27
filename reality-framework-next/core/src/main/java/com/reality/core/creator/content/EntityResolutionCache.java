package com.reality.core.creator.content;

import com.reality.core.creator.graph.StudioDataInput;
import java.util.*;

/** Shared pure selection cache. Viewer inputs and each entity's actual values remain in the key. */
public final class EntityResolutionCache {
    // A template and its per-instance overlays share their logical ID, not their definitions.
    private static final class Entry {
        final List<StudioDataInput> refs;
        final Map<List<Object>,ItemBlueprint.Resolved> values=new LinkedHashMap<>(16,.75f,true);
        Entry(EntityBlueprint definition){refs=definition.canvas().references();}
    }
    private final Map<DefinitionIdentity<EntityBlueprint>,Entry> definitions=new LinkedHashMap<>(16,.75f,true);
    private final int limit,variants;
    private long evaluations,hits;
    public EntityResolutionCache(int definitions,int variants){if(definitions<1||variants<1)throw new IllegalArgumentException();limit=definitions;this.variants=variants;}
    private Entry entry(EntityBlueprint definition){
        var identity=new DefinitionIdentity<>(Objects.requireNonNull(definition));var found=definitions.get(identity);
        if(found==null){found=new Entry(definition);definitions.put(identity,found);if(definitions.size()>limit)definitions.remove(definitions.keySet().iterator().next());}
        return found;
    }
    public List<StudioDataInput> references(EntityBlueprint definition){return entry(definition).refs;}
    public ItemBlueprint.Resolved resolve(EntityBlueprint definition,StudioDataInput.Context input){
        var entry = entry(definition);
        var key = ResolutionInputs.key(List.of(), entry.refs, input);
        var found=entry.values.get(key);if(found!=null){hits++;return found;}
        var frozen = new ResolutionInputs(entry.refs, key, 0);
        // Reuse the pure graph, not an ItemBlueprint: entity textures must remain invalid for items.
        var result=definition.canvas().resolve(definition.name(),"",frozen);evaluations++;entry.values.put(List.copyOf(key),result);
        if(entry.values.size()>variants)entry.values.remove(entry.values.keySet().iterator().next());return result;
    }
    public long evaluations(){return evaluations;}
    public long hits(){return hits;}
    public int size(){return definitions.values().stream().mapToInt(e->e.values.size()).sum();}
    public void clear(){definitions.clear();evaluations=0;hits=0;}
}
