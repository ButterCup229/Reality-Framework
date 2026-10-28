package com.reality.common.realityobject;

import com.reality.common.spatial.ChunkSpatialIndex;
import com.reality.common.spatial.SpatialIndex;
import com.reality.core.id.VariableId;
import com.reality.core.realityobject.RangePolicy;
import com.reality.core.realityobject.RealityObjectDefinition;
import com.reality.core.realityobject.RealityObjectId;
import com.reality.core.realityobject.StateScope;
import com.reality.core.realityobject.Vector3d;
import com.reality.core.rule.condition.ComparisonCondition;
import com.reality.core.rule.condition.ComparisonOperator;
import com.reality.core.rule.context.SimpleEvaluationContext;
import com.reality.core.rule.model.VariableReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class PlayerObjectTrackerTest {

    private SpatialIndex spatialIndex;
    private VariableId sanityVar;

    @BeforeEach
    void setUp() {
        spatialIndex = new ChunkSpatialIndex();
        sanityVar = VariableId.of("reality", "sanity");
    }

    @Test
    void testEnterAndLeaveTrackingLifecycle() {
        UUID playerId = UUID.randomUUID();
        PlayerObjectTracker tracker = new PlayerObjectTracker(playerId, spatialIndex);

        RealityObjectId objId = RealityObjectId.of("reality", "mysterious_pillar");
        RealityObjectDefinition obj = RealityObjectDefinition.builder(objId, "minecraft:overworld", new Vector3d(100.0, 64.0, 100.0))
                .rangePolicy(RangePolicy.of(32.0, 32.0, 16.0, 6.0, 32.0))
                .build();
        spatialIndex.insert(obj);

        SimpleEvaluationContext dummyCtx = SimpleEvaluationContext.builder(playerId).build();

        // 1. Player far away at (0, 64, 0) - distance ~141.4 > 32
        PlayerObjectTracker.TrackerDelta deltaFar = tracker.update("minecraft:overworld", new Vector3d(0, 64, 0), dummyCtx);
        assertFalse(deltaFar.hasChanges());
        assertFalse(tracker.isTracked(objId));

        // 2. Player moves closer to (90, 64, 100) - distance = 10 <= 32
        PlayerObjectTracker.TrackerDelta deltaNear = tracker.update("minecraft:overworld", new Vector3d(90, 64, 100), dummyCtx);
        assertTrue(deltaNear.hasChanges());
        assertEquals(1, deltaNear.entered().size());
        assertEquals(objId, deltaNear.entered().get(0).definition().id());
        assertTrue(deltaNear.entered().get(0).active(), "Object with no condition defaults to active");
        assertTrue(deltaNear.updated().isEmpty());
        assertTrue(deltaNear.left().isEmpty());
        assertTrue(tracker.isTracked(objId));

        // 3. Player moves slightly within range (85, 64, 100) - distance = 15 <= 32
        PlayerObjectTracker.TrackerDelta deltaStay = tracker.update("minecraft:overworld", new Vector3d(85, 64, 100), dummyCtx);
        assertFalse(deltaStay.hasChanges());
        assertTrue(tracker.isTracked(objId));

        // 4. Player moves far away to (200, 64, 100) - distance = 100 > 32
        PlayerObjectTracker.TrackerDelta deltaLeave = tracker.update("minecraft:overworld", new Vector3d(200, 64, 100), dummyCtx);
        assertTrue(deltaLeave.hasChanges());
        assertTrue(deltaLeave.entered().isEmpty());
        assertTrue(deltaLeave.updated().isEmpty());
        assertEquals(1, deltaLeave.left().size());
        assertEquals(objId, deltaLeave.left().get(0));
        assertFalse(tracker.isTracked(objId));
    }

    @Test
    void testActiveStateUpdatesWithinSyncRange() {
        UUID playerId = UUID.randomUUID();
        PlayerObjectTracker tracker = new PlayerObjectTracker(playerId, spatialIndex);

        // Object active only when sanity <= 30
        RealityObjectId objId = RealityObjectId.of("reality", "hallucination");
        RealityObjectDefinition obj = RealityObjectDefinition.builder(objId, "minecraft:overworld", new Vector3d(50.0, 64.0, 50.0))
                .rangePolicy(RangePolicy.of(32.0, 32.0, 16.0, 6.0, 32.0))
                .activationCondition(new ComparisonCondition(
                        VariableReference.observer(sanityVar),
                        ComparisonOperator.LESS_THAN_OR_EQUAL,
                        30.0
                ))
                .build();
        spatialIndex.insert(obj);

        Vector3d playerPos = new Vector3d(52.0, 64.0, 50.0); // distance = 2 <= 32

        // Player enters with high sanity (80) -> entered with active = false
        SimpleEvaluationContext highSanCtx = SimpleEvaluationContext.builder(playerId)
                .withVariable(VariableReference.observer(sanityVar), 80.0)
                .build();
        PlayerObjectTracker.TrackerDelta delta1 = tracker.update("minecraft:overworld", playerPos, highSanCtx);
        assertEquals(1, delta1.entered().size());
        assertFalse(delta1.entered().get(0).active(), "Should enter inactive when sanity is high");

        // Player sanity drops to 20 -> triggers updated delta with active = true
        SimpleEvaluationContext lowSanCtx = SimpleEvaluationContext.builder(playerId)
                .withVariable(VariableReference.observer(sanityVar), 20.0)
                .build();
        PlayerObjectTracker.TrackerDelta delta2 = tracker.update("minecraft:overworld", playerPos, lowSanCtx);
        assertTrue(delta2.entered().isEmpty());
        assertEquals(1, delta2.updated().size());
        assertTrue(delta2.updated().get(0).active(), "Should update to active when sanity drops");

        // Player sanity restores to 100 -> triggers updated delta with active = false
        SimpleEvaluationContext restoredSanCtx = SimpleEvaluationContext.builder(playerId)
                .withVariable(VariableReference.observer(sanityVar), 100.0)
                .build();
        PlayerObjectTracker.TrackerDelta delta3 = tracker.update("minecraft:overworld", playerPos, restoredSanCtx);
        assertEquals(1, delta3.updated().size());
        assertFalse(delta3.updated().get(0).active(), "Should update to inactive when sanity restored");
    }

    @Test
    void testDimensionChangeEvictsAllTrackedObjects() {
        UUID playerId = UUID.randomUUID();
        PlayerObjectTracker tracker = new PlayerObjectTracker(playerId, spatialIndex);

        RealityObjectId overworldObjId = RealityObjectId.of("reality", "ow_obj");
        RealityObjectDefinition owObj = RealityObjectDefinition.builder(overworldObjId, "minecraft:overworld", new Vector3d(0, 64, 0))
                .rangePolicy(RangePolicy.of(64.0, 64.0, 16.0, 6.0, 32.0))
                .build();
        spatialIndex.insert(owObj);

        RealityObjectId netherObjId = RealityObjectId.of("reality", "nether_obj");
        RealityObjectDefinition netherObj = RealityObjectDefinition.builder(netherObjId, "minecraft:the_nether", new Vector3d(0, 64, 0))
                .rangePolicy(RangePolicy.of(64.0, 64.0, 16.0, 6.0, 32.0))
                .build();
        spatialIndex.insert(netherObj);

        SimpleEvaluationContext ctx = SimpleEvaluationContext.builder(playerId).build();

        // In Overworld: tracks ow_obj
        PlayerObjectTracker.TrackerDelta d1 = tracker.update("minecraft:overworld", new Vector3d(0, 64, 0), ctx);
        assertEquals(1, d1.entered().size());
        assertEquals(overworldObjId, d1.entered().get(0).definition().id());

        // Switch dimension to Nether: leaves ow_obj and enters nether_obj
        PlayerObjectTracker.TrackerDelta d2 = tracker.update("minecraft:the_nether", new Vector3d(0, 64, 0), ctx);
        assertEquals(1, d2.left().size());
        assertEquals(overworldObjId, d2.left().get(0));
        assertEquals(1, d2.entered().size());
        assertEquals(netherObjId, d2.entered().get(0).definition().id());
    }

    @Test
    void testPlayerWorldScopeIsolationBetweenMultiplePlayers() {
        UUID playerA = UUID.randomUUID();
        UUID playerB = UUID.randomUUID();

        PlayerObjectTracker trackerA = new PlayerObjectTracker(playerA, spatialIndex);
        PlayerObjectTracker trackerB = new PlayerObjectTracker(playerB, spatialIndex);

        // Object with PLAYER scope, active when observer sanity <= 30
        RealityObjectId ghostWallId = RealityObjectId.of("reality", "ghost_wall");
        RealityObjectDefinition ghostWall = RealityObjectDefinition.builder(ghostWallId, "minecraft:overworld", new Vector3d(20, 64, 20))
                .stateScope(StateScope.PLAYER)
                .rangePolicy(RangePolicy.of(32.0, 32.0, 16.0, 6.0, 32.0))
                .activationCondition(new ComparisonCondition(
                        VariableReference.observer(sanityVar),
                        ComparisonOperator.LESS_THAN_OR_EQUAL,
                        30.0
                ))
                .build();
        spatialIndex.insert(ghostWall);

        Vector3d sharedPos = new Vector3d(22, 64, 20); // both players standing in the exact same spot

        // Player A has 15 sanity (Insane)
        SimpleEvaluationContext contextA = SimpleEvaluationContext.builder(playerA)
                .withVariable(VariableReference.observer(sanityVar), 15.0)
                .build();
        PlayerObjectTracker.TrackerDelta deltaA = trackerA.update("minecraft:overworld", sharedPos, contextA);

        // Player B has 95 sanity (Sane)
        SimpleEvaluationContext contextB = SimpleEvaluationContext.builder(playerB)
                .withVariable(VariableReference.observer(sanityVar), 95.0)
                .build();
        PlayerObjectTracker.TrackerDelta deltaB = trackerB.update("minecraft:overworld", sharedPos, contextB);

        // Verify Player A sees the ghost wall ACTIVE
        assertEquals(1, deltaA.entered().size());
        assertTrue(deltaA.entered().get(0).active(), "Player A with low sanity should perceive the object as ACTIVE");

        // Verify Player B sees the ghost wall INACTIVE
        assertEquals(1, deltaB.entered().size());
        assertFalse(deltaB.entered().get(0).active(), "Player B with high sanity should perceive the object as INACTIVE");

        // Both trackers are completely independent
        assertTrue(trackerA.getTrackedObjects().get(ghostWallId).active());
        assertFalse(trackerB.getTrackedObjects().get(ghostWallId).active());
    }
}
