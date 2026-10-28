package com.reality.neoforge.client.refresh;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.core.SectionPos;
import org.joml.Matrix4f;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RefreshViewSnapshotTest {
    private static Frustum frustum(double x, double y, double z) {
        // Identity clip volume spans [-1, 1] relative to the prepared camera.
        var result = new Frustum(new Matrix4f(), new Matrix4f());
        result.prepare(x, y, z);
        return result;
    }

    @Test void missingStaleFutureOrOtherWorldSnapshotFallsBackToDistance() {
        var snapshot = new RefreshViewSnapshot();
        var world = new Object();
        assertFalse(snapshot.request(world, 0, 0, 0, 0).hasVisibility());
        snapshot.capture(world, 10, 0, 0, 0, frustum(0, 0, 0));
        assertTrue(snapshot.request(world, 10, 0, 0, 0).hasVisibility());
        assertTrue(snapshot.request(world, 10 + RefreshViewSnapshot.MAX_AGE_NANOS, 0, 0, 0).hasVisibility());
        assertFalse(snapshot.request(world, 11 + RefreshViewSnapshot.MAX_AGE_NANOS, 0, 0, 0).hasVisibility());
        assertFalse(snapshot.request(world, 9, 0, 0, 0).hasVisibility());
        assertFalse(snapshot.request(new Object(), 10, 0, 0, 0).hasVisibility());
        assertFalse(snapshot.request(world, 10, 0, 0, 0).hasVisibility(), "cannot resurrect discarded world snapshot");
    }

    @Test void intersectionUsesFullBoxIncludingAnEdgeWithCenterOutsideClipVolume() {
        var snapshot = new RefreshViewSnapshot();
        var world = new Object();
        snapshot.request(world, 0, 0, 0, 0);
        snapshot.capture(world, 1, 0, 0, 0, frustum(0, 0, 0));
        var view = snapshot.request(world, 2, 0, 0, 0);
        assertTrue(view.visible(SectionPos.of(-1, -1, -1)), "AABB corner intersects, center does not");
        assertFalse(view.visible(SectionPos.of(-2, -1, -1)));
    }

    @Test void sourceMutationCannotChangeOwnedSnapshotAndIdleFramesDoNotCopyAgain() {
        var snapshot = new RefreshViewSnapshot();
        var world = new Object();
        var source = frustum(-24, 72, 8);
        snapshot.request(world, 0, -24, 72, 8);
        snapshot.capture(world, 1, -24, 72, 8, source);
        assertFalse(snapshot.requested());
        source.prepare(1000, 1000, 1000);
        snapshot.capture(world, 2, 1000, 1000, 1000, source); // ignored: no pending tick request
        var view = snapshot.request(world, 3, -24, 72, 8);
        assertTrue(view.hasVisibility());
        // Test the copied frustum directly, bypassing the camera-containing-section safety clause.
        assertTrue(view.visibility().test(SectionPos.of(-2, 4, 0)));
        assertFalse(view.visibility().test(SectionPos.of(62, 62, 62)));
        snapshot.clear();
        assertFalse(snapshot.requested());
        assertFalse(snapshot.request(world, 4, -24, 72, 8).hasVisibility());
    }

    @Test void cameraTeleportAndMissingFrustumUseFallbackRatherThanOldOffscreenClassification() {
        var snapshot = new RefreshViewSnapshot();
        var world = new Object();
        snapshot.request(world, 0, 0, 0, 0);
        snapshot.capture(world, 1, 0, 0, 0, frustum(0, 0, 0));
        assertFalse(snapshot.request(world, 2, 32, 0, 0).hasVisibility());
        snapshot.capture(world, 3, 32, 0, 0, null);
        assertFalse(snapshot.request(world, 4, 32, 0, 0).hasVisibility());
    }

    @Test void realPerspectiveFrustumReversesPriorityAfterHalfTurn() {
        var snapshot = new RefreshViewSnapshot();
        var world = new Object();
        var projection = new Matrix4f().perspective((float) Math.toRadians(90), 1.6f, 0.05f, 128);
        var front = SectionPos.of(0, 0, -3);
        var back = SectionPos.of(0, 0, 2);
        snapshot.request(world, 0, 0, 0, 0);
        var original = new Frustum(new Matrix4f(), projection);
        original.prepare(0, 0, 0);
        snapshot.capture(world, 1, 0, 0, 0, original);
        var firstView = snapshot.request(world, 2, 0, 0, 0);
        assertTrue(firstView.visible(front));
        assertFalse(firstView.visible(back));
        var turned = new Frustum(new Matrix4f().rotateY((float) Math.PI), projection);
        turned.prepare(0, 0, 0);
        snapshot.capture(world, 3, 0, 0, 0, turned);
        var nextView = snapshot.request(world, 4, 0, 0, 0);
        assertFalse(nextView.visible(front));
        assertTrue(nextView.visible(back));
        assertTrue(firstView.visible(front), "a new frame must not mutate an older owned view");
    }
}
