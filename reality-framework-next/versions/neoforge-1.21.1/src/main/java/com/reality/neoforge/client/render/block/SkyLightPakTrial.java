package com.reality.neoforge.client.render.block;

import com.reality.neoforge.RealityMod;
import net.minecraft.Util;
import net.minecraft.client.multiplayer.ClientLevel;

import java.io.IOException;
import java.nio.file.Path;
import java.util.concurrent.CompletableFuture;

/** One isolated switch owns its asynchronous read. Normal game worlds do not open
 * a trial pack. A late read can only complete its own generation. */
public final class SkyLightPakTrial {
    private static volatile SkyLightPakTrial active;
    private final CompletableFuture<SkyLightPak> future;
    private volatile long readNanos;
    private volatile boolean obsolete;
    private volatile String decision = "reading";

    private SkyLightPakTrial(Path file, String dimension, int low, int count) {
        future = CompletableFuture.supplyAsync(() -> {
            long start = System.nanoTime();
            try {
                if (obsolete) return null;
                if (!"force".equals(System.getenv("RF_SKY_PAK_POLICY")) && !SkyLightPak.replayWasFaster(file)) {
                    decision = "native";
                    return null;
                }
                var value = SkyLightPak.read(file, dimension, low, count, () -> obsolete);
                decision = "pak";
                return value;
            } catch (java.util.concurrent.CancellationException superseded) {
                return null;
            } catch (IOException | RuntimeException error) {
                decision = "nativeAfterReadError";
                RealityMod.LOGGER.warn("Using current building sky light after sky PAK read failed", error);
                return null;
            } finally {
                readNanos = System.nanoTime() - start;
            }
        }, Util.ioPool());
    }

    public static void select(ClientLevel level, Path report, int trial) {
        clear();
        String run = System.getenv("RF_SKY_PAK_INPUT");
        if (!Boolean.getBoolean("reality.outerGodBenchmark") || run == null || run.isBlank() || trial < 0
                || !level.dimensionType().hasSkyLight()) return;
        if (!run.matches("[a-zA-Z0-9_-]+")) throw new IllegalArgumentException("Invalid sky PAK run");
        var engine = level.getLightEngine();
        Path file = report.getParent().resolve(run).resolve("sky-" + trial + ".pak");
        active = new SkyLightPakTrial(file, level.dimension().location().toString(),
                engine.getMinLightSection(), engine.getLightSectionCount());
    }

    static SkyLightPakTrial current() { return active; }
    static void clear() {
        var previous = active;
        active = null;
        if (previous != null) previous.obsolete = true;
    }
    public static String decision() {
        var selected = active;
        return selected == null ? "off" : selected.decision;
    }
    SkyLightPak ready() { return future.getNow(null); }
    public static double readMillis() {
        var selected = active;
        return selected == null ? 0 : selected.readNanos / 1e6;
    }
}
