package com.reality.core.creator.effect;

import com.reality.core.holder.RuleEffectSource;
import java.util.*;
import java.util.function.Predicate;

/** Pure per-attribute state; time advances only while the recipient ticks, like native buffs. */
public record TimedAttributeState(double base,double applied,List<Layer> layers) {
    public record Layer(String key,String operation,double value,int remaining,RuleEffectSource source){
        public Layer{if(key==null||key.isBlank()||key.length()>512||!Set.of("attribute_set","attribute_add").contains(operation)||!Double.isFinite(value)||remaining<=0)throw new IllegalArgumentException("Invalid timed attribute layer");}
    }
    public TimedAttributeState{if(!Double.isFinite(base)||!Double.isFinite(applied)||layers.size()>64)throw new IllegalArgumentException("Invalid timed attribute state");layers=List.copyOf(layers);}
    public static TimedAttributeState baseline(double value){return new TimedAttributeState(value,value,List.of());}
    public TimedAttributeState reconcile(double actual){
        // An unrelated base write supersedes our ownership; never restore stale data over it.
        return Double.compare(actual,applied)==0?this:baseline(actual);
    }
    public TimedAttributeState add(CanvasNativeAttributes.Action action,RuleEffectSource source){
        var next=new ArrayList<>(layers);double underlying=base;
        if(action.duration()==0){
            if(action.operation().equals("attribute_set")){underlying=action.value();next.clear();}
            else underlying+=action.value();
        }else{
            next.removeIf(l->l.key().equals(action.key())&&Objects.equals(l.source(),source));
            next.add(new Layer(action.key(),action.operation(),action.value(),action.duration(),source));
        }
        var bounds=CanvasNativeAttributes.ATTRIBUTES.get(action.attribute());
        double result=value(underlying,next);
        if(!bounds.accepts(underlying)||!bounds.accepts(result))throw new IllegalArgumentException("修改后属性超出原版范围："+action.attribute()+"，当前基础值 "+applied+"，结果 "+result+"；允许 "+bounds.min()+"–"+bounds.max()+"。增减是绝对值，不是百分比；本次整组效果未执行");
        return new TimedAttributeState(underlying,result,next);
    }
    public TimedAttributeState advance(CanvasNativeAttributes.Bounds bounds,Predicate<RuleEffectSource> active,boolean tick){
        var next=new ArrayList<Layer>();
        for(var layer:layers){
            int remaining=layer.remaining()-(tick?1:0);
            if(remaining>0&&active.test(layer.source()))next.add(new Layer(layer.key(),layer.operation(),layer.value(),remaining,layer.source()));
        }
        // Expiry can expose a different combination. Respect native bounds without reviving an expired layer.
        return new TimedAttributeState(base,Math.clamp(value(base,next),bounds.min(),bounds.max()),next);
    }
    private static double value(double base,List<Layer> layers){double value=base;for(var layer:layers)value=layer.operation().equals("attribute_set")?layer.value():value+layer.value();return value;}
}
