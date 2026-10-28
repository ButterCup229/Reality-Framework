package com.reality.common.collision;

import com.reality.common.spatial.ChunkSpatialIndex;
import com.reality.common.spatial.SpatialIndex;
import com.reality.core.realityobject.CollisionDescriptor;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.Vector3d;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;


import static org.junit.jupiter.api.Assertions.*;

class CollisionResolverTest {

    private SpatialIndex index;
    private RealityObjectId wallId;
    private RealityObjectDefinition solidWall;

    @BeforeEach
    void setUp() {
        index = new ChunkSpatialIndex();
        wallId = RealityObjectId.of("reality", "brick_wall");
        // Solid wall from x=10 to 11, y=64 to 66, z=0 to 10
        solidWall = RealityObjectDefinition.builder(wallId, "minecraft:overworld", new Vector3d(10, 64, 0))
                .localBounds(SpatialBounds.of(0, 0, 0, 1, 2, 10))
                .collisionDescriptor(CollisionDescriptor.fullBlock())
                .build();
        index.insert(solidWall);
    }

    @Test
    void testCollisionDetection() {
        // Player bounding box (0.6 width, 1.8 height) intersecting wall
        SpatialBounds intersectingBox = SpatialBounds.of(9.8, 64, 2, 10.4, 65.8, 2.6);
        assertTrue(CollisionResolver.isColliding(index, "minecraft:overworld", intersectingBox, obj -> true));

        // Player bounding box away from wall
        SpatialBounds clearBox = SpatialBounds.of(5.0, 64, 2, 5.6, 65.8, 2.6);
        assertFalse(CollisionResolver.isColliding(index, "minecraft:overworld", clearBox, obj -> true));

        // In other dimension: no collision
        assertFalse(CollisionResolver.isColliding(index, "minecraft:the_nether", intersectingBox, obj -> true));
    }

    @Test
    void testSlidingMovementResolution() {
        // Player at x=9.0, width 0.6 -> maxX is 9.6. Distance to wall at x=10.0 is 0.4.
        SpatialBounds playerBox = SpatialBounds.of(9.0, 64.0, 2.0, 9.6, 65.8, 2.6);

        // Player tries to move dx = 1.0 (would penetrate wall to 10.6), dz = 0.5 (sliding parallel to wall)
        Vector3d intendedMovement = new Vector3d(1.0, 0.0, 0.5);

        Vector3d constrainedMovement = CollisionResolver.resolveSlidingMovement(
                index, "minecraft:overworld", playerBox, intendedMovement, obj -> true
        );

        // X movement should be clamped to exactly 0.4 (reaching x=10.0 without penetrating)
        assertEquals(0.4, constrainedMovement.x(), 1e-6);
        // Z movement should remain 0.5 completely unobstructed (sliding smoothly along wall)
        assertEquals(0.5, constrainedMovement.z(), 1e-6);
        assertEquals(0.0, constrainedMovement.y(), 1e-6);
    }

    @Test
    void testDualPlayerCollisionMaskDecision() {
        // Both players start in front of the wall and try to walk through
        SpatialBounds playerBox = SpatialBounds.of(9.5, 64.0, 2.0, 10.1, 65.8, 2.6);
        Vector3d walkForward = new Vector3d(1.0, 0.0, 0.0);

        // Player A: High SAN (wall is Active) -> collision is active, movement blocked
        boolean isCollidingA = CollisionResolver.isColliding(index, "minecraft:overworld", playerBox, obj -> true);
        assertTrue(isCollidingA, "Player A must detect collision against active wall");

        // Player B: Low SAN (wall is Inactive) -> filter returns false, no collision, passes right through!
        boolean isCollidingB = CollisionResolver.isColliding(index, "minecraft:overworld", playerBox, obj -> false);
        assertFalse(isCollidingB, "Player B must ignore inactive wall with zero collision");

        Vector3d movementB = CollisionResolver.resolveSlidingMovement(
                index, "minecraft:overworld", playerBox, walkForward, obj -> false
        );
        assertEquals(walkForward, movementB, "Player B must move completely unhindered through the inactive wall");
    }

    @Test
    void testDisplacementPushOutOfWall() {
        // Entity penetrated into wall: entity [9.8 .. 10.4], wall [10.0 .. 11.0]
        SpatialBounds penetrated = SpatialBounds.of(9.8, 64.0, 2.0, 10.4, 65.8, 2.6);
        SpatialBounds wallBox = solidWall.getWorldBounds();

        Vector3d push = CollisionResolver.calculateDisplacementOutOf(penetrated, wallBox);

        // Minimum penetration is on -X axis (pushing back by 0.4 to x <= 10.0)
        assertTrue(push.x() < 0.0, "Should push back towards negative X");
        SpatialBounds pushedBox = penetrated.offset(push);
        assertFalse(pushedBox.intersects(wallBox), "Displaced entity should no longer intersect wall");
    }
}
