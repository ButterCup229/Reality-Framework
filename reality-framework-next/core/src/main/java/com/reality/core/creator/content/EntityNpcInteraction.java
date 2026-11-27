package com.reality.core.creator.content;

import com.reality.core.id.VariableId;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.variable.VariableDomain;
import java.util.List;
import java.util.OptionalDouble;

/** Text and offers belong to the object state selected for the interacting player. */
public record EntityNpcInteraction(String greeting,List<Choice> choices,List<Offer> offers) {
    public EntityNpcInteraction{
        greeting=text(greeting,1024,true);
        choices=choices==null?List.of():List.copyOf(choices);
        offers=offers==null?List.of():List.copyOf(offers);
        if(choices.size()>32||offers.size()>32)throw new IllegalArgumentException("每种互动最多 32 项");
    }
    public record Gate(VariableDomain domain,String variable,String op,double value){
        public Gate{
            if(domain!=VariableDomain.PLAYER&&domain!=VariableDomain.WORLD)throw new IllegalArgumentException("互动条件需要玩家或世界数值");
            variable=VariableId.parse(variable).toString();
            if(!List.of("has","missing","at_least").contains(op)||!Double.isFinite(value))throw new IllegalArgumentException("无效互动条件");
        }
        public boolean allows(OptionalDouble actual){
            return switch(op){case "has"->actual.isPresent();case "missing"->actual.isEmpty();default->actual.isPresent()&&actual.getAsDouble()>=value;};
        }
    }
    public record Choice(String label,String reply,Gate gate){
        public Choice{label=text(label,128,false);reply=text(reply,1024,false);}
    }
    public record Offer(String cost,int costCount,String result,int resultCount,Gate gate){
        public Offer{
            TargetKey.parse(cost);TargetKey.parse(result);
            if("minecraft:air".equals(cost)||"minecraft:air".equals(result)||costCount<1||costCount>2304||resultCount<1||resultCount>2304)
                throw new IllegalArgumentException("交易需要真实物品，数量在 1～2304 之间");
        }
    }
    private static String text(String value,int limit,boolean optional){
        if(value==null&&optional)return "";
        if(value==null||!optional&&value.isBlank()||value.length()>limit)throw new IllegalArgumentException("NPC 对话文字为空或过长");
        return value;
    }
}
