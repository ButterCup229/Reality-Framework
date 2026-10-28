package com.reality.common.variable;

import com.reality.core.id.VariableId;
import com.reality.core.variable.DefaultVariables;
import com.reality.core.variable.VariableDefinition;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class DefaultVariableRegistryTest {

    @Test void normalRegistryDoesNotInjectExamples() {
        var registry = new DefaultVariableRegistry();
        assertTrue(registry.all().isEmpty());
        for (var seed : DefaultVariables.asList()) assertFalse(registry.contains(seed.id()));
        registry.register(DefaultVariables.SAN);
        assertEquals(DefaultVariables.SAN, registry.find(DefaultVariables.SAN_ID).orElseThrow());
    }

    @Test
    void testSanityAliasResolution() {
        DefaultVariableRegistry registry = new DefaultVariableRegistry(true);

        // Direct lookup for reality:san
        assertTrue(registry.contains(DefaultVariables.SAN_ID));
        Optional<VariableDefinition> sanDef = registry.find(DefaultVariables.SAN_ID);
        assertTrue(sanDef.isPresent());
        assertEquals(DefaultVariables.SAN_ID, sanDef.get().id());

        // Alias lookup for reality:sanity
        VariableId sanityAlias = VariableId.parse("reality:sanity");
        assertTrue(registry.contains(sanityAlias));
        Optional<VariableDefinition> aliasDef = registry.find(sanityAlias);
        assertTrue(aliasDef.isPresent());
        assertEquals(DefaultVariables.SAN_ID, aliasDef.get().id());

        // Non-existent variable
        VariableId unknown = VariableId.parse("reality:nonexistent");
        assertFalse(registry.contains(unknown));
        assertTrue(registry.find(unknown).isEmpty());
    }
}
