package com.reality.common.reality.resolve;

import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.target.BlockTargetIdentity;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("Multi-Stage Block Visual Mimic Progression Tests")
class MultiStageVisualMimicTest {

    private final BlockVisualResolver resolver = new BlockVisualResolver();
    private final VariableId sanId = VariableId.of("reality", "san");
    private final VariableReference sanRef = VariableReference.observer(sanId);
    private final UUID observerId = UUID.randomUUID();

    private final BlockTargetIdentity targetPos = BlockTargetIdentity.of("minecraft", "overworld", 100, 64, -200);

    private RuleDefinition createInstanceMimicRule(
            String stageId,
            double threshold,
            ComparisonOperator op,
            String visualBlock,
            int priority
    ) {
        return new RuleDefinition(
                RuleId.of("reality", "mimic_100_64_-200_" + stageId),
                "Mimic Stage " + stageId,
                "SAN " + op + " " + threshold,
                TargetSelector.instance(targetPos.toInstanceKey()),
                priority,
                0,
                1,
                0,
                true,
                new ComparisonCondition(sanRef, op, threshold),
                Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text(visualBlock)),
                List.of()
        );
    }

    @Test
    @DisplayName("Verify multi-stage mimic progression across sanity thresholds (80 -> 50 -> 20 -> recovery)")
    void testMultiStageProgressionAndRecovery() {
        // Stage 1: SAN <= 80 -> mossy cobblestone (priority 920)
        RuleDefinition stage1 = createInstanceMimicRule("s1", 80.0, ComparisonOperator.LESS_THAN_OR_EQUAL, "minecraft:mossy_cobblestone", 920);
        // Stage 2: SAN <= 50 -> crying obsidian (priority 950)
        RuleDefinition stage2 = createInstanceMimicRule("s2", 50.0, ComparisonOperator.LESS_THAN_OR_EQUAL, "minecraft:crying_obsidian", 950);
        // Stage 3: SAN <= 20 -> sculk (priority 980)
        RuleDefinition stage3 = createInstanceMimicRule("s3", 20.0, ComparisonOperator.LESS_THAN_OR_EQUAL, "minecraft:sculk", 980);

        List<RuleDefinition> allRules = List.of(stage1, stage2, stage3);

        // 1. SAN = 95 (Healthy / Sane) -> No stages active, original block displayed
        ConditionEvaluationContext ctxSan95 = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 95.0)
                .build();
        Map<BlockTargetIdentity, TargetKey> map95 = resolver.computeInstanceVisualMap(allRules, ctxSan95);
        assertFalse(map95.containsKey(targetPos), "At SAN 95, block should not be overridden (shows original)");

        // 2. SAN = 75 (Mild Hallucination) -> Stage 1 active (mossy cobblestone)
        ConditionEvaluationContext ctxSan75 = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 75.0)
                .build();
        Map<BlockTargetIdentity, TargetKey> map75 = resolver.computeInstanceVisualMap(allRules, ctxSan75);
        assertTrue(map75.containsKey(targetPos));
        assertEquals(TargetKey.of("minecraft", "mossy_cobblestone"), map75.get(targetPos));

        // 3. SAN = 45 (Moderate Hallucination) -> Stage 2 active (crying obsidian overrides Stage 1)
        ConditionEvaluationContext ctxSan45 = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 45.0)
                .build();
        Map<BlockTargetIdentity, TargetKey> map45 = resolver.computeInstanceVisualMap(allRules, ctxSan45);
        assertTrue(map45.containsKey(targetPos));
        assertEquals(TargetKey.of("minecraft", "crying_obsidian"), map45.get(targetPos));

        // 4. SAN = 10 (Critical Hallucination) -> Stage 3 active (sculk overrides Stage 1 & 2)
        ConditionEvaluationContext ctxSan10 = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 10.0)
                .build();
        Map<BlockTargetIdentity, TargetKey> map10 = resolver.computeInstanceVisualMap(allRules, ctxSan10);
        assertTrue(map10.containsKey(targetPos));
        assertEquals(TargetKey.of("minecraft", "sculk"), map10.get(targetPos));

        // 5. SAN restored from 10 to 100 (Recovery) -> Immediately clears override, restores original block
        ConditionEvaluationContext ctxRecovered = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 100.0)
                .build();
        Map<BlockTargetIdentity, TargetKey> mapRecovered = resolver.computeInstanceVisualMap(allRules, ctxRecovered);
        assertFalse(mapRecovered.containsKey(targetPos), "Upon sanity recovery, block override clears completely");
    }

    @Test
    @DisplayName("Verify disabled stage rules are skipped during multi-stage resolution")
    void testDisabledStageSkipped() {
        // Stage 2 is disabled
        RuleDefinition stage1 = createInstanceMimicRule("s1", 80.0, ComparisonOperator.LESS_THAN_OR_EQUAL, "minecraft:mossy_cobblestone", 920);
        RuleDefinition stage2Disabled = new RuleDefinition(
                RuleId.of("reality", "mimic_s2_disabled"),
                "Disabled Stage 2",
                "Description",
                TargetSelector.instance(targetPos.toInstanceKey()),
                950,
                0,
                1,
                0,
                false, // disabled!
                new ComparisonCondition(sanRef, ComparisonOperator.LESS_THAN_OR_EQUAL, 50.0),
                Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text("minecraft:crying_obsidian")),
                List.of()
        );

        List<RuleDefinition> rules = List.of(stage1, stage2Disabled);

        // At SAN 30, Stage 2 would normally win, but since it is disabled, Stage 1 wins
        ConditionEvaluationContext ctxSan30 = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 30.0)
                .build();
        Map<BlockTargetIdentity, TargetKey> map = resolver.computeInstanceVisualMap(rules, ctxSan30);
        assertTrue(map.containsKey(targetPos));
        assertEquals(TargetKey.of("minecraft", "mossy_cobblestone"), map.get(targetPos));
    }

    @Test
    @DisplayName("Verify generic numeric variables and arbitrary stage progression (e.g. corruption and nightmare)")
    void testGenericVariablesAndArbitraryStageProgression() {
        VariableReference corruptRef = VariableReference.observer(VariableId.of("mod", "corruption"));
        VariableReference nightmareRef = VariableReference.observer(VariableId.of("custom", "nightmare"));

        // Stage 1: corruption >= 20.0 -> mossy stone bricks (priority 100)
        RuleDefinition s1 = new RuleDefinition(
                RuleId.of("reality", "mimic_corr_1"),
                "Stage 1",
                "Corruption >= 20",
                TargetSelector.instance(targetPos.toInstanceKey()),
                100, 0, 1, 0, true,
                new ComparisonCondition(corruptRef, ComparisonOperator.GREATER_THAN_OR_EQUAL, 20.0),
                Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text("minecraft:mossy_stone_bricks")),
                List.of()
        );

        // Stage 2: corruption >= 50.0 -> cracked stone bricks (priority 200)
        RuleDefinition s2 = new RuleDefinition(
                RuleId.of("reality", "mimic_corr_2"),
                "Stage 2",
                "Corruption >= 50",
                TargetSelector.instance(targetPos.toInstanceKey()),
                200, 0, 1, 0, true,
                new ComparisonCondition(corruptRef, ComparisonOperator.GREATER_THAN_OR_EQUAL, 50.0),
                Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text("minecraft:cracked_stone_bricks")),
                List.of()
        );

        // Stage 3: corruption >= 80.0 -> sculk (priority 300)
        RuleDefinition s3 = new RuleDefinition(
                RuleId.of("reality", "mimic_corr_3"),
                "Stage 3",
                "Corruption >= 80",
                TargetSelector.instance(targetPos.toInstanceKey()),
                300, 0, 1, 0, true,
                new ComparisonCondition(corruptRef, ComparisonOperator.GREATER_THAN_OR_EQUAL, 80.0),
                Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text("minecraft:sculk")),
                List.of()
        );

        // Stage 4: nightmare == 1.0 (Highest priority event override) -> bedrock (priority 500)
        RuleDefinition s4 = new RuleDefinition(
                RuleId.of("reality", "mimic_nightmare"),
                "Stage 4",
                "Nightmare == 1",
                TargetSelector.instance(targetPos.toInstanceKey()),
                500, 0, 1, 0, true,
                new ComparisonCondition(nightmareRef, ComparisonOperator.EQUAL, 1.0),
                Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text("minecraft:bedrock")),
                List.of()
        );

        List<RuleDefinition> allRules = List.of(s1, s2, s3, s4);

        // 1. Corruption = 10 -> original block
        ConditionEvaluationContext ctx0 = SimpleEvaluationContext.builder(observerId)
                .withVariable(corruptRef, 10.0)
                .withVariable(nightmareRef, 0.0)
                .build();
        assertFalse(resolver.computeInstanceVisualMap(allRules, ctx0).containsKey(targetPos));

        // 2. Corruption = 35 -> Stage 1
        ConditionEvaluationContext ctx35 = SimpleEvaluationContext.builder(observerId)
                .withVariable(corruptRef, 35.0)
                .withVariable(nightmareRef, 0.0)
                .build();
        assertEquals(TargetKey.of("minecraft", "mossy_stone_bricks"), resolver.computeInstanceVisualMap(allRules, ctx35).get(targetPos));

        // 3. Corruption = 65 -> Stage 2
        ConditionEvaluationContext ctx65 = SimpleEvaluationContext.builder(observerId)
                .withVariable(corruptRef, 65.0)
                .withVariable(nightmareRef, 0.0)
                .build();
        assertEquals(TargetKey.of("minecraft", "cracked_stone_bricks"), resolver.computeInstanceVisualMap(allRules, ctx65).get(targetPos));

        // 4. Corruption = 90 -> Stage 3
        ConditionEvaluationContext ctx90 = SimpleEvaluationContext.builder(observerId)
                .withVariable(corruptRef, 90.0)
                .withVariable(nightmareRef, 0.0)
                .build();
        assertEquals(TargetKey.of("minecraft", "sculk"), resolver.computeInstanceVisualMap(allRules, ctx90).get(targetPos));

        // 5. Corruption = 90 AND Nightmare = 1 -> Stage 4 wins (priority 500)
        ConditionEvaluationContext ctxNightmare = SimpleEvaluationContext.builder(observerId)
                .withVariable(corruptRef, 90.0)
                .withVariable(nightmareRef, 1.0)
                .build();
        assertEquals(TargetKey.of("minecraft", "bedrock"), resolver.computeInstanceVisualMap(allRules, ctxNightmare).get(targetPos));
    }
}
