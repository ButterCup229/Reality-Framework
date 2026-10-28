package com.reality.core.creator.graph;

import com.reality.core.creator.trigger.CanvasConditionGates;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** Explicit roles around immutable/read-only snapshots. Never substitutes an absent target.
 * A role context is deliberately separate from a visual observer context. */
public final class StudioRoleContext implements StudioDataInput.Context {
    private final StudioDataInput.Context base;
    private final Map<StudioDataInput.Subject,StudioDataInput.Context> roles;
    private final Map<String,CanvasRegion.Position> positions;
    public StudioRoleContext(StudioDataInput.Context base,Map<StudioDataInput.Subject,StudioDataInput.Context> roles,Map<String,CanvasRegion.Position> positions){
        this.base=Objects.requireNonNull(base);this.roles=Map.copyOf(roles);this.positions=Map.copyOf(positions);
    }
    public StudioRoleContext(StudioDataInput.Context base,Map<StudioDataInput.Subject,StudioDataInput.Context> roles){this(base,roles,Map.of());}
    private StudioDataInput.Context context(StudioDataInput.Subject s){return s.role()==StudioDataInput.Role.DEFAULT?base:roles.get(s);}
    public boolean available(VariableDomain d){return base.available(d);}
    public CanvasConditionGates.Verdict condition(UUID program,int node){return base.condition(program,node);}
    public boolean eventSource(UUID id){return base.eventSource(id);}
    public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return base.timer(s,id);}
    public OptionalDouble variable(VariableDomain d,VariableId id){return base.variable(d,id);}
    public OptionalDouble builtin(VariableDomain d,String key){return base.builtin(d,key);}
    public boolean available(StudioDataInput.Subject s){var c=context(s);return c!=null&&c.available(s.domain());}
    public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){var c=context(s);return c!=null&&c.available(s.domain())?c.variable(s.domain(),id):OptionalDouble.empty();}
    public OptionalDouble builtin(StudioDataInput.Subject s,String key){var c=context(s);return c!=null&&c.available(s.domain())?c.builtin(s.domain(),key):OptionalDouble.empty();}
    public CanvasRegion.Position position(String subject){return Set.of("actor","observer","target").contains(subject)?positions.get(subject):base.position(subject);}
}
