package com.reality.common.blockbreak;

import com.reality.core.action.drop.DropEntry;
import com.reality.core.action.settlement.BreakSettlementResult;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class BreakSettlementServiceTest {

    private final BreakSettlementService service = new BreakSettlementService();
    private final VariableId sanId = VariableId.of("reality", "san");

    @Test
    void testBreakDeny() {
        TargetDescriptor target = TargetDescriptor.ofBlock(TargetKey.of("minecraft", "bedrock_altar"));

        // Rule: SAN < 50 cannot break the altar
        RuleDefinition denyRule = new RuleDefinition(
                RuleId.of("reality", "altar_protect"),
                "Protect Altar",
                "Deny breaking when sanity is low",
                TargetSelector.type(TargetKey.of("minecraft", "bedrock_altar")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.LESS_THAN, 50.0),
                Map.of("allow_break", RulePropertyValue.flag(false)),
                List.of()
        );

        SimpleEvaluationContext lowSanContext = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.executor(sanId), 30.0)
                .build();

        BreakSettlementResult result = service.settleBreak(List.of(denyRule), target, lowSanContext, List.of(new DropEntry("minecraft:stone", 1)));

        assertFalse(result.allowed());
        assertTrue(result.dropEntries().isEmpty());
    }

    @Test
    void testBreakAllowDefault() {
        TargetDescriptor target = TargetDescriptor.ofBlock(TargetKey.of("minecraft", "dirt"));
        SimpleEvaluationContext context = SimpleEvaluationContext.builder(UUID.randomUUID()).build();

        BreakSettlementResult result = service.settleBreak(List.of(), target, context, List.of(new DropEntry("minecraft:dirt", 1)));

        assertTrue(result.allowed());
        assertEquals(1, result.dropEntries().size());
        assertEquals("minecraft:dirt", result.dropEntries().get(0).itemId());
    }

    @Test
    void testPostBreakStateTransformation() {
        TargetDescriptor target = TargetDescriptor.ofBlock(TargetKey.of("minecraft", "cursed_stone"));

        // Rule: Breaking cursed stone turns it into obsidian instead of air
        RuleDefinition cursedRule = new RuleDefinition(
                RuleId.of("reality", "cursed_stone_transform"),
                "Transform Cursed Stone",
                "Leaves obsidian behind",
                TargetSelector.type(TargetKey.of("minecraft", "cursed_stone")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.LESS_THAN, 50.0),
                Map.of("post_break_state", RulePropertyValue.text("minecraft:obsidian")),
                List.of()
        );

        SimpleEvaluationContext context = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.executor(sanId), 20.0)
                .build();

        BreakSettlementResult result = service.settleBreak(List.of(cursedRule), target, context, List.of());

        assertTrue(result.allowed());
        assertTrue(result.postBreakBlock().isPresent());
        assertEquals("minecraft:obsidian", result.postBreakBlock().get());
    }
}
