package com.reality.core.creator.trigger;

import com.reality.core.creator.trigger.CanvasEventProgram.Node;
import java.util.BitSet;
import java.util.HashSet;
import java.util.List;
import java.util.UUID;

/** Structural checks for the forward-only event graph, independent of event source validation. */
final class CanvasEventGraphValidation {
    private CanvasEventGraphValidation() {}

    static void validate(List<Node> nodes) {
        if (nodes.isEmpty() || nodes.size() > 256) throw new IllegalArgumentException("事件图容量无效");
        var scriptIds = new HashSet<UUID>();
        for (var node : nodes) {
            if (node.script() != null && !scriptIds.add(node.script().id())) {
                throw new IllegalArgumentException("同一事件图存在重复代码卡身份");
            }
        }
        if (!scriptIds.isEmpty()) {
            if (scriptIds.size() > 16) throw new IllegalArgumentException("同一事件图最多 16 张代码卡");
            validateScriptPaths(nodes);
        }
        for (int i = 0; i < nodes.size(); i++) {
            for (var edge : nodes.get(i).outputs()) {
                if (edge.target() <= i || edge.target() >= nodes.size()) throw new IllegalArgumentException("无效事件连接");
            }
        }
    }

    private static void validateScriptPaths(List<Node> nodes) {
        var reachable = new BitSet(nodes.size());
        reachable.set(0);
        boolean[] beforeTrigger = new boolean[nodes.size()];
        beforeTrigger[0] = true;
        for (int i = 0; i < nodes.size(); i++) {
            if (!reachable.get(i)) continue;
            var node = nodes.get(i);
            boolean action = node.effect() != null || node.script() != null;
            if (action && (beforeTrigger[i] || !node.outputs().isEmpty() || !node.tests().isEmpty()
                    || node.region() != null || node.trigger())) throw new IllegalArgumentException("代码图的输出须为触发后的独立末端");
            for (var edge : node.outputs()) {
                int target = edge.target();
                if (target <= i || target >= nodes.size()) continue;
                reachable.set(target);
                if (beforeTrigger[i] && !node.trigger()) beforeTrigger[target] = true;
            }
        }
        for (int i = 0; i < nodes.size(); i++) {
            var node = nodes.get(i);
            if ((node.script() != null || node.effect() != null) && !reachable.get(i)) {
                throw new IllegalArgumentException("代码图含不可达输出");
            }
        }
    }
}
