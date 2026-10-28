package com.reality.core.creator.media;

import com.reality.core.creator.appearance.VisualAssetReference;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasRegion;

import com.reality.core.id.VariableId;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** A published, read-only alternate-view profile. It never represents a variable write. */
public record CanvasPeek(List<Value> values,Surface surface) {
    public CanvasPeek(List<Value> values){this(values,null);}
    /** Only the selected mesh parts act as optical apertures; never a second gameplay object. */
    public record Surface(String modelHash,List<String> parts){
        public Surface{
            parts=List.copyOf(parts);
            if(modelHash==null||!modelHash.matches("[0-9a-f]{64}")||parts.isEmpty()||parts.size()>256
                    ||new HashSet<>(parts).size()!=parts.size()||parts.stream().anyMatch(p->!p.matches("node:[0-9]{1,3}/primitive:[0-9]{1,3}")))throw new IllegalArgumentException("模型镜片绑定无效，请重新选择部件");
        }
        public boolean matches(VisualAssetReference model){return model!=null&&model.model()&&modelHash.equals(model.hash());}
    }
    public record Value(VariableDomain domain,String variable,double value){
        public Value{
            if(domain==null||domain==VariableDomain.LEGACY)throw new IllegalArgumentException("窥视覆盖需要明确的数值分区");
            variable=VariableId.parse(variable).toString();
            if(!Double.isFinite(value))throw new IllegalArgumentException("窥视预览数值必须有限");
        }
    }
    public CanvasPeek{
        values=List.copyOf(values);if(values.size()>32)throw new IllegalArgumentException("窥视覆盖最多 32 项");
        var seen=new HashSet<String>();for(var v:values)if(!seen.add(v.domain()+"/"+v.variable()))throw new IllegalArgumentException("窥视覆盖重复");
    }
    public Map<VariableReference,Double> overrides(){
        var result=new LinkedHashMap<VariableReference,Double>();for(var v:values){var id=VariableId.parse(v.variable());
            if(v.domain()==VariableDomain.PLAYER){result.put(VariableReference.player(id),v.value());result.put(VariableReference.observer(id),v.value());}
            else if(v.domain()==VariableDomain.WORLD){result.put(VariableReference.world(id),v.value());result.put(VariableReference.global(id),v.value());}
            else if(v.domain()==VariableDomain.ENTITY){result.put(VariableReference.target(id),v.value());result.put(VariableReference.of(com.reality.core.rule.model.VariableTargetType.HOLDER,id),v.value());}
            else if(v.domain()==VariableDomain.BLOCK)result.put(VariableReference.of(com.reality.core.rule.model.VariableTargetType.HOLDER,id),v.value());
            else if(v.domain()==VariableDomain.ITEM)result.put(VariableReference.heldItem(id),v.value());
        }return Map.copyOf(result);
    }
    public StudioDataInput.Context view(StudioDataInput.Context base){
        return new StudioDataInput.Context(){
            public boolean available(VariableDomain d){return base.available(d);}
            public boolean available(StudioDataInput.Subject s){return base.available(s);}
            public OptionalDouble variable(VariableDomain d,VariableId id){if(!base.available(d))return OptionalDouble.empty();for(var v:values)if(v.domain()==d&&v.variable().equals(id.toString()))return OptionalDouble.of(v.value());return base.variable(d,id);}
            public OptionalDouble variable(StudioDataInput.Subject s,VariableId id){if(!base.available(s))return OptionalDouble.empty();if(s.role()!=StudioDataInput.Role.TARGET)for(var v:values)if(v.domain()==s.domain()&&v.variable().equals(id.toString()))return OptionalDouble.of(v.value());return base.variable(s,id);}
            public OptionalDouble builtin(VariableDomain d,String key){return base.builtin(d,key);}
            public OptionalDouble builtin(StudioDataInput.Subject s,String key){return base.builtin(s,key);}
            public OptionalDouble timer(StudioDataInput.Subject s,VariableId id){return base.timer(s,id);}
            public CanvasRegion.Position position(String subject){return base.position(subject);}
        };
    }
}
