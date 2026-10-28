package com.reality.core.creator.content;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetView;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Thread-confined bounded memoization. Keys contain actual relevant inputs, never tick numbers.
 * Unrelated changes are free; missing and explicit zero are distinct. No events or mutations. */
public final class ItemResolutionCache {
    private final int definitionsLimit, variantsLimit;
    private long evaluations,hits;
    private final LinkedHashMap<DefinitionIdentity<ItemBlueprint>,Entry> definitions=new LinkedHashMap<>(16,.75f,true);
    private static final class Entry {
        final ItemBlueprint definition;final EnumMap<ItemBlueprint.Form,List<StudioDataInput>> refs=new EnumMap<>(ItemBlueprint.Form.class);
        final Map<List<Object>,ItemBlueprint.Resolved> values=new LinkedHashMap<>(16,.75f,true);
        Entry(ItemBlueprint d){definition=d;var held=List.copyOf(d.references());refs.put(ItemBlueprint.Form.HELD,held);refs.put(ItemBlueprint.Form.GROUND,d.ground()==null?held:List.copyOf(d.references(ItemBlueprint.Form.GROUND)));}
    }
    public ItemResolutionCache(int definitionsLimit,int variantsLimit){if(definitionsLimit<1||variantsLimit<1)throw new IllegalArgumentException();this.definitionsLimit=definitionsLimit;this.variantsLimit=variantsLimit;}
    private Entry entry(ItemBlueprint definition){
        var key=new DefinitionIdentity<>(definition);var entry=definitions.get(key);
        if(entry==null){entry=new Entry(definition);definitions.put(key,entry);if(definitions.size()>definitionsLimit)definitions.remove(definitions.keySet().iterator().next());}
        return entry;
    }
    /** Also reused while building the game context: never walk the graph on every render. */
    public List<StudioDataInput> references(ItemBlueprint definition,ItemBlueprint.Form form){return entry(definition).refs.get(Objects.requireNonNull(form));}
    public ItemBlueprint.Resolved resolve(ItemBlueprint definition,StudioDataInput.Context input){
        return resolve(definition,input,ItemBlueprint.Form.HELD);
    }
    public ItemBlueprint.Resolved resolve(ItemBlueprint definition,StudioDataInput.Context input,ItemBlueprint.Form form){
        if(CanvasBudgetView.serverSelected(CanvasBudgetView.canvas(definition,form)))return definition.resolve(input,form);
        var entry=entry(definition);
        var refs=entry.refs.get(Objects.requireNonNull(form));var key=new ArrayList<Object>(1+refs.size()*2);
        key.add(form);
        for(var ref:refs){key.add(input.available(ref.subject()));key.add(ref.read(input));}
        var found=entry.values.get(key);if(found!=null){hits++;return found;}
        // A hit needs only the input key, not two more maps and another context snapshot.
        var snapshot=new HashMap<StudioDataInput,OptionalDouble>();var available=new HashMap<StudioDataInput.Subject,Boolean>();
        for(int i=0;i<refs.size();i++){var ref=refs.get(i);available.put(ref.subject(),(Boolean)key.get(1+i*2));snapshot.put(ref,(OptionalDouble)key.get(2+i*2));}
        var frozen=new StudioDataInput.Context(){
            public boolean available(VariableDomain d){return available(new StudioDataInput.Subject(d,null));}
            public OptionalDouble variable(VariableDomain d,VariableId id){return snapshot.getOrDefault(StudioDataInput.variable(d,id.toString()),OptionalDouble.empty());}
            public OptionalDouble builtin(VariableDomain d,String id){return snapshot.getOrDefault(StudioDataInput.builtin(d,id),OptionalDouble.empty());}
            public boolean available(StudioDataInput.Subject s){return available.getOrDefault(s,false);}
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){return snapshot.getOrDefault(StudioDataInput.variable(s,id.toString()),OptionalDouble.empty());}
            public OptionalDouble builtin(StudioDataInput.Subject s,String id){return snapshot.getOrDefault(StudioDataInput.builtin(s,id),OptionalDouble.empty());}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return snapshot.getOrDefault(StudioDataInput.timer(s,id.toString()),OptionalDouble.empty());}
        };
        var value=definition.resolve(frozen,form);evaluations++;entry.values.put(List.copyOf(key),value);
        if(entry.values.size()>variantsLimit)entry.values.remove(entry.values.keySet().iterator().next());return value;
    }
    public void clear(){definitions.clear();evaluations=0;hits=0;}
    public long evaluations(){return evaluations;}
    public long hits(){return hits;}
    public int size(){return definitions.values().stream().mapToInt(e->e.values.size()).sum();}
}
