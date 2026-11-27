package com.reality.core.creator.trigger;

import com.reality.core.creator.graph.CanvasRandomContext;
import com.reality.core.creator.graph.StudioDataInput;

import java.util.*;
import com.reality.core.creator.trigger.CanvasEventProgram.*;

/** Pure traversal of an accepted event graph; never runs scripts or changes holders. */
final class CanvasEventEvaluator {
    private CanvasEventEvaluator() {}

    static Integer triggerPriority(CanvasEventProgram program, StudioDataInput.Context context, int stop) {
        var nodes = program.nodes();
        int[] incoming = emptyPriorities(nodes.size());
        incoming[0] = -1;
        for (int i = 0; i < nodes.size(); i++) {
            if (incoming[i] == Integer.MIN_VALUE) continue;
            var node = nodes.get(i);
            if (node.effect() != null || node.script() != null) continue;
            Boolean verdict = test(program, i, node, context);
            if (verdict == null) continue;
            if (node.trigger() && verdict && (stop < 0 || i == stop)) return incoming[i];
            propagate(node, incoming, incoming[i], verdict);
        }
        return null;
    }

    // 这里只输出效果／脚本提案，次数消耗也随提案提交，不在遍历时直接扣除。
    // 一次事件共用随机上下文；延迟续跑从已接受的触发之后继续，不能重新判定已冻结的前缀。
    static Evaluation evaluatePlan(CanvasEventProgram program, StudioDataInput.Context context, Integer resumePriority) {
        context=CanvasRandomContext.event(context);
        var nodes = program.nodes();
        var sequence = program.sequence();
        int[] incoming = emptyPriorities(nodes.size());
        var quotas = new HashMap<Integer,LinkedHashMap<String,CanvasTriggerQuota>>();
        if (resumePriority == null) {
            incoming[0] = -1;
        } else {
            // Resume after the accepted trigger. Do not recheck the frozen prefix.
            for (int i = 0; i < nodes.size(); i++) {
                var node = nodes.get(i);
                if (node.trigger() && (sequence == null || i == sequence.lastNode())) {
                    var accepted=new LinkedHashMap<String,CanvasTriggerQuota>();
                    for(int j=0;j<=i;j++)if(nodes.get(j).trigger())for(var q:CanvasTriggerQuota.of(nodes.get(j)))accepted.put(q.key(),q);
                    for (var edge : node.outputs()) if (edge.yes()){incoming[edge.target()] = resumePriority;quotas.put(edge.target(),new LinkedHashMap<>(accepted));}
                }
            }
        }
        var result = new ArrayList<Effect>();
        var scripts = new ArrayList<ScriptCall>();
        for (int i = 0; i < nodes.size(); i++) {
            if (incoming[i] == Integer.MIN_VALUE) continue;
            var node = nodes.get(i);
            int priority = incoming[i];
            var limits=new LinkedHashMap<>(quotas.getOrDefault(i,new LinkedHashMap<>()));
            if (node.script() != null) {
                for(var q:limits.values())result.add(q.effect("quota_use",1,"quota:"+q.id()));
                scripts.add(new ScriptCall(node.script(), priority));
                continue;
            }
            if (node.effect() != null) {
                for(var q:limits.values())result.add(q.effect("quota_use",1,"quota:"+q.id()));
                var effect = node.effect();
                result.add(new Effect(effect.operation(), effect.target(), effect.variable(), effect.value(),
                        priority, effect.grantSource(), effect.sourceId(), effect.role(), effect.status(),
                        effect.nativeStatus(), effect.timing(), effect.worldAction(), effect.displayAction(), effect.behaviorAction(), effect.mediaAction()==null?null:effect.mediaAction().resolved(context),effect.recipients(),effect.attributeDuration(),effect.inventoryAction(),effect.rotation()));
                continue;
            }
            Boolean verdict = test(program, i, node, context);
            if (verdict != null){
                if(node.trigger()&&verdict)for(var q:CanvasTriggerQuota.of(node))limits.put(q.key(),q);
                int nextPriority=node.priority()==Integer.MIN_VALUE?priority:node.priority();
                for(var edge:node.outputs())if(edge.yes()==verdict){
                    if(nextPriority>incoming[edge.target()])quotas.put(edge.target(),new LinkedHashMap<>(limits));
                    else if(nextPriority==incoming[edge.target()])quotas.computeIfAbsent(edge.target(),k->new LinkedHashMap<>()).putAll(limits);
                }
                propagate(node, incoming, priority, verdict);
            }
        }
        return new Evaluation(result, scripts);
    }

    private static int[] emptyPriorities(int size) {
        var priorities = new int[size];
        Arrays.fill(priorities, Integer.MIN_VALUE);
        return priorities;
    }

    private static Boolean test(CanvasEventProgram program,int index,Node node, StudioDataInput.Context context) {
        var cached=context==null||node.tests().isEmpty()?null:context.condition(program.id(),index);if(cached!=null)return cached.value();
        if(node.trigger()&&!CanvasTriggerQuota.of(node).isEmpty()){
            var verdict=CanvasItemProgram.test(node.tests(),node.all(),context);
            if(!Boolean.TRUE.equals(verdict))return verdict;
        }
        return node.region() == null ? CanvasItemProgram.test(node.tests(), node.all(), context)
                : node.region().contains(context);
    }

    private static void propagate(Node node, int[] incoming, int inheritedPriority, boolean verdict) {
        int priority = node.priority() == Integer.MIN_VALUE ? inheritedPriority : node.priority();
        for (var edge : node.outputs()) {
            if (edge.yes() == verdict) incoming[edge.target()] = Math.max(incoming[edge.target()], priority);
        }
    }
}
