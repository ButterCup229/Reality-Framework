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
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BlockVisualResolverTest {

    private final BlockVisualResolver resolver = new BlockVisualResolver();
    private final TargetKey grassKey = TargetKey.of("minecraft", "grass_block");
    private final TargetKey dirtKey = TargetKey.of("minecraft", "dirt");
    private final TargetKey stoneKey = TargetKey.of("minecraft", "stone");
    private final VariableId sanId = VariableId.of("reality", "san");
    private final VariableReference sanRef = VariableReference.observer(sanId);
    private final UUID observerId = UUID.randomUUID();

    private RuleDefinition createSanGrassRule(double threshold, ComparisonOperator op, String visualBlock) {
        return new RuleDefinition(
                RuleId.of("reality", "grass_sanity_rule"),
                "Grass Visual Rule",
                "Description",
                TargetSelector.type(grassKey),
                100,
                0,
                1,
                0,
                true,
                new ComparisonCondition(
                        sanRef,
                        op,
                        threshold
                ),
                Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text(visualBlock)),
                List.of()
        );
    }

    @Test
    @DisplayName("Resolves visual block override when observer condition is satisfied")
    void testResolveWhenConditionSatisfied() {
        RuleDefinition rule = createSanGrassRule(50.0, ComparisonOperator.LESS_THAN, "minecraft:dirt");
        ConditionEvaluationContext lowSanContext = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 30.0)
                .build();

        Optional<TargetKey> visualOpt = resolver.resolveVisualBlock(grassKey, List.of(rule), lowSanContext);
        assertTrue(visualOpt.isPresent());
        assertEquals(dirtKey, visualOpt.get());

        Map<TargetKey, TargetKey> map = resolver.computeVisualMap(List.of(rule), lowSanContext);
        assertEquals(1, map.size());
        assertEquals(dirtKey, map.get(grassKey));
    }

    @Test
    @DisplayName("Returns empty when observer condition is not satisfied")
    void testResolveWhenConditionNotSatisfied() {
        RuleDefinition rule = createSanGrassRule(50.0, ComparisonOperator.LESS_THAN, "minecraft:dirt");
        ConditionEvaluationContext highSanContext = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 75.0)
                .build();

        Optional<TargetKey> visualOpt = resolver.resolveVisualBlock(grassKey, List.of(rule), highSanContext);
        assertTrue(visualOpt.isEmpty());

        Map<TargetKey, TargetKey> map = resolver.computeVisualMap(List.of(rule), highSanContext);
        assertTrue(map.isEmpty());
    }

    @Test
    @DisplayName("Unaffected blocks return empty regardless of condition")
    void testUnaffectedBlockReturnsEmpty() {
        RuleDefinition rule = createSanGrassRule(50.0, ComparisonOperator.LESS_THAN, "minecraft:dirt");
        ConditionEvaluationContext lowSanContext = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 20.0)
                .build();

        Optional<TargetKey> visualOpt = resolver.resolveVisualBlock(stoneKey, List.of(rule), lowSanContext);
        assertTrue(visualOpt.isEmpty());
    }

    @Test
    @DisplayName("Malformed legacy visual target is ignored without breaking resolution")
    void testMalformedVisualTargetIsIgnored() {
        RuleDefinition rule = createSanGrassRule(50.0, ComparisonOperator.LESS_THAN, "not a target key");
        ConditionEvaluationContext lowSanContext = SimpleEvaluationContext.builder(observerId)
                .withVariable(sanRef, 20.0)
                .build();

        assertTrue(resolver.resolveVisualBlock(grassKey, List.of(rule), lowSanContext).isEmpty());
        assertTrue(resolver.computeVisualMap(List.of(rule), lowSanContext).isEmpty());
    }
}
