package com.reality.common.realityitem;

import com.reality.core.id.VariableId;
import com.reality.core.realityitem.RealityItemBehavior;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.realityitem.RealityItemRule;
import com.reality.core.realityitem.RealityItemUseType;
import com.reality.core.realityitem.RealityItemVisual;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class RealityItemResolverTest {

    private final RealityItemResolver resolver = new RealityItemResolver();
    private final RealityItemId itemId = RealityItemId.of("reality", "test_item");
    private final TargetKey carrier = TargetKey.of("minecraft", "apple");
    private final TargetKey altCarrier = TargetKey.of("minecraft", "golden_apple");
    private final TargetKey placeBlock = TargetKey.of("minecraft", "obsidian");
    private final VariableId sanId = VariableId.of("reality", "san");
    private final UUID playerId = UUID.randomUUID();

    private RealityItemDefinition definition;

    @BeforeEach
    void setUp() {
        RealityItemVisual defVisual = RealityItemVisual.of("Normal Apple", List.of("Tastes sweet"), carrier);
        RealityItemVisual lowSanVisual = RealityItemVisual.of("Rotten Core", List.of("Poisonous stench"), altCarrier);
        RealityItemBehavior lowSanBehavior = RealityItemBehavior.placeBlock(placeBlock);

        ComparisonCondition lowSanCond = new ComparisonCondition(
                VariableReference.observer(sanId),
                ComparisonOperator.LESS_THAN,
                50.0
        );

        RealityItemRule rule = RealityItemRule.of(10, lowSanCond, lowSanVisual, lowSanBehavior);

        definition = RealityItemDefinition.builder(itemId, carrier)
                .defaultVisual(defVisual)
                .defaultBehavior(RealityItemBehavior.none())
                .addRule(rule)
                .build();
    }

    @Test
    @DisplayName("Observer with high SAN sees default visual")
    void testHighSanVisual() {
        ConditionEvaluationContext highSan = SimpleEvaluationContext.builder(playerId)
                .withVariable(VariableReference.observer(sanId), 80.0)
                .build();

        RealityItemVisual visual = resolver.resolveVisual(definition, highSan);
        assertEquals("Normal Apple", visual.displayName());
        assertEquals(carrier, visual.displayCarrier().orElse(null));
    }

    @Test
    @DisplayName("Observer with low SAN sees transformed visual")
    void testLowSanVisual() {
        ConditionEvaluationContext lowSan = SimpleEvaluationContext.builder(playerId)
                .withVariable(VariableReference.observer(sanId), 30.0)
                .build();

        RealityItemVisual visual = resolver.resolveVisual(definition, lowSan);
        assertEquals("Rotten Core", visual.displayName());
        assertEquals(altCarrier, visual.displayCarrier().orElse(null));
    }

    @Test
    @DisplayName("Executor with low SAN resolves place block behavior")
    void testLowSanBehavior() {
        ConditionEvaluationContext lowSan = SimpleEvaluationContext.builder(playerId)
                .withVariable(VariableReference.observer(sanId), 15.0)
                .build();

        RealityItemBehavior behavior = resolver.resolveBehavior(definition, lowSan);
        assertEquals(RealityItemUseType.PLACE_BLOCK, behavior.useType());
        assertEquals(placeBlock, behavior.placementBlock().orElse(null));
    }

    @Test
    @DisplayName("Executor with high SAN resolves default NONE behavior")
    void testHighSanBehavior() {
        ConditionEvaluationContext highSan = SimpleEvaluationContext.builder(playerId)
                .withVariable(VariableReference.observer(sanId), 95.0)
                .build();

        RealityItemBehavior behavior = resolver.resolveBehavior(definition, highSan);
        assertEquals(RealityItemUseType.NONE, behavior.useType());
        assertTrue(behavior.placementBlock().isEmpty());
    }

    @Test
    @DisplayName("Behavior resolves executor variables independently of observer variables")
    void testExecutorBehaviorUsesExecutorContext() {
        ComparisonCondition executorLowSan = new ComparisonCondition(
                VariableReference.executor(sanId),
                ComparisonOperator.LESS_THAN,
                50.0
        );
        RealityItemDefinition executorDefinition = RealityItemDefinition.builder(itemId, carrier)
                .defaultBehavior(RealityItemBehavior.none())
                .addRule(RealityItemRule.behavior(10, executorLowSan,
                        RealityItemBehavior.placeBlock(placeBlock)))
                .build();

        ConditionEvaluationContext context = SimpleEvaluationContext.builder(playerId)
                .withVariable(VariableReference.observer(sanId), 95.0)
                .withVariable(VariableReference.executor(sanId), 10.0)
                .build();

        assertEquals(RealityItemUseType.PLACE_BLOCK,
                resolver.resolveBehavior(executorDefinition, context).useType());
    }
}
