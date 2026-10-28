package com.reality.common.realityitem;

import com.reality.core.realityitem.RealityItemBehavior;
import com.reality.core.realityitem.RealityItemDefinition;
import com.reality.core.realityitem.RealityItemRule;
import com.reality.core.realityitem.RealityItemVisual;
import com.reality.core.rule.context.ConditionEvaluationContext;

import java.util.Objects;

/**
 * Resolves the active visual or behavioral representation of a Reality Item
 * for a specific observer or executor context.
 */
public class RealityItemResolver {

    /**
     * Resolves the visual representation for an observer.
     */
    public RealityItemVisual resolveVisual(
            RealityItemDefinition definition,
            ConditionEvaluationContext observerContext
    ) {
        Objects.requireNonNull(definition, "definition must not be null");
        Objects.requireNonNull(observerContext, "observerContext must not be null");

        for (RealityItemRule rule : definition.rules()) {
            if (rule.visualOverride().isPresent() && rule.condition().evaluate(observerContext)) {
                return rule.visualOverride().get();
            }
        }
        return definition.defaultVisual();
    }

    /**
     * Resolves the functional behavior for an executor.
     */
    public RealityItemBehavior resolveBehavior(
            RealityItemDefinition definition,
            ConditionEvaluationContext executorContext
    ) {
        Objects.requireNonNull(definition, "definition must not be null");
        Objects.requireNonNull(executorContext, "executorContext must not be null");

        for (RealityItemRule rule : definition.rules()) {
            if (rule.behaviorOverride().isPresent() && rule.condition().evaluate(executorContext)) {
                return rule.behaviorOverride().get();
            }
        }
        return definition.defaultBehavior();
    }
}
