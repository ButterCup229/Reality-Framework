package com.reality.neoforge.target;

import com.reality.common.target.TargetDescriptorFactory;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.target.BlockTargetIdentity;
import com.reality.core.target.TargetExplanation;
import com.reality.neoforge.editor.selection.TargetSelectionService;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("Target Selection Service Tests")
class TargetSelectionServiceTest {

    @Test
    @DisplayName("TargetSelectionService tracks selected target and tests candidate selectors")
    void testSelectionAndExplanation() {
        TargetSelectionService service = new TargetSelectionService();
        assertTrue(service.getSelectedTarget().isEmpty());

        // Test selector when no target is selected
        TargetSelector selector = TargetSelector.type(TargetKey.of("minecraft", "dirt"));
        TargetExplanation emptyExp = service.testSelector(selector);
        assertFalse(emptyExp.matched());
        assertTrue(emptyExp.reason().contains("null or missing"));

        // Set a block selection
        BlockTargetIdentity blockId = BlockTargetIdentity.of("minecraft", "overworld", 100, 64, 200);
        TargetDescriptor blockTarget = TargetDescriptorFactory.createBlockDescriptor(
                blockId,
                TargetKey.of("minecraft", "dirt"),
                Set.of(TargetKey.of("minecraft", "dirt_like"))
        );
        service.setSelection(blockTarget);

        assertTrue(service.getSelectedTarget().isPresent());
        assertEquals(blockTarget, service.getSelectedTarget().get());

        // Test matching type selector
        TargetExplanation matchExp = service.testSelector(selector);
        assertTrue(matchExp.matched());
        assertTrue(matchExp.reason().contains("Matched TYPE"));

        // Test mismatching type selector
        TargetSelector stoneSelector = TargetSelector.type(TargetKey.of("minecraft", "stone"));
        TargetExplanation mismatchExp = service.testSelector(stoneSelector);
        assertFalse(mismatchExp.matched());
        assertTrue(mismatchExp.reason().contains("Expected TYPE"));

        // Clear selection
        service.clearSelection();
        assertTrue(service.getSelectedTarget().isEmpty());
    }
}