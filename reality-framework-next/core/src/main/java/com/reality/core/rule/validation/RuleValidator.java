package com.reality.core.rule.validation;

import com.reality.core.rule.action.MessageAction;
import com.reality.core.rule.action.PotionEffectAction;
import com.reality.core.rule.action.RuleAction;
import com.reality.core.rule.action.SoundEffectAction;
import com.reality.core.rule.action.VariableMutationAction;
import com.reality.core.rule.condition.AndCondition;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.condition.EnvironmentCondition;
import com.reality.core.rule.condition.NotCondition;
import com.reality.core.rule.condition.OrCondition;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetScope;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.validation.ValidationResult;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure Java domain validator for rules and rule collections.
 */
public class RuleValidator {

    public static final int MAX_RULES = 2_048;
    public static final int MAX_ID_LENGTH = 128;
    public static final int MAX_DISPLAY_NAME_LENGTH = 128;
    public static final int MAX_DESCRIPTION_LENGTH = 512;
    public static final int MAX_PROPERTY_KEY_LENGTH = 128;
    public static final int MAX_PROPERTY_TEXT_LENGTH = 512;
    public static final int MAX_ACTION_TEXT_LENGTH = 1_024;

    public ValidationResult validateRule(RuleDefinition rule) {
        if (rule == null) {
            return ValidationResult.failure("Rule definition must not be null");
        }

        List<String> errors = new ArrayList<>();
        validateId(rule.id(), errors);
        validateMetadata(rule.displayName(), rule.description(), errors);
        validateTarget(rule.target(), errors);
        validateTiming(rule.checkIntervalTicks(), rule.cooldownTicks(), errors);
        validateCondition(rule.condition(), errors);
        validatePropertyOverrides(rule.propertyOverrides(), rule.target().scope(), errors);
        validateActions(rule.actions(), errors);

        return errors.isEmpty() ? ValidationResult.success() : ValidationResult.failure(errors);
    }

    public ValidationResult validateRuleSet(Collection<RuleDefinition> rules) {
        if (rules == null) {
            return ValidationResult.failure("Rule collection must not be null");
        }
        if (rules.size() > MAX_RULES) {
            return ValidationResult.failure("Rule collection exceeds maximum capacity of " + MAX_RULES + " rules");
        }

        List<String> errors = new ArrayList<>();
        Set<RuleId> ids = new HashSet<>();
        for (RuleDefinition rule : rules) {
            if (rule == null) {
                errors.add("Rule set contains a null rule definition");
                continue;
            }
            if (!ids.add(rule.id())) {
                errors.add("Duplicate rule ID detected: " + rule.id());
            }
            ValidationResult singleResult = validateRule(rule);
            if (!singleResult.isValid()) {
                errors.addAll(singleResult.errors());
            }
        }

        return errors.isEmpty() ? ValidationResult.success() : ValidationResult.failure(errors);
    }

    public void requireValid(RuleDefinition rule) {
        ValidationResult result = validateRule(rule);
        if (!result.isValid()) {
            throw new RuleValidationException(result.errors());
        }
    }

    public void requireValid(Collection<RuleDefinition> rules) {
        ValidationResult result = validateRuleSet(rules);
        if (!result.isValid()) {
            throw new RuleValidationException(result.errors());
        }
    }

    private void validateId(RuleId id, List<String> errors) {
        if (id == null) {
            errors.add("Rule ID must not be null");
            return;
        }
        if (id.asString().length() > MAX_ID_LENGTH) {
            errors.add("Rule ID exceeds maximum length of " + MAX_ID_LENGTH + ": " + id);
        }
    }

    private void validateMetadata(String displayName, String description, List<String> errors) {
        if (displayName == null || displayName.isBlank()) {
            errors.add("Rule display name must not be blank");
        } else if (displayName.length() > MAX_DISPLAY_NAME_LENGTH) {
            errors.add("Rule display name exceeds maximum length of " + MAX_DISPLAY_NAME_LENGTH);
        }

        if (description != null && description.length() > MAX_DESCRIPTION_LENGTH) {
            errors.add("Rule description exceeds maximum length of " + MAX_DESCRIPTION_LENGTH);
        }
    }

