package com.reality.common.drop;

import com.reality.core.action.drop.DropEntry;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DropSettlementServiceTest {

    private final DropSettlementService service = new DropSettlementService();
    private final VariableId sanId = VariableId.of("reality", "san");

    @Test
    void testDropPropertyOverridesAddAndRemove() {
        TargetDescriptor target = TargetDescriptor.ofBlock(TargetKey.of("minecraft", "iron_ore"));

        RuleDefinition rule = new RuleDefinition(
                RuleId.of("reality", "ore_flesh"),
                "Ore to Flesh",
                "Replaces ore with eldritch flesh",
                TargetSelector.type(TargetKey.of("minecraft", "iron_ore")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.LESS_THAN, 50.0),
                Map.of(
                        "drop_remove", RulePropertyValue.text("minecraft:raw_iron"),
                        "drop_add", RulePropertyValue.text("reality:eldritch_flesh:2")
                ),
                List.of()
        );

        SimpleEvaluationContext context = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.executor(sanId), 20.0)
                .build();

        List<DropEntry> initial = List.of(new DropEntry("minecraft:raw_iron", 1));
        List<DropEntry> finalDrops = service.settleDrops(List.of(rule), target, context, initial);

        assertEquals(1, finalDrops.size());
        assertEquals("reality:eldritch_flesh", finalDrops.get(0).itemId());
        assertEquals(2, finalDrops.get(0).count());
    }

    @Test
    void testDropPropertyClear() {
        TargetDescriptor target = TargetDescriptor.ofBlock(TargetKey.of("minecraft", "coal_ore"));

        RuleDefinition rule = new RuleDefinition(
                RuleId.of("reality", "dissolve_coal"),
                "Dissolve Coal",
                "Clears drops",
                TargetSelector.type(TargetKey.of("minecraft", "coal_ore")),
                100, 0, 1, 0, true,
                new ComparisonCondition(VariableReference.executor(sanId), ComparisonOperator.LESS_THAN, 50.0),
                Map.of("drop_clear", RulePropertyValue.flag(true)),
                List.of()
        );

        SimpleEvaluationContext context = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(VariableReference.executor(sanId), 10.0)
                .build();

        List<DropEntry> initial = List.of(new DropEntry("minecraft:coal", 1));
        List<DropEntry> finalDrops = service.settleDrops(List.of(rule), target, context, initial);

        assertTrue(finalDrops.isEmpty());
    }
}
