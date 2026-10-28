package com.reality.common.rule;

import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RuleRegistryTest {

    @Test
    void testRegisterFindAllUnregister() {
        RuleRegistry registry = new DefaultRuleRegistry();
        assertEquals(0, registry.all().size());

        RuleDefinition first = rule("reality:first");
        RuleDefinition second = rule("reality:second");
        registry.register(first);
        registry.register(second);

        assertEquals(2, registry.all().size());
        assertTrue(registry.find(first.id()).isPresent());
        assertEquals(first, registry.find(first.id()).get());

        assertTrue(registry.unregister(first.id()));
        assertFalse(registry.find(first.id()).isPresent());
        assertEquals(1, registry.all().size());

        registry.clear();
        assertEquals(0, registry.all().size());
    }

    private static RuleDefinition rule(String id) {
        return new RuleDefinition(RuleId.parse(id), id, "", 0, 1, 0, true,
                context -> true, List.of());
    }
}
