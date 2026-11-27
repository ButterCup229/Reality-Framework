package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.Long2ObjectOpenHashMap;
import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.world.level.ChunkPos;

import java.util.BitSet;
import java.util.function.Consumer;

/** A building batch owns its checks and both layers' entire affected columns. Horizontal
 * light attenuates at each step. Direct sky can run to the bottom of a column. */
final class BuildingLightRegion {
    static final int SIDE = 8;
    final Long2ObjectOpenHashMap<BitSet> checks = new Long2ObjectOpenHashMap<>();
    final LongOpenHashSet columns = new LongOpenHashSet();
    private LongOpenHashSet output, read, sentToNative;
    final long firstTick;
    long lastTick;

    BuildingLightRegion(long tick){firstTick=lastTick=tick;}
    boolean canWait(long tick){return tick>=firstTick&&tick-firstTick<20;}

    static long tile(int chunkX, int chunkZ) {
        return ChunkPos.asLong(Math.floorDiv(chunkX, SIDE), Math.floorDiv(chunkZ, SIDE));
    }

    BitSet section(long key) {
        if (sentToNative != null) sentToNative.remove(ChunkPos.asLong(SectionPos.x(key), SectionPos.z(key)));
        var mask = checks.get(key);
        if (mask == null) {
            mask = new BitSet();
            checks.put(key, mask);
            if(columns.add(ChunkPos.asLong(SectionPos.x(key), SectionPos.z(key)))){output=null;read=null;}
        }
        return mask;
    }

    LongOpenHashSet output(){if(output==null)output=neighbors(columns);return output;}
    LongOpenHashSet read(){if(read==null)read=neighbors(output());return read;}

    static LongOpenHashSet neighbors(LongOpenHashSet columns) {
        var expanded = new LongOpenHashSet();
        for (var it=columns.iterator(); it.hasNext();) {
            long key=it.nextLong();
            int x=ChunkPos.getX(key), z=ChunkPos.getZ(key);
            for (int dx=-1; dx<=1; dx++) for (int dz=-1; dz<=1; dz++)
                expanded.add(ChunkPos.asLong(x+dx,z+dz));
        }
        return expanded;
    }

    /** A capture can be retried while the camera is moving. Resend a native check
     * only if this input was edited again or has newly acquired an incomplete neighbor. */
    LongOpenHashSet newNativeInputs(LongOpenHashSet incompleteOutputs) {
        var affected = neighbors(incompleteOutputs);
        affected.retainAll(columns);
        if (sentToNative == null) sentToNative = new LongOpenHashSet();
        affected.removeAll(sentToNative);
        sentToNative.addAll(affected);
        return affected;
    }

    void visit(Consumer<BlockPos> action) { visit(columns, action); }

    void visit(LongOpenHashSet selected, Consumer<BlockPos> action) {
        var pos = new BlockPos.MutableBlockPos();
        for (var row : checks.long2ObjectEntrySet()) {
            long key=row.getLongKey();
            if (!selected.contains(ChunkPos.asLong(SectionPos.x(key), SectionPos.z(key)))) continue;
            int x=SectionPos.x(key)<<4, y=SectionPos.y(key)<<4, z=SectionPos.z(key)<<4;
            BitSet mask=row.getValue();
            for(int i=mask.nextSetBit(0);i>=0;i=mask.nextSetBit(i+1))
                action.accept(pos.set(x+(i>>>8), y+(i&15), z+((i>>>4)&15)));
        }
    }
}
