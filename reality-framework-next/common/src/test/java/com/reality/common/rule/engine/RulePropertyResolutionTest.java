package com.reality.common.rule.engine;

import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.PropertyOverrideStatus;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.RuleResolution;
import com.reality.core.rule.model.RuleTraceStatus;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RulePropertyResolutionTest {

    private final RuleEngine engine = new RuleEngine();
    private final TargetDescriptor target = new TargetDescriptor(
            TargetKey.parse("reality:instance/room-17"),
            TargetKey.parse("reality:room"),
            java.util.Set.of(TargetKey.parse("reality:haunted"))
    );
    private final SimpleEvaluationContext context = SimpleEvaluationContext.builder(UUID.randomUUID()).build();

    @Test
    void moreSpecificScopesWinPerPropertyWhileOtherPropertiesMerge() {
        RuleDefinition global = rule("global", TargetSelector.global(), 0, 0,
                Map.of("visual.tint", RulePropertyValue.text("black"),
                        "audio.ambient", RulePropertyValue.text("low")));
        RuleDefinition type = rule("type", TargetSelector.type(TargetKey.parse("reality:room")), 0, 0,
                Map.of("visual.tint", RulePropertyValue.text("blue")));
        RuleDefinition tag = rule("tag", TargetSelector.groupOrTag(TargetKey.parse("reality:haunted")), 0, 0,
                Map.of("audio.ambient", RulePropertyValue.text("whisper")));
        RuleDefinition instance = rule("instance", TargetSelector.instance(TargetKey.parse("reality:instance/room-17")), 0, 0,
                Map.of("interaction.passable", RulePropertyValue.flag(false)));

        RuleResolution result = engine.resolveProperties(List.of(global, type, tag, instance), target, context,
                Map.of("material", RulePropertyValue.text("stone")));

        assertEquals(RulePropertyValue.text("blue"), result.properties().get("visual.tint"));
        assertEquals(RulePropertyValue.text("whisper"), result.properties().get("audio.ambient"));
        assertEquals(RulePropertyValue.flag(false), result.properties().get("interaction.passable"));
        assertEquals(RulePropertyValue.text("stone"), result.properties().get("material"));
        assertEquals(RuleId.parse("reality:type"), result.sourceOf("visual.tint").orElseThrow());
        assertEquals(RuleId.parse("reality:tag"), result.sourceOf("audio.ambient").orElseThrow());
        assertEquals(RuleId.parse("reality:instance"), result.sourceOf("interaction.passable").orElseThrow());
        assertFalse(result.sourceOf("material").isPresent());
    }

    @Test
    void priorityThenExplicitOrderAreStableRegardlessOfInputOrder() {
        RuleDefinition lowerPriority = rule("lower_priority", TargetSelector.global(), 10, 99,
                Map.of("visual.tint", RulePropertyValue.text("gray")));
        RuleDefinition higherPriority = rule("higher_priority", TargetSelector.global(), 20, 0,
                Map.of("visual.tint", RulePropertyValue.text("white")));
        RuleDefinition lowerOrder = rule("lower_order", TargetSelector.groupOrTag(TargetKey.parse("reality:haunted")), 5, 1,
                Map.of("audio.ambient", RulePropertyValue.text("wind")));
        RuleDefinition higherOrder = rule("higher_order", TargetSelector.groupOrTag(TargetKey.parse("reality:haunted")), 5, 2,
                Map.of("audio.ambient", RulePropertyValue.text("voices")));

        RuleResolution first = engine.resolveProperties(
                List.of(lowerPriority, higherOrder, lowerOrder, higherPriority), target, context, Map.of());
        RuleResolution reversed = engine.resolveProperties(
                List.of(higherPriority, lowerOrder, higherOrder, lowerPriority), target, context, Map.of());

        assertEquals(first, reversed);
        assertEquals(RulePropertyValue.text("white"), first.properties().get("visual.tint"));
        assertEquals(RulePropertyValue.text("voices"), first.properties().get("audio.ambient"));
        assertEquals(RuleId.parse("reality:higher_priority"), first.sourceOf("visual.tint").orElseThrow());
        assertEquals(RuleId.parse("reality:higher_order"), first.sourceOf("audio.ambient").orElseThrow());
    }

    @Test
    void traceExplainsRulesAndEachOverriddenProperty() {
        RuleDefinition global = rule("global", TargetSelector.global(), 0, 0,
                Map.of("visual.tint", RulePropertyValue.text("black")));
        RuleDefinition type = rule("type", TargetSelector.type(TargetKey.parse("reality:room")), 0, 0,
                Map.of("visual.tint", RulePropertyValue.text("blue"),
                        "audio.ambient", RulePropertyValue.text("drip")));
        RuleDefinition otherType = rule("other", TargetSelector.type(TargetKey.parse("reality:forest")), 0, 0,
                Map.of("visual.tint", RulePropertyValue.text("green")));
        RuleDefinition disabled = new RuleDefinition(
                RuleId.parse("reality:disabled"), "disabled", "", TargetSelector.global(), 0, 0,
                1, 0, false, ignored -> true, Map.of("x", RulePropertyValue.flag(true)), List.of());

        RuleResolution result = engine.resolveProperties(List.of(global, otherType, disabled, type), target, context, Map.of());

        var typeTrace = result.trace().stream().filter(entry -> entry.ruleId().equals(type.id())).findFirst().orElseThrow();
        var globalTrace = result.trace().stream().filter(entry -> entry.ruleId().equals(global.id())).findFirst().orElseThrow();
        assertEquals(RuleTraceStatus.MATCHED, typeTrace.status());
        assertEquals(2, typeTrace.propertyDecisions().size());
        assertEquals(RuleTraceStatus.MATCHED, globalTrace.status());
        assertEquals(PropertyOverrideStatus.RETAINED_HIGHER_PRECEDENCE,
                globalTrace.propertyDecisions().get(0).status());
        assertEquals(type.id(), globalTrace.propertyDecisions().get(0).finalSource());
        assertTrue(result.trace().stream().anyMatch(entry -> entry.ruleId().equals(otherType.id())
                && entry.status() == RuleTraceStatus.TARGET_MISMATCH));
        assertTrue(result.trace().stream().anyMatch(entry -> entry.ruleId().equals(disabled.id())
                && entry.status() == RuleTraceStatus.DISABLED));
    }

    @Test
    void conditionAndTargetFailuresDoNotMutateInheritedProperties() {
        RuleDefinition falseCondition = new RuleDefinition(
                RuleId.parse("reality:false_condition"), "false", "", TargetSelector.global(), 0, 0,
                1, 0, true, ignored -> false,
                Map.of("visual.tint", RulePropertyValue.text("black")), List.of());

        RuleResolution result = engine.resolveProperties(List.of(falseCondition), target, context,
                Map.of("visual.tint", RulePropertyValue.text("stone")));

        assertEquals(RulePropertyValue.text("stone"), result.properties().get("visual.tint"));
        assertFalse(result.sourceOf("visual.tint").isPresent());
        assertEquals(RuleTraceStatus.CONDITION_NOT_MET, result.trace().get(0).status());
    }

    private static RuleDefinition rule(
            String id,
            TargetSelector selector,
            int priority,
            int order,
            Map<String, RulePropertyValue> properties
    ) {
        return new RuleDefinition(RuleId.parse("reality:" + id), id, "", selector, priority, order,
                1, 0, true, ignored -> true, properties, List.of());
    }
}
