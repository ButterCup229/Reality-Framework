package com.reality.neoforge.creator.building;

import net.minecraft.core.BlockPos;
import net.minecraft.world.level.EmptyBlockGetter;
import net.minecraft.world.level.block.state.BlockState;

/** A portable SKY certificate. All unowned cells and the exterior are assumed open
 * to full sky. The same bounds are checked against the composed client snapshot. */
public final class PortableDarkSky {
    public static final int ROOF = 1, SHELL = 2;
    private PortableDarkSky() {}

    @FunctionalInterface public interface Columns {
        /** Lowest direct source for each x + 16*z ray. Null means unknown/open. */
        int[] sources(int x, int z);
    }

    @FunctionalInterface public interface Opaque {
        boolean test(int x, int y, int z);
    }

    public static boolean opaque(BlockState state) {
        var block = state.getBlock();
        return block.getClass().getPackageName().equals("net.minecraft.world.level.block")
                && !block.hasDynamicShape()
                && state.getLightBlock(EmptyBlockGetter.INSTANCE, BlockPos.ZERO) == 15;
    }

    /** Below the lowest direct source, each non-direct step costs at least one.
     * Take the shortest possible Manhattan path from every ray that could reach
     * this footprint, even through solid walls. An open shaft has unlimited depth. */
    public static int darkThrough(int cx, int cz, Columns columns) {
        int through = Integer.MAX_VALUE;
        for (int dz = -1; dz <= 1; dz++) for (int dx = -1; dx <= 1; dx++) {
            int[] rays = columns.sources(cx + dx, cz + dz);
            if (rays == null) return Integer.MIN_VALUE;
            for (int z = 0; z < 16; z++) {
                int distanceZ = dz < 0 ? 16 - z : dz > 0 ? z + 1 : 0;
                for (int x = 0; x < 16; x++) {
                    int distance = distanceZ + (dx < 0 ? 16 - x : dx > 0 ? x + 1 : 0);
                    if (distance >= 15) continue;
                    int ray = rays[x + 16*z];
                    if (ray == Integer.MIN_VALUE) return Integer.MIN_VALUE;
                    through = Math.min(through, ray - (15 - distance));
                }
            }
        }
        return through;
    }

    /** A wall on each of the section's own six faces also proves zero, including
     * hollow rooms. A cut through any face invalidates this independent proof. */
    public static boolean sealed(Opaque opaque) {
        for (int a = 0; a < 16; a++) for (int b = 0; b < 16; b++) {
            if (!opaque.test(a,15,b) || !opaque.test(a,0,b)
                    || !opaque.test(0,a,b) || !opaque.test(15,a,b)
                    || !opaque.test(a,b,0) || !opaque.test(a,b,15)) return false;
        }
        return true;
    }
}
