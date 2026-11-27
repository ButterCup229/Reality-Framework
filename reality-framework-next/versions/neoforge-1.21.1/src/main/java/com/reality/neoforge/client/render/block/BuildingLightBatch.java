package com.reality.neoforge.client.render.block;

import com.reality.neoforge.creator.building.BuildingTransferTuning;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.world.level.lighting.LevelLightEngine;

/** Only coalesces render-loop propagation after actual bulk building writes.
 * Explicit packet/ownership relight flushes bypass this gate, preserving received
 * light-array ordering. No world reads or light writes are moved off-thread. */
public final class BuildingLightBatch {
    private static final LightBatchWindow window = new LightBatchWindow();
    private static ClientLevel world;
    private static long deferred, flushes;
    private BuildingLightBatch() {}

    public static void changed(ClientLevel level, long cells, int pendingSections) {
        if (BuildingTransferTuning.lightBatchNanos() == 0 || cells == 0) return;
        current(level);
        if (cells >= 1024 || pendingSections >= 32) window.changed(System.nanoTime());
    }

    public static boolean defer(LevelLightEngine engine) {
        // Sliced propagation already yields inside the native queues. Waiting another
        // 50ms here would make movement and switch tails longer without bounding a frame.
        if (ClientLightScheduler.enabled()) return false;
        long nanos = BuildingTransferTuning.lightBatchNanos();
        if (nanos == 0) return false;
        var level = Minecraft.getInstance().level;
        current(level);
        if (level == null || level.getLightEngine() != engine) return false;
        boolean work = engine.hasLightWork();
        if (window.defer(System.nanoTime(), work, nanos)) { deferred++; return true; }
        if (work) flushes++;
        return false;
    }

    private static void current(ClientLevel level) {
        if (world != level) { window.clear(); world = level; }
    }
    public static void clear() { window.clear(); world = null; deferred = flushes = 0; }
    public record Diagnostics(long deferredRenderCalls, long propagatedRenderCalls) {}
    public static Diagnostics diagnostics() { return new Diagnostics(deferred, flushes); }
}
