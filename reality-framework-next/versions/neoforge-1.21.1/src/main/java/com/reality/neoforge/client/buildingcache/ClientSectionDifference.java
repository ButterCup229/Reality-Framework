package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.diagnostics.PipelineMetrics;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.BlockGetter;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.lighting.LightEngine;
import net.minecraft.world.level.chunk.PalettedContainer;
import net.neoforged.neoforge.common.extensions.IBlockExtension;
import java.util.BitSet;
import java.util.concurrent.CancellationException;
import java.util.function.IntFunction;

/** Reads only an owned palette snapshot and immutable resolved target; never a live world. */
final class ClientSectionDifference {
    record Prepared(BitSet changed, BitSet checkLight, BitSet needsWorld) {
        long estimatedBytes() {
            return 192L + (changed.size() + checkLight.size() + needsWorld.size()) / Byte.SIZE;
        }
    }

    /** Decode workers can prepare this comparison before the client thread has a chunk.
     * The caller must prove every source cell is canonical air immediately before use. */
    static Prepared fromAir(BuildingCacheBlob blob, BlockState[] palette) {
        var air = Blocks.AIR.defaultBlockState();
        boolean staticAir = staticOptics(air);
        var check = new boolean[palette.length];
        var live = new boolean[palette.length];
        for (int i = 1; i < palette.length; i++) {
            var state = palette[i];
            if (state == air) continue;
            live[i] = !staticAir || !staticOptics(state);
            check[i] = !live[i] && LightEngine.hasDifferentLightProperties(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, air, state);
        }
        var result = new Prepared(new BitSet(), new BitSet(), new BitSet());
        for (int i = 0; i < 4096; i++) {
            int entry = blob.paletteIndex(i);
            if (palette[entry] == air) continue;
            result.changed().set(i);
            if (live[entry]) result.needsWorld().set(i);
            else if (check[entry]) result.checkLight().set(i);
        }
        return result;
    }

    /** Classify light inputs while the independent palette comparison is on a worker.
     * Other block implementations may consult live neighbors, auxiliary light or machines. */
    static Prepared prepare(PalettedContainer<BlockState> before, IntFunction<BlockState> target) {
        try (var metric = PipelineMetrics.begin(PipelineMetrics.Stage.STRUCTURE_DIFF)) {
            var changed = new BitSet(4096);
            var checkLight = new BitSet();
            var needsWorld = new BitSet();
            BlockState previousFrom = null, previousTo = null;
            boolean known = false, relight = false;
            for (int i = 0; i < 4096; i++) {
                if ((i & 255) == 0 && Thread.currentThread().isInterrupted()) throw new CancellationException();
                var from = before.get(i >> 8, i & 15, i >> 4 & 15);
                var to = target.apply(i);
                if (from == to) continue;
                changed.set(i);
                if (from != previousFrom || to != previousTo) {
                    known = staticOptics(from) && staticOptics(to);
                    relight = known && LightEngine.hasDifferentLightProperties(EmptyBlockGetter.INSTANCE, BlockPos.ZERO, from, to);
                    previousFrom = from;
                    previousTo = to;
                }
                if (!known) needsWorld.set(i);
                else if (relight) checkLight.set(i);
            }
            metric.units(4096);
            return new Prepared(changed, checkLight, needsWorld);
        }
    }

    // The native comparator reads opacity, emission and the state's face flag.
    // In ordinary non-dynamic vanilla states the first and last are precomputed.
    // Verify the actual NeoForge dispatch before letting a decode worker read emission.
    private static final ClassValue<Boolean> STATE_ONLY_LIGHT = new ClassValue<>() {
        @Override protected Boolean computeValue(Class<?> type) {
            if (!type.getPackageName().equals(Block.class.getPackageName())) return false;
            try {
                return type.getMethod("hasDynamicShape").getDeclaringClass() == Block.class
                        && type.getMethod("hasDynamicLightEmission", BlockState.class).getDeclaringClass() == IBlockExtension.class
                        && type.getMethod("getLightEmission", BlockState.class, BlockGetter.class, BlockPos.class)
                            .getDeclaringClass() == IBlockExtension.class;
            } catch (NoSuchMethodException ignored) {
                return false;
            }
        }
    };

    static boolean staticOptics(BlockState state) {
        return state != null && state.getClass() == BlockState.class
                && STATE_ONLY_LIGHT.get(state.getBlock().getClass()) && !state.getBlock().hasDynamicShape();
    }

    static BitSet between(PalettedContainer<BlockState> before,IntFunction<BlockState> target) {
        try(var metric=PipelineMetrics.begin(PipelineMetrics.Stage.STRUCTURE_DIFF)) {
            var changed=new BitSet(4096);
            for(int i=0;i<4096;i++) {
                if((i&255)==0&&Thread.currentThread().isInterrupted())throw new CancellationException();
                if(before.get(i>>8,i&15,i>>4&15)!=target.apply(i))changed.set(i);
            }
            metric.units(4096);
            return changed;
        }
    }
    private ClientSectionDifference() {}
}
