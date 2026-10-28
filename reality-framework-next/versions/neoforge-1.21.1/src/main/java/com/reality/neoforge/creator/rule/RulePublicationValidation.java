package com.reality.neoforge.creator.rule;
import com.reality.common.creator.authoring.ExternalRuleCompiler;
import com.reality.core.creator.rule.ExternalRule;
import com.reality.core.creator.script.CanvasJavaScript;
import com.reality.core.creator.trigger.CanvasEventProgram;
import com.reality.neoforge.creator.script.ExternalJavaScriptRuntime;
import com.reality.neoforge.holder.NativeStatusEffects;
import com.google.gson.JsonObject;
import com.reality.core.event.EventType;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import java.util.List;
import java.util.Objects;

/** Native rule preflight only. Does not publish, queue work, change rules or own a world. */
final class RulePublicationValidation {
    private RulePublicationValidation() {
    }
    static ExternalRuleCompiler.Result compileRule(JsonObject state, String board) {
        return validateRule(ExternalRuleCompiler.compile(state, board));
    }

    static ExternalRuleCompiler.Result validateRule(ExternalRuleCompiler.Result result) {
        for (var program : result.rule().eventPrograms()) {
            for (var node : program.nodes()) {
                if (node.effect() != null && node.effect().nativeStatus() != null) {
                    NativeStatusEffects.validate(node.effect().nativeStatus());
                }
            }
        }
        for (var script : scripts(result.rule())) {
            for (var access : script.permissions().values()) {
                for (var id : access.nativeStatuses()) {
                    if (!BuiltInRegistries.MOB_EFFECT.containsKey(ResourceLocation.parse(id))) {
                        throw new IllegalArgumentException("代码卡授权了游戏未注册的药水效果：" + id);
                    }
                }
            }
        }
        if (!scripts(result.rule()).isEmpty()) {
            ExternalJavaScriptRuntime.validateNativeStatuses(result.rule());
        }
        for (var p : result.rule().eventPrograms()) {
            if (result.rule().event().equals("sustain") || p.event() == EventType.CONDITION_SUSTAINED) {
                for (var n : p.nodes()) {
                    if (n.effect() != null && n.effect().nativeStatus() != null
                            && NativeStatusEffects.validate(n.effect().nativeStatus()).value().isInstantenous()) {
                        throw new IllegalArgumentException("瞬时药水请用明确事件或间隔 tick，不能作为持续状态续期");
                    }
                }
            }
        }
        return result;
    }

    static List<CanvasJavaScript> scripts(ExternalRule rule) {
        return rule.eventPrograms().stream()
                .flatMap(p -> p.nodes().stream())
                .map(CanvasEventProgram.Node::script)
                .filter(Objects::nonNull)
                .distinct().toList();
    }
}
