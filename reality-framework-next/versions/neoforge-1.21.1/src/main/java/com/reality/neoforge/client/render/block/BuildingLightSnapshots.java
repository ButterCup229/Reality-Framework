package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.HashCommon;
import net.minecraft.world.level.chunk.DataLayer;

/** Owner-thread snapshot pool for overlapping light jobs in one building switch.
 * Consumers only read returned layers. Native publication takes its own writable copy.
 * A slot collision or an in-place edit is safe because reuse checks the actual bytes. */
final class BuildingLightSnapshots {
    private static final int SLOTS_PER_CHANNEL = 2048;
    private final DataLayer[][] prior = new DataLayer[2][SLOTS_PER_CHANNEL];
    private final DataLayer[] uniform = new DataLayer[16];

    DataLayer freeze(long section, int channel, DataLayer live) {
        if (live == null) return null;
        if (live.isDefinitelyHomogenous()) {
            int value = live.get(0, 0, 0);
            if (uniform[value] == null) uniform[value] = new DataLayer(value);
            return uniform[value];
        }
        int slot = (int) HashCommon.mix(section) & (SLOTS_PER_CHANNEL - 1);
        var cached = prior[channel][slot];
        if (cached != null && java.util.Arrays.equals(live.getData(), cached.getData())) return cached;
        var frozen = live.copy();
        prior[channel][slot] = frozen;
        return frozen;
    }
}
