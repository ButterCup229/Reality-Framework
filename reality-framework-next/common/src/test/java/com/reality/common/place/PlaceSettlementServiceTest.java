package com.reality.common.place;

import com.reality.core.action.settlement.PlaceSettlementResult;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.*;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlaceSettlementServiceTest {

    private final PlaceSettlementService service = new PlaceSettlementService();
    private final VariableId sanId = VariableId.of("reality", "san");

    @Test
    void testPlaceConsumesExactlyOnceInSurvival() {
        TargetDescriptor target = TargetDescriptor.ofBlock(TargetKey.of("minecraft", "torch"));
        SimpleEvaluationContext context = SimpleEvaluationContext.builder(UUID.randomUUID()).build();

        PlaceSettlementResult result = service.settlePlace(
                List.of(), target, context, false, Optional.of("minecraft:torch")
        );

        assertTrue(result.allowed());
        assertEquals(1, result.consumeCount(), "Must consume exactly once in survival");
        assertTrue(result.placedBlock().isPresent());
        assertEquals("minecraft:torch", result.placedBlock().get());
    }

    @Test
    void testCreativePlaceConsumesZero() {
        TargetDescriptor target = TargetDescriptor.ofBlock(TargetKey.of("minecraft", "torch"));
        SimpleEvaluationContext context = SimpleEvaluationContext.builder(UUID.randomUUID()).build();

        PlaceSettlementResult result = service.settlePlace(
                List.of(), target, context, true, Optional.of("minecraft:torch")
        );

        assertTrue(result.allowed());
        assertEquals(0, result.consumeCount(), "Creative mode must consume zero");
    }

    @Test
    void testFailedPlaceNoConsume() {
        TargetDescriptor target = TargetDescriptor.ofBlock(TargetKey.of("reality", "forbidden_totem"));

        RuleDefinition denyRule = new RuleDefinition(
                RuleId.of("reality", "totem_deny"),
                "Deny Totem",
                "Deny placement when SAN is high",
                TargetSelector.type(TargetKey.of("reality", "forbidden_totem")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.GREATER_THAN, 50.0),
                Map.of("allow_place", RulePropertyValue.flag(false)),
                List.of()
        );

        SimpleEvaluationContext context = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.executor(sanId), 80.0)
                .build();

        PlaceSettlementResult result = service.settlePlace(
                List.of(denyRule), target, context, false, Optional.of("reality:forbidden_totem")
        );

        assertFalse(result.allowed());
        assertEquals(0, result.consumeCount(), "Failed placement must NOT consume any item");
    }

    @Test
    void testPlacedBlockTransformation() {
        TargetDescriptor target = TargetDescriptor.ofBlock(TargetKey.of("reality", "strange_flesh"));

        // Low SAN: placing strange flesh actually places real minecraft:netherrack in the world
        RuleDefinition placeRule = new RuleDefinition(
                RuleId.of("reality", "flesh_to_netherrack"),
                "Flesh to Netherrack",
                "Places real netherrack",
                TargetSelector.type(TargetKey.of("reality", "strange_flesh")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.LESS_THAN, 50.0),
                Map.of("placed_block", RulePropertyValue.text("minecraft:netherrack")),
                List.of()
        );

        SimpleEvaluationContext context = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.executor(sanId), 20.0)
                .build();

        PlaceSettlementResult result = service.settlePlace(
                List.of(placeRule), target, context, false, Optional.of("minecraft:stone")
        );

        assertTrue(result.allowed());
        assertEquals(1, result.consumeCount());
        assertTrue(result.placedBlock().isPresent());
        assertEquals("minecraft:netherrack", result.placedBlock().get(), "Must place real Minecraft block specified by rule");
    }
}
