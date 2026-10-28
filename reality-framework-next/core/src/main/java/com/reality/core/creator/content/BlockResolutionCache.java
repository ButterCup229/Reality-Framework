package com.reality.core.creator.content;

import com.reality.core.creator.graph.StudioDataInput;

import java.util.*;

/** Thread-confined shared memoization across placed instances. Actual dependency values, including
 * per-player inputs, form the key: nearby identical blocks share work without sharing their state. */
public final class BlockResolutionCache {
    private record Identity(BlockBlueprint value){@Override public boolean equals(Object other){return other instanceof Identity key&&value==key.value;}@Override public int hashCode(){return System.identityHashCode(value);}}
    private record Entry(ItemBlueprint adapter,ItemResolutionCache cache) {}
    private final int limit,variants;
    private final Map<Identity,Entry> adapters=new LinkedHashMap<>(16,.75f,true);
    private long evaluations,hits;
    public BlockResolutionCache(int definitions,int variants){if(definitions<1||variants<1)throw new IllegalArgumentException();limit=definitions;this.variants=variants;}
    public ItemBlueprint.Resolved resolve(BlockBlueprint definition,StudioDataInput.Context context){
        var identity=new Identity(definition);var entry=adapters.get(identity);
        if(entry==null){
            var adapter=new ItemBlueprint(definition.id(),"放置对象",definition.canvas().nodes().getFirst().appearance(),"",ItemBlueprint.Capabilities.empty(),List.of(),Map.of(),Map.of(),definition.canvas());
            entry=new Entry(adapter,new ItemResolutionCache(1,variants));adapters.put(identity,entry);
            if(adapters.size()>limit)adapters.remove(adapters.keySet().iterator().next());
        }
        long before=entry.cache().evaluations();var result=entry.cache().resolve(entry.adapter(),context);if(entry.cache().evaluations()==before)hits++;else evaluations++;return result;
    }
    public long evaluations(){return evaluations;}
    public long hits(){return hits;}
    public int size(){return adapters.values().stream().mapToInt(entry->entry.cache().size()).sum();}
    public void clear(){adapters.clear();evaluations=0;hits=0;}
}
