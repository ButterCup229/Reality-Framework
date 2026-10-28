package com.reality.core.creator.effect;

import com.reality.core.creator.trigger.CanvasEventProgram;

import java.util.*;

/** Explicit native attributes, separate from the authored variable database. */
public final class CanvasNativeAttributes {
    public record Bounds(double min,double max) {
        public boolean accepts(double value){return Double.isFinite(value)&&value>=min&&value<=max;}
    }
    public static final Map<String,Bounds> ATTRIBUTES=Map.ofEntries(
            Map.entry("max_health",new Bounds(1,1024)),
            Map.entry("attack_damage",new Bounds(0,2048)),
            Map.entry("attack_speed",new Bounds(0,1024)),
            Map.entry("armor",new Bounds(0,30)),
            Map.entry("armor_toughness",new Bounds(0,20)),
            Map.entry("knockback_resistance",new Bounds(0,1)),
            Map.entry("entity_interaction_range",new Bounds(0,64)),
            Map.entry("block_interaction_range",new Bounds(0,64)),
            Map.entry("movement_speed",new Bounds(0,1024)),
            Map.entry("block_break_speed",new Bounds(0,1024)));
    public static boolean operation(String operation){return Set.of("damage","heal","food_add","food_set","attribute_set","attribute_add").contains(operation);}
    public static void validate(String operation,String attribute,double value){
        if(!Double.isFinite(value))throw new IllegalArgumentException("属性效果必须使用有限数字");
        if(operation.equals("damage")||operation.equals("heal")){
            if(attribute!=null||value<=0||value>Float.MAX_VALUE)throw new IllegalArgumentException("伤害／治疗需要正数，且不能引用数据库数值");
        }else if(operation.equals("food_add")||operation.equals("food_set")){
            if(attribute!=null||value!=Math.rint(value)||Math.abs(value)>Integer.MAX_VALUE||operation.equals("food_set")&&(value<0||value>20))throw new IllegalArgumentException("饥饿度需要整数，设置范围为 0–20");
        }else if(operation.equals("attribute_set")||operation.equals("attribute_add")){
            var bounds=ATTRIBUTES.get(attribute);
            if(bounds==null||operation.equals("attribute_set")&&!bounds.accepts(value))throw new IllegalArgumentException("未知原版属性或设置值超出原版范围："+attribute);
        }else throw new IllegalArgumentException("未知原版属性效果");
    }
    public record Action(String operation,String attribute,double value){public Action{validate(operation,attribute,value);}}
    /** Same-card fanout was deduplicated by the effect engine. Distinct additions sum once. */
    public static List<Action> resolve(List<CanvasEventProgram.Effect> effects){
        var groups=new LinkedHashMap<String,List<CanvasEventProgram.Effect>>();
        for(var e:effects){validate(e.operation(),e.variable(),e.value());String key=e.operation().startsWith("attribute_")?e.variable():e.operation().startsWith("food_")?"food":"health";groups.computeIfAbsent(key,k->new ArrayList<>()).add(e);}
        var result=new ArrayList<Action>();
        for(var group:groups.values()){
            var first=group.getFirst();String op=first.operation();
            if(Set.of("attribute_add","damage","heal","food_add").contains(op)&&group.stream().allMatch(e->e.operation().equals(op))){
                double total=group.stream().map(e->java.math.BigDecimal.valueOf(e.value())).reduce(java.math.BigDecimal.ZERO,java.math.BigDecimal::add).doubleValue();
                result.add(new Action(op,first.variable(),total));
            }else{
                int priority=group.stream().mapToInt(CanvasEventProgram.Effect::priority).max().orElseThrow();
                var top=group.stream().filter(e->e.priority()==priority).toList();var chosen=top.getFirst();
                if(top.stream().anyMatch(e->!e.operation().equals(chosen.operation())||Double.compare(e.value(),chosen.value())!=0))throw new IllegalArgumentException("同优先级属性效果冲突："+(chosen.variable()==null?"生命":chosen.variable()));
                result.add(new Action(chosen.operation(),chosen.variable(),chosen.value()));
            }
        }
        return List.copyOf(result);
    }
    private CanvasNativeAttributes(){}
}
