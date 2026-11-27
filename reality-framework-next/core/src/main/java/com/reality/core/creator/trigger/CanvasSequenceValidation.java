package com.reality.core.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventProgram.Node;
import com.reality.core.event.EventType;
import java.util.HashMap;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import static com.reality.core.creator.trigger.CanvasEventProgram.actionIntervalEvent;
import static com.reality.core.creator.trigger.CanvasEventProgram.spatialEvent;

/** Validates the stage list against its graph and cross-checks the published source identities. */
final class CanvasSequenceValidation {
    private CanvasSequenceValidation() {}

    static void validate(CanvasEventSequence sequence, CanvasEventCombination combination, List<Node> nodes,
                         CanvasTimeWindow timeWindow, Long actionInterval, CanvasObjectChangeWatch changeWatch,
                         CanvasTimer schedule, CanvasTriggerMounts.Range transition) {
        boolean staged=combination!=null&&combination.mode().equals("staged");
        if(combination==null||!staged&&(!combination.mode().equals("ordered")||combination.events().size()!=sequence.stages().size())
                ||timeWindow!=null||actionInterval!=null)
            throw new IllegalArgumentException("连续触发必须保留逐步入口，不能使用整图冻结条件");
        if(nodes.stream().filter(Node::trigger).count()!=sequence.stages().size())throw new IllegalArgumentException("连续触发入口数量不一致");
        for(int i=0;i<sequence.stages().size();i++){
            var stage=sequence.stages().get(i);
            if(stage.node()>=nodes.size()||!nodes.get(stage.node()).trigger()||staged!=(stage.input()!=null)||stage.actionInterval()!=null&&(staged?stage.input().events().size()!=1||!actionIntervalEvent(stage.input().events().getFirst()):!actionIntervalEvent(combination.events().get(i))))
                throw new IllegalArgumentException("连续触发步骤配置无效");
        }
        if(staged&&!combination.events().equals(sequence.stages().stream().flatMap(s->s.input().events().stream()).distinct().toList()))throw new IllegalArgumentException("分步组合输入与各卡事件不一致");
        if(changeWatch!=null&&!staged)throw new IllegalArgumentException("连续变化必须保存各步骤的监听来源");
        if(changeWatch!=null||sequence.stages().stream().anyMatch(s->s.source()!=null)){
            for(var stage:sequence.stages())if(stage.input().events().stream().anyMatch(e->e==EventType.INTERVAL||e==EventType.VARIABLE_CHANGED||spatialEvent(e))&&stage.source()==null)
                throw new IllegalArgumentException("每个自动触发步骤必须保存自己的来源");
            var sources=sequence.stages().stream().map(CanvasEventSequence.Stage::source).filter(Objects::nonNull).toList();
            if(!Objects.equals(schedule,sources.stream().map(CanvasEventSource::clock).filter(Objects::nonNull).findFirst().orElse(null))
                    ||!Objects.equals(transition==null?null:transition.region(),sources.stream().map(CanvasEventSource::range).filter(Objects::nonNull).map(CanvasTriggerMounts.Range::region).findFirst().orElse(null)))
                throw new IllegalArgumentException("兼容入口必须对应本流程的第一个自动来源");
            var seen=new HashMap<UUID,CanvasEventSource>();
            for(var source:sources){var prior=seen.putIfAbsent(source.id(),source);if(prior!=null&&!prior.equals(source))throw new IllegalArgumentException("自动来源身份重复但配置不同");}
            if(!Objects.equals(changeWatch,CanvasObjectChangeWatch.union(sources.stream().map(CanvasEventSource::change).filter(Objects::nonNull).toList())))throw new IllegalArgumentException("变化订阅必须包含各触发卡的实际监听来源");
        }
    }
}
