package com.reality.core.creator.trigger;

import java.util.*;

/** Resolve accounts once per definition, retaining old single-card clock identities.
 * A card repeated in several compiled paths still owns exactly one account. */
public final class CanvasBudgetSources {
    private CanvasBudgetSources(){}
    public record Entry(CanvasEventProgram program,CanvasTimeBudgetBinding binding,boolean sequential){}
    public static Map<UUID,Entry> entries(List<CanvasEventProgram> programs,Map<UUID,CanvasTimeBudgetBinding> bindings){
        var result=new LinkedHashMap<UUID,Entry>();
        for(var p:programs)if(p.sequence()!=null)for(var stage:p.sequence().stages())if(stage.budget()!=null){
            var b=stage.budget();var entry=new Entry(b.clockProgram(p.owner(),stage.input()),b.binding(),true);
            var prior=result.putIfAbsent(b.id(),entry);
            if(prior!=null&&!prior.equals(entry))throw new IllegalArgumentException("同一触发卡的储量或事件来源不一致");
        }
        for(var entry:bindings.entrySet()){
            var existing=result.get(entry.getKey());
            if(existing!=null){if(!existing.binding().equals(entry.getValue()))throw new IllegalArgumentException("步骤储量与对象账户不一致");continue;}
            var program=programs.stream().filter(p->entry.getKey().equals(p.id())&&p.sequence()==null).findFirst().orElseThrow(()->new IllegalArgumentException("计时入口不存在"));
            result.put(entry.getKey(),new Entry(program,entry.getValue(),false));
        }
        var names=new HashSet<String>();for(var entry:result.values())if(!names.add(entry.binding().id()))throw new IllegalArgumentException("计时储量身份重复");
        return Collections.unmodifiableMap(result);
    }
    public static List<CanvasTimeBudgetBinding> bindings(List<CanvasEventProgram> programs,List<CanvasTimeBudgetBinding> singles){
        var indexed=new LinkedHashMap<String,CanvasTimeBudgetBinding>();
        for(var b:singles)if(indexed.putIfAbsent(b.id(),b)!=null)throw new IllegalArgumentException("计时储量身份重复");
        var sources=entries(programs,Map.of());for(var e:sources.values()){
            var prior=indexed.putIfAbsent(e.binding().id(),e.binding());
            if(prior!=null&&!prior.equals(e.binding()))throw new IllegalArgumentException("步骤储量与独立入口不一致");
        }
        return List.copyOf(indexed.values());
    }
    public static boolean sequential(CanvasEventProgram program,Map<UUID,Entry> sources){
        return !CanvasSequenceBudget.of(program).isEmpty()||program.sequence()==null&&sources.containsKey(program.id())&&sources.get(program.id()).sequential();
    }
}
