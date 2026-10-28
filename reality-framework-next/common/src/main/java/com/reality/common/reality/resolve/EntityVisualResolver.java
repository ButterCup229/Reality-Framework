package com.reality.common.reality.resolve;

import com.reality.common.entity.EntityRuleResolver;
import com.reality.core.rule.context.ConditionEvaluationContext;
import com.reality.core.rule.model.*;
import java.util.*;

/** Observer-specific visuals: explicit false is distinct from inheritance. */
public final class EntityVisualResolver {
    public static final String VISUAL_ENTITY_PROPERTY = "visual_entity";
    public static final String VISUAL_NAME_PROPERTY = "visual_name";
    public static final String VISUAL_GLOWING_PROPERTY = "visual_glowing";

    public record EntityVisualResult(Optional<TargetKey> disguisedEntityType,
                                     Optional<String> nameOverride, Optional<Boolean> glowOverride) {
        public static final EntityVisualResult EMPTY =
                new EntityVisualResult(Optional.empty(), Optional.empty(), Optional.empty());
        public boolean glowing() { return glowOverride.orElse(false); }
        public boolean hasOverride() {
            return disguisedEntityType.isPresent() || nameOverride.isPresent() || glowOverride.isPresent();
        }
    }

    public EntityVisualResult resolve(TargetDescriptor descriptor, Collection<RuleDefinition> rules,
                                      ConditionEvaluationContext context) {
        var properties = EntityRuleResolver.resolve(descriptor, rules, context);
        Optional<TargetKey> type = Optional.empty();
        if (properties.get(VISUAL_ENTITY_PROPERTY) instanceof RulePropertyValue.Text t) {
            try { type = Optional.of(TargetKey.parse(t.value())); } catch (IllegalArgumentException ignored) {}
        }
        Optional<String> name = properties.get(VISUAL_NAME_PROPERTY) instanceof RulePropertyValue.Text t
                ? Optional.of(t.value()) : Optional.empty();
        Optional<Boolean> glow = properties.get(VISUAL_GLOWING_PROPERTY) instanceof RulePropertyValue.Flag f
                ? Optional.of(f.value()) : Optional.empty();
        return new EntityVisualResult(type, name, glow);
    }
}
