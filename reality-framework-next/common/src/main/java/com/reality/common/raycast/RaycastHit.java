package com.reality.common.raycast;

import com.reality.core.realityobject.Vector3d;

import java.util.Objects;

/**
 * Result of a successful raycast intersection against a target object.
 *
 * @param <T> Target object type
 */
public record RaycastHit<T>(
        T target,
        Vector3d hitPoint,
        double distance,
        Direction3d hitFace
) {

    public RaycastHit {
        Objects.requireNonNull(target, "target must not be null");
        Objects.requireNonNull(hitPoint, "hitPoint must not be null");
        Objects.requireNonNull(hitFace, "hitFace must not be null");

        if (!Double.isFinite(distance) || distance < 0.0) {
            throw new IllegalArgumentException("distance must be non-negative finite number: " + distance);
        }
    }
}
