package com.reality.core.realityobject;

import java.util.Objects;

/**
 * Axis-aligned bounding box (AABB) in 3D space, decoupled from game engine types.
 */
public record SpatialBounds(
        double minX, double minY, double minZ,
        double maxX, double maxY, double maxZ
) {

    public SpatialBounds {
        if (!Double.isFinite(minX) || !Double.isFinite(minY) || !Double.isFinite(minZ)
                || !Double.isFinite(maxX) || !Double.isFinite(maxY) || !Double.isFinite(maxZ)) {
            throw new IllegalArgumentException("SpatialBounds coordinates must be finite numbers");
        }
        if (minX > maxX || minY > maxY || minZ > maxZ) {
            throw new IllegalArgumentException(String.format(
                    java.util.Locale.ROOT,
                    "Invalid bounds: min (%.2f, %.2f, %.2f) > max (%.2f, %.2f, %.2f)",
                    minX, minY, minZ, maxX, maxY, maxZ
            ));
        }
    }

    public static SpatialBounds of(double minX, double minY, double minZ, double maxX, double maxY, double maxZ) {
        return new SpatialBounds(minX, minY, minZ, maxX, maxY, maxZ);
    }

    public static SpatialBounds unitBlock() {
        return new SpatialBounds(0.0, 0.0, 0.0, 1.0, 1.0, 1.0);
    }

    public static SpatialBounds blockAt(double x, double y, double z) {
        return new SpatialBounds(x, y, z, x + 1.0, y + 1.0, z + 1.0);
    }

    public static SpatialBounds point(Vector3d point) {
        Objects.requireNonNull(point, "point must not be null");
        return new SpatialBounds(point.x(), point.y(), point.z(), point.x(), point.y(), point.z());
    }

    public boolean intersects(SpatialBounds other) {
        Objects.requireNonNull(other, "other must not be null");
        return this.minX <= other.maxX && this.maxX >= other.minX
                && this.minY <= other.maxY && this.maxY >= other.minY
                && this.minZ <= other.maxZ && this.maxZ >= other.minZ;
    }

    public boolean contains(double x, double y, double z) {
        return x >= this.minX && x <= this.maxX
                && y >= this.minY && y <= this.maxY
                && z >= this.minZ && z <= this.maxZ;
    }

    public boolean contains(Vector3d point) {
        Objects.requireNonNull(point, "point must not be null");
        return contains(point.x(), point.y(), point.z());
    }

    public SpatialBounds offset(double dx, double dy, double dz) {
        return new SpatialBounds(
                this.minX + dx, this.minY + dy, this.minZ + dz,
                this.maxX + dx, this.maxY + dy, this.maxZ + dz
        );
    }

    public SpatialBounds offset(Vector3d offset) {
        Objects.requireNonNull(offset, "offset must not be null");
        return offset(offset.x(), offset.y(), offset.z());
    }

    public SpatialBounds inflate(double amount) {
        return new SpatialBounds(
                this.minX - amount, this.minY - amount, this.minZ - amount,
                this.maxX + amount, this.maxY + amount, this.maxZ + amount
        );
    }

    public double sizeX() {
        return maxX - minX;
    }

    public double sizeY() {
        return maxY - minY;
    }

    public double sizeZ() {
        return maxZ - minZ;
    }

    public Vector3d center() {
        return new Vector3d(
                (minX + maxX) * 0.5,
                (minY + maxY) * 0.5,
                (minZ + maxZ) * 0.5
        );
    }
}
