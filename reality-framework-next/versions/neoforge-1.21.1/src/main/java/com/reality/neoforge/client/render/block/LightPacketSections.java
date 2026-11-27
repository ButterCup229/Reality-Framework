package com.reality.neoforge.client.render.block;

import java.util.BitSet;

/** Vertical repair footprint of received native light arrays, including empty
 * arrays and one section of halo. Inputs remain owned by the network packet. */
public final class LightPacketSections {
    private LightPacketSections() {}
    public static BitSet withHalo(int count, BitSet... masks) {
        if (count < 0) throw new IllegalArgumentException("Negative light section count");
        var changed = new BitSet(count);
        for (var mask : masks) changed.or(mask);
        if (changed.length() > count) changed.clear(count, changed.length());
        var result = new BitSet(count);
        for (int i = changed.nextSetBit(0); i >= 0; i = changed.nextSetBit(i + 1))
            result.set(Math.max(0, i - 1), Math.min(count, i + 2));
        return result;
    }
}
