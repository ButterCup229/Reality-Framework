package com.reality.common.editor.entity;

import com.reality.common.editor.entity.EntityRuleEditorService.Stage;
import com.reality.common.path.DefaultRealityPathService;
import com.reality.common.rule.publish.RulePublishService;
import com.reality.common.rule.store.JsonRuleStore;
import com.reality.common.reality.resolve.EntityVisualResolver;
import com.reality.core.rule.model.*;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.condition.*;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.validation.RuleValidator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import java.nio.file.Path;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;

class EntityRuleEditorServiceTest {
    @TempDir Path dir;
    private static final TargetSelector COW = TargetSelector.type(TargetKey.parse("minecraft:cow"));
    private static Stage stage(Boolean glow, boolean enabled) {
        return new Stage("reality:san", "LESS_THAN_OR_EQUAL", 50,
                "", "", glow, 100.0, null, null, null, 100, enabled);
    }
    private RulePublishService service() {
        return new RulePublishService(new JsonRuleStore(dir, new DefaultRealityPathService()), new RuleValidator());
    }
    private RuleDefinition other(String id) {
        return new RuleDefinition(RuleId.of("test", id), id, "", COW, 1, 0, 1, 0, true,
                EnvironmentCondition.inDarkness(), Map.of("custom", RulePropertyValue.flag(true)), List.of());
    }
    @Test void identityUsesFullNamespaceAndUuid() {
        assertNotEquals(EntityRuleEditorService.prefix(TargetSelector.type(TargetKey.parse("a:guard"))),
                EntityRuleEditorService.prefix(TargetSelector.type(TargetKey.parse("b:guard"))));
        assertNotEquals(EntityRuleEditorService.prefix(TargetSelector.instance(TargetKey.parse("entity:aaaaaaaa-0000-0000-0000-000000000001"))),
                EntityRuleEditorService.prefix(TargetSelector.instance(TargetKey.parse("entity:aaaaaaaa-0000-0000-0000-000000000002"))));
        assertDoesNotThrow(() -> EntityRuleEditorService.compile(COW, List.of(stage(false, true))));
    }
    @Test void disabledAndExplicitFalseRoundTripSeparatelyFromOtherScope() {
        var rules = new ArrayList<>(EntityRuleEditorService.compile(COW, List.of(stage(false, false))));
        var instance = TargetSelector.instance(TargetKey.parse("entity:aaaaaaaa-0000-0000-0000-000000000001"));
        rules.addAll(EntityRuleEditorService.compile(instance, List.of(stage(true, true))));
        assertEquals(List.of(stage(false, false)).getFirst().glowing(),
                EntityRuleEditorService.read(COW, rules).getFirst().glowing());
        assertFalse(EntityRuleEditorService.read(COW, rules).getFirst().enabled());
        assertEquals(1, EntityRuleEditorService.read(COW, rules).size());
    }
    @Test void bothBooleanPropertiesRoundTripAllStatesWithoutConflatingInheritance() {
        for (Boolean glow : Arrays.asList(null, Boolean.TRUE, Boolean.FALSE)) {
            for (Boolean interaction : Arrays.asList(null, Boolean.TRUE, Boolean.FALSE)) {
                var draft = new Stage("observer@reality:san", "LESS_THAN", 50, "", "", glow,
                        null, null, null, interaction, 100, true);
                var rules = EntityRuleEditorService.compile(COW, List.of(draft));
                var properties = rules.getFirst().propertyOverrides();
                assertEquals(glow != null, properties.containsKey("visual_glowing"));
                assertEquals(interaction != null, properties.containsKey("entity_interaction_allowed"));
                assertEquals(draft, EntityRuleEditorService.read(COW, rules).getFirst());
            }
        }
    }
    @Test void savePreservesOtherRulesAndUnpublishedDrafts() {
        var s = service();
        s.updateDraft(d -> d.addOrUpdate(other("existing")));
        assertTrue(s.publish("seed").success());
        s.updateDraft(d -> d.addOrUpdate(other("not_ready")));
        var result = s.publishScoped(1, rule -> EntityRuleEditorService.owns(rule, COW),
                EntityRuleEditorService.compile(COW, List.of(stage(false, true))), "entity only");
        assertTrue(result.success());
        assertTrue(s.getPublishedRuleSet().find(RuleId.of("test", "existing")).isPresent());
        assertTrue(s.getPublishedRuleSet().find(RuleId.of("test", "not_ready")).isEmpty());
        assertTrue(s.getDraftSnapshot().find(RuleId.of("test", "not_ready")).isPresent());
        var reloaded = service();
        assertTrue(reloaded.getDraftSnapshot().find(RuleId.of("test", "not_ready")).isPresent());
        assertTrue(reloaded.getPublishedRuleSet().find(RuleId.of("test", "not_ready")).isEmpty());
    }
    @Test void failedOrStaleTransactionLeavesPublishedAndDraftUnchanged() {
        var s = service();
        s.updateDraft(d -> d.addOrUpdate(other("draft")));
        var originalDraft = s.getDraftSnapshot().rules();
        assertFalse(s.publishScoped(3, r -> EntityRuleEditorService.owns(r, COW),
                EntityRuleEditorService.compile(COW, List.of(stage(false, true))), "stale").success());
        assertFalse(s.publishScoped(0, r -> EntityRuleEditorService.owns(r, COW), List.of(other("foreign")), "invalid").success());
        assertEquals(originalDraft, s.getDraftSnapshot().rules());
        assertEquals(0, s.getPublishedRuleSet().version());
    }
    @Test void refusesOverwritingUnpublishedEditsToOwnedRules() {
        var s = service();
        var rules = EntityRuleEditorService.compile(COW, List.of(stage(false, true)));
        s.updateDraft(d -> d.addOrUpdate(rules.getFirst()));
        assertFalse(s.publishScoped(0, rule -> EntityRuleEditorService.owns(rule, COW), List.of(), "clear").success());
        assertEquals(rules, s.getDraftSnapshot().rules());
    }
    @Test void explicitFalseWinsEvenWhenLowerPrioritySaysTrue() {
        var type = EntityRuleEditorService.compile(COW, List.of(stage(true, true))).getFirst();
        var instKey = TargetKey.parse("entity:aaaaaaaa-0000-0000-0000-000000000001");
        var instance = EntityRuleEditorService.compile(TargetSelector.instance(instKey), List.of(stage(false, true))).getFirst();
        var context = SimpleEvaluationContext.builder(UUID.randomUUID())
                .withVariable(EntityRuleEditorService.parseReference("reality:san"), 20).build();
        var visual = new EntityVisualResolver().resolve(new TargetDescriptor(instKey, COW.key(), Set.of()),
                List.of(type, instance), context);
        assertEquals(Optional.of(false), visual.glowOverride());
    }
    @Test void invalidVariableAndNonFiniteThresholdAreNotSilentlyReplaced() {
        assertThrows(IllegalArgumentException.class, () -> new Stage("bad::id", "LESS_THAN", 1, "", "",
                null, null, null, null, null, 0, true));
        assertThrows(IllegalArgumentException.class, () -> new Stage("reality:san", "LESS_THAN", Double.NaN, "", "",
                null, null, null, null, null, 0, true));
        assertEquals("observer@mod.name:stat", EntityRuleEditorService.parseReference("mod.name:stat").asString());
    }
    @Test void stageLimitIsCheckedBeforeCompilation() {
        assertThrows(IllegalArgumentException.class,
                () -> EntityRuleEditorService.compile(COW, Collections.nCopies(33, stage(null, true))));
    }
    @Test void advancedOwnedRuleIsNotFlattenedByEditor() {
        var r = EntityRuleEditorService.compile(COW, List.of(stage(null, true))).getFirst();
        var advanced = new RuleDefinition(r.id(), r.displayName(), "", COW, r.priority(), r.order(), 1, 0,
                true, EnvironmentCondition.inDarkness(), r.propertyOverrides(), List.of());
        assertThrows(IllegalArgumentException.class, () -> EntityRuleEditorService.read(COW, List.of(advanced)));
    }
}
