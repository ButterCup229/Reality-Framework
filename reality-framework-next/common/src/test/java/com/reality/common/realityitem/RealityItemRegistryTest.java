package com.reality.common.realityitem;

import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemId;
import com.reality.core.rule.model.TargetKey;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RealityItemRegistryTest {

    @Test
    @DisplayName("Registry initializes default seeds and allows custom registration")
    void testRegistryLifecycle() {
        DefaultRealityItemRegistry registry = new DefaultRealityItemRegistry();
        RealityItemId seedId = RealityItemId.of("reality", "eldritch_flesh");

        assertTrue(registry.has(seedId));
        assertTrue(registry.find(seedId).isPresent());

        RealityItemId customId = RealityItemId.of("reality", "custom_artifact");
        RealityItemDefinition customDef = RealityItemDefinition.builder(customId, TargetKey.of("minecraft", "stick"))
                .build();
        registry.register(customDef);

        assertTrue(registry.has(customId));
        assertEquals(customDef, registry.find(customId).get());
        assertTrue(registry.all().size() >= 2);
    }
}
