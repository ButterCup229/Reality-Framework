package com.reality.core.container;

import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ConditionalContainerBranch Tests")
class ConditionalContainerBranchTest {

    @Test
    @DisplayName("Evaluate branch by player sanity variable value")
    void testSanityConditionBranchEvaluation() {
        ContainerId baseId = ContainerId.of("reality", "mystic_chest");
        ContainerId abyssId = ContainerId.of("reality", "mystic_chest_abyss");

        VariableId sanId = VariableId.of("reality", "san");
        ComparisonCondition lowSanCondition = new ComparisonCondition(
                VariableReference.player(sanId),
                ComparisonOperator.LESS_THAN,
                50.0
        );

        PersonalContainerDefinition def = PersonalContainerDefinition.builder(baseId)
                .title("§a神圣宝箱")
                .slotCount(27)
                .branch(ConditionalContainerBranch.of(lowSanCondition, abyssId, "§4深渊魔盒", 27))
                .build();

        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        // Player A has high Sanity = 80
        ConditionEvaluationContext contextA = SimpleEvaluationContext.builder(playerA)
                .withVariable(VariableReference.player(sanId), 80.0)
                .build();

        // Player B has low Sanity = 20
        ConditionEvaluationContext contextB = SimpleEvaluationContext.builder(playerB)
                .withVariable(VariableReference.player(sanId), 20.0)
                .build();

        // Player A resolves to default base container
        assertEquals(baseId, def.resolveEffectiveContainerId(contextA));
        assertEquals("§a神圣宝箱", def.resolveEffectiveTitle(contextA));

        // Player B resolves to abyss container branch
        assertEquals(abyssId, def.resolveEffectiveContainerId(contextB));
        assertEquals("§4深渊魔盒", def.resolveEffectiveTitle(contextB));
    }

    @Test
    @DisplayName("Multiple priority branches test")
    void testMultiplePriorityBranches() {
        ContainerId baseId = ContainerId.of("reality", "tier_chest");
        ContainerId tier1 = ContainerId.of("reality", "tier_chest_1");
        ContainerId tier2 = ContainerId.of("reality", "tier_chest_2");

        VariableId sanId = VariableId.of("reality", "san");
        // Branch 1: San < 20 -> extreme
        ComparisonCondition extreme = new ComparisonCondition(VariableReference.player(sanId), ComparisonOperator.LESS_THAN, 20.0);
        // Branch 2: San < 50 -> moderate
        ComparisonCondition moderate = new ComparisonCondition(VariableReference.player(sanId), ComparisonOperator.LESS_THAN, 50.0);

        PersonalContainerDefinition def = PersonalContainerDefinition.builder(baseId)
                .title("Normal Tier")
                .branch(ConditionalContainerBranch.of(extreme, tier2, "Extreme", 27))
                .branch(ConditionalContainerBranch.of(moderate, tier1, "Moderate", 27))
                .build();

        UUID player = UUID.randomUUID();

        // San = 10 -> matches extreme first
        ConditionEvaluationContext ctx10 = SimpleEvaluationContext.builder(player).withVariable(VariableReference.player(sanId), 10.0).build();
        assertEquals(tier2, def.resolveEffectiveContainerId(ctx10));

        // San = 35 -> matches moderate
        ConditionEvaluationContext ctx35 = SimpleEvaluationContext.builder(player).withVariable(VariableReference.player(sanId), 35.0).build();
        assertEquals(tier1, def.resolveEffectiveContainerId(ctx35));

        // San = 90 -> matches normal
        ConditionEvaluationContext ctx90 = SimpleEvaluationContext.builder(player).withVariable(VariableReference.player(sanId), 90.0).build();
        assertEquals(baseId, def.resolveEffectiveContainerId(ctx90));
    }
}
