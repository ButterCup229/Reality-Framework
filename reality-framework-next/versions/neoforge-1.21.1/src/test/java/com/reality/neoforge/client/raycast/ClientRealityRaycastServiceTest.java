package com.reality.neoforge.client.raycast;

import com.reality.core.realityobject.Vector3d;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class ClientRealityRaycastServiceTest {
    private final Vector3d origin = new Vector3d(1, 2, 3), direction = new Vector3d(0, 0, 1);
    @Test void zeroAndInvalidReachCannotCrashOrGrantDefaultReach() {
        for (double reach : new double[]{0, -0.0, -1, Double.NaN, Double.POSITIVE_INFINITY, Double.NEGATIVE_INFINITY})
            assertTrue(ClientRealityRaycastService.pickingRay(origin, direction, reach).isEmpty());
    }
    @Test void PositiveCustomReachIsPreserved() {
        for (double reach : new double[]{0.01, 3, 4.5, 64})
            assertEquals(reach, ClientRealityRaycastService.pickingRay(origin, direction, reach).orElseThrow().maxDistance());
    }
}
