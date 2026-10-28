package com.reality.common.raycast;

import com.reality.core.realityobject.Vector3d;

import java.util.Objects;

/**
 * Immutable 3D ray defined by origin, normalized direction vector, and maximum distance.
 */
public record Ray3d(Vector3d origin, Vector3d direction, double maxDistance) {

    public Ray3d {
        Objects.requireNonNull(origin, "origin must not be null");
        Objects.requireNonNull(direction, "direction must not be null");

        if (!Double.isFinite(maxDistance) || maxDistance <= 0.0) {
            throw new IllegalArgumentException("maxDistance must be positive finite number: " + maxDistance);
        }

        double lenSq = direction.x() * direction.x() + direction.y() * direction.y() + direction.z() * direction.z();
        if (lenSq < 1e-12) {
            throw new IllegalArgumentException("Ray direction cannot be zero vector");
        }

        // Normalize direction if not already normalized
        double len = Math.sqrt(lenSq);
        if (Math.abs(len - 1.0) > 1e-7) {
            direction = new Vector3d(direction.x() / len, direction.y() / len, direction.z() / len);
        }
    }

    public static Ray3d of(Vector3d origin, Vector3d direction, double maxDistance) {
        return new Ray3d(origin, direction, maxDistance);
    }

    public Vector3d getPointAt(double distance) {
        return origin.add(direction.multiply(distance));
    }

    public Vector3d endPoint() {
        return getPointAt(maxDistance);
    }
}
