package com.reality.core.creator.rule;

import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.trigger.CanvasBudgetReferences;
import com.reality.core.creator.trigger.CanvasBudgetSources;
import com.reality.core.creator.trigger.CanvasEventCombination;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventSource;
import com.reality.core.creator.trigger.CanvasRegion;
import com.reality.core.creator.trigger.CanvasTimeBudgetBinding;

import com.reality.core.event.EventType;
import com.reality.core.variable.VariableDomain;
import java.util.*;

/** One authored rule, many real input paths. Publication/enabling still has one generation. */
public record ExternalRuleFlow(List<Route> routes, Map<UUID,CanvasTimeBudgetBinding> budgets,Set<UUID> functionClocks) {
    public ExternalRuleFlow(List<Route> routes,Map<UUID,CanvasTimeBudgetBinding> budgets){this(routes,budgets,Set.of());}
    public record Route(CanvasEventProgram program,List<String> dimensions) {
        public Route {
            Objects.requireNonNull(program);dimensions=List.copyOf(dimensions);
            if(program.id()==null||dimensions.size()!=(program.sequence()==null?1:program.sequence().stages().size())
                    ||dimensions.stream().anyMatch(d->d==null||d.length()>256||!d.matches("([a-z0-9_.-]+:[a-z0-9_./-]+|\\*)")))
                throw new IllegalArgumentException("全局流程的来源或维度入口不完整");
        }
        /** Dimension belongs to the current input, not a guard frozen in an earlier step. */
        public boolean accepts(EventType event,long now,CanvasEventCombination.State previous,StudioDataInput.Context input,String dimension) {
            if(!program.accepts(event))return false;
            int gate=0;
            if(program.sequence()!=null){
                var old=program.combination().mode().equals("staged")?program.sequence().normalized(now,previous):program.combination().normalized(now,previous);
                gate=program.combination().mode().equals("staged")?program.sequence().candidate(event,old,input)
                        :program.combination().events().get(old.cursor())==event?old.cursor():program.combination().events().indexOf(event);
                if(gate<0)return false;
            }
            return dimensions.get(gate).equals("*")||dimensions.get(gate).equals(dimension);
        }
    }
    public ExternalRuleFlow {
        routes=List.copyOf(routes);budgets=Map.copyOf(budgets);functionClocks=functionClocks==null?Set.of():Set.copyOf(functionClocks);
        if(routes.isEmpty()||routes.size()>128)throw new IllegalArgumentException("全局流程需要 1–128 条有效输出路径");
        var ids=new HashSet<UUID>();var programs=routes.stream().map(Route::program).toList();
        for(var route:routes){
            var p=route.program();if(!ids.add(p.id()))throw new IllegalArgumentException("全局流程身份重复");
            for(var n:p.nodes())if(n.script()!=null&&!Set.of("actor","world").containsAll(n.script().permissions().keySet()))throw new IllegalArgumentException("全局代码使用实际事件玩家与世界，不能借其它角色");
            if(p.functionSource()!=null&&!functionClocks.contains(p.functionSource()))throw new IllegalArgumentException("全局功能来源缺少原始定时时钟");
            for(var event:p.combination()==null?List.of(p.event()):p.combination().events())ExternalRule.eventName(event);
            for(var r:p.references())subject(r.subject());
            if(p.changeWatch()!=null)for(var r:p.changeWatch().references())subject(r.subject());
            for(var n:p.nodes()){
                if(n.effect()!=null)subject(n.effect().subject());
                if(n.region()!=null)region(n.region());
            }
            for(var s:p.eventSources())if(s.range()!=null)region(s.range().region());
            if(p.delay()!=null&&p.delay().range()!=null)region(p.delay().range().region());
            if(p.sequence()!=null)for(var s:p.sequence().stages()){
                if(s.cancellation()!=null)region(s.cancellation().range().region());
                if(s.budget()!=null){s.budget().validate(s,actualEvents());if(!s.budget().binding().equals(budgets.get(s.budget().id())))throw new IllegalArgumentException("全局步骤缺少计时账户");}
            }
        }
        CanvasEventProgram.validateClocks(programs);
        var availableClocks=programs.stream().flatMap(p->p.eventSources().stream()).filter(s->s.clock()!=null).map(CanvasEventSource::id).collect(java.util.stream.Collectors.toSet());
        if(!availableClocks.containsAll(functionClocks))throw new IllegalArgumentException("全局功能时钟没有对应事件来源");
        var sources=CanvasBudgetSources.entries(programs,budgets);
        for(var entry:sources.values())entry.binding().validateEvent(entry.program(),actualEvents(),true,true);
        CanvasBudgetReferences.validate(VariableDomain.WORLD,null,List.copyOf(budgets.values()),programs);
    }
    public List<CanvasEventProgram> programs(){return routes.stream().map(Route::program).toList();}
    public void validateScope(String scope){
        if(scope.equals("world"))for(var p:programs()){
            if((p.combination()==null?List.of(p.event()):p.combination().events()).stream().anyMatch(e->e!=EventType.INTERVAL&&e!=EventType.CONDITION_SUSTAINED&&e!=EventType.DAY_CHANGED&&e!=EventType.VARIABLE_CHANGED&&!ExternalRule.worldEvent(e))
                    ||p.references().stream().anyMatch(r->r.source()!=VariableDomain.WORLD)
                    ||p.changeWatch()!=null&&p.changeWatch().references().stream().anyMatch(r->r.source()!=VariableDomain.WORLD)
                    ||p.nodes().stream().anyMatch(n->n.region()!=null||n.effect()!=null&&n.effect().target()!=VariableDomain.WORLD||n.script()!=null&&n.script().permissions().containsKey("actor"))
                    ||p.delay()!=null&&p.delay().range()!=null&&p.delay().range().enabled())
                throw new IllegalArgumentException("世界独立流程只接受自动时钟与世界数据；玩家动作／位置需要按玩家执行");
        }
        if(!scope.equals("event")&&!budgets.isEmpty())throw new IllegalArgumentException("全局计时消费需要真实玩家入口，不能代全体玩家执行动作");
        if(scope.equals("all")&&programs().stream().anyMatch(p->p.combination()!=null||(p.combination()==null?List.of(p.event()):p.combination().events()).stream().anyMatch(e->e!=EventType.INTERVAL&&e!=EventType.CONDITION_SUSTAINED&&e!=EventType.DAY_CHANGED&&e!=EventType.VARIABLE_CHANGED&&!ExternalRule.worldEvent(e)&&!CanvasEventProgram.spatialEvent(e))))
            throw new IllegalArgumentException("动作及多事件进度按每名玩家分别保存，请选择事件玩家执行");
    }
    public static Set<EventType> actualEvents(){return ExternalRule.PLAYER_EVENTS.stream().filter(e->!e.equals("equipment_tick")).map(ExternalRule::eventType).collect(java.util.stream.Collectors.toUnmodifiableSet());}
    private static void subject(StudioDataInput.Subject s){
        if(!Set.of(VariableDomain.PLAYER,VariableDomain.WORLD).contains(s.domain())||!Set.of(StudioDataInput.Role.DEFAULT,StudioDataInput.Role.ACTOR).contains(s.role()))
            throw new IllegalArgumentException("全局流程使用实际玩家与世界，不借用物品、命中目标或观察者");
    }
    private static void region(CanvasRegion r){if(!r.subject().equals("actor")||r.shape().equals("sphere")&&!Set.of("fixed","actor").contains(r.origin()))throw new IllegalArgumentException("全局范围检查本次玩家，球心可选固定位置或本次玩家");}
}
