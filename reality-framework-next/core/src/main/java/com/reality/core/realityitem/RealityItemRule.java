package com.reality.core.realityitem;

import com.reality.core.rule.condition.Condition;

import java.util.Objects;
import java.util.Optional;

/**
 * Condition-based override rule for a Reality Item.
 */
public record RealityItemRule(
        int priority,
        Condition condition,
        Optional<RealityItemVisual> visualOverride,
        Optional<RealityItemBehavior> behaviorOverride
) implements Comparable<RealityItemRule> {

    public RealityItemRule {
        Objects.requireNonNull(condition, "condition must not be null");
        Objects.requireNonNull(visualOverride, "visualOverride must not be null");
        Objects.requireNonNull(behaviorOverride, "behaviorOverride must not be null");
        if (visualOverride.isEmpty() && behaviorOverride.isEmpty()) {
            throw new IllegalArgumentException("Rule must specify at least visualOverride or behaviorOverride");
        }
    }

    public static RealityItemRule visual(int priority, Condition condition, RealityItemVisual visual) {
        return new RealityItemRule(priority, condition, Optional.of(visual), Optional.empty());
    }

    public static RealityItemRule behavior(int priority, Condition condition, RealityItemBehavior behavior) {
        return new RealityItemRule(priority, condition, Optional.empty(), Optional.of(behavior));
    }

    public static RealityItemRule of(int priority, Condition condition, RealityItemVisual visual, RealityItemBehavior behavior) {
        return new RealityItemRule(priority, condition, Optional.ofNullable(visual), Optional.ofNullable(behavior));
    }

    @Override
    public int compareTo(RealityItemRule o) {
        // Higher priority first
        return Integer.compare(o.priority, this.priority);
    }
}
