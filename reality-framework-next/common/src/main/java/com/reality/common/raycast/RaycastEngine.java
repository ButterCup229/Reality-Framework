package com.reality.common.raycast;

import com.reality.common.spatial.SpatialIndex;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.Vector3d;

import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Pure Java 3D raycasting engine implementing the slab method for Ray-AABB intersection.
 */
public final class RaycastEngine {

    private static final double EPSILON = 1e-9;

    private RaycastEngine() {}

    /**
     * Tests intersection between a ray and an axis-aligned bounding box.
     */
    public static Optional<RaycastHit<SpatialBounds>> raycastBox(Ray3d ray, SpatialBounds box) {
        Objects.requireNonNull(ray, "ray must not be null");
        Objects.requireNonNull(box, "box must not be null");

        Vector3d origin = ray.origin();
        Vector3d dir = ray.direction();

        // If ray origin is already inside the bounding box
        if (box.contains(origin)) {
            return Optional.of(new RaycastHit<>(box, origin, 0.0, Direction3d.UP));
        }

        double tMin = 0.0;
        double tMax = ray.maxDistance();
        Direction3d hitFace = Direction3d.UP;

        // X axis
        if (Math.abs(dir.x()) < EPSILON) {
            if (origin.x() < box.minX() || origin.x() > box.maxX()) {
                return Optional.empty();
            }
        } else {
            double invDirX = 1.0 / dir.x();
            double tx1 = (box.minX() - origin.x()) * invDirX;
            double tx2 = (box.maxX() - origin.x()) * invDirX;
            Direction3d faceX = dir.x() > 0 ? Direction3d.WEST : Direction3d.EAST;

            if (tx1 > tx2) {
                double tmp = tx1;
                tx1 = tx2;
                tx2 = tmp;
            }

            if (tx1 > tMin) {
                tMin = tx1;
                hitFace = faceX;
            }
            if (tx2 < tMax) {
                tMax = tx2;
            }
            if (tMin > tMax) {
                return Optional.empty();
            }
        }

        // Y axis
        if (Math.abs(dir.y()) < EPSILON) {
            if (origin.y() < box.minY() || origin.y() > box.maxY()) {
                return Optional.empty();
            }
        } else {
            double invDirY = 1.0 / dir.y();
            double ty1 = (box.minY() - origin.y()) * invDirY;
            double ty2 = (box.maxY() - origin.y()) * invDirY;
            Direction3d faceY = dir.y() > 0 ? Direction3d.DOWN : Direction3d.UP;

            if (ty1 > ty2) {
                double tmp = ty1;
                ty1 = ty2;
                ty2 = tmp;
            }

            if (ty1 > tMin) {
                tMin = ty1;
                hitFace = faceY;
            }
            if (ty2 < tMax) {
                tMax = ty2;
            }
            if (tMin > tMax) {
                return Optional.empty();
            }
        }

        // Z axis
        if (Math.abs(dir.z()) < EPSILON) {
            if (origin.z() < box.minZ() || origin.z() > box.maxZ()) {
                return Optional.empty();
            }
        } else {
            double invDirZ = 1.0 / dir.z();
            double tz1 = (box.minZ() - origin.z()) * invDirZ;
            double tz2 = (box.maxZ() - origin.z()) * invDirZ;
            Direction3d faceZ = dir.z() > 0 ? Direction3d.NORTH : Direction3d.SOUTH;

            if (tz1 > tz2) {
                double tmp = tz1;
                tz1 = tz2;
                tz2 = tmp;
            }

            if (tz1 > tMin) {
                tMin = tz1;
                hitFace = faceZ;
            }
            if (tz2 < tMax) {
                tMax = tz2;
            }
            if (tMin > tMax) {
                return Optional.empty();
            }
        }

        if (tMin < 0.0 || tMin > ray.maxDistance()) {
            return Optional.empty();
        }

        Vector3d hitPoint = ray.getPointAt(tMin);
        return Optional.of(new RaycastHit<>(box, hitPoint, tMin, hitFace));
    }

    /**
     * Raycasts across objects in a collection, resolving the nearest hit.
     */
    public static Optional<RaycastHit<RealityObjectDefinition>> raycastObjects(
            Collection<RealityObjectDefinition> objects,
            Ray3d ray,
            Predicate<RealityObjectDefinition> filter
    ) {
        Objects.requireNonNull(objects, "objects must not be null");
        Objects.requireNonNull(ray, "ray must not be null");

        RaycastHit<RealityObjectDefinition> nearestHit = null;
        double minDistance = Double.MAX_VALUE;

        for (RealityObjectDefinition object : objects) {
            if (filter != null && !filter.test(object)) {
                continue;
            }

            SpatialBounds bounds = object.getWorldBounds();
            Optional<RaycastHit<SpatialBounds>> boxHit = raycastBox(ray, bounds);
            if (boxHit.isPresent()) {
                double dist = boxHit.get().distance();
                if (dist < minDistance) {
                    minDistance = dist;
                    nearestHit = new RaycastHit<>(
                            object,
                            boxHit.get().hitPoint(),
                            dist,
                            boxHit.get().hitFace()
                    );
                }
            }
        }

        return Optional.ofNullable(nearestHit);
    }

    /**
     * Raycasts through the spatial index, querying only the chunks traversed by the ray.
     */
    public static Optional<RaycastHit<RealityObjectDefinition>> raycastSpatialIndex(
            SpatialIndex spatialIndex,
            String dimension,
            Ray3d ray,
            Predicate<RealityObjectDefinition> filter
    ) {
        Objects.requireNonNull(spatialIndex, "spatialIndex must not be null");
        Objects.requireNonNull(dimension, "dimension must not be null");
        Objects.requireNonNull(ray, "ray must not be null");

        Vector3d start = ray.origin();
        Vector3d end = ray.endPoint();

        double minX = Math.min(start.x(), end.x());
        double maxX = Math.max(start.x(), end.x());
        double minY = Math.min(start.y(), end.y());
        double maxY = Math.max(start.y(), end.y());
        double minZ = Math.min(start.z(), end.z());
        double maxZ = Math.max(start.z(), end.z());

        SpatialBounds rayVolume = SpatialBounds.of(minX, minY, minZ, maxX, maxY, maxZ).inflate(1.0);
        List<RealityObjectDefinition> candidates = spatialIndex.queryBounds(dimension, rayVolume);

        return raycastObjects(candidates, ray, filter);
    }
}
