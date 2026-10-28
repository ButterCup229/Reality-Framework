package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.StudioDataInput;

import com.reality.core.holder.HolderType;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Empty selected list watches nothing, never an implicit wildcard. */
public record CanvasChangeWatch(boolean all,List<StudioDataInput> references) {
    public CanvasChangeWatch {
        references=List.copyOf(references);if(references.size()>256)throw new IllegalArgumentException("监听数值过多");
        for(var r:references)if(r.kind()!=StudioDataInput.Kind.VARIABLE||!Set.of(VariableDomain.PLAYER,VariableDomain.WORLD).contains(r.source())||r.role()!=null&&r.role()!=StudioDataInput.Role.ACTOR)throw new IllegalArgumentException("全局数值改变仅监听本玩家和世界，不借用观察者或物品");
        if(new HashSet<>(references).size()!=references.size())throw new IllegalArgumentException("重复监听数值");
    }
    public boolean matches(HolderType type,VariableId id){return (type==HolderType.PLAYER||type==HolderType.WORLD)&&(all||references.stream().anyMatch(r->r.source().accepts(type)&&VariableId.parse(r.key()).equals(id)));}
}
