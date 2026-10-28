package com.reality.common.editor.rule;

import com.reality.common.rule.engine.RuleEngine;
import com.reality.common.target.TargetDescriptorFactory;
import com.reality.core.rule.condition.Condition;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.id.RuleId;
import com.reality.core.rule.model.RuleDefinition;
import com.reality.core.rule.model.RulePropertyValue;
import com.reality.core.rule.model.RuleResolution;
import com.reality.core.rule.model.TargetDescriptor;
import com.reality.core.rule.model.TargetKey;
import com.reality.core.rule.model.TargetScope;
import com.reality.core.rule.model.TargetSelector;
import com.reality.core.rule.validation.RuleValidator;
import com.reality.core.target.TargetExplanation;
import com.reality.core.validation.ValidationResult;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Platform-neutral domain service powering the Creator Rule Studio.
 * Handles target-to-rule construction, candidate rule validation, live property resolution preview,
 * and explanation generation. Completely testable in pure Java without Minecraft dependencies.
 */
public class RuleEditorService {

    public static final int CREATOR_PERMISSION_LEVEL = 2;
    public static final int MAX_RULE_ID_LENGTH = 128;
    public static final int MAX_DISPLAY_NAME_LENGTH = 128;
    public static final int MAX_DESCRIPTION_LENGTH = 512;

    private final RuleEngine engine;
    private final RuleValidator validator;

    public RuleEditorService() {
        this(new RuleEngine(), new RuleValidator());
    }

    public RuleEditorService(RuleEngine engine, RuleValidator validator) {
        this.engine = Objects.requireNonNull(engine, "engine must not be null");
        this.validator = Objects.requireNonNull(validator, "validator must not be null");
    }

    /**
     * Constructs a RuleDefinition using target descriptor characteristics and a chosen scope.
     *
     * @param target the reference target captured by the creator
     * @param scope the chosen target scope (GLOBAL, TYPE, GROUP_OR_TAG, INSTANCE)
     * @param customKey optional explicit key; if null, defaults to the target descriptor's natural key
     * @param id rule identifier
     * @param displayName human readable name
     * @param description documentation or notes
     * @param priority resolution priority
     * @param order tie-breaker order
     * @param checkIntervalTicks throttle interval
     * @param cooldownTicks cooldown duration
     * @param enabled active status
     * @param condition trigger condition
     * @param propertyOverrides target property overrides
     * @return a new immutable RuleDefinition
     */
    public RuleDefinition createRuleFromTarget(
            TargetDescriptor target,
            TargetScope scope,
            TargetKey customKey,
            RuleId id,
            String displayName,
            String description,
            int priority,
            int order,
            int checkIntervalTicks,
            int cooldownTicks,
            boolean enabled,
            Condition condition,
            Map<String, RulePropertyValue> propertyOverrides
    ) {
        Objects.requireNonNull(scope, "scope must not be null");
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(displayName, "displayName must not be null");
        Objects.requireNonNull(condition, "condition must not be null");
        Objects.requireNonNull(propertyOverrides, "propertyOverrides must not be null");

        TargetSelector selector = switch (scope) {
            case GLOBAL -> TargetSelector.global();
            case TYPE -> {
                TargetKey key = customKey != null ? customKey : (target != null ? target.typeKey() : null);
                if (key == null) {
                    throw new IllegalArgumentException("TYPE scope requires a target type key");
                }
                yield TargetSelector.type(key);
            }
            case GROUP_OR_TAG -> {
                TargetKey key = customKey;
                if (key == null && target != null) {
                    key = target.groupOrTagKeys().stream().findFirst().orElse(null);
                }
                if (key == null) {
                    throw new IllegalArgumentException("GROUP_OR_TAG scope requires a captured tag or an explicit tag key");
                }
                yield TargetSelector.groupOrTag(key);
            }
            case INSTANCE -> {
                TargetKey key = customKey != null ? customKey : (target != null ? target.instanceKey() : null);
                if (key == null) {
                    throw new IllegalArgumentException("INSTANCE scope requires an instance key");
                }
                yield TargetSelector.instance(key);
            }
        };

        return new RuleDefinition(
                id,
                displayName,
                description != null ? description : "",
                selector,
                priority,
                order,
                checkIntervalTicks > 0 ? checkIntervalTicks : 1,
                Math.max(0, cooldownTicks),
                enabled,
                condition,
                propertyOverrides,
                List.of()
        );
    }

