package com.reality.neoforge.client.state;

import com.reality.core.id.VariableId;
import com.reality.core.variable.DefaultVariables;
import com.reality.core.variable.VariableDefinition;
import com.reality.core.variable.VariableType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("ClientVariableDefinitionCache Tests")
class ClientVariableDefinitionCacheTest {

    private ClientVariableDefinitionCache cache;

    @BeforeEach
    void setUp() {
        cache = new ClientVariableDefinitionCache();
    }

    @Test
    @DisplayName("Cache starts empty until server definitions arrive")
    void testInitialSeeds() {
        assertTrue(cache.all().isEmpty());
    }

    @Test
    @DisplayName("setDefinitions updates catalog and triggers change listeners")
    void testSetDefinitionsAndListener() {
        AtomicInteger listenerCallCount = new AtomicInteger(0);
        Runnable listener = listenerCallCount::incrementAndGet;
        cache.addListener(listener);

        VariableDefinition custom = new VariableDefinition(
                VariableId.of("custom", "stamina"),
                "Stamina",
                VariableType.FLOAT,
                0.0,
                100.0,
                100.0,
                "Stamina description"
        );

        cache.setDefinitions(List.of(DefaultVariables.SAN, custom));

        assertEquals(2, cache.all().size());
        assertTrue(cache.contains(custom.id()));
        assertFalse(cache.contains(DefaultVariables.FEAR.id()));
        assertEquals(1, listenerCallCount.get());

        // Test removing listener
        cache.removeListener(listener);
        cache.setDefinitions(List.of(DefaultVariables.SAN));
        assertEquals(1, listenerCallCount.get());
    }

    @Test
    @DisplayName("resetToDefaults clears custom definitions without injecting examples")
    void testResetToDefaults() {
        VariableDefinition custom = new VariableDefinition(
                VariableId.of("custom", "stamina"),
                "Stamina",
                VariableType.FLOAT,
                0.0,
                100.0,
                100.0,
                "Stamina description"
        );
        cache.setDefinitions(List.of(custom));
        assertEquals(1, cache.all().size());

        cache.resetToDefaults();
        assertTrue(cache.all().isEmpty());
        assertFalse(cache.contains(custom.id()));
    }
}
