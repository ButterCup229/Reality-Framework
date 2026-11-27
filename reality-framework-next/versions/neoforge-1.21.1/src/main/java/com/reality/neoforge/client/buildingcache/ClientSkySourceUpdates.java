package com.reality.neoforge.client.buildingcache;

import com.reality.neoforge.mixin.BuildingSkySourceAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.lighting.ChunkSkyLightSources;

import java.lang.ref.WeakReference;
import java.util.BitSet;

/** Updates direct-sky entry heights after an owned palette replacement. This is
 * not propagated lighting: checkBlock and the native light queues still run.
 * All calls, including invalidation, belong to the client/world owner thread. */
final class ClientSkySourceUpdates {
    private static final int MAX_COLUMNS = 8192;
    private record Proof(WeakReference<LevelChunk> chunk, WeakReference<ChunkSkyLightSources> sources) {}
    private static final Long2ObjectLinkedOpenHashMap<Proof> primed = new Long2ObjectLinkedOpenHashMap<>(64);
    private static long fullRebuilds, scannedColumns, skippedColumns, dynamicFallbacks;

    record Diagnostics(long fullRebuilds, long scannedColumns, long skippedColumns, long dynamicFallbacks) {}
    static Diagnostics diagnostics() {
        return new Diagnostics(fullRebuilds, scannedColumns, skippedColumns, dynamicFallbacks);
    }

    static void clear() {
        primed.clear();
        fullRebuilds = scannedColumns = skippedColumns = dynamicFallbacks = 0;
    }

    static void invalidate(int x, int z) { primed.remove(ChunkPos.asLong(x, z)); }

    private static void remember(LevelChunk chunk) {
        primed.putAndMoveToLast(chunk.getPos().toLong(), new Proof(new WeakReference<>(chunk), new WeakReference<>(chunk.getSkyLightSources())));
        if (primed.size() > MAX_COLUMNS) primed.removeFirst();
    }

    static void rebuild(LevelChunk chunk) {
        invalidate(chunk.getPos().x, chunk.getPos().z);
        chunk.initializeLightSources();
        fullRebuilds++;
        remember(chunk);
    }

    /** The diff is the same validated snapshot used by the palette commit.
     * Ordinary/native mutations invalidate the proof before their next replacement.
     * Dynamic shapes may depend on other columns, so they retain the full scan. */
    static void afterReplacement(LevelChunk chunk, int minY, BitSet changed, PalettedContainer<BlockState> oldStates) {
        afterReplacement(chunk, minY, changed, oldStates, null);
    }
    static void afterReplacement(LevelChunk chunk, int minY, BitSet changed, PalettedContainer<BlockState> oldStates,
                                 SparseSectionFill sparse) {
        if (com.reality.neoforge.creator.building.BuildingTransferTuning.fullSkySourceScan()) {
            rebuild(chunk);
            return;
        }
        var proof = primed.getAndMoveToLast(chunk.getPos().toLong());
        var sources = chunk.getSkyLightSources();
        if (proof == null || proof.chunk.get() != chunk || proof.sources.get() != sources) {
            rebuild(chunk);
            return;
        }
        boolean dynamic = oldStates.maybeHas(state -> state.getBlock().hasDynamicShape());
        for (var section : chunk.getSections()) {
            if (dynamic) break;
            dynamic = section.getStates().maybeHas(state -> state.getBlock().hasDynamicShape());
        }
        int highest = chunk.getHighestFilledSectionIndex();
        // Vanilla skips the interior of entirely empty sections. After this section gains
        // its first blocks, a directional face immediately above can matter even in untouched columns.
        int above = chunk.getSectionIndex(minY) + 1;
        boolean upperFaces = sparse != null && above < chunk.getSections().length
                && chunk.getSection(above).getStates().maybeHas(s -> s.canOcclude() && s.useShapeForLightOcclusion());
        if (dynamic || highest < 0 || upperFaces) {
            if (dynamic) dynamicFallbacks++;
            rebuild(chunk);
            return;
        }

        // The native scan owns mutable scratch positions. No asynchronous use or
        // publication of this map is allowed, and a failed scan loses its proof.
        invalidate(chunk.getPos().x, chunk.getPos().z);
        var access = (BuildingSkySourceAccess) sources;
        int floor = chunk.getMinBuildHeight() - 1;
        for (int column = 0; column < 256; column++) {
            int first = column << 4;
            int changedCell = changed.nextSetBit(first);
            int x = column >> 4, z = column & 15;
            // Only the two edges of a changed voxel can affect this column's
            // source. A source above the section's top edge is still valid.
            if (changedCell < 0 || changedCell >= first + 16 || sources.getLowestSourceY(x, z) > minY + 16) {
                skippedColumns++;
                continue;
            }
            if (sparse != null) {
                int local = sparse.top(x, z);
                if (local != SparseSectionFill.SCAN_FACES) {
                    // Filling canonical air cannot open an existing sky path. Ordinary opacity
                    // closes the edge above the new block. Directional faces use the native scan.
                    if (local > 0 && minY + local > sources.getLowestSourceY(x, z))
                        access.reality$setSource(x + z * 16, minY + local);
                    skippedColumns++;
                    continue;
                }
            }
            int y = access.reality$findLowestSourceY(chunk, highest, x, z);
            access.reality$setSource(x + z * 16, Math.max(floor, y));
            scannedColumns++;
        }
        remember(chunk);
    }

    private ClientSkySourceUpdates() {}
}
