package com.reality.core.realityitem;

import com.reality.core.action.ActionDefinition;
import com.reality.core.rule.model.TargetKey;

import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Functional behavior of a Reality Item from an executor's perspective.
 */
public record RealityItemBehavior(
        RealityItemUseType useType,
        Optional<TargetKey> placementBlock,
        double consumptionSanityDelta,
        List<ActionDefinition> onUseActions,
        Optional<TargetKey> spawnEntity
) {
    public RealityItemBehavior {
        Objects.requireNonNull(useType, "useType must not be null");
        Objects.requireNonNull(placementBlock, "placementBlock must not be null");
        Objects.requireNonNull(onUseActions, "onUseActions must not be null");
        Objects.requireNonNull(spawnEntity, "spawnEntity must not be null");
        if (!Double.isFinite(consumptionSanityDelta)) throw new IllegalArgumentException("Consumption delta must be finite");
        if (onUseActions.size() > 64) throw new IllegalArgumentException("At most 64 item actions");
        if (useType == RealityItemUseType.PLACE_BLOCK && placementBlock.isEmpty()) throw new IllegalArgumentException("Missing placement block");
        if (useType == RealityItemUseType.SPAWN_ENTITY && spawnEntity.isEmpty()) throw new IllegalArgumentException("Missing spawn entity");
        onUseActions = Collections.unmodifiableList(List.copyOf(onUseActions));
    }

    public RealityItemBehavior(
            RealityItemUseType useType,
            Optional<TargetKey> placementBlock,
            double consumptionSanityDelta,
            List<ActionDefinition> onUseActions
    ) {
        this(useType, placementBlock, consumptionSanityDelta, onUseActions, Optional.empty());
    }

    public static RealityItemBehavior none() {
        return new RealityItemBehavior(RealityItemUseType.NONE, Optional.empty(), 0.0, List.of(), Optional.empty());
    }

    public static RealityItemBehavior placeBlock(TargetKey blockKey) {
        return new RealityItemBehavior(RealityItemUseType.PLACE_BLOCK, Optional.of(blockKey), 0.0, List.of(), Optional.empty());
    }

    public static RealityItemBehavior consume(double sanityDelta, List<ActionDefinition> actions) {
        return new RealityItemBehavior(RealityItemUseType.CONSUME, Optional.empty(), sanityDelta, actions, Optional.empty());
    }

    public static RealityItemBehavior spawnEntity(TargetKey entityType) {
        return new RealityItemBehavior(RealityItemUseType.SPAWN_ENTITY, Optional.empty(), 0.0, List.of(), Optional.of(entityType));
    }

    public static RealityItemBehavior custom(List<ActionDefinition> actions) {
        return new RealityItemBehavior(RealityItemUseType.CUSTOM, Optional.empty(), 0.0, actions, Optional.empty());
    }
}
