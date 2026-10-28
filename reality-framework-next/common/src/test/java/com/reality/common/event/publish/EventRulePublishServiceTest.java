package com.reality.common.event.publish;

import com.reality.common.event.store.EventRuleStore;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.core.action.ActionDefinition;
import com.reality.core.event.EventActionRule;
import com.reality.core.event.EventType;
import com.reality.core.event.PublishedEventRuleSet;
import com.reality.core.id.VariableId;
import com.reality.core.selector.TargetSelectorDefinition;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.*;

@DisplayName("EventRulePublishService Unit Tests")
class EventRulePublishServiceTest {
    @Test void rollbackDraftFailureStillNotifiesPublishedSuccess(@TempDir Path dir) throws Exception {
        var store = new EventRuleStore(dir);
        var service = new EventRulePublishService(store);
        service.updateDraft(d -> d.add(EventActionRule.builder("a","*",EventType.ON_DAMAGE).withActions(List.of(ActionDefinition.heal(2))).build()));
        assertTrue(service.publish("one").success());
        service.updateDraft(List::clear);
        assertTrue(service.publish("two").success());
        // Fail the destination, not an implementation-specific temporary filename.
        Files.delete(dir.resolve(EventRuleStore.DRAFT_FILE));
        Files.createDirectory(dir.resolve(EventRuleStore.DRAFT_FILE));
        Files.writeString(dir.resolve(EventRuleStore.DRAFT_FILE).resolve("occupied"),"preserve");
        var notified = new AtomicReference<PublishedEventRuleSet>(); service.addListener(notified::set);
        var result = service.rollbackToVersion(1);
        assertTrue(result.success(),result.errors().toString());
        assertEquals(3,result.version()); assertEquals(3,notified.get().version());
        assertFalse(result.errors().isEmpty());
        assertTrue(service.getDraftSnapshot().isEmpty());
        assertEquals(1,store.loadPublishedRuleSet().orElseThrow().rules().size());
    }

    @Test
    @DisplayName("Publishing valid draft increments version and notifies listener")
    void testPublishValidDraft(@TempDir Path tempDir) {
        EventRuleStore store = new EventRuleStore(tempDir, new DefaultRealityPathService());
        EventRulePublishService service = new EventRulePublishService(store);

        AtomicReference<PublishedEventRuleSet> notified = new AtomicReference<>();
        service.addListener(notified::set);

        EventActionRule validRule = EventActionRule.builder("rule_1", "*", EventType.ON_KILL_ENTITY)
                .withTargetSelector(TargetSelectorDefinition.heldItem())
                .withActions(List.of(ActionDefinition.addVariable(VariableId.parse("custom:kills"), 1.0)))
                .build();

        service.updateDraft(draft -> draft.add(validRule));
        assertEquals(1, service.getDraftSnapshot().size());

        EventPublishResult result = service.publish("Publish first rule");
        assertTrue(result.success());
        assertEquals(1L, result.version());

        assertNotNull(notified.get());
        assertEquals(1L, notified.get().version());
        assertEquals(1, notified.get().rules().size());
    }

    @Test
    @DisplayName("Bad script can be stored in draft but publish is rejected")
    void testBadScriptRejectsPublish(@TempDir Path tempDir) {
        EventRuleStore store = new EventRuleStore(tempDir, new DefaultRealityPathService());
        EventRulePublishService service = new EventRulePublishService(store);

        String illegalScript = "import java.lang.System; System.exit(0);";
        EventActionRule badRule = EventActionRule.builder("bad_script_rule", "*", EventType.ON_KILL_ENTITY)
                .withScriptSource(illegalScript)
                .build();

        // Draft update succeeds (user is still editing/drafting)
        service.updateDraft(draft -> draft.add(badRule));
        assertEquals(1, service.getDraftSnapshot().size());

        // Publish fails due to script sandbox violation!
        EventPublishResult result = service.publish("Attempt publish");
        assertFalse(result.success());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("Forbidden token")));

        // Version was NOT bumped!
        assertEquals(0L, service.getPublishedRuleSet().version());
    }

    @Test
    @DisplayName("Revert draft restores draft from published rule set")
    void testRevertDraft(@TempDir Path tempDir) {
        EventRuleStore store = new EventRuleStore(tempDir, new DefaultRealityPathService());
        EventRulePublishService service = new EventRulePublishService(store);

        EventActionRule rule = EventActionRule.builder("initial", "initial_interval", EventType.INTERVAL)
                .withActions(List.of(ActionDefinition.kill()))
                .withInterval(com.reality.core.event.TimeSource.GAME_TIME, 20L)
                .build();
        service.updateDraft(d -> d.add(rule));
        service.publish("Initial publish");

        assertEquals(1, service.getDraftSnapshot().size());

        // Now add a temporary uncommitted draft rule
        service.updateDraft(d -> d.add(EventActionRule.builder("temp", "*", EventType.ON_KILL_ENTITY).build()));
        assertEquals(2, service.getDraftSnapshot().size());

        // Revert draft
        service.revertDraft();
        assertEquals(1, service.getDraftSnapshot().size());
        assertEquals("initial", service.getDraftSnapshot().get(0).ruleId());
    }

    @Test
    @DisplayName("Corrupt published data fails closed and cannot be overwritten by a new publish")
    void corruptPublishedStorageBlocksEditingAndPublishing(@TempDir Path tempDir) throws Exception {
        Files.writeString(tempDir.resolve(EventRuleStore.PUBLISHED_FILE), "{ not valid json");
        EventRulePublishService service = new EventRulePublishService(
                new EventRuleStore(tempDir, new DefaultRealityPathService())
        );

        assertTrue(service.initializationFailure().isPresent());
        assertThrows(IllegalStateException.class, () -> service.updateDraft(rules -> rules.clear()));
        assertFalse(service.publish("must not overwrite corrupt data").success());
    }

    @Test
    @DisplayName("Publish rejects malformed server-action parameters before the game adapter runs")
    void malformedServerActionIsRejectedAtPublish(@TempDir Path tempDir) {
        EventRulePublishService service = new EventRulePublishService(
                new EventRuleStore(tempDir, new DefaultRealityPathService())
        );
        EventActionRule malformed = EventActionRule.builder("bad_buff", "*", EventType.ON_DAMAGE)
                .withTargetSelector(TargetSelectorDefinition.currentPlayer())
                .withActions(List.of(new ActionDefinition(
                        com.reality.core.action.ActionType.POTION_BUFF, "not a resource", 100.0, "not-an-integer"
                )))
                .build();

        service.updateDraft(rules -> rules.add(malformed));
        EventPublishResult result = service.publish("invalid action");

        assertFalse(result.success());
        assertTrue(result.errors().stream().anyMatch(error -> error.contains("invalid namespaced resource ID")));
    }
}
