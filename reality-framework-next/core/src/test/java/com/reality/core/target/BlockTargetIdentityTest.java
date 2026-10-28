package com.reality.core.target;

import com.reality.core.rule.model.TargetKey;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class BlockTargetIdentityTest {

    @Test
    void differentDimensionsWithSameCoordinatesDoNotCollide() {
        BlockTargetIdentity overworld = BlockTargetIdentity.of("minecraft", "overworld", 100, 64, -200);
        BlockTargetIdentity nether = BlockTargetIdentity.of("minecraft", "the_nether", 100, 64, -200);

        TargetKey overworldKey = overworld.toInstanceKey();
        TargetKey netherKey = nether.toInstanceKey();

        assertNotEquals(overworldKey, netherKey, "Block instance keys across different dimensions must never collide");
        assertEquals("minecraft:overworld/100/64/-200", overworldKey.asString());
        assertEquals("minecraft:the_nether/100/64/-200", netherKey.asString());
    }

    @Test
    void instanceKeyRoundtripsSuccessfully() {
        BlockTargetIdentity original = BlockTargetIdentity.of("custom_mod", "sub/dimension_1", -50, 12, 9999);
        TargetKey key = original.toInstanceKey();

        BlockTargetIdentity reconstructed = BlockTargetIdentity.fromInstanceKey(key);
        assertEquals(original.dimensionNamespace(), reconstructed.dimensionNamespace());
        assertEquals(original.dimensionPath(), reconstructed.dimensionPath());
        assertEquals(original.x(), reconstructed.x());
        assertEquals(original.y(), reconstructed.y());
        assertEquals(original.z(), reconstructed.z());
        assertEquals(original, reconstructed);
    }
}