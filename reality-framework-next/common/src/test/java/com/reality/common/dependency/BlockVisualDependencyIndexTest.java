package com.reality.common.dependency;

import com.reality.common.reality.resolve.BlockVisualResolver;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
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
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class BlockVisualDependencyIndexTest {

    private final TargetKey grassKey = TargetKey.of("minecraft", "grass_block");
    private final VariableId sanId = VariableId.of("reality", "san");
    private final VariableId killCountId = VariableId.of("reality", "kill_count");

    private RuleDefinition createSanGrassRule() {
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
                        VariableReference.observer(sanId),
                        ComparisonOperator.LESS_THAN,
                        50.0
                ),
                Map.of(BlockVisualResolver.VISUAL_BLOCK_PROPERTY, RulePropertyValue.text("minecraft:dirt")),
                List.of()
        );
    }

    @Test
    @DisplayName("Detects when variable transition crosses condition threshold")
    void testThresholdCrossing() {
        BlockVisualDependencyIndex index = BlockVisualDependencyIndex.fromRules(List.of(createSanGrassRule()));

        // 60 -> 40 crosses 50
        assertTrue(index.isThresholdCrossed(sanId, 60.0, 40.0));
        // 40 -> 60 crosses 50
        assertTrue(index.isThresholdCrossed(sanId, 40.0, 60.0));
        // 60 -> 55 does NOT cross 50 (both >= 50)
        assertFalse(index.isThresholdCrossed(sanId, 60.0, 55.0));
        // 40 -> 30 does NOT cross 50 (both < 50)
        assertFalse(index.isThresholdCrossed(sanId, 40.0, 30.0));
        // Unrelated variable
        assertFalse(index.isThresholdCrossed(killCountId, 0.0, 100.0));
    }

    @Test
    @DisplayName("Returns affected target types for variable")
    void testAffectedTargetTypes() {
        BlockVisualDependencyIndex index = BlockVisualDependencyIndex.fromRules(List.of(createSanGrassRule()));

        Set<TargetKey> targets = index.getAffectedTargetTypes(sanId);
        assertEquals(Set.of(grassKey), targets);

        assertTrue(index.getAffectedTargetTypes(killCountId).isEmpty());
    }
}
