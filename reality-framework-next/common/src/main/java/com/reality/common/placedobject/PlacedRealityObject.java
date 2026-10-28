package com.reality.common.placedobject;

import com.reality.core.realityitem.RealityItemId;

import java.util.Objects;
import java.util.UUID;

/**
 * Represents an instance of a Reality Object placed into the physical Minecraft world.
 * Retains the complete Reality identity and provides two-way life cycle linking.
 */
public record PlacedRealityObject(
        String dimension,
        int x,
        int y,
        int z,
        RealityItemId itemId,
        UUID placedBy,
        long placedGameTime,
        String instanceData
) {
    public PlacedRealityObject {
        Objects.requireNonNull(dimension, "dimension must not be null");
        Objects.requireNonNull(itemId, "itemId must not be null");
        Objects.requireNonNull(placedBy, "placedBy must not be null");
        instanceData = instanceData != null ? instanceData : "";
    }

    public static String toKey(String dimension, int x, int y, int z) {
        return dimension + "#" + x + "," + y + "," + z;
    }

    public String key() {
        return toKey(dimension, x, y, z);
    }
}
