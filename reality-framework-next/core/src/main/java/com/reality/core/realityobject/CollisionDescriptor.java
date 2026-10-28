package com.reality.core.realityobject;

import java.util.Objects;
import java.util.Optional;

/**
 * Describes the collision boundaries and behavior for a Reality Object.
 */
public record CollisionDescriptor(CollisionType type, Optional<SpatialBounds> customBox) {

    public CollisionDescriptor {
        Objects.requireNonNull(type, "type must not be null");
        Objects.requireNonNull(customBox, "customBox must not be null");

        if (type == CollisionType.CUSTOM_BOX && customBox.isEmpty()) {
            throw new IllegalArgumentException("CUSTOM_BOX collision type requires a customBox to be provided");
        }
    }

    public static CollisionDescriptor none() {
        return new CollisionDescriptor(CollisionType.NONE, Optional.empty());
    }

    public static CollisionDescriptor fullBlock() {
        return new CollisionDescriptor(CollisionType.FULL_BLOCK, Optional.empty());
    }

    public static CollisionDescriptor custom(SpatialBounds box) {
        Objects.requireNonNull(box, "box must not be null");
        return new CollisionDescriptor(CollisionType.CUSTOM_BOX, Optional.of(box));
    }

    /**
     * Resolves the local bounding box of this collision descriptor.
     */
    public SpatialBounds effectiveLocalBounds() {
        return switch (type) {
            case NONE, FULL_BLOCK -> SpatialBounds.unitBlock();
            case CUSTOM_BOX -> customBox.orElse(SpatialBounds.unitBlock());
        };
    }
}
