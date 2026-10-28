package com.reality.common.raycast;

import com.reality.common.spatial.ChunkSpatialIndex;
import com.reality.common.spatial.SpatialIndex;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.Vector3d;
import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

class RaycastEngineTest {

    @Test
    void testRaycastBoxHitsAllFaces() {
        SpatialBounds box = SpatialBounds.of(10, 10, 10, 12, 12, 12);

        // From West (-X)
        Ray3d rayWest = Ray3d.of(new Vector3d(5, 11, 11), new Vector3d(1, 0, 0), 20.0);
        Optional<RaycastHit<SpatialBounds>> hitWest = RaycastEngine.raycastBox(rayWest, box);
        assertTrue(hitWest.isPresent());
        assertEquals(5.0, hitWest.get().distance(), 1e-6);
        assertEquals(Direction3d.WEST, hitWest.get().hitFace());
        assertEquals(new Vector3d(10, 11, 11), hitWest.get().hitPoint());

        // From East (+X)
        Ray3d rayEast = Ray3d.of(new Vector3d(15, 11, 11), new Vector3d(-1, 0, 0), 20.0);
        Optional<RaycastHit<SpatialBounds>> hitEast = RaycastEngine.raycastBox(rayEast, box);
        assertTrue(hitEast.isPresent());
        assertEquals(3.0, hitEast.get().distance(), 1e-6);
        assertEquals(Direction3d.EAST, hitEast.get().hitFace());

        // From Down (-Y)
        Ray3d rayDown = Ray3d.of(new Vector3d(11, 5, 11), new Vector3d(0, 1, 0), 20.0);
        Optional<RaycastHit<SpatialBounds>> hitDown = RaycastEngine.raycastBox(rayDown, box);
        assertTrue(hitDown.isPresent());
        assertEquals(5.0, hitDown.get().distance(), 1e-6);
        assertEquals(Direction3d.DOWN, hitDown.get().hitFace());

        // From Up (+Y)
        Ray3d rayUp = Ray3d.of(new Vector3d(11, 15, 11), new Vector3d(0, -1, 0), 20.0);
        Optional<RaycastHit<SpatialBounds>> hitUp = RaycastEngine.raycastBox(rayUp, box);
        assertTrue(hitUp.isPresent());
        assertEquals(3.0, hitUp.get().distance(), 1e-6);
        assertEquals(Direction3d.UP, hitUp.get().hitFace());

        // From North (-Z)
        Ray3d rayNorth = Ray3d.of(new Vector3d(11, 11, 5), new Vector3d(0, 0, 1), 20.0);
        Optional<RaycastHit<SpatialBounds>> hitNorth = RaycastEngine.raycastBox(rayNorth, box);
        assertTrue(hitNorth.isPresent());
        assertEquals(5.0, hitNorth.get().distance(), 1e-6);
        assertEquals(Direction3d.NORTH, hitNorth.get().hitFace());

        // From South (+Z)
        Ray3d raySouth = Ray3d.of(new Vector3d(11, 11, 15), new Vector3d(0, 0, -1), 20.0);
        Optional<RaycastHit<SpatialBounds>> hitSouth = RaycastEngine.raycastBox(raySouth, box);
        assertTrue(hitSouth.isPresent());
        assertEquals(3.0, hitSouth.get().distance(), 1e-6);
        assertEquals(Direction3d.SOUTH, hitSouth.get().hitFace());
    }

    @Test
    void testRaycastBoxMisses() {
        SpatialBounds box = SpatialBounds.of(10, 10, 10, 12, 12, 12);

        // Ray pointing opposite direction
        Ray3d rayAway = Ray3d.of(new Vector3d(5, 11, 11), new Vector3d(-1, 0, 0), 20.0);
        assertTrue(RaycastEngine.raycastBox(rayAway, box).isEmpty());

        // Ray parallel and outside
        Ray3d rayParallel = Ray3d.of(new Vector3d(5, 20, 11), new Vector3d(1, 0, 0), 20.0);
        assertTrue(RaycastEngine.raycastBox(rayParallel, box).isEmpty());

        // Ray too short (maxDistance < actual distance)
        Ray3d rayShort = Ray3d.of(new Vector3d(5, 11, 11), new Vector3d(1, 0, 0), 3.0);
        assertTrue(RaycastEngine.raycastBox(rayShort, box).isEmpty());
    }

    @Test
    void testNearestHitResolve() {
        RealityObjectId nearId = RealityObjectId.of("reality", "wall_near");
        RealityObjectDefinition nearWall = RealityObjectDefinition.builder(nearId, "minecraft:overworld", new Vector3d(10, 64, 0))
                .localBounds(SpatialBounds.unitBlock())
                .build();

        RealityObjectId farId = RealityObjectId.of("reality", "wall_far");
        RealityObjectDefinition farWall = RealityObjectDefinition.builder(farId, "minecraft:overworld", new Vector3d(20, 64, 0))
                .localBounds(SpatialBounds.unitBlock())
                .build();

        SpatialIndex index = new ChunkSpatialIndex();
        index.insert(nearWall);
        index.insert(farWall);

        // Ray passing through both walls
        Ray3d ray = Ray3d.of(new Vector3d(0, 64.5, 0.5), new Vector3d(1, 0, 0), 50.0);

        Optional<RaycastHit<RealityObjectDefinition>> hit = RaycastEngine.raycastSpatialIndex(
                index, "minecraft:overworld", ray, obj -> true
        );

        assertTrue(hit.isPresent());
        assertEquals(nearId, hit.get().target().id(), "Should resolve the nearest hit in line of sight");
        assertEquals(10.0, hit.get().distance(), 1e-6);
    }

    @Test
    void testInactiveObjectIgnoredInRaycast() {
        RealityObjectId nearId = RealityObjectId.of("reality", "wall_near");
        RealityObjectDefinition nearWall = RealityObjectDefinition.builder(nearId, "minecraft:overworld", new Vector3d(10, 64, 0))
                .localBounds(SpatialBounds.unitBlock())
                .build();

        RealityObjectId farId = RealityObjectId.of("reality", "wall_far");
        RealityObjectDefinition farWall = RealityObjectDefinition.builder(farId, "minecraft:overworld", new Vector3d(20, 64, 0))
                .localBounds(SpatialBounds.unitBlock())
                .build();

        SpatialIndex index = new ChunkSpatialIndex();
        index.insert(nearWall);
        index.insert(farWall);

        Ray3d ray = Ray3d.of(new Vector3d(0, 64.5, 0.5), new Vector3d(1, 0, 0), 50.0);

        // Filter out nearWall (simulating inactive state)
        Optional<RaycastHit<RealityObjectDefinition>> hit = RaycastEngine.raycastSpatialIndex(
                index, "minecraft:overworld", ray, obj -> !obj.id().equals(nearId)
        );

        assertTrue(hit.isPresent());
        assertEquals(farId, hit.get().target().id(), "Inactive wall should be completely ignored, hitting far wall");
        assertEquals(20.0, hit.get().distance(), 1e-6);
    }
}
