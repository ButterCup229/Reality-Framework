package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingSliceHeights;
import com.reality.common.diagnostics.PipelineMetrics;
import com.reality.neoforge.client.refresh.BlockVisualRefreshService;
import com.reality.neoforge.creator.building.BuildingSectionCensus;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.minecraft.world.level.lighting.LightEngine;

import java.util.BitSet;
import java.util.function.IntFunction;

/** Native section snapshots prepared without a live world, committed on the client thread. */
final class ClientSectionReplacement {
    // Process-lifetime telemetry for the opt-in switch trace. Updated on the client thread.
    static long preparedLightCells;
    static long runtimeSparseSections;
    private static final int MIN_CHANGED_CELLS = 512;
    private static final int MIN_AIR_CHANGED_CELLS = 64;
    static boolean sparseFillCandidate(int changes) {
        return changes >= MIN_AIR_CHANGED_CELLS && changes < MIN_CHANGED_CELLS;
    }
    static final class Prepared {
        private final byte[] encoded;
        private final long[] nativeWords;
        private final int wordsStart, wordsEnd;
        private final BlockState[] countedStates;
        private final int[] counts;
        private final boolean clearsToAir;

        private Prepared(PalettedContainer<BlockState> states) {
            this(states, null, null);
        }

        private Prepared(PalettedContainer<BlockState> states, BlockState[] countedStates, int[] counts) {
            this.countedStates = countedStates;
            this.counts = counts;
            var first = states.get(0, 0, 0);
            clearsToAir = (first.is(Blocks.AIR) || first.is(Blocks.CAVE_AIR) || first.is(Blocks.VOID_AIR))
                    && !states.maybeHas(state -> state != first);
            // The temporary container is private to this worker. Retain its written
            // native words after serialization; live world storage never aliases them.
            var buffer = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer(states.getSerializedSize())) {
                private long[] words;
                private int start, end;
                @Override public FriendlyByteBuf writeLongArray(long[] values) {
                    words = values;
                    start = writerIndex();
                    super.writeLongArray(values);
                    end = writerIndex();
                    return this;
                }
            };
            try {
                states.write(buffer);
                nativeWords = buffer.words;
                wordsStart = buffer.start;
                wordsEnd = buffer.end;
                encoded = new byte[buffer.readableBytes()];
                buffer.readBytes(encoded);
            } finally {
                buffer.release();
            }
        }

        static Prepared create(BuildingCacheBlob blob, BlockState[] states) {
            return create(blob, index -> states[index]);
        }

