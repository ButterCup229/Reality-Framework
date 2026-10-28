package com.reality.core.realityobject;

import java.util.Objects;

/**
 * Immutable 3D vector representing coordinates or dimensions in pure Java.
 */
public record Vector3d(double x, double y, double z) {

    public static final Vector3d ZERO = new Vector3d(0.0, 0.0, 0.0);
    public static final Vector3d ONE = new Vector3d(1.0, 1.0, 1.0);

    public Vector3d {
        if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)) {
            throw new IllegalArgumentException("Vector3d coordinates must be finite numbers: (" + x + ", " + y + ", " + z + ")");
        }
    }

    public static Vector3d of(double x, double y, double z) {
        return new Vector3d(x, y, z);
    }

    public double distanceSq(Vector3d other) {
        Objects.requireNonNull(other, "other must not be null");
        double dx = this.x - other.x;
        double dy = this.y - other.y;
        double dz = this.z - other.z;
        return dx * dx + dy * dy + dz * dz;
    }

    public double distanceTo(Vector3d other) {
        return Math.sqrt(distanceSq(other));
    }

    public Vector3d add(double dx, double dy, double dz) {
        return new Vector3d(this.x + dx, this.y + dy, this.z + dz);
    }

    public Vector3d add(Vector3d other) {
        Objects.requireNonNull(other, "other must not be null");
        return add(other.x, other.y, other.z);
    }

    public Vector3d multiply(double factor) {
        return new Vector3d(this.x * factor, this.y * factor, this.z * factor);
    }

    public int floorX() {
        return (int) Math.floor(this.x);
    }

    public int floorY() {
        return (int) Math.floor(this.y);
    }

    public int floorZ() {
        return (int) Math.floor(this.z);
    }

    @Override
    public String toString() {
        return String.format(java.util.Locale.ROOT, "(%.3f, %.3f, %.3f)", x, y, z);
    }
}
