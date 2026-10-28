package com.reality.neoforge.client.refresh;

import net.minecraft.client.renderer.culling.Frustum;
import net.minecraft.world.phys.AABB;

/**
 * Client-thread-owned snapshot of the main terrain view. The copied frustum is private and
 * never mutated or shared with workers. A missing/stale view cannot suppress refreshes.
 */
final class RefreshViewSnapshot {
    static final long MAX_AGE_NANOS = 250_000_000L;
    private Object world;
    private SectionRefreshOrder.View view;
    private long capturedAt;
    private boolean requested;

    SectionRefreshOrder.View request(Object currentWorld, long now, double x, double y, double z) {
        requested = true;
        if (currentWorld != world) {
            world = null;
            view = null;
        }
        long age = now - capturedAt;
        // Large camera jumps must not prioritize a previous location's frustum.
        if (view == null || age < 0 || age > MAX_AGE_NANOS
                || square(view.x() - x) + square(view.y() - y) + square(view.z() - z) > 16 * 16) {
            return new SectionRefreshOrder.View(x, y, z);
        }
        return view;
    }

    boolean requested() { return requested; }

    void capture(Object currentWorld, long now, double x, double y, double z, Frustum source) {
        if (!requested) return; // At most one copy per pending client tick, not per rendered frame.
        requested = false;
        if (currentWorld == null || source == null) {
            clear();
            return;
        }
        Frustum owned = new Frustum(source);
        var next = new SectionRefreshOrder.View(x, y, z, section -> {
            double minX = section.x() * 16.0, minY = section.y() * 16.0, minZ = section.z() * 16.0;
            return owned.isVisible(new AABB(minX, minY, minZ, minX + 16, minY + 16, minZ + 16));
        });
        world = currentWorld;
        capturedAt = now;
        view = next;
    }

    void clear() {
        world = null;
        view = null;
        requested = false;
    }

    private static double square(double value) { return value * value; }
}
