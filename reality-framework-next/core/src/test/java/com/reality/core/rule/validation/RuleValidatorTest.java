package com.reality.core.rule.validation;

import com.reality.core.rule.action.MessageAction;
import com.reality.core.rule.condition.EnvironmentCondition;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.validation.ValidationResult;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class RuleValidatorTest {

    private RuleValidator validator;

    @BeforeEach
    void setUp() {
        validator = new RuleValidator();
    }

    @Test
    void validRulePassesValidation() {
        RuleDefinition rule = new RuleDefinition(
                RuleId.of("reality", "test_rule"),
                "Test Rule",
                "A description",
                TargetSelector.global(),
                100,
                0,
                20,
                60,
                true,
                EnvironmentCondition.inDarkness(),
                Map.of("fear_rate", RulePropertyValue.number(1.5)),
                List.of(MessageAction.actionBar("darkness"))
        );

        ValidationResult result = validator.validateRule(rule);
        assertTrue(result.isValid(), () -> "Expected valid, but got: " + result.errors());
    }

    @Test
    void blankDisplayNameFailsValidation() {
        RuleDefinition rule = new RuleDefinition(
                RuleId.of("reality", "test_blank_name"),
                "   ",
                "Description",
                TargetSelector.global(),
                10,
                0,
                1,
                0,
                true,
                EnvironmentCondition.inDarkness(),
                Map.of(),
                List.of()
        );

        ValidationResult result = validator.validateRule(rule);
        assertFalse(result.isValid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("display name")));
    }

    @Test
    void duplicateRuleIdsFailSetValidation() {
        RuleDefinition rule1 = new RuleDefinition(
                RuleId.of("reality", "duplicate_id"),
                "Rule 1",
                "Desc 1",
                TargetSelector.global(),
                10, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );
        RuleDefinition rule2 = new RuleDefinition(
                RuleId.of("reality", "duplicate_id"),
                "Rule 2",
                "Desc 2",
                TargetSelector.type(TargetKey.of("minecraft", "zombie")),
                20, 0, 1, 0, true, EnvironmentCondition.inDarkness(), Map.of(), List.of()
        );

        ValidationResult result = validator.validateRuleSet(List.of(rule1, rule2));
        assertFalse(result.isValid());
        assertTrue(result.errors().stream().anyMatch(e -> e.contains("Duplicate rule ID")));
    }

    @Test
    void nonFiniteNumericPropertyOverrideFailsValidation() {
        // ValidationResult checks finite double
        assertThrows(IllegalArgumentException.class, () -> RulePropertyValue.number(Double.NaN));
    }

    @Test
    void visualBlockOverrideRequiresCanonicalBlockTargetKey() {
        RuleDefinition malformed = new RuleDefinition(
                RuleId.of("reality", "bad_visual"), "Bad visual", "",
                TargetSelector.type(TargetKey.of("minecraft", "grass_block")),
                10, 0, 1, 0, true, EnvironmentCondition.inDarkness(),
                Map.of("visual_block", RulePropertyValue.text("not a block id")), List.of()
        );
        RuleDefinition valid = new RuleDefinition(
                RuleId.of("reality", "good_visual"), "Good visual", "",
                TargetSelector.type(TargetKey.of("minecraft", "grass_block")),
                10, 0, 1, 0, true, EnvironmentCondition.inDarkness(),
                Map.of("visual_block", RulePropertyValue.text("minecraft:dirt")), List.of()
        );
        RuleDefinition validInstance = new RuleDefinition(
                RuleId.of("reality", "instance_visual"), "Instance visual", "",
                TargetSelector.instance(TargetKey.of("minecraft", "overworld/10/64/10")),
                10, 0, 1, 0, true, EnvironmentCondition.inDarkness(),
                Map.of("visual_block", RulePropertyValue.text("minecraft:dirt")), List.of()
        );
        RuleDefinition unsupportedScope = new RuleDefinition(
                RuleId.of("reality", "global_visual"), "Global visual", "",
                TargetSelector.global(),
                10, 0, 1, 0, true, EnvironmentCondition.inDarkness(),
                Map.of("visual_block", RulePropertyValue.text("minecraft:dirt")), List.of()
        );

        assertFalse(validator.validateRule(malformed).isValid());
        assertTrue(validator.validateRule(valid).isValid());
        assertTrue(validator.validateRule(validInstance).isValid());
        assertFalse(validator.validateRule(unsupportedScope).isValid());
    }
}