        /** The verified RF blob already has a palette. Pack its indices directly
         * into vanilla's Y/Z/X order, without resizing a palette 4096 cells at a time.
         * Registry identities stay in this connection's RAM. */
        static Prepared fromPalette(BuildingCacheBlob blob, BlockState[] resolved) {
            if (blob.cellCount() != 4096) return null;
            var unique = new java.util.ArrayList<BlockState>();
            var ids = new java.util.IdentityHashMap<BlockState,Integer>();
            int[] remap = new int[resolved.length];
            for (int i = 1; i < resolved.length; i++) {
                var state = resolved[i];
                if (state == null || state.hasBlockEntity()) return null;
                Integer id = ids.get(state);
                if (id == null) {
                    id = unique.size();
                    ids.put(state, id);
                    unique.add(state);
                }
                remap[i] = id;
            }
            var registry = Block.BLOCK_STATE_REGISTRY;
            var strategy = PalettedContainer.Strategy.SECTION_STATES;
            if (unique.size() == 1) return new Prepared(new PalettedContainer<>(registry, unique.getFirst(), strategy));
            if (unique.isEmpty() || unique.size() > 256) return create(blob, i -> resolved[blob.paletteIndex(i)]);
            int bits = Math.max(4, Integer.SIZE - Integer.numberOfLeadingZeros(unique.size() - 1));
            var packed = new net.minecraft.util.SimpleBitStorage(bits, 4096);
            int[] counts = new int[unique.size()];
            for (int index = 0; index < 4096; index++) {
                int nativeIndex = (index & 15) << 8 | (index & 240) | index >> 8;
                int state = remap[blob.paletteIndex(index)];
                packed.set(nativeIndex, state);
                counts[state]++;
            }
            return new Prepared(new PalettedContainer<>(registry, strategy,
                    strategy.getConfiguration(registry, bits), packed, unique), unique.toArray(BlockState[]::new), counts);
        }
        static Prepared create(BuildingCacheBlob blob, IntFunction<BlockState> states) {
            if (blob.cellCount() != 4096) return null;
            for (int index=0;index<4096;index++) {var state=states.apply(index);if (state == null || state.hasBlockEntity()) return null;}
            var first=states.apply(0);
            var palette = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, first,
                    PalettedContainer.Strategy.SECTION_STATES);
            for (int index = 0; index < 4096; index++) {
                var state=states.apply(index);
                if (state != first) palette.set(index >> 8, index & 15, index >> 4 & 15, state);
            }
            return new Prepared(palette);
        }

        LevelChunkSection copyWithBiomes(LevelChunkSection previous) {
            var states = new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, Blocks.AIR.defaultBlockState(),
                    PalettedContainer.Strategy.SECTION_STATES);
            readInto(states);
            return new LevelChunkSection(states, previous.getBiomes());
        }

        long estimatedBytes() {
            // Retain a conservative allowance for palette objects alongside packed state bits.
            return 4096L + encoded.length + (nativeWords == null ? 0 : nativeWords.length * 8L)
                    + (counts == null ? 0 : counts.length * 12L);
        }

        boolean clearsToAir() { return clearsToAir; }

        void applyTo(LevelChunkSection section) {
            readInto(section.getStates());
            if (counts != null && section instanceof BuildingSectionCensus census) {
                census.reality$recount(counter -> {
                    for (int i = 0; i < counts.length; i++) {
                        if (counts[i] != 0) counter.accept(countedStates[i], counts[i]);
                    }
                });
            } else {
                section.recalcBlockCounts();
            }
        }

        private void readInto(PalettedContainer<BlockState> states) {
            var buffer = new FriendlyByteBuf(io.netty.buffer.Unpooled.wrappedBuffer(encoded)) {
                @Override public long[] readLongArray(long[] target) {
                    if (readerIndex() != wordsStart || target == null || nativeWords == null
                            || target.length != nativeWords.length) return super.readLongArray(target);
                    System.arraycopy(nativeWords, 0, target, 0, target.length);
                    readerIndex(wordsEnd);
                    return target;
                }
            };
            try {
                // Vanilla still binds the palette/resize handler to the destination.
                // The already written 4096-cell image is published in one array copy.
                states.read(buffer);
            } finally {
                buffer.release();
            }
        }

        static void restore(LevelChunkSection section, PalettedContainer<BlockState> previous) {
            var buffer = new FriendlyByteBuf(io.netty.buffer.Unpooled.buffer(previous.getSerializedSize()));
            try {
                previous.write(buffer);
                section.getStates().read(buffer);
                section.recalcBlockCounts();
            } finally {
                buffer.release();
            }
        }

        static void rebuildHeightmaps(LevelChunk chunk) {
            ClientHeightmapUpdates.rebuild(chunk);
        }
    }

    /** Returns changed cells, or -1 when ordinary cell updates are required. */
    static int apply(ClientLevel level, LevelChunk chunk, SectionPos section,
                     Prepared prepared, IntFunction<BlockState> target, BitSet knownChanges,
                     ClientSectionDifference.Prepared inputs, BuildingSliceHeights heights, boolean fillingAir,
                     SparseSectionFill sparse) {
        int sectionIndex = level.getSectionIndexFromSectionY(section.y());
        if (sectionIndex < 0 || sectionIndex >= chunk.getSections().length) return -1;
        var previous = chunk.getSection(sectionIndex);
        if (previous.getStates().maybeHas(BlockState::hasBlockEntity)) return -1;
        for (var pos : chunk.getBlockEntitiesPos()) if (SectionPos.of(pos).equals(section)) return -1;

        // A caller may supply a diff only while its captured Use remains untainted.
        var changed = knownChanges==null?ClientSectionDifference.between(previous.getStates(),target):knownChanges;
        int count = changed.cardinality();
        if (count == 0) return 0;
        // A sparse clear or a fill from a proven canonical-air source can commit
        // its prepared palette without issuing hundreds of individual world updates.
        if (count < (prepared.clearsToAir() || fillingAir || sparse != null ? MIN_AIR_CHANGED_CELLS : MIN_CHANGED_CELLS)) return -1;

        var oldStates = snapshot(previous.getStates());
        var light = level.getLightEngine();
        var refresh = BlockVisualRefreshService.getInstance();
        try {
            prepared.applyTo(previous);
            try (var metric = PipelineMetrics.begin(PipelineMetrics.Stage.HEIGHTMAP_UPDATE)) {
                ClientHeightmapUpdates.afterReplacement(chunk, section.minBlockY(), target, changed,heights);
            }
            try (var metric = PipelineMetrics.begin(PipelineMetrics.Stage.SKY_SOURCE_UPDATE)) {
                ClientSkySourceUpdates.afterReplacement(chunk, section.minBlockY(), changed, oldStates, sparse);
            }
            light.updateSectionStatus(section, previous.hasOnlyAir());
            var pos = new BlockPos.MutableBlockPos();
            // A prepared mask is usable only with its original, still-current structural diff.
            boolean usePrepared = inputs != null && inputs.changed() == changed;
            var lightChanges = usePrepared ? (BitSet) inputs.checkLight().clone() : new BitSet(4096);
            var live = usePrepared ? inputs.needsWorld() : changed;
            if (sparse != null)
                com.reality.neoforge.client.render.block.SpatialBuildingLight.changed(level, section.x(), section.z());
            if (usePrepared && com.reality.common.diagnostics.BuildingFlowTrace.active())
                preparedLightCells += count - live.cardinality();
            for (int index = live.nextSetBit(0); index >= 0; index = live.nextSetBit(index + 1)) {
                int x = index >> 8, y = index & 15, z = index >> 4 & 15;
                pos.set(section.minBlockX() + x, section.minBlockY() + y, section.minBlockZ() + z);
                if (LightEngine.hasDifferentLightProperties(chunk, pos, oldStates.get(x,y,z), target.apply(index))) {
                    lightChanges.set(index);
                }
            }
            if(!com.reality.neoforge.client.render.block.SpatialBuildingLight.captureMask(level,section,lightChanges)){
                for(int index=lightChanges.nextSetBit(0);index>=0;index=lightChanges.nextSetBit(index+1)){
                    pos.set(section.minBlockX()+(index>>8),section.minBlockY()+(index&15),section.minBlockZ()+(index>>4&15));light.checkBlock(pos);
                }
            }
            refresh.indexSectionReplacement(chunk, sectionIndex);
            refreshSection(section);
            chunk.setUnsaved(true);
            if (sparse != null && com.reality.common.diagnostics.BuildingFlowTrace.active()) runtimeSparseSections++;
            return count;
        } catch (RuntimeException failure) {
            try {
                Prepared.restore(previous, oldStates);
                Prepared.rebuildHeightmaps(chunk);
                ClientSkySourceUpdates.rebuild(chunk);
                light.updateSectionStatus(section, previous.hasOnlyAir());
                refresh.indexSectionReplacement(chunk, sectionIndex);
                refreshSection(section);
            } catch (RuntimeException rollback) {
                failure.addSuppressed(rollback);
            }
            throw failure;
        }
    }

    /** Capture on the client thread before a native read() can mutate the live
     * palette. SingleValuePalette.copy() returns itself: a normal container copy
     * would otherwise change with the live palette, breaking diffs and rollback. */
    static PalettedContainer<BlockState> snapshot(PalettedContainer<BlockState> states) {
        var first = states.get(0, 0, 0);
        if (!states.maybeHas(state -> state != first)) {
            return new PalettedContainer<>(Block.BLOCK_STATE_REGISTRY, first,
                    PalettedContainer.Strategy.SECTION_STATES);
        }
        return states.copy();
    }

    private static void refreshSection(SectionPos section) {
        // Sodium bypasses the individual dirty callback in its neighbor helper.
        // Use the same entry as our refresh dispatcher so the surrounding apply
        // batch captures and deduplicates each section before mesh work starts.
        var renderer = Minecraft.getInstance().levelRenderer;
        for (int x = section.x() - 1; x <= section.x() + 1; x++) {
            for (int y = section.y() - 1; y <= section.y() + 1; y++) {
                for (int z = section.z() - 1; z <= section.z() + 1; z++) {
                    renderer.setSectionDirty(x, y, z);
                }
            }
        }
    }

    private ClientSectionReplacement() {}
}
