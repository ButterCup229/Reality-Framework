package com.reality.common.rule.publish;

import com.reality.common.path.DefaultRealityPathService;
import com.reality.common.rule.engine.RuleEngine;
import com.reality.common.rule.store.JsonRuleStore;
import com.reality.core.rule.condition.EnvironmentCondition;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RuleDraft;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.RuleResolution;
import com.reality.core.rule.model.RuleSet;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.rule.validation.RuleValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RulePublishServiceTest {

    @TempDir
    Path tempDir;

    private JsonRuleStore store;
    private RuleValidator validator;
    private RulePublishService service;
    private RuleEngine engine;

    @BeforeEach
    void setUp() {
        store = new JsonRuleStore(tempDir, new DefaultRealityPathService());
        validator = new RuleValidator();
        service = new RulePublishService(store, validator);
        engine = new RuleEngine();
    }

    @Test
    void initialServiceStartsAtVersionZero() {
        RuleSet published = service.getPublishedRuleSet();
        assertEquals(0L, published.version());
        assertTrue(published.isEmpty());
    }

    @Test
    void draftChangesDoNotAffectPublishedRulesOrPlayerResolution() {
        // Initial publication: speed is 1.0
        RuleDefinition baseRule = new RuleDefinition(
                RuleId.of("reality", "speed_rule"), "Speed Rule", "",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(),
                Map.of("speed", RulePropertyValue.number(1.0)),
                List.of()
        );
        service.updateDraft(draft -> draft.addOrUpdate(baseRule));
        PublishResult pubResult = service.publish("Initial speed rule");
        assertTrue(pubResult.success());
        assertEquals(1L, service.getPublishedRuleSet().version());

        // Context for player
        SimpleEvaluationContext context = new SimpleEvaluationContext(UUID.randomUUID(), Map.of(), 100L, 0, Map.of());
        TargetDescriptor target = new TargetDescriptor(TargetKey.of("reality", "player_1"), TargetKey.of("minecraft", "player"), Collections.emptySet());

        RuleResolution resBefore = engine.resolveProperties(service.getPublishedRuleSet().rules(), target, context, Map.of());
        assertEquals(1.0, ((RulePropertyValue.Numeric) resBefore.properties().get("speed")).value());

        // Now creator edits the draft to change speed to 0.1 and adds a terrifying draft rule
        RuleDefinition modifiedRule = new RuleDefinition(
                RuleId.of("reality", "speed_rule"), "Speed Rule", "",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(),
                Map.of("speed", RulePropertyValue.number(0.1)),
                List.of()
        );
        RuleDefinition unreleasedDraftRule = new RuleDefinition(
                RuleId.of("reality", "unreleased_scary"), "Scary", "",
                TargetSelector.global(), 99, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(),
                Map.of("fear", RulePropertyValue.number(100.0)),
                List.of()
        );
        service.updateDraft(draft -> {
            draft.addOrUpdate(modifiedRule);
            draft.addOrUpdate(unreleasedDraftRule);
        });

        // VERIFY: The published rules evaluated by the player REMAIN UNCHANGED at 1.0!
        RuleResolution resAfterDraftEdit = engine.resolveProperties(service.getPublishedRuleSet().rules(), target, context, Map.of());
        assertEquals(1.0, ((RulePropertyValue.Numeric) resAfterDraftEdit.properties().get("speed")).value());
        assertFalse(resAfterDraftEdit.properties().containsKey("fear"), "Unpublished draft rule must not affect resolution");
    }

    @Test
    void invalidRulePublishAbortsWithZeroChanges() {
        RuleDefinition valid = new RuleDefinition(
                RuleId.of("reality", "valid_rule"), "Valid", "",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        service.updateDraft(draft -> draft.addOrUpdate(valid));
        service.publish("Version 1");
        assertEquals(1L, service.getPublishedRuleSet().version());

        // Now inject an invalid rule into draft (e.g. blank display name)
        RuleDefinition invalid = new RuleDefinition(
                RuleId.of("reality", "invalid_rule"), "   ", "",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        service.updateDraft(draft -> draft.addOrUpdate(invalid));

        PublishResult failedPublish = service.publish("Should fail");
        assertFalse(failedPublish.success());
        assertFalse(failedPublish.errors().isEmpty());

        // Active published version remains 1, rule count remains 1
        assertEquals(1L, service.getPublishedRuleSet().version());
        assertEquals(1, service.getPublishedRuleSet().size());
        assertEquals(RuleId.of("reality", "valid_rule"), service.getPublishedRuleSet().rules().get(0).id());
    }

    @Test
    void publishIncrementsVersionMonotonically() {
        RuleDefinition r1 = new RuleDefinition(
                RuleId.of("reality", "r1"), "R1", "",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        service.updateDraft(d -> d.addOrUpdate(r1));

        PublishResult p1 = service.publish("V1");
        assertTrue(p1.success());
        assertEquals(1L, p1.version());

        PublishResult p2 = service.publish("V2");
        assertTrue(p2.success());
        assertEquals(2L, p2.version());

        PublishResult p3 = service.publish("V3");
        assertTrue(p3.success());
        assertEquals(3L, p3.version());

        assertEquals(3L, service.getPublishedRuleSet().version());
    }

    @Test
    void rollbackRestoresHistoricalContentWithMonotonicVersion() {
        RuleDefinition v1Rule = new RuleDefinition(
                RuleId.of("reality", "rule_1"), "V1 Rule", "",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(),
                Map.of("setting", RulePropertyValue.text("v1_value")),
                List.of()
        );
        service.updateDraft(d -> d.addOrUpdate(v1Rule));
        service.publish("Publish V1");

        RuleDefinition v2Rule = new RuleDefinition(
                RuleId.of("reality", "rule_1"), "V2 Rule", "",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(),
                Map.of("setting", RulePropertyValue.text("v2_value")),
                List.of()
        );
        service.updateDraft(d -> d.addOrUpdate(v2Rule));
        service.publish("Publish V2");
        assertEquals(2L, service.getPublishedRuleSet().version());

        // Rollback to v1
        RollbackResult rollback = service.rollback(1L);
        assertTrue(rollback.success());
        assertEquals(3L, rollback.newVersion(), "New published version must strictly increment to prevent cache regression");

        RuleSet activeSet = service.getPublishedRuleSet();
        assertEquals(3L, activeSet.version());
        RuleDefinition activeRule = activeSet.rules().get(0);
        assertEquals("V1 Rule", activeRule.displayName());
        assertEquals("v1_value", ((RulePropertyValue.Text) activeRule.propertyOverrides().get("setting")).value());
    }

    @Test
    void restartRestoresPublishedAndDraftState() {
        RuleDefinition pub = new RuleDefinition(
                RuleId.of("reality", "published_r"), "Pub", "",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        service.updateDraft(d -> d.addOrUpdate(pub));
        service.publish("Save published");

        RuleDefinition draftOnly = new RuleDefinition(
                RuleId.of("reality", "draft_only"), "Draft Only", "",
                TargetSelector.global(), 20, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        service.updateDraft(d -> d.addOrUpdate(draftOnly));

        // Recreate service simulating server restart
        RulePublishService restartedService = new RulePublishService(store, validator);
        assertEquals(1L, restartedService.getPublishedRuleSet().version());
        assertEquals(1, restartedService.getPublishedRuleSet().size());
        assertEquals(RuleId.of("reality", "published_r"), restartedService.getPublishedRuleSet().rules().get(0).id());

        RuleDraft loadedDraft = restartedService.getDraftSnapshot();
        assertEquals(2, loadedDraft.size());
        assertTrue(loadedDraft.find(RuleId.of("reality", "draft_only")).isPresent());
    }

    @Test
    void copyRuleAndEnableDisableInDraft() {
        RuleDefinition r = new RuleDefinition(
                RuleId.of("reality", "src"), "Source", "",
                TargetSelector.global(), 10, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        service.updateDraft(d -> d.addOrUpdate(r));

        RuleDefinition copy = service.copyRuleInDraft(RuleId.of("reality", "src"), RuleId.of("reality", "dst"), "Destination");
        assertNotNull(copy);
        assertEquals(RuleId.of("reality", "dst"), copy.id());
        assertEquals("Destination", copy.displayName());

        // Toggle disabled
        assertTrue(service.setRuleEnabledInDraft(RuleId.of("reality", "dst"), false));
        assertFalse(service.getDraftSnapshot().find(RuleId.of("reality", "dst")).orElseThrow().enabled());

        // Publish and verify published rule is disabled
        PublishResult res = service.publish("Publish copy");
        assertTrue(res.success());
        assertFalse(service.getPublishedRuleSet().find(RuleId.of("reality", "dst")).orElseThrow().enabled());
    }

    @Test
    void publishingAtTheMaximumVersionFailsWithoutWrappingOrSwitching() {
        store.savePublished(new RuleSet(Long.MAX_VALUE, 1L, "saturated", List.of()));
        RulePublishService saturatedService = new RulePublishService(store, validator);
        RuleDefinition draftRule = new RuleDefinition(
                RuleId.of("reality", "after_max"), "After max", "", TargetSelector.global(),
                0, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        saturatedService.updateDraft(draft -> draft.addOrUpdate(draftRule));

        PublishResult result = saturatedService.publish("must not wrap");

        assertFalse(result.success());
        assertEquals(Long.MAX_VALUE, saturatedService.getPublishedRuleSet().version());
        assertTrue(saturatedService.getPublishedRuleSet().isEmpty());
    }

    @Test
    void rollbackRejectsAHistoricallyStoredButInvalidRuleset() {
        RuleDefinition invalid = new RuleDefinition(
                RuleId.of("reality", "invalid_history"), "   ", "", TargetSelector.global(),
                0, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        store.saveHistorySnapshot(new RuleSet(1L, 1L, "invalid", List.of(invalid)));

        RollbackResult result = service.rollback(1L);

        assertFalse(result.success());
        assertEquals(0L, service.getPublishedRuleSet().version());
        assertFalse(result.errors().isEmpty());
    }

    @Test
    void concurrentPublishesReceiveUniqueMonotonicVersions() throws Exception {
        RuleDefinition rule = new RuleDefinition(
                RuleId.of("reality", "concurrent"), "Concurrent", "", TargetSelector.global(),
                0, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        service.updateDraft(draft -> draft.addOrUpdate(rule));

        var executor = Executors.newFixedThreadPool(4);
        try {
            var submissions = executor.invokeAll(List.<Callable<PublishResult>>of(
                    () -> service.publish("parallel one"),
                    () -> service.publish("parallel two"),
                    () -> service.publish("parallel three"),
                    () -> service.publish("parallel four")
            ));
            Set<Long> versions = new HashSet<>();
            for (var submission : submissions) {
                PublishResult result = submission.get();
                assertTrue(result.success());
                versions.add(result.version());
            }

            assertEquals(Set.of(1L, 2L, 3L, 4L), versions);
            assertEquals(4L, service.getPublishedRuleSet().version());
            assertEquals(List.of(1L, 2L, 3L, 4L), store.listHistoryVersions());
        } finally {
            executor.shutdownNow();
        }
    }
}
