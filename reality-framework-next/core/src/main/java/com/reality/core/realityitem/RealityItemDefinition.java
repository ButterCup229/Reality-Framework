package com.reality.core.realityitem;

import com.reality.core.rule.model.TargetKey;

import java.util.List;
import java.util.Objects;

/**
 * Complete domain definition of a Reality Item.
 */
public record RealityItemDefinition(
        RealityItemId id,
        TargetKey defaultCarrier,
        RealityItemVisual defaultVisual,
        RealityItemBehavior defaultBehavior,
        List<RealityItemRule> rules
) {
    public RealityItemDefinition {
        Objects.requireNonNull(id, "id must not be null");
        Objects.requireNonNull(defaultCarrier, "defaultCarrier must not be null");
        Objects.requireNonNull(defaultVisual, "defaultVisual must not be null");
        Objects.requireNonNull(defaultBehavior, "defaultBehavior must not be null");
        Objects.requireNonNull(rules, "rules must not be null");
        if (rules.size() > 64) throw new IllegalArgumentException("At most 64 item stages");
        rules = rules.stream().sorted().toList();
    }

    public static Builder builder(RealityItemId id, TargetKey defaultCarrier) {
        return new Builder(id, defaultCarrier);
    }

    public static class Builder {
        private final RealityItemId id;
        private final TargetKey defaultCarrier;
        private RealityItemVisual defaultVisual;
        private RealityItemBehavior defaultBehavior = RealityItemBehavior.none();
        private final java.util.List<RealityItemRule> rules = new java.util.ArrayList<>();

        public Builder(RealityItemId id, TargetKey defaultCarrier) {
            this.id = Objects.requireNonNull(id);
            this.defaultCarrier = Objects.requireNonNull(defaultCarrier);
            this.defaultVisual = RealityItemVisual.of(id.path(), List.of(), defaultCarrier);
        }

        public Builder defaultVisual(RealityItemVisual visual) {
            this.defaultVisual = Objects.requireNonNull(visual);
            return this;
        }

        public Builder defaultBehavior(RealityItemBehavior behavior) {
            this.defaultBehavior = Objects.requireNonNull(behavior);
            return this;
        }

        public Builder addRule(RealityItemRule rule) {
            this.rules.add(Objects.requireNonNull(rule));
            return this;
        }

        public RealityItemDefinition build() {
            return new RealityItemDefinition(id, defaultCarrier, defaultVisual, defaultBehavior, rules);
        }
    }
}
