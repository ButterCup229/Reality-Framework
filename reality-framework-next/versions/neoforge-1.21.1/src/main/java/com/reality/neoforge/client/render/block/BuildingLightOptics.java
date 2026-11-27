package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.ints.Int2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.LightBlock;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;

/** Reads position-dependent mod properties on the client thread. The solver only
 * sees an ordinary immutable vanilla state with the same native light behavior. */
final class BuildingLightOptics {
    // This fast path is for sparse callbacks. Dense machines stay on the existing
    // world-aware path instead of turning a worker failure into a large frame stall.
    private static final int SPARSE_CELLS = 16 * 16;
    private record Cell(BuildingLightVolume.Section section, long column, int bottom, int index, BlockState state) {
        void position(BlockPos.MutableBlockPos pos) {
            pos.set((ChunkPos.getX(column) << 4) + (index & 15), bottom + (index >>> 8),
                    (ChunkPos.getZ(column) << 4) + (index >>> 4 & 15));
        }
    }

    private final List<Cell> cells = new ArrayList<>();
    private final List<Cell> verified = new ArrayList<>();
    private final List<BuildingLightVolume.Section> sections = new ArrayList<>();

    /** Internal worker/owner hand-off. A stack trace per batch would only allocate. */
    static final class InputsRequired extends RuntimeException {
        static final InputsRequired INSTANCE = new InputsRequired();
        private InputsRequired() { super(null, null, false, false); }
    }

    boolean hasCells() { return !cells.isEmpty(); }

    /** Find live properties on immutable worker palettes before starting propagation. */
    static BuildingLightOptics locate(BuildingLightVolume volume) {
        var plan = new BuildingLightOptics();
        for (var row : volume.columns.long2ObjectEntrySet()) {
            var column = row.getValue();
            for (int i = 0; i < column.sections.length; i++) {
                var part = column.sections[i];
                if (part == null || part.aliases == null || !part.aliases.containsValue(null)) continue;
                plan.sections.add(part);
                for (int index = 0; index < 4096; index++) {
                    var state = part.raw(index & 15, index >>> 8, index >>> 4 & 15);
                    if (!part.aliases.containsKey(state) || part.aliases.get(state) != null) continue;
                    if (plan.cells.size() == SPARSE_CELLS) return null;
                    plan.cells.add(new Cell(part, row.getLongKey(), volume.min + (i << 4), index, state));
                }
            }
        }
        return plan;
    }

    /** Both coarse light-source detection and heightmap/topology still come from the
     * actual chunk. A mod may report different emission to the chunk and to ClientLevel.
     * Keep its native path if the values disagree or its face geometry is contextual. */
    static BlockState equivalent(BlockState state, int loss, int chunkEmission, int worldEmission) {
        if (chunkEmission != worldEmission || worldEmission < 0 || worldEmission > 15 || loss < 0 || loss > 15)
            return null;
        if (state.canOcclude() && state.useShapeForLightOcclusion()) return null;
        if (loss <= 1) return worldEmission == 0 ? Blocks.AIR.defaultBlockState()
                : Blocks.LIGHT.defaultBlockState().setValue(LightBlock.LEVEL, worldEmission);
        if (loss == 15 && worldEmission == 0) return Blocks.STONE.defaultBlockState();
        if (loss == 15 && worldEmission == 15) return Blocks.GLOWSTONE.defaultBlockState();
        return null;
    }

    private static BlockState read(Cell cell, ClientLevel level, LevelChunk chunk, BlockPos.MutableBlockPos pos) {
        cell.position(pos);
        var state = cell.state;
        if (chunk == null || chunk.getBlockState(pos) != state) return null;
        try {
            if (state.canOcclude() && state.useShapeForLightOcclusion()) return null;
            return equivalent(state, state.getLightBlock(level, pos), state.getLightEmission(chunk, pos), state.getLightEmission(level, pos));
        } catch (RuntimeException unsupported) {
            // A speculative observation must not make an optional mod callback mandatory.
            return null;
        }
    }

    int capture(ClientLevel level, Long2ObjectMap<LevelChunk> live) {
        var pos = new BlockPos.MutableBlockPos();
        var incomplete = java.util.Collections.newSetFromMap(new IdentityHashMap<BuildingLightVolume.Section, Boolean>());
        for (var cell : cells) {
            var alias = read(cell, level, live.get(cell.column), pos);
            if (alias == null) {
                incomplete.add(cell.section);
                continue;
            }
            if (cell.section.observed == null) cell.section.observed = new Int2ObjectOpenHashMap<>();
            cell.section.observed.put(cell.index, alias);
            verified.add(cell);
        }
        for (var section : sections) section.allObserved = !incomplete.contains(section);
        return verified.size();
    }

    /** Dynamic light may change without replacing the block. Re-read those same
     * properties before publishing; never keep an observation across building jobs. */
    boolean current(ClientLevel level, Long2ObjectMap<LevelChunk> live) {
        var pos = new BlockPos.MutableBlockPos();
        for (var cell : verified) {
            var chunk = live.get(cell.column);
            if (chunk != null && read(cell, level, chunk, pos) != cell.section.observed.get(cell.index)) return false;
        }
        return true;
    }
}
