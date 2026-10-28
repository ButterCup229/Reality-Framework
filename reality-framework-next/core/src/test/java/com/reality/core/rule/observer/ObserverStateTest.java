package com.reality.core.rule.observer;

import com.reality.core.rule.id.RuleId;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ObserverStateTest {

    @Test
    void testCooldownTracking() {
        UUID playerId = UUID.randomUUID();
        ObserverState state = new ObserverState(playerId);
        RuleId ruleId = RuleId.parse("reality:test_rule");

        assertEquals(playerId, state.observerId());
        assertFalse(state.isOnCooldown(ruleId, 100, 20));

        state.recordTrigger(ruleId, 100);

        assertTrue(state.isOnCooldown(ruleId, 105, 20));
        assertTrue(state.isOnCooldown(ruleId, 119, 20));
        assertFalse(state.isOnCooldown(ruleId, 120, 20));
        assertFalse(state.isOnCooldown(ruleId, 125, 20));

        // Zero cooldown
        assertFalse(state.isOnCooldown(ruleId, 105, 0));

        // Reset
        state.reset();
        assertFalse(state.isOnCooldown(ruleId, 105, 20));
    }
}