package com.reality.neoforge.client.render.block;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.level.ChunkPos;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/** Immutable rule projection. Publish one reference so terrain workers cannot see a half-cleared
 * type/position pair. Chunk membership is built once per change, not per received light packet. */
final class BlockVisualSnapshot<V> {
    private final Map<ResourceLocation, V> types;
    private final Map<BlockPos, V> positions;
    private final Map<Long, Set<BlockPos>> positionsByChunk;

    BlockVisualSnapshot(Map<ResourceLocation, V> types, Map<BlockPos, V> positions) {
        this.types = Map.copyOf(types);
        var immutablePositions = new HashMap<BlockPos, V>();
        positions.forEach((pos, value) -> immutablePositions.put(pos.immutable(), value));
        this.positions = Map.copyOf(immutablePositions);
        var chunks = new HashMap<Long, Set<BlockPos>>();
        this.positions.keySet().forEach(pos -> chunks.computeIfAbsent(ChunkPos.asLong(pos),
                ignored -> new HashSet<>()).add(pos));
        chunks.replaceAll((key, members) -> Set.copyOf(members));
        positionsByChunk = Map.copyOf(chunks);
    }

    Map<ResourceLocation, V> types() { return types; }
    Map<BlockPos, V> positions() { return positions; }
    boolean isEmpty() { return types.isEmpty() && positions.isEmpty(); }

    void forEachNearChunk(int x, int z, Consumer<BlockPos> visit) {
        for (int dx = -1; dx <= 1; dx++) for (int dz = -1; dz <= 1; dz++)
            positionsByChunk.getOrDefault(ChunkPos.asLong(x + dx, z + dz), Set.of()).forEach(visit);
    }
}
