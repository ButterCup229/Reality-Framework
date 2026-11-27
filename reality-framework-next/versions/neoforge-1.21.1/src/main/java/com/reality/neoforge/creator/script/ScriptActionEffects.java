package com.reality.neoforge.creator.script;

import com.reality.common.script.javascript.JavaScriptAction;
import com.reality.common.script.javascript.JavaScriptRole;
import com.reality.core.creator.graph.StudioDataInput;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.core.creator.trigger.CanvasEventProgram.Effect;
import com.reality.core.creator.trigger.CanvasEventProgram.ScriptCall;
import com.reality.core.variable.VariableDomain;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/** Translates worker proposals using the original validated script and its captured roles.
 * Completion callbacks can run off-thread, so this class has no access to the game world. */
final class ScriptActionEffects {
    private ScriptActionEffects() {}

    static Effect forGraph(ScriptCall call, JavaScriptAction action, int index, Set<StudioDataInput.Subject> holders,
                           Map<JavaScriptRole, VariableDomain> nativeDomains) {
        if (action.operation() == JavaScriptAction.Operation.ROTATION) {
            if (!holders.contains(CanvasJavaScript.subject("actor", VariableDomain.PLAYER)))
                throw new IllegalArgumentException("转向需要实际触发玩家");
            return rotation(call, action, index);
        }
        String target = action.target().wireName();
        VariableDomain domain;
        CanvasJavaScript.Binding binding = null;
        if (action.operation() == JavaScriptAction.Operation.STATUS) {
            domain = nativeDomains.get(action.target());
            if (domain == null) throw new IllegalArgumentException("代码没有实际药水目标");
        } else {
            binding = call.script().permissions(target).variables().get(action.variable());
            if (binding == null) throw new IllegalArgumentException("代码输出没有授权数值映射");
            domain = binding.domain();
        }
        var role = CanvasJavaScript.subject(target, domain).role();
        return effect(call, action, index, domain, role == StudioDataInput.Role.DEFAULT ? null : role, binding);
    }

    static Effect forGlobalRule(ScriptCall call, JavaScriptAction action, int index) {
        if (action.operation() == JavaScriptAction.Operation.ROTATION) return rotation(call, action, index);
        var domain = switch (action.target()) {
            case WORLD -> VariableDomain.WORLD;
            case ACTOR -> VariableDomain.PLAYER;
            default -> throw new IllegalArgumentException("全局代码输出没有已授权目标");
        };
        var role = domain == VariableDomain.PLAYER ? StudioDataInput.Role.ACTOR : null;
        var binding = call.script().permissions(action.target().wireName()).variables().get(action.variable());
        if (action.operation() != JavaScriptAction.Operation.STATUS && (binding == null || binding.domain() != domain))
            throw new IllegalArgumentException("代码输出缺少规范数值映射");
        return effect(call, action, index, domain, role, binding);
    }

    private static Effect effect(ScriptCall call, JavaScriptAction action, int index, VariableDomain domain,
                                 StudioDataInput.Role role, CanvasJavaScript.Binding binding) {
        String source = source(call, index);
        if (action.operation() == JavaScriptAction.Operation.STATUS) {
            var status = new CanvasEventProgram.NativeStatus(action.statusId(), action.durationTicks(), (int) action.value(), true);
            return new Effect("status", domain, null, 0, call.priority(), null, source, role, null, status);
        }
        var buff = action.operation() == JavaScriptAction.Operation.BUFF
                ? new CanvasEventProgram.Status(action.statusId(), action.durationTicks(), true) : null;
        return new Effect(action.operation().name().toLowerCase(Locale.ROOT), domain, binding.canonicalId(),
                action.value(), call.priority(), null, source, role, buff, null);
    }

    private static Effect rotation(ScriptCall call, JavaScriptAction action, int index) {
        var rotation = new CanvasEventProgram.Rotation((float) action.value(), action.pitch().floatValue());
        return Effect.rotateActor(rotation, call.priority(), source(call, index));
    }

    private static String source(ScriptCall call, int index) {
        return "javascript:" + call.script().id() + ":" + index;
    }
}
