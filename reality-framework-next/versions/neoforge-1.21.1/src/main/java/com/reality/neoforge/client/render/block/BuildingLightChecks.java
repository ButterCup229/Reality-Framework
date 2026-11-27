package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;

/** Readiness metadata only. The native engine retains ownership and ordering of
 * every block check. Starting a native wave transfers its section membership;
 * later changes get a new membership/lease, even for an active section.
 * No position hash set, second light queue or world snapshot is created here. */
public final class BuildingLightChecks {
    private LongOpenHashSet sections = new LongOpenHashSet();
    private int inputs;

    /** Native check calls, including repeated positions; not deduplicated work. */
    public record Wave(LongOpenHashSet sections, int checkCount) {}

    public static long section(BlockPos pos) {
        return SectionPos.asLong(pos.getX() >> 4, pos.getY() >> 4, pos.getZ() >> 4);
    }

    /** A new membership needs one lease, independently in each native engine. */
    public boolean add(BlockPos pos) {
        inputs++;
        return sections.add(section(pos));
    }

    public boolean isEmpty() { return sections.isEmpty(); }
    public int sectionCount() { return sections.size(); }
    public void forEachSection(java.util.function.LongConsumer action) { sections.forEach(action); }

    /** Called only at a native wave boundary. No copy proportional to block count. */
    public Wave take() {
        var wave = new Wave(sections, inputs);
        sections = new LongOpenHashSet();
        inputs = 0;
        return wave;
    }
}
