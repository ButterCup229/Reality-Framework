package com.reality.core.creator.rule;

import com.reality.core.creator.trigger.CanvasEventProgram;

import java.util.*;

/** Explicit native world output, never a variable binding or a publication side effect. */
public record CanvasWorldAction(String kind,String mode,long value,boolean enabled) {
    public CanvasWorldAction {
        if(!Set.of("time","weather","rule").contains(kind)||mode==null)throw new IllegalArgumentException("世界设置类型无效");
        switch(kind){
            case "time"->{if(!Set.of("set","add").contains(mode)||value < -9_007_199_254_740_991L||value>9_007_199_254_740_991L)throw new IllegalArgumentException("世界时间需要可精确保存的整数 tick");}
            case "weather"->{if(!Set.of("clear","rain","thunder").contains(mode)||value<1||value>Integer.MAX_VALUE)throw new IllegalArgumentException("天气持续时间需要 1–2147483647 整数 tick");}
            case "rule"->{if(!mode.matches("[a-zA-Z][a-zA-Z0-9_]{0,127}")||value!=0)throw new IllegalArgumentException("布尔游戏规则名称无效");}
        }
    }
    public record Value(String operation,long number,boolean flag,String text){}
    private record Proposal(Value value,int priority){}
    /** Resolve individual native properties, so time's daylight flag also conflicts
     * correctly with an explicit doDaylightCycle output. Additive time outputs sum. */
    public static Map<String,Value> resolve(List<CanvasEventProgram.Effect> effects){
        var groups=new LinkedHashMap<String,List<Proposal>>();
        for(var e:effects){var a=Objects.requireNonNull(e.worldAction());
            switch(a.kind()){
                case "time"->{add(groups,"time",new Value(a.mode(),a.value(),false,""),e.priority());add(groups,"rule:doDaylightCycle",new Value("set",0,a.enabled(),""),e.priority());}
                case "weather"->add(groups,"weather",new Value("set",a.value(),false,a.mode()),e.priority());
                case "rule"->add(groups,"rule:"+a.mode(),new Value("set",0,a.enabled(),""),e.priority());
            }
        }
        var result=new LinkedHashMap<String,Value>();
        for(var entry:groups.entrySet()){
            var group=entry.getValue();Value selected;
            if(entry.getKey().equals("time")&&group.stream().allMatch(p->p.value().operation().equals("add"))){long sum=0;for(var p:group)sum=Math.addExact(sum,p.value().number());selected=new Value("add",sum,false,"");}
            else{int priority=group.stream().mapToInt(Proposal::priority).max().orElseThrow();var top=group.stream().filter(p->p.priority()==priority).toList();selected=top.getFirst().value();var expected=selected;
                if(top.stream().anyMatch(p->!p.value().equals(expected)))throw new IllegalArgumentException("同优先级世界设置冲突："+entry.getKey());}
            result.put(entry.getKey(),selected);
        }
        return Collections.unmodifiableMap(result);
    }
    private static void add(Map<String,List<Proposal>> groups,String channel,Value value,int priority){groups.computeIfAbsent(channel,k->new ArrayList<>()).add(new Proposal(value,priority));}
}
