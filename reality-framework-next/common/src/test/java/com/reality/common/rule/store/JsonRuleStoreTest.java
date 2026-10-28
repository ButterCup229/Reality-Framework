package com.reality.common.rule.store;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.path.RealityPathService;
import com.reality.core.rule.action.MessageAction;
import com.reality.core.rule.action.PotionEffectAction;
import com.reality.core.rule.action.SoundEffectAction;
import com.reality.core.rule.action.VariableMutationAction;
import com.reality.core.rule.condition.AndCondition;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.condition.EnvironmentCondition;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RuleDraft;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.RuleSet;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JsonRuleStoreTest {

    @TempDir
    Path tempDir;

    private JsonRuleStore store;
    private RealityPathService pathService;

    @BeforeEach
    void setUp() {
        pathService = new DefaultRealityPathService();
        store = new JsonRuleStore(tempDir, pathService);
    }

    @Test
    void loadPublishedReturnsEmptyWhenNotPresent() {
        Optional<RuleSet> loaded = store.loadPublished();
        assertTrue(loaded.isEmpty());
    }

    @Test
    void saveAndLoadPublishedPreservesAllRuleFields() {
        RuleDefinition rule = new RuleDefinition(
                RuleId.of("reality", "complex_rule"),
                "Complex Rule",
                "Testing all rule fields",
                TargetSelector.type(TargetKey.of("minecraft", "player")),
                100,
                5,
                20,
                60,
                true,
                new AndCondition(List.of(
                        EnvironmentCondition.inDarkness(),
                        new ComparisonCondition(VariableReference.parse("player_self@reality:sanity"), ComparisonOperator.LESS_THAN_OR_EQUAL, 50.0)
                )),
                Map.of(
                        "multiplier", RulePropertyValue.number(1.5),
                        "tag_name", RulePropertyValue.text("spooky"),
                        "active", RulePropertyValue.flag(true)
                ),
                List.of(
                        VariableMutationAction.subtract(VariableReference.parse("player_self@reality:sanity"), 5.0),
                        PotionEffectAction.of("minecraft:blindness", 100, 1),
                        SoundEffectAction.of("minecraft:ambient.cave"),
                        MessageAction.actionBar("Beware the dark")
                )
        );

        RuleSet originalSet = new RuleSet(1L, 123456789L, "Test Publish", List.of(rule));
        store.savePublished(originalSet);

        assertTrue(Files.exists(store.getPublishedPath()));
        Optional<RuleSet> loadedOpt = store.loadPublished();
        assertTrue(loadedOpt.isPresent());

        RuleSet loadedSet = loadedOpt.get();
        assertEquals(1L, loadedSet.version());
        assertEquals(123456789L, loadedSet.publishedTimestamp());
        assertEquals("Test Publish", loadedSet.description());
        assertEquals(1, loadedSet.size());

        RuleDefinition loadedRule = loadedSet.rules().get(0);
        assertEquals(rule.id(), loadedRule.id());
        assertEquals(rule.displayName(), loadedRule.displayName());
        assertEquals(rule.description(), loadedRule.description());
        assertEquals(rule.target(), loadedRule.target());
        assertEquals(rule.priority(), loadedRule.priority());
        assertEquals(rule.order(), loadedRule.order());
        assertEquals(rule.checkIntervalTicks(), loadedRule.checkIntervalTicks());
        assertEquals(rule.cooldownTicks(), loadedRule.cooldownTicks());
        assertEquals(rule.enabled(), loadedRule.enabled());
        assertEquals(3, loadedRule.propertyOverrides().size());
        assertEquals(4, loadedRule.actions().size());
    }

    @Test
    void serializationProducesDeterministicOrdering() throws IOException {
        RuleDefinition lowPriority = new RuleDefinition(
                RuleId.of("reality", "low_pri"), "Low", "", TargetSelector.global(),
                10, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        RuleDefinition highPriority = new RuleDefinition(
                RuleId.of("reality", "high_pri"), "High", "", TargetSelector.global(),
                50, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );

        // Save with list [low, high]
        RuleSet set1 = new RuleSet(1L, 1000L, "", List.of(lowPriority, highPriority));
        store.savePublished(set1);
        String json1 = Files.readString(store.getPublishedPath());

        // Save with list [high, low]
        RuleSet set2 = new RuleSet(1L, 1000L, "", List.of(highPriority, lowPriority));
        store.savePublished(set2);
        String json2 = Files.readString(store.getPublishedPath());

        assertEquals(json1, json2, "Output JSON must be identical regardless of collection input order");
    }

    @Test
    void draftAndPublishedFilesAreDistinct() {
        RuleDefinition publishedRule = new RuleDefinition(
                RuleId.of("reality", "pub"), "Pub", "", TargetSelector.global(),
                10, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        RuleDefinition draftRule = new RuleDefinition(
                RuleId.of("reality", "draft"), "Draft", "", TargetSelector.global(),
                20, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );

        store.savePublished(new RuleSet(1L, 1000L, "Pub", List.of(publishedRule)));
        store.saveDraft(new RuleDraft(1L, 2000L, "Draft", List.of(draftRule)));

        RuleSet loadedPub = store.loadPublished().orElseThrow();
        RuleDraft loadedDraft = store.loadDraft().orElseThrow();

        assertEquals(1, loadedPub.size());
        assertEquals(RuleId.of("reality", "pub"), loadedPub.rules().get(0).id());

        assertEquals(1, loadedDraft.size());
        assertEquals(RuleId.of("reality", "draft"), loadedDraft.rules().get(0).id());
    }

    @Test
    void corruptedFileTriggersBackupAndThrows() throws IOException {
        Files.writeString(store.getPublishedPath(), "{ invalid json !!");
        assertThrows(RuleStoreException.CorruptedRuleFileException.class, () -> store.loadPublished());

        // Verify a .corrupted backup file was created
        try (var stream = Files.list(tempDir)) {
            boolean hasBackup = stream.anyMatch(p -> p.getFileName().toString().contains("corrupted"));
            assertTrue(hasBackup, "Expected corrupted backup file to exist");
        }
    }

    @Test
    void failedHistoryWriteDoesNotReplaceThePublishedRuleset() throws IOException {
        RuleDefinition firstRule = new RuleDefinition(
                RuleId.of("reality", "first"), "First", "", TargetSelector.global(),
                0, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        RuleDefinition secondRule = new RuleDefinition(
                RuleId.of("reality", "second"), "Second", "", TargetSelector.global(),
                0, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        store.savePublished(new RuleSet(1L, 1L, "first", List.of(firstRule)));

        Files.delete(store.getHistoryDir().resolve("rules_v1.json"));
        Files.delete(store.getHistoryDir());
        Files.writeString(store.getHistoryDir(), "blocks history directory creation");

        assertThrows(RuleStoreException.class,
                () -> store.savePublished(new RuleSet(2L, 2L, "second", List.of(secondRule))));

        RuleSet stillPublished = store.loadPublished().orElseThrow();
        assertEquals(1L, stillPublished.version());
        assertEquals(firstRule.id(), stillPublished.rules().get(0).id());
    }
}
