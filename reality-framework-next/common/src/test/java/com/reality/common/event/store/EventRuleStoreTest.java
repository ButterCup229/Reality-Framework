package com.reality.common.event.store;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.action.ActionDefinition;
import com.reality.core.event.EventActionRule;
import com.reality.core.event.EventType;
import com.reality.core.event.PublishedEventRuleSet;
import com.reality.core.id.VariableId;
import com.reality.core.rule.condition.AndCondition;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.condition.NotCondition;
import com.reality.core.rule.condition.OrCondition;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.selector.TargetSelectorDefinition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("EventRuleStore Versioned Persistence Tests")
class EventRuleStoreTest {

    @Test
    @DisplayName("Draft and Published rules are isolated and atomic")
    void testSaveAndLoadDraftAndPublishedRules(@TempDir Path tempDir) throws IOException {
        EventRuleStore store = new EventRuleStore(tempDir, new DefaultRealityPathService());

        // Initially empty
        assertTrue(store.loadDraftRules().isEmpty());
        assertTrue(store.loadPublishedRules().isEmpty());

        EventActionRule rule1 = EventActionRule.builder("rule_1", "*", EventType.ON_KILL_ENTITY)
                .withTargetSelector(TargetSelectorDefinition.heldItem())
                .withActions(List.of(ActionDefinition.addVariable(VariableId.parse("custom:kills"), 1.0)))
                .build();

        // Save to draft
        store.saveDraftRules(List.of(rule1));

        // Draft has 1 rule, published is still empty!
        List<EventActionRule> loadedDraft = store.loadDraftRules();
        assertEquals(1, loadedDraft.size());
        assertEquals("rule_1", loadedDraft.get(0).ruleId());
        assertEquals(EventType.ON_KILL_ENTITY, loadedDraft.get(0).eventType());
        assertTrue(store.loadPublishedRules().isEmpty());

        // Now publish
        store.savePublishedRules(loadedDraft);

        // Both have rules
        assertEquals(1, store.loadPublishedRules().size());
        assertEquals("rule_1", store.loadPublishedRules().get(0).ruleId());

        // Verify history snapshot was created
        Path historyFile = tempDir.resolve(EventRuleStore.HISTORY_DIR_NAME).resolve("events_v1.json");
        assertTrue(Files.exists(historyFile));
    }

    @Test
    @DisplayName("Condition trees (AND, OR, NOT, Comparison) are serialized and deserialized losslessly")
    void testLosslessConditionTreePersistence(@TempDir Path tempDir) throws IOException {
        EventRuleStore store = new EventRuleStore(tempDir, new DefaultRealityPathService());
        VariableId san = VariableId.parse("reality:sanity");
        VariableId kills = VariableId.parse("custom:kills");

        // Composite condition: (san < 20.0 AND kills >= 5.0) OR NOT(san > 80.0)
        ComparisonCondition c1 = new ComparisonCondition(VariableReference.player(san), ComparisonOperator.LESS_THAN, 20.0);
        ComparisonCondition c2 = new ComparisonCondition(VariableReference.heldItem(kills), ComparisonOperator.GREATER_THAN_OR_EQUAL, 5.0);
        ComparisonCondition c3 = new ComparisonCondition(VariableReference.player(san), ComparisonOperator.GREATER_THAN, 80.0);
        OrCondition compositeCondition = new OrCondition(List.of(
                new AndCondition(List.of(c1, c2)),
                new NotCondition(c3)
        ));

        EventActionRule rule = EventActionRule.builder("complex_cond_rule", "kill_event", EventType.ON_KILL_ENTITY)
                .withCondition(compositeCondition)
                .withTargetSelector(TargetSelectorDefinition.executor())
                .withActions(List.of(ActionDefinition.potionBuff("minecraft:speed", 200, 1)))
                .withPriority(10)
                .build();

        store.saveDraftRules(List.of(rule));

        List<EventActionRule> loaded = store.loadDraftRules();
        assertEquals(1, loaded.size());
        EventActionRule reloadedRule = loaded.get(0);

        assertNotNull(reloadedRule.condition());
        assertInstanceOf(OrCondition.class, reloadedRule.condition());
        OrCondition reloadedOr = (OrCondition) reloadedRule.condition();
        assertEquals(2, reloadedOr.conditions().size());

        assertInstanceOf(AndCondition.class, reloadedOr.conditions().get(0));
        assertInstanceOf(NotCondition.class, reloadedOr.conditions().get(1));
    }

