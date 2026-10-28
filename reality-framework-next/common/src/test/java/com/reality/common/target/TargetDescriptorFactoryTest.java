package com.reality.common.target;

import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.target.BlockTargetIdentity;
import com.reality.core.target.TargetExplanation;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class TargetDescriptorFactoryTest {

    @Test
    void sameBlockTypeMatchesAcrossDifferentPositions() {
        TargetKey stoneType = TargetKey.of("minecraft", "stone");
        Set<TargetKey> tags = Set.of(TargetKey.of("minecraft", "mineable/pickaxe"));

        BlockTargetIdentity pos1 = BlockTargetIdentity.of("minecraft", "overworld", 10, 64, 10);
        BlockTargetIdentity pos2 = BlockTargetIdentity.of("minecraft", "the_nether", 50, 30, -50);

        TargetDescriptor desc1 = TargetDescriptorFactory.createBlockDescriptor(pos1, stoneType, tags);
        TargetDescriptor desc2 = TargetDescriptorFactory.createBlockDescriptor(pos2, stoneType, tags);

        TargetSelector typeSelector = TargetSelector.type(stoneType);

        assertTrue(typeSelector.matches(desc1));
        assertTrue(typeSelector.matches(desc2));

        TargetExplanation exp1 = TargetDescriptorFactory.explain(typeSelector, desc1);
        assertTrue(exp1.matched());
        assertTrue(exp1.reason().contains("Matched TYPE"));
    }

    @Test
    void instanceSelectorMatchesOnlyExactTarget() {
        BlockTargetIdentity pos1 = BlockTargetIdentity.of("minecraft", "overworld", 10, 64, 10);
        BlockTargetIdentity pos2 = BlockTargetIdentity.of("minecraft", "overworld", 10, 65, 10);
        TargetKey stoneType = TargetKey.of("minecraft", "stone");

        TargetDescriptor desc1 = TargetDescriptorFactory.createBlockDescriptor(pos1, stoneType, Set.of());
        TargetDescriptor desc2 = TargetDescriptorFactory.createBlockDescriptor(pos2, stoneType, Set.of());

        TargetSelector instanceSelector = TargetSelector.instance(pos1.toInstanceKey());

        assertTrue(instanceSelector.matches(desc1));
        assertFalse(instanceSelector.matches(desc2));

        TargetExplanation expMismatch = TargetDescriptorFactory.explain(instanceSelector, desc2);
        assertFalse(expMismatch.matched());
        assertTrue(expMismatch.reason().contains("Expected INSTANCE"));
    }

    @Test
    void tagSelectorMatchesContainedTag() {
        BlockTargetIdentity pos = BlockTargetIdentity.of("minecraft", "overworld", 0, 0, 0);
        TargetKey woodTag = TargetKey.of("minecraft", "logs");
        TargetDescriptor desc = TargetDescriptorFactory.createBlockDescriptor(
                pos, TargetKey.of("minecraft", "oak_log"), Set.of(woodTag)
        );

        TargetSelector tagSelector = TargetSelector.groupOrTag(woodTag);
        TargetSelector missingTagSelector = TargetSelector.groupOrTag(TargetKey.of("minecraft", "leaves"));

        assertTrue(tagSelector.matches(desc));
        assertFalse(missingTagSelector.matches(desc));

        TargetExplanation exp = TargetDescriptorFactory.explain(missingTagSelector, desc);
        assertFalse(exp.matched());
        assertTrue(exp.reason().contains("Required tag"));
    }

    @Test
    void missingTargetDescriptorIsExplainable() {
        TargetSelector selector = TargetSelector.type(TargetKey.of("minecraft", "stone"));
        TargetExplanation explanation = TargetDescriptorFactory.explain(selector, null);

        assertFalse(explanation.matched());
        assertTrue(explanation.reason().contains("null or missing"));
    }
}