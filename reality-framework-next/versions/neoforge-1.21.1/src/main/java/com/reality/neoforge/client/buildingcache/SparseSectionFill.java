package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingCacheBlob;
import com.reality.common.creator.building.cache.BuildingSliceHeights;
import com.reality.common.diagnostics.PipelineMetrics;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

import java.util.Arrays;
import java.util.BitSet;

/** Runtime work for a complete slice being filled from verified canonical air.
 * Each changed X/Z column either raises the sky entrance, leaves it alone, or needs a native face scan. */
final class SparseSectionFill {
    static final byte UNCHANGED = -3, SCAN_FACES = -2, TRANSPARENT = -1;
    private final byte[] tops;
    private final BuildingSliceHeights heights;
    private final int heightType;

    private SparseSectionFill() {
        tops = new byte[256];
        Arrays.fill(tops, UNCHANGED);
        heights = null;
        heightType = -1;
    }

    private SparseSectionFill(BuildingSliceHeights heights, int heightType) {
        this.heights = heights;
        this.heightType = heightType;
        tops = null;
    }

    /** Test the actual palette once. A height channel is reusable only if it marks exactly
     * the states that stop direct skylight. A directional face needs both neighboring states. */
    static SparseSectionFill fromHeights(BuildingSliceHeights heights, BlockState[] palette) {
        if (heights == null) return null;
        for (int i=1; i<palette.length; i++) {
            var state = palette[i];
            if (!ClientSectionDifference.staticOptics(state) || state.canOcclude() && state.useShapeForLightOcclusion())
                return null;
        }
        var flags = ClientHeightmapUpdates.predicateFlags(palette);
        int matching = 15;
        for (int i=1; i<palette.length && matching!=0; i++) {
            boolean blocksSky = palette[i].getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO)>0;
            matching &= blocksSky ? flags[i] : ~flags[i];
        }
        if (matching == 0) return null;
        return new SparseSectionFill(heights, Integer.numberOfTrailingZeros(matching));
    }

    static SparseSectionFill compute(BuildingCacheBlob blob, BlockState[] palette,
                                     ClientSectionDifference.Prepared inputs) {
        if (!inputs.needsWorld().isEmpty()) throw new IllegalArgumentException("World-dependent sparse fill");
        try (var metric = PipelineMetrics.begin(PipelineMetrics.Stage.STRUCTURE_DIFF)) {
            var plan = new SparseSectionFill();
            var kind = new byte[palette.length];
            BitSet changed = inputs.changed();
            for (int i = changed.nextSetBit(0); i >= 0; i = changed.nextSetBit(i + 1)) {
                int column = i >>> 4;
                if (plan.tops[column] == SCAN_FACES) continue;
                int entry = blob.paletteIndex(i);
                if (kind[entry] == 0) {
                    // Only changed entries went through the static-optics check on the input mask.
                    var state = palette[entry];
                    if (state.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) > 0) kind[entry] = 1;
                    else kind[entry] = state.canOcclude() && state.useShapeForLightOcclusion() ? SCAN_FACES : TRANSPARENT;
                }
                int material = kind[entry];
                int top = material == 1 ? (i & 15) + 1 : TRANSPARENT;
                plan.tops[column] = material == SCAN_FACES ? SCAN_FACES : (byte) Math.max(plan.tops[column], top);
            }
            metric.units(changed.cardinality());
            return plan;
        }
    }

    int top(int x, int z) {
        if (heights == null) return tops[x << 4 | z];
        return heights.top(heightType, x, z) + 1;
    }
}
