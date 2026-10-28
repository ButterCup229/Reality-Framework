package com.reality.common.spatial;

import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.SpatialBounds;
import com.reality.core.realityobject.Vector3d;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.*;

class SpatialIndexTest {

    private ChunkSpatialIndex index;

    @BeforeEach
    void setUp() {
        index = new ChunkSpatialIndex();
    }

    @Test
    void testChunkPos2DConversionsAndMath() {
        ChunkPos2D cp = ChunkPos2D.fromBlockCoords(35, -17);
        assertEquals(2, cp.chunkX()); // 35 >> 4 = 2
        assertEquals(-2, cp.chunkZ()); // -17 >> 4 = -2

        ChunkPos2D cpWorld = ChunkPos2D.fromWorldCoords(35.7, -16.1);
        assertEquals(2, cpWorld.chunkX());
        assertEquals(-2, cpWorld.chunkZ());

        assertEquals(32, cp.minBlockX());
        assertEquals(47, cp.maxBlockX());

        long packed = cp.asLong();
        ChunkPos2D unpacked = ChunkPos2D.fromLong(packed);
        assertEquals(cp, unpacked);

        ChunkPos2D target = new ChunkPos2D(5, -2);
        assertEquals(3, cp.chebyshevDistance(target));
        assertEquals(9.0, cp.euclideanDistanceSq(target));
    }

    @Test
    void testInsertQueryUpdateRemove() {
        RealityObjectId id1 = RealityObjectId.of("reality", "obj_1");
        RealityObjectDefinition obj1 = RealityObjectDefinition.builder(id1, "minecraft:overworld", new Vector3d(10, 64, 10))
                .localBounds(SpatialBounds.unitBlock())
                .build();

        RealityObjectId id2 = RealityObjectId.of("reality", "obj_2");
        RealityObjectDefinition obj2 = RealityObjectDefinition.builder(id2, "minecraft:overworld", new Vector3d(50, 64, 50))
                .localBounds(SpatialBounds.unitBlock())
                .build();

        index.insert(obj1);
        index.insert(obj2);

        assertEquals(2, index.totalSize());
        assertEquals(2, index.size("minecraft:overworld"));
        assertEquals(0, index.size("minecraft:the_nether"));

        // Query near obj1 (radius 15)
        List<RealityObjectDefinition> near1 = index.queryRange("minecraft:overworld", new Vector3d(10, 64, 10), 15.0);
        assertEquals(1, near1.size());
        assertEquals(id1, near1.get(0).id());

        // Query encompassing both (radius 60)
        List<RealityObjectDefinition> both = index.queryRange("minecraft:overworld", new Vector3d(10, 64, 10), 60.0);
        assertEquals(2, both.size());

        // Query bounds
        List<RealityObjectDefinition> boundsResult = index.queryBounds(
                "minecraft:overworld",
                SpatialBounds.of(0, 60, 0, 20, 70, 20)
        );
        assertEquals(1, boundsResult.size());
        assertEquals(id1, boundsResult.get(0).id());

        // Update obj1 position to far away
        RealityObjectDefinition movedObj1 = RealityObjectDefinition.builder(id1, "minecraft:overworld", new Vector3d(500, 64, 500))
                .build();
        index.update(movedObj1);

        assertEquals(2, index.totalSize());
        near1 = index.queryRange("minecraft:overworld", new Vector3d(10, 64, 10), 15.0);
        assertTrue(near1.isEmpty(), "obj1 should no longer be at old location");

        List<RealityObjectDefinition> nearMoved = index.queryRange("minecraft:overworld", new Vector3d(500, 64, 500), 5.0);
        assertEquals(1, nearMoved.size());
        assertEquals(id1, nearMoved.get(0).id());

        // Remove obj2
        assertTrue(index.remove(id2));
        assertFalse(index.remove(id2));
        assertEquals(1, index.totalSize());
    }

    @Test
    void testObjectSpanningMultipleChunks() {
        // Large wall from x=10 to x=40 (spans chunk 0, 1, 2)
        RealityObjectId wallId = RealityObjectId.of("reality", "great_wall");
        RealityObjectDefinition wall = RealityObjectDefinition.builder(wallId, "minecraft:overworld", new Vector3d(10, 64, 10))
                .localBounds(SpatialBounds.of(0, 0, 0, 30, 4, 1))
                .build();

        index.insert(wall);

        // Query near start of wall (chunk 0)
        List<RealityObjectDefinition> q1 = index.queryRange("minecraft:overworld", new Vector3d(12, 64, 10), 5.0);
        assertEquals(1, q1.size());
        assertEquals(wallId, q1.get(0).id());

        // Query near end of wall (chunk 2: x=38)
        List<RealityObjectDefinition> q2 = index.queryRange("minecraft:overworld", new Vector3d(38, 64, 10), 5.0);
        assertEquals(1, q2.size());
        assertEquals(wallId, q2.get(0).id());

        // Query covering whole area: must not return duplicates
        List<RealityObjectDefinition> qAll = index.queryRange("minecraft:overworld", new Vector3d(25, 64, 10), 50.0);
        assertEquals(1, qAll.size(), "Should not contain duplicate results for multi-chunk objects");
    }

    @Test
    void test100kObjectsScaleQueryPerformance() {
        // Distribute 100,000 objects across a 500x500 chunk world (8,000 x 8,000 blocks)
        int totalObjects = 100_000;
        Random rng = new Random(42);
        String dim = "minecraft:overworld";

        // Place a specific target object at (500.0, 64.0, 500.0)
        RealityObjectId targetId = RealityObjectId.of("reality", "special_target");
        RealityObjectDefinition targetObj = RealityObjectDefinition.builder(targetId, dim, new Vector3d(500.0, 64.0, 500.0))
                .localBounds(SpatialBounds.unitBlock())
                .build();
        index.insert(targetObj);

        // Populate the remaining 99,999 objects
        for (int i = 1; i < totalObjects; i++) {
            double x = rng.nextDouble() * 8000.0 - 4000.0;
            double z = rng.nextDouble() * 8000.0 - 4000.0;
            // Keep a clearance from (500, 500) so only target is in the 10m radius
            if (Math.abs(x - 500.0) < 20.0 && Math.abs(z - 500.0) < 20.0) {
                x += 100.0;
            }
            RealityObjectId id = RealityObjectId.of("reality", "obj_" + i);
            RealityObjectDefinition obj = RealityObjectDefinition.builder(id, dim, new Vector3d(x, 64.0, z))
                    .localBounds(SpatialBounds.unitBlock())
                    .build();
            index.insert(obj);
        }

        assertEquals(totalObjects, index.totalSize());

        // Warm up
        for (int w = 0; w < 10; w++) {
            index.queryRange(dim, new Vector3d(500.0, 64.0, 500.0), 10.0);
        }

        // Measure query time for localized range query (radius = 10.0m)
        long startTime = System.nanoTime();
        List<RealityObjectDefinition> result = index.queryRange(dim, new Vector3d(500.0, 64.0, 500.0), 10.0);
        long elapsedNanos = System.nanoTime() - startTime;
        double elapsedMillis = elapsedNanos / 1_000_000.0;

        assertEquals(1, result.size(), "Should accurately find the single target object");
        assertEquals(targetId, result.get(0).id());

        // In a 100k scale dataset, local query should take under 10ms (normally < 0.5ms)
        // because it only inspects 1 to 4 chunks instead of 100,000 items.
        assertTrue(elapsedMillis < 10.0, "Querying 100k objects should take < 10ms with chunk indexing, took " + elapsedMillis + " ms");
    }
}
