package com.reality.core.realityobject;

import com.reality.core.action.ActionDefinition;

import java.util.List;
import java.util.Objects;

/**
 * Describes the interaction capability and triggered actions of a Reality Object.
 */
public record InteractionCapability(
        boolean canInteract,
        String interactionType,
        List<ActionDefinition> onInteractActions
) {

    public InteractionCapability {
        Objects.requireNonNull(interactionType, "interactionType must not be null");
        Objects.requireNonNull(onInteractActions, "onInteractActions must not be null");
        onInteractActions = List.copyOf(onInteractActions);
    }

    public static InteractionCapability none() {
        return new InteractionCapability(false, "NONE", List.of());
    }

    public static InteractionCapability of(String interactionType, List<ActionDefinition> onInteractActions) {
        return new InteractionCapability(true, interactionType, onInteractActions);
    }

    public static InteractionCapability of(String interactionType) {
        return new InteractionCapability(true, interactionType, List.of());
    }
}