    private void validateTarget(TargetSelector target, List<String> errors) {
        if (target == null) {
            errors.add("Rule target selector must not be null");
            return;
        }
        if (target.scope() == TargetScope.GLOBAL && target.key() != null) {
            errors.add("GLOBAL target selector must not have a target key");
        } else if (target.scope() != TargetScope.GLOBAL) {
            if (target.key() == null) {
                errors.add(target.scope() + " target selector requires a valid target key");
            } else if (target.key().asString().length() > MAX_ID_LENGTH) {
                errors.add("Target key exceeds maximum length of " + MAX_ID_LENGTH + ": " + target.key());
            }
        }
    }

    private void validateTiming(int checkIntervalTicks, int cooldownTicks, List<String> errors) {
        if (checkIntervalTicks <= 0) {
            errors.add("checkIntervalTicks must be positive: " + checkIntervalTicks);
        }
        if (cooldownTicks < 0) {
            errors.add("cooldownTicks must be non-negative: " + cooldownTicks);
        }
    }

    private void validateCondition(Condition condition, List<String> errors) {
        if (condition == null) {
            errors.add("Rule condition must not be null");
            return;
        }

        if (condition instanceof ComparisonCondition comp) {
            if (comp.variable() == null) {
                errors.add("Comparison condition variable reference must not be null");
            }
            if (comp.operator() == null) {
                errors.add("Comparison condition operator must not be null");
            }
            if (!Double.isFinite(comp.threshold())) {
                errors.add("Comparison condition threshold must be finite: " + comp.threshold());
            }
        } else if (condition instanceof EnvironmentCondition env) {
            if (env.environmentProperty() == null || env.environmentProperty().isBlank()) {
                errors.add("Environment property name must not be blank");
            }
            if (env.operator() == null) {
                errors.add("Environment condition operator must not be null");
            }
            if (!Double.isFinite(env.threshold())) {
                errors.add("Environment condition threshold must be finite: " + env.threshold());
            }
        } else if (condition instanceof AndCondition and) {
            if (and.conditions() == null || and.conditions().isEmpty()) {
                errors.add("AndCondition must contain at least one sub-condition");
            } else {
                for (Condition sub : and.conditions()) {
                    validateCondition(sub, errors);
                }
            }
        } else if (condition instanceof OrCondition or) {
            if (or.conditions() == null || or.conditions().isEmpty()) {
                errors.add("OrCondition must contain at least one sub-condition");
            } else {
                for (Condition sub : or.conditions()) {
                    validateCondition(sub, errors);
                }
            }
        } else if (condition instanceof NotCondition not) {
            validateCondition(not.inner(), errors);
        }
    }

