package com.reality.core.creator.content;

import com.reality.core.creator.graph.StudioDataInput;

import java.util.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;

/** Shared pure selection cache. Viewer inputs and each entity's actual values remain in the key. */
public final class EntityResolutionCache {
    // A template and its per-instance overlays share their logical ID, not their definitions.
    private record Identity(EntityBlueprint value){@Override public boolean equals(Object other){return other instanceof Identity key&&value==key.value;}@Override public int hashCode(){return System.identityHashCode(value);}}
    private static final class Entry {
        final List<StudioDataInput> refs;
        final Map<List<Object>,ItemBlueprint.Resolved> values=new LinkedHashMap<>(16,.75f,true);
        Entry(EntityBlueprint definition){refs=definition.canvas().references();}
    }
    private final Map<Identity,Entry> definitions=new LinkedHashMap<>(16,.75f,true);
    private final int limit,variants;
    private long evaluations,hits;
    public EntityResolutionCache(int definitions,int variants){if(definitions<1||variants<1)throw new IllegalArgumentException();limit=definitions;this.variants=variants;}
    private Entry entry(EntityBlueprint definition){
        var identity=new Identity(Objects.requireNonNull(definition));var found=definitions.get(identity);
        if(found==null){found=new Entry(definition);definitions.put(identity,found);if(definitions.size()>limit)definitions.remove(definitions.keySet().iterator().next());}
        return found;
    }
    public List<StudioDataInput> references(EntityBlueprint definition){return entry(definition).refs;}
    public ItemBlueprint.Resolved resolve(EntityBlueprint definition,StudioDataInput.Context input){
        var entry=entry(definition);var key=new ArrayList<Object>(entry.refs.size()*2);
        for(var ref:entry.refs){key.add(input.available(ref.subject()));key.add(ref.read(input));}
        var found=entry.values.get(key);if(found!=null){hits++;return found;}
        var values=new HashMap<StudioDataInput,OptionalDouble>();var availability=new HashMap<StudioDataInput.Subject,Boolean>();
        for(int i=0;i<entry.refs.size();i++){var ref=entry.refs.get(i);availability.put(ref.subject(),(Boolean)key.get(i*2));values.put(ref,(OptionalDouble)key.get(i*2+1));}
        var frozen=new StudioDataInput.Context(){
            public boolean available(VariableDomain d){return available(new StudioDataInput.Subject(d,null));}
            public OptionalDouble variable(VariableDomain d,VariableId id){return values.getOrDefault(StudioDataInput.variable(d,id.toString()),OptionalDouble.empty());}
            public OptionalDouble builtin(VariableDomain d,String id){return values.getOrDefault(StudioDataInput.builtin(d,id),OptionalDouble.empty());}
            public boolean available(StudioDataInput.Subject s){return availability.getOrDefault(s,false);}
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return values.getOrDefault(StudioDataInput.variable(s,id.toString()),OptionalDouble.empty());}
            public OptionalDouble builtin(StudioDataInput.Subject s,String id){return values.getOrDefault(StudioDataInput.builtin(s,id),OptionalDouble.empty());}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return values.getOrDefault(StudioDataInput.timer(s,id.toString()),OptionalDouble.empty());}
        };
        // Reuse the pure graph, not an ItemBlueprint: entity textures must remain invalid for items.
        var result=definition.canvas().resolve(definition.name(),"",frozen);evaluations++;entry.values.put(List.copyOf(key),result);
        if(entry.values.size()>variants)entry.values.remove(entry.values.keySet().iterator().next());return result;
    }
    public long evaluations(){return evaluations;}
    public long hits(){return hits;}
    public int size(){return definitions.values().stream().mapToInt(e->e.values.size()).sum();}
    public void clear(){definitions.clear();evaluations=0;hits=0;}
}
