package com.reality.common.collision;

import com.reality.common.spatial.SpatialIndex;
import com.reality.core.realityobject.CollisionType;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.Vector3d;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Predicate;

/**
 * Pure Java 3D collision resolution and constraint engine.
 */
public final class CollisionResolver {

    private static final double EPSILON = 1e-7;

    private CollisionResolver() {}

    /**
     * Checks if the given bounds collide with any active collidable object.
     */
    public static boolean isColliding(
            SpatialIndex spatialIndex,
            String dimension,
            SpatialBounds entityBounds,
            Predicate<RealityObjectDefinition> filter
    ) {
        Objects.requireNonNull(spatialIndex, "spatialIndex must not be null");
        Objects.requireNonNull(dimension, "dimension must not be null");
        Objects.requireNonNull(entityBounds, "entityBounds must not be null");

        List<RealityObjectDefinition> candidates = spatialIndex.queryBounds(dimension, entityBounds);
        for (RealityObjectDefinition candidate : candidates) {
            if (candidate.collisionDescriptor().type() == CollisionType.NONE) {
                continue;
            }
            if (filter != null && !filter.test(candidate)) {
                continue;
            }
            if (candidate.getWorldBounds().intersects(entityBounds)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Finds the first collidable object intersecting the given bounds.
     */
    public static Optional<RealityObjectDefinition> findFirstCollision(
            SpatialIndex spatialIndex,
            String dimension,
            SpatialBounds entityBounds,
            Predicate<RealityObjectDefinition> filter
    ) {
        Objects.requireNonNull(spatialIndex, "spatialIndex must not be null");
        Objects.requireNonNull(dimension, "dimension must not be null");
        Objects.requireNonNull(entityBounds, "entityBounds must not be null");

        List<RealityObjectDefinition> candidates = spatialIndex.queryBounds(dimension, entityBounds);
        for (RealityObjectDefinition candidate : candidates) {
            if (candidate.collisionDescriptor().type() == CollisionType.NONE) {
                continue;
            }
            if (filter != null && !filter.test(candidate)) {
                continue;
            }
            if (candidate.getWorldBounds().intersects(entityBounds)) {
                return Optional.of(candidate);
            }
        }
        return Optional.empty();
    }

    /**
     * Resolves movement with axis-aligned sliding against collidable objects.
     */
    public static Vector3d resolveSlidingMovement(
            SpatialIndex spatialIndex,
            String dimension,
            SpatialBounds entityBounds,
            Vector3d movement,
            Predicate<RealityObjectDefinition> filter
    ) {
        Objects.requireNonNull(spatialIndex, "spatialIndex must not be null");
        Objects.requireNonNull(dimension, "dimension must not be null");
        Objects.requireNonNull(entityBounds, "entityBounds must not be null");
        Objects.requireNonNull(movement, "movement must not be null");

        if (Math.abs(movement.x()) < EPSILON && Math.abs(movement.y()) < EPSILON && Math.abs(movement.z()) < EPSILON) {
            return movement;
        }

        SpatialBounds sweptBounds = expandTowards(entityBounds, movement).inflate(0.5);
        List<RealityObjectDefinition> candidates = spatialIndex.queryBounds(dimension, sweptBounds);

        List<SpatialBounds> colliders = new ArrayList<>();
        for (RealityObjectDefinition def : candidates) {
            if (def.collisionDescriptor().type() == CollisionType.NONE) continue;
            if (filter != null && !filter.test(def)) continue;
            colliders.add(def.getWorldBounds());
        }

        if (colliders.isEmpty()) {
            return movement;
        }

        double mx = movement.x();
        double my = movement.y();
        double mz = movement.z();

        // 1. Constrain Y
        for (SpatialBounds box : colliders) {
            my = collideAxisY(entityBounds, box, my);
        }
        SpatialBounds movedY = entityBounds.offset(0.0, my, 0.0);

        // 2. Constrain X
        for (SpatialBounds box : colliders) {
            mx = collideAxisX(movedY, box, mx);
        }
        SpatialBounds movedYX = movedY.offset(mx, 0.0, 0.0);

        // 3. Constrain Z
        for (SpatialBounds box : colliders) {
            mz = collideAxisZ(movedYX, box, mz);
        }

        return new Vector3d(mx, my, mz);
    }

    /**
     * Calculates the minimal displacement vector to push an entity out of a colliding wall.
     */
    public static Vector3d calculateDisplacementOutOf(SpatialBounds entityBounds, SpatialBounds wallBounds) {
        Objects.requireNonNull(entityBounds, "entityBounds must not be null");
        Objects.requireNonNull(wallBounds, "wallBounds must not be null");

        if (!entityBounds.intersects(wallBounds)) {
            return Vector3d.ZERO;
        }

        // Calculate overlap on each axis
        double overlapXPos = wallBounds.maxX() - entityBounds.minX();
        double overlapXNeg = entityBounds.maxX() - wallBounds.minX();
        // Add a small clearance margin so the displaced bounds don't touch the edge
        double margin = 1e-3;
        double minOverlapX = overlapXPos < overlapXNeg ? (overlapXPos + margin) : -(overlapXNeg + margin);

        double overlapYPos = wallBounds.maxY() - entityBounds.minY();
        double overlapYNeg = entityBounds.maxY() - wallBounds.minY();
        double minOverlapY = overlapYPos < overlapYNeg ? (overlapYPos + margin) : -(overlapYNeg + margin);

        double overlapZPos = wallBounds.maxZ() - entityBounds.minZ();
        double overlapZNeg = entityBounds.maxZ() - wallBounds.minZ();
        double minOverlapZ = overlapZPos < overlapZNeg ? (overlapZPos + margin) : -(overlapZNeg + margin);

        double absX = Math.abs(minOverlapX);
        double absY = Math.abs(minOverlapY);
        double absZ = Math.abs(minOverlapZ);

        // Find the axis with the minimum penetration to resolve with the shortest push
        if (absX <= absY && absX <= absZ) {
            return new Vector3d(minOverlapX, 0.0, 0.0);
        } else if (absY <= absX && absY <= absZ) {
            return new Vector3d(0.0, minOverlapY, 0.0);
        } else {
            return new Vector3d(0.0, 0.0, minOverlapZ);
        }
    }

    private static SpatialBounds expandTowards(SpatialBounds b, Vector3d vec) {
        double minX = vec.x() < 0 ? b.minX() + vec.x() : b.minX();
        double maxX = vec.x() > 0 ? b.maxX() + vec.x() : b.maxX();
        double minY = vec.y() < 0 ? b.minY() + vec.y() : b.minY();
        double maxY = vec.y() > 0 ? b.maxY() + vec.y() : b.maxY();
        double minZ = vec.z() < 0 ? b.minZ() + vec.z() : b.minZ();
        double maxZ = vec.z() > 0 ? b.maxZ() + vec.z() : b.maxZ();
        return SpatialBounds.of(minX, minY, minZ, maxX, maxY, maxZ);
    }

    private static double collideAxisX(SpatialBounds entity, SpatialBounds collider, double deltaX) {
        if (entity.maxY() > collider.minY() && entity.minY() < collider.maxY()
                && entity.maxZ() > collider.minZ() && entity.minZ() < collider.maxZ()) {
            if (deltaX > 0.0 && entity.maxX() <= collider.minX()) {
                double diff = collider.minX() - entity.maxX();
                if (diff < deltaX) {
                    deltaX = diff;
                }
            } else if (deltaX < 0.0 && entity.minX() >= collider.maxX()) {
                double diff = collider.maxX() - entity.minX();
                if (diff > deltaX) {
                    deltaX = diff;
                }
            }
        }
        return deltaX;
    }

    private static double collideAxisY(SpatialBounds entity, SpatialBounds collider, double deltaY) {
        if (entity.maxX() > collider.minX() && entity.minX() < collider.maxX()
                && entity.maxZ() > collider.minZ() && entity.minZ() < collider.maxZ()) {
            if (deltaY > 0.0 && entity.maxY() <= collider.minY()) {
                double diff = collider.minY() - entity.maxY();
                if (diff < deltaY) {
                    deltaY = diff;
                }
            } else if (deltaY < 0.0 && entity.minY() >= collider.maxY()) {
                double diff = collider.maxY() - entity.minY();
                if (diff > deltaY) {
                    deltaY = diff;
                }
            }
        }
        return deltaY;
    }

    private static double collideAxisZ(SpatialBounds entity, SpatialBounds collider, double deltaZ) {
        if (entity.maxX() > collider.minX() && entity.minX() < collider.maxX()
                && entity.maxY() > collider.minY() && entity.minY() < collider.maxY()) {
            if (deltaZ > 0.0 && entity.maxZ() <= collider.minZ()) {
                double diff = collider.minZ() - entity.maxZ();
                if (diff < deltaZ) {
                    deltaZ = diff;
                }
            } else if (deltaZ < 0.0 && entity.minZ() >= collider.maxZ()) {
                double diff = collider.maxZ() - entity.minZ();
                if (diff > deltaZ) {
                    deltaZ = diff;
                }
            }
        }
        return deltaZ;
    }
}
