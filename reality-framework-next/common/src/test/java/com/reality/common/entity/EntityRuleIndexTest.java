package com.reality.common.entity;

import com.reality.core.rule.condition.*;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.*;
import com.reality.core.rule.validation.RuleValidator;
import org.junit.jupiter.api.Test;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityRuleIndexTest {
    private static RuleDefinition rule(String id, TargetSelector target, Map<String, RulePropertyValue> p) {
        return new RuleDefinition(RuleId.of("test", id), id, "", target, 0, 0, 1, 0, true,
                new NotHasVariableCondition(VariableReference.observer(com.reality.core.id.VariableId.parse("test:absent"))), p, List.of());
    }
    @Test void allFourScopesIndexedWithPerPropertyInheritance() {
        var type = TargetKey.parse("minecraft:cow");
        var tag = TargetKey.parse("test:farm");
        var target = new TargetDescriptor(TargetKey.parse("entity:test"), type, Set.of(tag));
        var global = rule("global", TargetSelector.global(), Map.of("entity_max_health", RulePropertyValue.number(100), "visual_glowing", RulePropertyValue.flag(true)));
        var typed = rule("type", TargetSelector.type(type), Map.of("entity_max_health", RulePropertyValue.number(200)));
        var grouped = rule("group", new TargetSelector(TargetScope.GROUP_OR_TAG, tag), Map.of("entity_max_health", RulePropertyValue.number(300), "visual_entity", RulePropertyValue.text("minecraft:zombie")));
        var instance = rule("one", TargetSelector.instance(target.instanceKey()), Map.of("visual_glowing", RulePropertyValue.flag(false)));
        var unrelated = rule("other", TargetSelector.type(TargetKey.parse("minecraft:pig")), Map.of("entity_max_health", RulePropertyValue.number(1)));
        var all = List.of(global, typed, grouped, instance, unrelated);
        assertTrue(new RuleValidator().validateRuleSet(all).isValid());
        var index = new EntityRuleIndex(all);
        var candidates = index.candidates(target);
        assertEquals(4, candidates.size());
        assertFalse(candidates.contains(unrelated));
        var context = SimpleEvaluationContext.builder(UUID.randomUUID()).build();
        assertEquals(EntityRuleResolver.resolve(target, all, context), EntityRuleResolver.resolve(target, candidates, context));
        var resolved = EntityRuleResolver.resolve(target, candidates, context);
        assertEquals(300, EntityRuleResolver.maxHealth(resolved, 20));
        assertEquals(RulePropertyValue.flag(false), resolved.get("visual_glowing"));
    }
    @Test void wireStringLimitsValidatedBeforePublication() {
        var selector = TargetSelector.type(TargetKey.parse("minecraft:cow"));
        assertFalse(new RuleValidator().validateRuleSet(List.of(rule("bad", selector,
                Map.of("visual_name", RulePropertyValue.text("x".repeat(513)))))).isValid());
        assertFalse(new RuleValidator().validateRuleSet(List.of(rule("bad", selector,
                Map.of("visual_entity", RulePropertyValue.text("test:" + "x".repeat(128)))))).isValid());
    }
}