    @Test
    @DisplayName("Sandboxed script source and metadata are preserved losslessly")
    void testScriptPersistence(@TempDir Path tempDir) throws IOException {
        EventRuleStore store = new EventRuleStore(tempDir, new DefaultRealityPathService());

        String script = """
                if (executor.sanity < 20) {
                    executor.effect("minecraft:strength", 100, 1);
                    heldItem.kill_count += 1;
                }
                """;

        EventActionRule rule = EventActionRule.builder("script_rule", "*", EventType.ON_KILL_ENTITY)
                .withScriptSource(script)
                .withPriority(5)
                .build();

        store.saveDraftRules(List.of(rule));

        List<EventActionRule> loaded = store.loadDraftRules();
        assertEquals(1, loaded.size());
        assertTrue(loaded.get(0).hasScript());
        assertEquals(script, loaded.get(0).scriptSource());
    }

    @Test
    @DisplayName("Published rule set retains version, description, and timestamp metadata")
    void testPublishedRuleSetMetadata(@TempDir Path tempDir) throws IOException {
        EventRuleStore store = new EventRuleStore(tempDir, new DefaultRealityPathService());

        EventActionRule rule = EventActionRule.builder("p_rule", "daily_tick", EventType.INTERVAL)
                .withActions(List.of(ActionDefinition.kill()))
                .withInterval(com.reality.core.event.TimeSource.GAME_TIME, 1200L)
                .build();
        PublishedEventRuleSet ruleSet = new PublishedEventRuleSet(3L, 123456789L, "Production event rules v3", List.of(rule));

        store.savePublishedRuleSet(ruleSet);

        Optional<PublishedEventRuleSet> loadedOpt = store.loadPublishedRuleSet();
        assertTrue(loadedOpt.isPresent());
        PublishedEventRuleSet loaded = loadedOpt.get();
        assertEquals(3L, loaded.version());
        assertEquals(123456789L, loaded.publishedTimestamp());
        assertEquals("Production event rules v3", loaded.description());
        assertEquals(1, loaded.rules().size());
        assertEquals(com.reality.core.event.TimeSource.GAME_TIME, loaded.rules().get(0).timeSource());
        assertEquals(1200L, loaded.rules().get(0).intervalTicks());

        // Check history file exists
        Path v3Path = tempDir.resolve(EventRuleStore.HISTORY_DIR_NAME).resolve("events_v3.json");
        assertTrue(Files.exists(v3Path));
    }

    @Test
    @DisplayName("Store rejects unsupported higher dataVersion files")
    void testRejectsHigherDataVersion(@TempDir Path tempDir) throws IOException {
        EventRuleStore store = new EventRuleStore(tempDir, new DefaultRealityPathService());

        String futureJson = """
                {
                  "dataVersion": 999,
                  "formatVersion": 1,
                  "rules": []
                }
                """;
        Files.writeString(tempDir.resolve(EventRuleStore.DRAFT_FILE), futureJson);

        assertThrows(IllegalArgumentException.class, store::loadDraftRules);
    }

    @Test
    @DisplayName("An interval without persisted clock settings is rejected instead of guessing 20 ticks")
    void testRejectsIntervalWithoutPersistedSchedule(@TempDir Path tempDir) throws IOException {
        EventRuleStore store = new EventRuleStore(tempDir, new DefaultRealityPathService());
        Files.writeString(tempDir.resolve(EventRuleStore.DRAFT_FILE), """
                {
                  "dataVersion": 1,
                  "rules": [{
                    "rule_id": "bad_interval",
                    "event_id": "interval_bad",
                    "event_type": "INTERVAL",
                    "target_selector": {"type": "WORLD"},
                    "actions": [{"type": "KILL", "number_value": 0}]
                  }]
                }
                """);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, store::loadDraftRules);
        assertTrue(ex.getMessage().contains("missing persisted interval settings"));
    }
}
