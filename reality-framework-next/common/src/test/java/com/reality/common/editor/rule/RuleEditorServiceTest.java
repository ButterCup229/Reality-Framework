package com.reality.common.editor.rule;

import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.RuleTraceEntry;
import com.reality.core.rule.model.RuleTraceStatus;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetScope;
import com.reality.core.rule.model.VariableReference;
import com.reality.core.target.TargetExplanation;
import com.reality.core.validation.ValidationResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class RuleEditorServiceTest {

    private RuleEditorService service;
    private TargetDescriptor grassBlockTarget;
    private ConditionEvaluationContext context;

    @BeforeEach
    void setUp() {
        service = new RuleEditorService();
        grassBlockTarget = new TargetDescriptor(
                TargetKey.parse("minecraft:overworld/10/64/-20"),
                TargetKey.parse("minecraft:grass_block"),
                Set.of(TargetKey.parse("minecraft:dirt_like"), TargetKey.parse("minecraft:natural"))
        );
        context = com.reality.core.rule.context.SimpleEvaluationContext.builder(java.util.UUID.randomUUID())
                .withVariable(VariableReference.player("reality:sanity"), 40.0)
                .build();
    }

    @Test
    @DisplayName("createRuleFromTarget builds valid rules across all four target scopes")
    void testCreateRuleFromTarget_AllScopes() {
        ComparisonCondition condition = new ComparisonCondition(
                VariableReference.player("reality:sanity"),
                ComparisonOperator.LESS_THAN_OR_EQUAL,
                50.0
        );
        Map<String, RulePropertyValue> overrides = Map.of("visual_block", RulePropertyValue.text("minecraft:dirt"));

        // 1. GLOBAL
        RuleDefinition globalRule = service.createRuleFromTarget(
                grassBlockTarget, TargetScope.GLOBAL, null,
                RuleId.parse("reality:global_rule"), "Global Rule", "Desc",
                10, 0, 1, 0, true, condition, overrides
        );
        assertEquals(TargetScope.GLOBAL, globalRule.target().scope());
        assertNull(globalRule.target().key());

        // 2. TYPE
        RuleDefinition typeRule = service.createRuleFromTarget(
                grassBlockTarget, TargetScope.TYPE, null,
                RuleId.parse("reality:type_rule"), "Type Rule", "Desc",
                20, 0, 1, 0, true, condition, overrides
        );
        assertEquals(TargetScope.TYPE, typeRule.target().scope());
        assertEquals(TargetKey.parse("minecraft:grass_block"), typeRule.target().key());

        // 3. GROUP_OR_TAG
        RuleDefinition tagRule = service.createRuleFromTarget(
                grassBlockTarget, TargetScope.GROUP_OR_TAG, TargetKey.parse("minecraft:dirt_like"),
                RuleId.parse("reality:tag_rule"), "Tag Rule", "Desc",
                30, 0, 1, 0, true, condition, overrides
        );
        assertEquals(TargetScope.GROUP_OR_TAG, tagRule.target().scope());
        assertEquals(TargetKey.parse("minecraft:dirt_like"), tagRule.target().key());

        // 4. INSTANCE
        RuleDefinition instanceRule = service.createRuleFromTarget(
                grassBlockTarget, TargetScope.INSTANCE, null,
                RuleId.parse("reality:instance_rule"), "Instance Rule", "Desc",
                40, 0, 1, 0, true, condition, overrides
        );
        assertEquals(TargetScope.INSTANCE, instanceRule.target().scope());
        assertEquals(TargetKey.parse("minecraft:overworld/10/64/-20"), instanceRule.target().key());
    }

    @Test
    @DisplayName("tag scope never silently turns an untagged target type into a tag selector")
    void createRuleFromTarget_RequiresActualOrExplicitTag() {
        TargetDescriptor untaggedTarget = new TargetDescriptor(
                TargetKey.parse("minecraft:overworld/10/64/-20"),
                TargetKey.parse("minecraft:stone"),
                Set.of()
        );
        ComparisonCondition condition = new ComparisonCondition(
                VariableReference.player("reality:sanity"),
                ComparisonOperator.LESS_THAN_OR_EQUAL,
                50.0
        );

        IllegalArgumentException error = assertThrows(IllegalArgumentException.class, () -> service.createRuleFromTarget(
                untaggedTarget, TargetScope.GROUP_OR_TAG, null,
                RuleId.parse("reality:invalid_implicit_tag"), "Invalid implicit tag", "",
                10, 0, 1, 0, true, condition, Map.of()
        ));
        assertTrue(error.getMessage().contains("tag"));

        RuleDefinition explicitTagRule = service.createRuleFromTarget(
                untaggedTarget, TargetScope.GROUP_OR_TAG, TargetKey.parse("minecraft:base_stone_overworld"),
                RuleId.parse("reality:explicit_tag"), "Explicit tag", "",
                10, 0, 1, 0, true, condition, Map.of()
        );
        assertEquals(TargetKey.parse("minecraft:base_stone_overworld"), explicitTagRule.target().key());
    }

    @Test
    @DisplayName("resolvePreview evaluates multi-layer property overrides, attribution, and trace decisions")
    void testResolvePreview_PropertyResolutionAndTrace() {
        ComparisonCondition condSanLow = new ComparisonCondition(
                VariableReference.player("reality:sanity"),
                ComparisonOperator.LESS_THAN_OR_EQUAL,
                50.0
        );

        // Global rule: sets visual_block to cobblestone and light_level to 5
        RuleDefinition rGlobal = service.createRuleFromTarget(
                grassBlockTarget, TargetScope.GLOBAL, null,
                RuleId.parse("reality:global_fear"), "Global Fear", "",
                10, 0, 1, 0, true, condSanLow,
                Map.of(
                        "visual_block", RulePropertyValue.text("minecraft:cobblestone"),
                        "light_level", RulePropertyValue.number(5.0)
                )
        );

        // Type rule: sets visual_block to dirt (higher precedence: TYPE > GLOBAL)
        RuleDefinition rType = service.createRuleFromTarget(
                grassBlockTarget, TargetScope.TYPE, null,
                RuleId.parse("reality:grass_fear"), "Grass Fear", "",
                10, 0, 1, 0, true, condSanLow,
                Map.of("visual_block", RulePropertyValue.text("minecraft:dirt"))
        );

        RulePreviewResult result = service.resolvePreview(
                List.of(rGlobal, rType),
                grassBlockTarget,
                context,
                Map.of("original_name", RulePropertyValue.text("Grass"))
        );

        assertNotNull(result);
        assertEquals(grassBlockTarget, result.target());

        // visual_block won by rType (TYPE > GLOBAL)
        assertEquals(RulePropertyValue.text("minecraft:dirt"), result.resolvedProperties().get("visual_block"));
        assertEquals(RuleId.parse("reality:grass_fear"), result.propertySources().get("visual_block"));

        // light_level provided by rGlobal (since rType did not specify light_level)
        assertEquals(RulePropertyValue.number(5.0), result.resolvedProperties().get("light_level"));
        assertEquals(RuleId.parse("reality:global_fear"), result.propertySources().get("light_level"));

        // original property preserved
        assertEquals(RulePropertyValue.text("Grass"), result.resolvedProperties().get("original_name"));
        assertFalse(result.isPropertyModified("original_name"));
        assertTrue(result.isPropertyModified("visual_block"));
        assertTrue(result.isPropertyModified("light_level"));

        // Verify traces
        assertFalse(result.traceEntries().isEmpty());
        for (RuleTraceEntry entry : result.traceEntries()) {
            assertEquals(RuleTraceStatus.MATCHED, entry.status());
        }

        // Verify target explanation
        TargetExplanation typeExp = result.targetExplanations().get(RuleId.parse("reality:grass_fear"));
        assertNotNull(typeExp);
        assertTrue(typeExp.matched());
    }

    @Test
    @DisplayName("resolvePreview correctly explains target mismatch")
    void testResolvePreview_TargetMismatchExplanation() {
        ComparisonCondition cond = new ComparisonCondition(
                VariableReference.player("reality:sanity"),
                ComparisonOperator.LESS_THAN_OR_EQUAL,
                50.0
        );

        RuleDefinition stoneRule = service.createRuleFromTarget(
                null, TargetScope.TYPE, TargetKey.parse("minecraft:stone"),
                RuleId.parse("reality:stone_rule"), "Stone Rule", "",
                10, 0, 1, 0, true, cond,
                Map.of("visual_block", RulePropertyValue.text("minecraft:lava"))
        );

        RulePreviewResult result = service.resolvePreview(
                List.of(stoneRule),
                grassBlockTarget,
                context,
                Map.of()
        );

        assertFalse(result.resolvedProperties().containsKey("visual_block"));
        TargetExplanation exp = result.targetExplanations().get(RuleId.parse("reality:stone_rule"));
        assertNotNull(exp);
        assertFalse(exp.matched());
        assertTrue(exp.reason().contains("Expected TYPE 'minecraft:stone'"));
    }

    @Test
    @DisplayName("validateCandidate rejects invalid parameters and accepts valid ones")
    void testValidateCandidate() {
        ComparisonCondition cond = new ComparisonCondition(
                VariableReference.player("reality:sanity"),
                ComparisonOperator.LESS_THAN_OR_EQUAL,
                50.0
        );
        Map<String, RulePropertyValue> overrides = Map.of("visual_block", RulePropertyValue.text("minecraft:dirt"));

        // Valid
        ValidationResult valid = service.validateCandidate(
                "reality:valid_rule", "Valid Name", "Desc",
                TargetScope.TYPE, "minecraft:dirt",
                10, 0, 1, 0, cond, overrides
        );
        assertTrue(valid.isValid());

        // Blank ID
        ValidationResult badId = service.validateCandidate(
                "", "Valid Name", "Desc",
                TargetScope.TYPE, "minecraft:dirt",
                10, 0, 1, 0, cond, overrides
        );
        assertFalse(badId.isValid());

        // TYPE scope without target key
        ValidationResult missingKey = service.validateCandidate(
                "reality:rule", "Valid Name", "Desc",
                TargetScope.TYPE, "",
                10, 0, 1, 0, cond, overrides
        );
        assertFalse(missingKey.isValid());

        // Non-positive interval
        ValidationResult badInterval = service.validateCandidate(
                "reality:rule", "Valid Name", "Desc",
                TargetScope.GLOBAL, null,
                10, 0, 0, 0, cond, overrides
        );
        assertFalse(badInterval.isValid());

        // Candidate validation must run the same domain validator as the server, including
        // the maximum property-key length that is not covered by basic form validation.
        String oversizedPropertyKey = "x".repeat(129);
        ValidationResult invalidProperty = service.validateCandidate(
                "reality:rule", "Valid Name", "Desc",
                TargetScope.GLOBAL, null,
                10, 0, 1, 0, cond, Map.of(oversizedPropertyKey, RulePropertyValue.text("value"))
        );
        assertFalse(invalidProperty.isValid());
        assertTrue(invalidProperty.errors().stream().anyMatch(error -> error.contains("Property override key")));
    }

    @Test
    @DisplayName("Creator permission check verifies OP level >= 2")
    void testCreatorPermission() {
        assertTrue(service.isCreatorPermissionLevel(2));
        assertTrue(service.isCreatorPermissionLevel(3));
        assertTrue(service.isCreatorPermissionLevel(4));
        assertFalse(service.isCreatorPermissionLevel(1));
        assertFalse(service.isCreatorPermissionLevel(0));
    }
}
