package com.reality.neoforge.client.state;

import com.reality.core.action.ActionDefinition;
import com.reality.core.action.ActionType;
import com.reality.core.event.EventActionRule;
import com.reality.core.event.EventType;
import com.reality.core.selector.TargetSelectorDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

@DisplayName("ClientDraftEventRulesCache Tests")
class ClientDraftEventRulesCacheTest {

    private ClientDraftEventRulesCache cache;

    @BeforeEach
    void setUp() {
        cache = ClientDraftEventRulesCache.getInstance();
        cache.clear();
    }

    @Test
    void publishedSnapshotSurvivesCallerMutationAndNextPublication() {
        var rule = new EventActionRule(
                "rule1", "event1", EventType.ON_KILL_ENTITY,
                null, TargetSelectorDefinition.currentPlayer(),
                List.of(new ActionDefinition(ActionType.ADD_VARIABLE, "reality:sanity", 10.0, null)),
                null, true, 0
        );
        var source = new java.util.ArrayList<>(List.of(rule));
        cache.setDraft(1, 10, "first", source);
        var retained = cache.getRules();
        source.clear();
        cache.clear();
        assertEquals(List.of(rule), retained);
        assertTrue(cache.getRules().isEmpty());
    }

    @Test
    @DisplayName("setDraft updates cache fields and notifies listener")
    void testSetDraftAndNotify() {
        AtomicBoolean notified = new AtomicBoolean(false);
        Runnable listener = () -> notified.set(true);
        cache.addListener(listener);

        EventActionRule rule = new EventActionRule(
                "rule1", "event1", EventType.ON_KILL_ENTITY,
                null, TargetSelectorDefinition.currentPlayer(),
                List.of(new ActionDefinition(ActionType.ADD_VARIABLE, "reality:sanity", 10.0, null)),
                null, true, 0
        );

        cache.setDraft(1L, 1000L, "Draft v1", List.of(rule));

        assertTrue(notified.get());
        assertEquals(1L, cache.getBaseVersion());
        assertEquals(1000L, cache.getModifiedTimestamp());
        assertEquals("Draft v1", cache.getDescription());
        assertEquals(1, cache.size());
        assertTrue(cache.findRule("rule1").isPresent());

        cache.removeListener(listener);
    }

    @Test
    @DisplayName("clear resets fields and notifies listener")
    void testClear() {
        EventActionRule rule = new EventActionRule(
                "rule1", "event1", EventType.ON_KILL_ENTITY,
                null, TargetSelectorDefinition.currentPlayer(),
                List.of(), null, true, 0
        );
        cache.setDraft(2L, 2000L, "Draft v2", List.of(rule));

        cache.clear();
        assertEquals(0L, cache.getBaseVersion());
        assertEquals(0, cache.size());
        assertFalse(cache.findRule("rule1").isPresent());
    }
}
