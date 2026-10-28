package com.reality.neoforge.client.peek;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import java.util.Collection;

/** Snapshot-owned section index. Do not scan every projected block for every air section. */
final class PeekSectionPresence {
    private final LongOpenHashSet sections=new LongOpenHashSet();
    PeekSectionPresence(Collection<BlockPos> positions){
        for(var pos:positions)sections.add(key(pos));
    }
    boolean contains(BlockPos position){return sections.contains(key(position));}
    int size(){return sections.size();}
    private static long key(BlockPos position){
        return SectionPos.asLong(position.getX()>>4,position.getY()>>4,position.getZ()>>4);
    }
}
