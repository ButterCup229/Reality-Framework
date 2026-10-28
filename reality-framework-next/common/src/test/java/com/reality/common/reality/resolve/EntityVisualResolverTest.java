package com.reality.common.reality.resolve;

import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.target.EntityTargetIdentity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("EntityVisualResolver Tests")
class EntityVisualResolverTest {

    @Test
    @DisplayName("Verify entity disguise, name override, and glowing based on sanity thresholds")
    void testEntityVisualProgression() {
        EntityVisualResolver resolver = new EntityVisualResolver();
        UUID villagerUuid = UUID.randomUUID();
        EntityTargetIdentity villagerIdentity = EntityTargetIdentity.of(villagerUuid, TargetKey.of("minecraft", "villager"));
        TargetDescriptor descriptor = new TargetDescriptor(villagerIdentity.toInstanceKey(), villagerIdentity.typeKey(), Set.of());

        // Stage 1: SAN <= 50 -> disguise as zombie, name: "腐化村民", glowing = false
        RuleDefinition stage1 = new RuleDefinition(
                RuleId.of("reality", "test_villager_stage1"),
                "Villager Stage 1",
                "SAN <= 50",
                TargetSelector.instance(villagerIdentity.toInstanceKey()),
                100,
                0,
                1,
                0,
                true,
                new ComparisonCondition(VariableReference.parse("reality:san"), ComparisonOperator.LESS_THAN_OR_EQUAL, 50.0),
                Map.of(
                        "visual_entity", RulePropertyValue.text("minecraft:zombie"),
                        "visual_name", RulePropertyValue.text("腐化村民"),
                        "visual_glowing", RulePropertyValue.flag(false)
                ),
                List.of()
        );

        // Stage 2: SAN <= 20 -> disguise as warden, name: "深渊监守者", glowing = true
        RuleDefinition stage2 = new RuleDefinition(
                RuleId.of("reality", "test_villager_stage2"),
                "Villager Stage 2",
                "SAN <= 20",
                TargetSelector.instance(villagerIdentity.toInstanceKey()),
                200,
                0,
                1,
                0,
                true,
                new ComparisonCondition(VariableReference.parse("reality:san"), ComparisonOperator.LESS_THAN_OR_EQUAL, 20.0),
                Map.of(
                        "visual_entity", RulePropertyValue.text("minecraft:warden"),
                        "visual_name", RulePropertyValue.text("深渊监守者"),
                        "visual_glowing", RulePropertyValue.flag(true)
                ),
                List.of()
        );

        List<RuleDefinition> rules = List.of(stage1, stage2);

        // Case 1: High sanity (SAN = 100) -> No disguise, normal appearance
        SimpleEvaluationContext ctxNormal = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.parse("reality:san"), 100.0)
                .build();
        var resultNormal = resolver.resolve(descriptor, rules, ctxNormal);
        assertFalse(resultNormal.hasOverride());
        assertTrue(resultNormal.disguisedEntityType().isEmpty());
        assertTrue(resultNormal.nameOverride().isEmpty());
        assertFalse(resultNormal.glowing());

        // Case 2: Moderate sanity (SAN = 40) -> Disguise as zombie, name "腐化村民"
        SimpleEvaluationContext ctxStage1 = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.parse("reality:san"), 40.0)
                .build();
        var resultStage1 = resolver.resolve(descriptor, rules, ctxStage1);
        assertTrue(resultStage1.hasOverride());
        assertEquals(TargetKey.of("minecraft", "zombie"), resultStage1.disguisedEntityType().orElse(null));
        assertEquals("腐化村民", resultStage1.nameOverride().orElse(null));
        assertFalse(resultStage1.glowing());

        // Case 3: Extreme insanity (SAN = 10) -> Higher priority stage2 wins (warden, "深渊监守者", glowing=true)
        SimpleEvaluationContext ctxStage2 = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.parse("reality:san"), 10.0)
                .build();
        var resultStage2 = resolver.resolve(descriptor, rules, ctxStage2);
        assertTrue(resultStage2.hasOverride());
        assertEquals(TargetKey.of("minecraft", "warden"), resultStage2.disguisedEntityType().orElse(null));
        assertEquals("深渊监守者", resultStage2.nameOverride().orElse(null));
        assertTrue(resultStage2.glowing());
    }

    @Test
    @DisplayName("Verify TYPE scope fallback applies when no INSTANCE rule matches")
    void testTypeScopeFallback() {
        EntityVisualResolver resolver = new EntityVisualResolver();
        EntityTargetIdentity villagerIdentity = EntityTargetIdentity.of(UUID.randomUUID(), TargetKey.of("minecraft", "villager"));
        TargetDescriptor descriptor = new TargetDescriptor(villagerIdentity.toInstanceKey(), villagerIdentity.typeKey(), Set.of());

        // Rule applies to all villagers (TYPE scope)
        RuleDefinition typeRule = new RuleDefinition(
                RuleId.of("reality", "all_villagers_cursed"),
                "All Villagers Cursed",
                "SAN <= 30",
                TargetSelector.type(TargetKey.of("minecraft", "villager")),
                50,
                0,
                1,
                0,
                true,
                new ComparisonCondition(VariableReference.parse("reality:san"), ComparisonOperator.LESS_THAN_OR_EQUAL, 30.0),
                Map.of(
                        "visual_entity", RulePropertyValue.text("minecraft:witch"),
                        "visual_name", RulePropertyValue.text("女巫幻影")
                ),
                List.of()
        );

        SimpleEvaluationContext ctxInsane = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.parse("reality:san"), 20.0)
                .build();

        var result = resolver.resolve(descriptor, List.of(typeRule), ctxInsane);
        assertTrue(result.hasOverride());
        assertEquals(TargetKey.of("minecraft", "witch"), result.disguisedEntityType().orElse(null));
        assertEquals("女巫幻影", result.nameOverride().orElse(null));
    }
}
