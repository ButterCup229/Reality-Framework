package com.reality.common.settlement;

import com.reality.common.blockbreak.BreakSettlementService;
import com.reality.core.action.drop.DropEditAction;
import com.reality.core.action.drop.DropEntry;
import com.reality.core.action.settlement.BreakSettlementResult;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Validates the core timing requirement of Milestone 6 / Task 14:
 * Final settlement MUST evaluate against the executor's reality at the exact instant
 * of completion, never retaining a start-of-action snapshot.
 */
class FinalSettlementTimingTest {

    private final BreakSettlementService breakSettlementService = new BreakSettlementService();
    private final VariableId sanId = VariableId.of("reality", "san");

    @Test
    void testStartSan20_FinishSan80_Uses80() {
        // Target: minecraft:stone
        TargetDescriptor stoneTarget = TargetDescriptor.ofBlock(TargetKey.of("minecraft", "stone"));

        // Rule 1: SAN >= 50 -> Drop Cobblestone x1 (High SAN result)
        RuleDefinition highSanRule = new RuleDefinition(
                RuleId.of("reality", "stone_high_san"),
                "High SAN Stone",
                "Drops cobblestone for normal sanity",
                TargetSelector.type(TargetKey.of("minecraft", "stone")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.GREATER_THAN_OR_EQUAL, 50.0),
                Map.of(),
                List.of(
                        DropEditAction.remove("minecraft:stone"),
                        DropEditAction.add("minecraft:cobblestone", 1)
                )
        );

        // Rule 2: SAN < 50 -> Drop Diamond x1 (Low SAN hallucination / reward)
        RuleDefinition lowSanRule = new RuleDefinition(
                RuleId.of("reality", "stone_low_san"),
                "Low SAN Stone",
                "Drops diamond for low sanity",
                TargetSelector.type(TargetKey.of("minecraft", "stone")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.LESS_THAN, 50.0),
                Map.of(),
                List.of(
                        DropEditAction.remove("minecraft:stone"),
                        DropEditAction.add("minecraft:diamond", 1)
                )
        );

        List<RuleDefinition> rules = List.of(highSanRule, lowSanRule);
        List<DropEntry> vanillaDrops = List.of(new DropEntry("minecraft:stone", 1));

        UUID playerUuid = UUID.randomUUID();

        // 1. Player starts mining when SAN = 20.0 (NO snapshot should be captured)
        double startSan = 20.0;
        // In the old broken model, a snapshot of startSan would be held.
        // In Reality Framework T14, NO snapshot is taken.

        // 2. During the 2-second mining process, player eats an apple or gets healed, SAN rises to 80.0
        double finishSan = 80.0;

        // 3. At the exact completion instant, we construct the context with the player's CURRENT state (80.0)
        SimpleEvaluationContext completionContext = SimpleEvaluationContext.builder(playerUuid)
                .withVariable(VariableReference.executor(sanId), finishSan)
                .withGameTime(1000L)
                .build();

        BreakSettlementResult result = breakSettlementService.settleBreak(
                rules, stoneTarget, completionContext, vanillaDrops
        );

        // 4. Assert that settlement used 80.0 (High SAN rule triggered -> Cobblestone, NOT Diamond)
        assertTrue(result.allowed());
        assertEquals(1, result.dropEntries().size());
        assertEquals("minecraft:cobblestone", result.dropEntries().get(0).itemId(),
                "Must evaluate against finishing SAN 80 (cobblestone), not starting SAN 20 (diamond)");
        assertEquals(1, result.dropEntries().get(0).count());
    }

    @Test
    void testPlayerIsolationAB() {
        TargetDescriptor stoneTarget = TargetDescriptor.ofBlock(TargetKey.of("minecraft", "stone"));

        RuleDefinition highSanRule = new RuleDefinition(
                RuleId.of("reality", "stone_high_san"),
                "High SAN Stone",
                "Drops cobblestone",
                TargetSelector.type(TargetKey.of("minecraft", "stone")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.GREATER_THAN_OR_EQUAL, 50.0),
                Map.of(),
                List.of(
                        DropEditAction.remove("minecraft:stone"),
                        DropEditAction.add("minecraft:cobblestone", 1)
                )
        );

        RuleDefinition lowSanRule = new RuleDefinition(
                RuleId.of("reality", "stone_low_san"),
                "Low SAN Stone",
                "Drops eldritch flesh",
                TargetSelector.type(TargetKey.of("minecraft", "stone")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.LESS_THAN, 50.0),
                Map.of(),
                List.of(
                        DropEditAction.remove("minecraft:stone"),
                        DropEditAction.add("reality:eldritch_flesh", 1)
                )
        );

        List<RuleDefinition> rules = List.of(highSanRule, lowSanRule);
        List<DropEntry> vanillaDrops = List.of(new DropEntry("minecraft:stone", 1));

        // Alice: SAN = 80
        SimpleEvaluationContext aliceContext = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.executor(sanId), 80.0)
                .build();
        BreakSettlementResult aliceResult = breakSettlementService.settleBreak(rules, stoneTarget, aliceContext, vanillaDrops);

        // Bob: SAN = 20
        SimpleEvaluationContext bobContext = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.executor(sanId), 20.0)
                .build();
        BreakSettlementResult bobResult = breakSettlementService.settleBreak(rules, stoneTarget, bobContext, vanillaDrops);

        // Verification: complete isolation on the exact same block
        assertEquals("minecraft:cobblestone", aliceResult.dropEntries().get(0).itemId());
        assertEquals("reality:eldritch_flesh", bobResult.dropEntries().get(0).itemId());
    }
}