    /**
     * Computes the live preview of target property resolution against a set of candidate rules.
     * Produces before/after property comparisons, property attribution (winners), detailed trace decisions,
     * and target match/mismatch explanations.
     */
    public RulePreviewResult resolvePreview(
            Collection<RuleDefinition> rules,
            TargetDescriptor target,
            ConditionEvaluationContext context,
            Map<String, RulePropertyValue> initialProperties
    ) {
        Objects.requireNonNull(rules, "rules must not be null");
        Objects.requireNonNull(context, "context must not be null");
        Map<String, RulePropertyValue> initial = initialProperties != null ? initialProperties : Map.of();

        if (target == null) {
            return RulePreviewResult.empty(null);
        }

        RuleResolution resolution = engine.resolveProperties(rules, target, context, initial);

        Map<RuleId, TargetExplanation> explanations = new LinkedHashMap<>();
        for (RuleDefinition rule : rules) {
            TargetExplanation explanation = TargetDescriptorFactory.explain(rule.target(), target);
            explanations.put(rule.id(), explanation);
        }

        return new RulePreviewResult(
                target,
                initial,
                resolution.properties(),
                resolution.propertySources(),
                resolution.trace(),
                explanations
        );
    }

    /**
     * Validates candidate parameters for creating or updating a RuleDefinition.
     */
    public ValidationResult validateCandidate(
            String rawId,
            String displayName,
            String description,
            TargetScope scope,
            String rawTargetKey,
            int priority,
            int order,
            int checkIntervalTicks,
            int cooldownTicks,
            Condition condition,
            Map<String, RulePropertyValue> propertyOverrides
    ) {
        List<String> errors = new ArrayList<>();

        if (rawId == null || rawId.isBlank()) {
            errors.add("Rule ID must not be blank");
        } else if (rawId.length() > MAX_RULE_ID_LENGTH) {
            errors.add("Rule ID must be at most " + MAX_RULE_ID_LENGTH + " characters");
        } else {
            try {
                RuleId.parse(rawId);
            } catch (Exception e) {
                errors.add("Invalid Rule ID: " + e.getMessage());
            }
        }

        if (displayName == null || displayName.isBlank()) {
            errors.add("Display name must not be blank");
        } else if (displayName.length() > MAX_DISPLAY_NAME_LENGTH) {
            errors.add("Display name must be at most " + MAX_DISPLAY_NAME_LENGTH + " characters");
        }

        if (description != null && description.length() > MAX_DESCRIPTION_LENGTH) {
            errors.add("Description must be at most " + MAX_DESCRIPTION_LENGTH + " characters");
        }

        if (scope == null) {
            errors.add("Target scope must not be null");
        } else if (scope != TargetScope.GLOBAL) {
            if (rawTargetKey == null || rawTargetKey.isBlank()) {
                errors.add(scope + " scope requires a valid target key");
            } else {
                try {
                    TargetKey.parse(rawTargetKey);
                } catch (Exception e) {
                    errors.add("Invalid target key format: " + e.getMessage());
                }
            }
        }

        if (checkIntervalTicks <= 0) {
            errors.add("checkIntervalTicks must be positive (found " + checkIntervalTicks + ")");
        }
        if (cooldownTicks < 0) {
            errors.add("cooldownTicks must be non-negative (found " + cooldownTicks + ")");
        }

        if (condition == null) {
            errors.add("Condition must not be null");
        }

        if (propertyOverrides == null) {
            errors.add("Property overrides must not be null");
        } else {
            propertyOverrides.forEach((key, val) -> {
                if (key == null || key.isBlank()) {
                    errors.add("Property override key must not be blank");
                }
                if (val == null) {
                    errors.add("Property override value for '" + key + "' must not be null");
                }
            });
        }

        if (!errors.isEmpty()) {
            return ValidationResult.failure(errors);
        }

        try {
            TargetKey targetKey = scope == TargetScope.GLOBAL ? null : TargetKey.parse(rawTargetKey);
            TargetSelector selector = switch (scope) {
                case GLOBAL -> TargetSelector.global();
                case TYPE -> TargetSelector.type(targetKey);
                case GROUP_OR_TAG -> TargetSelector.groupOrTag(targetKey);
                case INSTANCE -> TargetSelector.instance(targetKey);
            };
            RuleDefinition candidate = new RuleDefinition(
                    RuleId.parse(rawId),
                    displayName,
                    description != null ? description : "",
                    selector,
                    priority,
                    order,
                    checkIntervalTicks,
                    cooldownTicks,
                    true,
                    condition,
                    propertyOverrides,
                    List.of()
            );
            ValidationResult domainValidation = validator.validateRule(candidate);
            if (!domainValidation.isValid()) {
                errors.addAll(domainValidation.errors());
            }
        } catch (IllegalArgumentException e) {
            errors.add("Invalid rule candidate: " + e.getMessage());
        }

        return errors.isEmpty() ? ValidationResult.success() : ValidationResult.failure(errors);
    }

    /**
     * Verifies that the player's permission level meets the creator threshold.
     */
    public boolean isCreatorPermissionLevel(int permissionLevel) {
        return permissionLevel >= CREATOR_PERMISSION_LEVEL;
    }
}
