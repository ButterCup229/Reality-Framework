package com.reality.common.creator.trigger;

import com.reality.common.creator.effect.CanvasEffectEngine;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.graph.StudioRoleContext;
import com.reality.core.creator.player.PlayerIdentity;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTriggerQuota;

import com.reality.core.event.EventContext;
import com.reality.core.holder.*;
import com.reality.core.id.VariableId;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** One actual event has multiple roles even when they share a variable domain. */
public final class CanvasEventSubjects {
    public static CanvasEffectEngine.Holders holders(EventContext event,Map<VariableDomain,VariableHolder> defaults){
        return subject->{
            var holder=switch(subject.role()){
                case DEFAULT->defaults.get(subject.domain());case ACTOR->event.executorHolder().orElse(null);
                case OBSERVER->event.observerHolder().orElse(null);case TARGET->event.targetHolder().orElse(null);
            };
            return holder!=null&&subject.domain().accepts(holder.type())?holder:null;
        };
    }
    public static StudioDataInput.Context freeze(EventContext event,StudioDataInput.Context base,List<StudioDataInput> references){
        if(references.stream().noneMatch(r->r.role()!=null))return base;
        var resolved=holders(event,Map.of());var contexts=new HashMap<StudioDataInput.Subject,StudioDataInput.Context>();
        for(var role:List.of(StudioDataInput.Role.ACTOR,StudioDataInput.Role.OBSERVER,StudioDataInput.Role.TARGET))for(var domain:role==StudioDataInput.Role.TARGET?List.of(VariableDomain.PLAYER,VariableDomain.ENTITY):List.of(VariableDomain.PLAYER)){
            var subject=new StudioDataInput.Subject(domain,role);if(references.stream().noneMatch(r->r.subject().equals(subject)))continue;var holder=resolved.resolve(subject);if(holder==null)continue;
            var values=new HashMap<VariableId,Double>();for(var ref:references)if(ref.kind()==StudioDataInput.Kind.VARIABLE&&ref.subject().equals(subject)){var id=VariableId.parse(ref.key());holder.effectiveRaw(id).ifPresent(v->values.put(id,v));}
            contexts.put(subject,new StudioDataInput.Context(){
                public boolean available(VariableDomain d){return d==domain;}
                public OptionalDouble variable(VariableDomain d,VariableId id){var v=values.get(id);return d==domain&&v!=null?OptionalDouble.of(v):OptionalDouble.empty();}
                public OptionalDouble builtin(VariableDomain d,String key){if(key.startsWith(CanvasTriggerQuota.PREFIX)&&holder instanceof TriggerQuotaTarget target)return OptionalDouble.of(target.triggerQuota(CanvasTriggerQuota.parse(key)).remaining());return d==VariableDomain.PLAYER&&key.startsWith(PlayerIdentity.INPUT_PREFIX)?PlayerIdentity.read(key,UUID.fromString(holder.holderId()),holder.playerName()):base.builtin(subject,key);}
            });
        }
        var positions=new HashMap<String,CanvasRegion.Position>();for(String role:List.of("actor","observer","target")){var position=base.position(role);if(position!=null)positions.put(role,position);}
        return new StudioRoleContext(base,contexts,positions);
    }
    private CanvasEventSubjects(){}
}
