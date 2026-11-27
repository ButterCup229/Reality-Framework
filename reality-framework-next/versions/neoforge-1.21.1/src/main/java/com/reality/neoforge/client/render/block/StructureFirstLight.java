package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;

/** Isolated switch experiment. Only explicitly tagged building checks enter this barrier.
 * Each vanilla layer takes ownership of its own position set without a per-block replay. */
public final class StructureFirstLight {
    private static final String MODE = Boolean.getBoolean("reality.outerGodBenchmark")
            ? System.getenv("RF_OUTER_GOD_STRUCTURE_FIRST") : "";
    public static final boolean GROUPED = "columns".equals(MODE);
    public static final boolean ENABLED = GROUPED || "1".equals(MODE);
    public static final class Batch {
        public final LongOpenHashSet positions = new LongOpenHashSet();
        public final BuildingLightChecks checks = new BuildingLightChecks();
        boolean add(BlockPos pos) {
            if (!positions.add(pos.asLong())) return false;
            checks.add(pos);
            return true;
        }
    }
    static final class Layer {
        private final LinkedHashMap<Long,Batch> regions = new LinkedHashMap<>();
        private final boolean grouped;
        private long lastRegion;
        private Batch last;
        Layer(boolean grouped) { this.grouped = grouped; }
        Batch forPosition(BlockPos pos) {
            // Keep the entire direct-sky column together. First arrival preserves
            // the placement scheduler's regional ordering.
            long key = grouped ? ChunkPos.asLong(pos.getX() >> 6, pos.getZ() >> 6) : 0;
            if (last == null || key != lastRegion) {
                last = regions.computeIfAbsent(key, unused -> new Batch());
                lastRegion = key;
            }
            return last;
        }
        Batch take() {
            last = null;
            return regions.pollFirstEntry().getValue();
        }
        boolean isEmpty() { return regions.isEmpty(); }
    }
    private static final IdentityHashMap<Object, Layer> layers = new IdentityHashMap<>(2);
    private static ClientLevel world;
    private static boolean building;
    private static long inputs, unique, handoffs, largest;

    private StructureFirstLight() {}
    public static void begin(ClientLevel level) {
        if (building || !layers.isEmpty()) throw new IllegalStateException("Previous switch is still active");
        world = level;
        inputs = unique = handoffs = largest = 0;
        building = true;
    }
    public static boolean capture(Object engine, ClientLevel level, BlockPos pos) {
        if (!building || level != world) return false;
        var batch = layers.computeIfAbsent(engine, unused -> new Layer(GROUPED)).forPosition(pos);
        inputs++;
        if (batch.add(pos)) unique++;
        return true;
    }
    public static void placed(ClientLevel level) {
        if (level != world || !building) throw new IllegalStateException("Unexpected structure completion");
        building = false;
        if (layers.isEmpty()) world = null;
    }
    public static boolean ready(Object engine) {
        return !building && layers.containsKey(engine);
    }
    public static Batch take(Object engine, ClientLevel level) {
        if (world != level || building) return null;
        var layer = layers.get(engine);
        if (layer == null) return null;
        var batch = layer.take();
        if (layer.isEmpty()) layers.remove(engine);
        handoffs++;
        largest = Math.max(largest, batch.positions.size());
        if (layers.isEmpty()) world = null;
        return batch;
    }
    public static boolean pending() { return building || !layers.isEmpty(); }
    public static void clear() {
        building = false;
        world = null;
        layers.clear();
    }
    public record Diagnostics(long inputCalls, long uniqueLayerPositions, long nativeHandoffs, long largestHandoff, boolean columns) {}
    public static Diagnostics diagnostics() { return new Diagnostics(inputs, unique, handoffs, largest, GROUPED); }
}
