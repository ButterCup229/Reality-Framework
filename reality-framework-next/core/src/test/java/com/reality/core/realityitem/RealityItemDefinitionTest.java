package com.reality.core.realityitem;

import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RealityItemDefinitionTest {

    private final RealityItemId itemId = RealityItemId.of("reality", "eldritch_flesh");
    private final TargetKey carrier = TargetKey.of("minecraft", "rotten_flesh");
    private final TargetKey altCarrier = TargetKey.of("minecraft", "netherrack");

    @Test
    @DisplayName("Builder creates definition with ordered rules")
    void testBuilderAndSorting() {
        RealityItemVisual defaultVisual = RealityItemVisual.of("Flesh", List.of("Ordinary flesh"), carrier);
        RealityItemVisual lowSanVisual = RealityItemVisual.of("Eldritch Flesh", List.of("Pulsating meat"), altCarrier);

        ComparisonCondition cond1 = new ComparisonCondition(
                VariableReference.observer(com.reality.core.id.VariableId.parse("reality:san")),
                ComparisonOperator.LESS_THAN,
                50.0
        );
        ComparisonCondition cond2 = new ComparisonCondition(
                VariableReference.observer(com.reality.core.id.VariableId.parse("reality:san")),
                ComparisonOperator.LESS_THAN,
                20.0
        );

        RealityItemRule ruleLow = RealityItemRule.visual(10, cond1, lowSanVisual);
        RealityItemRule ruleVeryLow = RealityItemRule.visual(20, cond2, lowSanVisual);

        RealityItemDefinition def = RealityItemDefinition.builder(itemId, carrier)
                .defaultVisual(defaultVisual)
                .addRule(ruleLow)
                .addRule(ruleVeryLow)
                .build();

        assertEquals(itemId, def.id());
        assertEquals(carrier, def.defaultCarrier());
        assertEquals(2, def.rules().size());
        // Higher priority first
        assertEquals(20, def.rules().get(0).priority());
        assertEquals(10, def.rules().get(1).priority());
    }

    @Test
    @DisplayName("Rejects null arguments in records")
    void testNullValidation() {
        assertThrows(NullPointerException.class, () ->
                new RealityItemVisual(null, List.of(), java.util.Optional.empty()));
        assertThrows(NullPointerException.class, () ->
                new RealityItemBehavior(null, java.util.Optional.empty(), 0.0, List.of()));
        assertThrows(IllegalArgumentException.class, () ->
                new RealityItemRule(1, new ComparisonCondition(VariableReference.observer(com.reality.core.id.VariableId.parse("reality:san")), ComparisonOperator.LESS_THAN, 10), java.util.Optional.empty(), java.util.Optional.empty()));
    }
}