    private void validatePropertyOverrides(
            java.util.Map<String, RulePropertyValue> overrides,
            TargetScope targetScope,
            List<String> errors
    ) {
        if (overrides == null) {
            errors.add("Property overrides map must not be null");
            return;
        }
        for (var entry : overrides.entrySet()) {
            String key = entry.getKey();
            RulePropertyValue val = entry.getValue();
            if (key == null || key.isBlank()) {
                errors.add("Property override key must not be blank");
            } else if (key.length() > MAX_PROPERTY_KEY_LENGTH) {
                errors.add("Property override key exceeds maximum length of " + MAX_PROPERTY_KEY_LENGTH + ": " + key);
            }
            if (val == null) {
                errors.add("Property override value must not be null for key: " + key);
            } else if (val instanceof RulePropertyValue.Numeric num) {
                if (!Double.isFinite(num.value())) {
                    errors.add("Numeric property override must be finite for key: " + key);
                }
            } else if (val instanceof RulePropertyValue.Text txt) {
                if (txt.value() == null) {
                    errors.add("Text property override must not be null for key: " + key);
                } else if (txt.value().length() > MAX_PROPERTY_TEXT_LENGTH) {
                    errors.add("Text property override exceeds maximum length of " + MAX_PROPERTY_TEXT_LENGTH + " for key: " + key);
                }
            }

            // T10 visual source replacement is interpreted as a block target key
            // by the client. Reject malformed values at the authoritative publish
            // boundary instead of allowing one bad creator field to break visual
            // mapping for every receiving observer.
            if ("visual_block".equals(key)) {
                if (!(val instanceof RulePropertyValue.Text text)
                        || text.value() == null
                        || text.value().isBlank()) {
                    errors.add("visual_block must be a non-blank block target key");
                } else {
                    try {
                        TargetKey.parse(text.value());
                    } catch (IllegalArgumentException invalidTargetKey) {
                        errors.add("visual_block must use namespace:path syntax: " + text.value());
                    }
                }
                if (targetScope != TargetScope.TYPE && targetScope != TargetScope.INSTANCE) {
                    errors.add("visual_block is currently supported only for TYPE and INSTANCE block rules");
                }
            }

            if ("visual_entity".equals(key)) {
                if (!(val instanceof RulePropertyValue.Text text)
                        || text.value() == null
                        || text.value().isBlank() || text.value().length() > 128) {
                    errors.add("visual_entity must be a non-blank entity target key");
                } else {
                    try {
                        TargetKey.parse(text.value());
                    } catch (IllegalArgumentException invalidTargetKey) {
                        errors.add("visual_entity must use namespace:path syntax: " + text.value());
                    }
                }
            }

            if ("visual_name".equals(key)) {
                if (!(val instanceof RulePropertyValue.Text text) || text.value() == null || text.value().length() > 512) {
                    errors.add("visual_name must be text of at most 512 characters");
                }
            }

            if ("visual_glowing".equals(key)) {
                if (!(val instanceof RulePropertyValue.Flag)) {
                    errors.add("visual_glowing must be a boolean flag");
                }
            }
            if ("entity_max_health".equals(key)) {
                if (!(val instanceof RulePropertyValue.Numeric n) || !Double.isFinite(n.value())
                        || n.value() <= 0 || n.value() > 1_000_000) {
                    errors.add("entity_max_health must be in (0, 1000000]");
                }
            }
            if ("entity_damage_multiplier".equals(key)) {
                if (!(val instanceof RulePropertyValue.Numeric n) || !Double.isFinite(n.value())
                        || n.value() < 0 || n.value() > 1000) {
                    errors.add("entity_damage_multiplier must be in [0, 1000]");
                }
            }
            if ("entity_attitude".equals(key)) {
                if (!(val instanceof RulePropertyValue.Text t)
                        || !java.util.Set.of("DEFAULT", "HOSTILE", "IGNORE").contains(t.value())) {
                    errors.add("entity_attitude must be DEFAULT, HOSTILE or IGNORE");
                }
            }
            if ("entity_interaction_allowed".equals(key) && !(val instanceof RulePropertyValue.Flag)) {
                errors.add("entity_interaction_allowed must be a boolean flag");
            }
        }
    }

    private void validateActions(List<RuleAction> actions, List<String> errors) {
        if (actions == null) {
            errors.add("Actions list must not be null");
            return;
        }
        for (RuleAction action : actions) {
            if (action == null) {
                errors.add("Rule action must not be null");
                continue;
            }
            if (action instanceof VariableMutationAction mut) {
                if (mut.target() == null) {
                    errors.add("Variable mutation target must not be null");
                }
                if (mut.mutationType() == null) {
                    errors.add("Variable mutation type must not be null");
                }
                if (!Double.isFinite(mut.value())) {
                    errors.add("Variable mutation value must be finite: " + mut.value());
                }
            } else if (action instanceof PotionEffectAction pot) {
                if (pot.effectId() == null || pot.effectId().isBlank()) {
                    errors.add("Potion effect ID must not be blank");
                } else if (pot.effectId().length() > MAX_ID_LENGTH) {
                    errors.add("Potion effect ID exceeds maximum length: " + pot.effectId());
                }
                if (pot.durationTicks() <= 0) {
                    errors.add("Potion durationTicks must be positive: " + pot.durationTicks());
                }
                if (pot.amplifier() < 0) {
                    errors.add("Potion amplifier must be non-negative: " + pot.amplifier());
                }
            } else if (action instanceof SoundEffectAction snd) {
                if (snd.soundId() == null || snd.soundId().isBlank()) {
                    errors.add("Sound effect ID must not be blank");
                } else if (snd.soundId().length() > MAX_ID_LENGTH) {
                    errors.add("Sound effect ID exceeds maximum length: " + snd.soundId());
                }
                if (!Float.isFinite(snd.volume()) || snd.volume() < 0.0f) {
                    errors.add("Sound volume must be non-negative finite: " + snd.volume());
                }
                if (!Float.isFinite(snd.pitch())) {
                    errors.add("Sound pitch must be finite: " + snd.pitch());
                }
            } else if (action instanceof MessageAction msg) {
                if (msg.message() == null) {
                    errors.add("Message text must not be null");
                } else if (msg.message().length() > MAX_ACTION_TEXT_LENGTH) {
                    errors.add("Message text exceeds maximum length of " + MAX_ACTION_TEXT_LENGTH);
                }
            }
        }
    }
}
