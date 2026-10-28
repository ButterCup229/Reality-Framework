package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.holder.HolderType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Physical object subscription. An empty explicit selection never means all variables. */
public record CanvasObjectChangeWatch(boolean all,List<StudioDataInput> references) {
    public static CanvasObjectChangeWatch union(Collection<CanvasObjectChangeWatch> watches){
        if(watches.isEmpty())return null;
        return new CanvasObjectChangeWatch(watches.stream().anyMatch(CanvasObjectChangeWatch::all),watches.stream().flatMap(w->w.references().stream()).distinct().toList());
    }
    public CanvasObjectChangeWatch {
        references=List.copyOf(references);
        if(references.size()>256||new HashSet<>(references).size()!=references.size())throw new IllegalArgumentException("监听数值重复或过多");
        for(var ref:references)if(ref.kind()!=StudioDataInput.Kind.VARIABLE
                ||!Set.of(VariableDomain.ITEM,VariableDomain.BLOCK,VariableDomain.ENTITY,VariableDomain.PLAYER,VariableDomain.WORLD).contains(ref.source())
                ||ref.role()==StudioDataInput.Role.OBSERVER)
            throw new IllegalArgumentException("变化监听需要真实对象或明确选择的玩家，不借用观察者");
    }
    public boolean matches(HolderType type,VariableId variable){
        return Set.of(HolderType.ITEM,HolderType.REALITY_OBJECT,HolderType.ENTITY,HolderType.PLAYER,HolderType.WORLD).contains(type)
                &&(all||references.stream().anyMatch(r->r.source().accepts(type)&&VariableId.parse(r.key()).equals(variable)));
    }
}
