package com.reality.neoforge.client.buildingcache;

import com.reality.common.creator.building.cache.BuildingSliceHeights;
import com.reality.neoforge.mixin.BuildingHeightmapAccess;
import it.unimi.dsi.fastutil.longs.Long2ObjectLinkedOpenHashMap;
import net.minecraft.core.BlockPos;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.level.chunk.LevelChunk;
import net.minecraft.world.level.chunk.LevelChunkSection;
import net.minecraft.world.level.levelgen.Heightmap;

import java.lang.ref.WeakReference;
import java.util.BitSet;
import java.util.EnumSet;
import java.util.WeakHashMap;
import java.util.function.IntFunction;

/** Client-thread summaries for native palette replacement. No world or chunk is retained. */
final class ClientHeightmapUpdates {
    private static final EnumSet<Heightmap.Types> TYPES = EnumSet.of(
            Heightmap.Types.MOTION_BLOCKING, Heightmap.Types.MOTION_BLOCKING_NO_LEAVES,
            Heightmap.Types.OCEAN_FLOOR, Heightmap.Types.WORLD_SURFACE);
    private static final int MAX_COLUMNS = 8192;
    private static final Long2ObjectLinkedOpenHashMap<WeakReference<LevelChunk>> primed = new Long2ObjectLinkedOpenHashMap<>(64);
    private static final Long2ObjectLinkedOpenHashMap<WeakReference<LevelChunk>> indexedColumns = new Long2ObjectLinkedOpenHashMap<>(64);
    private static final WeakHashMap<LevelChunkSection, WeakReference<BuildingSliceHeights>> indices = new WeakHashMap<>();
    private static long indexHits;
    private static long indexedCalibrations;

    static void clear() { primed.clear(); indexedColumns.clear(); indices.clear(); indexHits=indexedCalibrations=0; }
    static long indexHits() { return indexHits; }
    static long indexedCalibrations() { return indexedCalibrations; }
    static void invalidate(int x, int z) {
        long key=ChunkPos.asLong(x,z);primed.remove(key);
        var ref=indexedColumns.remove(key);var chunk=ref==null?null:ref.get();
        if(chunk!=null)for(var section:chunk.getSections())indices.remove(section);
    }

    static void nativeChanged(BlockPos pos) {
        var ref=indexedColumns.getAndMoveToLast(ChunkPos.asLong(pos.getX()>>4,pos.getZ()>>4));
        var chunk=ref==null?null:ref.get();if(chunk==null)return;
        int i=chunk.getSectionIndex(pos.getY());
        if(i>=0&&i<chunk.getSections().length)indices.remove(chunk.getSection(i));
    }

    static void recordSection(LevelChunk chunk,int sectionIndex,BuildingSliceHeights index) {
        if(index==null)return;long key=chunk.getPos().toLong();
        var ref=indexedColumns.getAndMoveToLast(key);
        if(ref==null||ref.get()!=chunk){
            if(ref!=null)invalidate(chunk.getPos().x,chunk.getPos().z);
            indexedColumns.putAndMoveToLast(key,new WeakReference<>(chunk));
        }
        indices.put(chunk.getSection(sectionIndex),new WeakReference<>(index));
        if(indexedColumns.size()>MAX_COLUMNS){long oldest=indexedColumns.firstLongKey();invalidate(ChunkPos.getX(oldest),ChunkPos.getZ(oldest));}
    }

    private static int typeIndex(Heightmap.Types type) {
        return switch(type){case MOTION_BLOCKING->0;case MOTION_BLOCKING_NO_LEAVES->1;case OCEAN_FLOOR->2;case WORLD_SURFACE->3;default->throw new IllegalArgumentException("Unsupported height type");};
    }

    static byte[] predicateFlags(BlockState[] palette) {
        var flags=new byte[palette.length];
        for(int i=1;i<palette.length;i++)for(var type:TYPES)if(type.isOpaque().test(palette[i]))flags[i]|=(byte)(1<<typeIndex(type));
        return flags;
    }

    /** Native packet heightmaps may be absent or stale even when hasPrimedHeightmap is true. */
    static void rebuild(LevelChunk chunk) {
        invalidate(chunk.getPos().x, chunk.getPos().z);
        resetHeights(chunk);
        if (!emptyColumn(chunk)) Heightmap.primeHeightmaps(chunk, TYPES);
        rememberPrimed(chunk);
    }

    private static void rememberPrimed(LevelChunk chunk) {
        primed.putAndMoveToLast(chunk.getPos().toLong(), new WeakReference<>(chunk));
        if (primed.size() > MAX_COLUMNS) primed.removeFirst();
    }

    /** After a verified palette install, a column whose other sections are all vanilla air
     * already has all four heightmaps in that slice. Clear stale heights in the holes too. */
    private static boolean calibrateFromOnlySection(LevelChunk chunk, int sectionIndex, BuildingSliceHeights index) {
        var sections=chunk.getSections();
        if (index==null || sections[sectionIndex].hasOnlyAir()) return false;
        for (int i=0;i<sections.length;i++) {
            if (i==sectionIndex) continue;
            var section=sections[i];
            if (!section.hasOnlyAir() || section.getStates().maybeHas(
                    state->!state.is(Blocks.AIR) && !state.is(Blocks.CAVE_AIR) && !state.is(Blocks.VOID_AIR))) return false;
        }
        invalidate(chunk.getPos().x,chunk.getPos().z);
        int floor=chunk.getMinBuildHeight(), minY=floor+16*sectionIndex;
        for (var type:TYPES) {
            int kind=typeIndex(type);
            var map=(BuildingHeightmapAccess)chunk.getOrCreateHeightmapUnprimed(type);
            for (int x=0;x<16;x++) for (int z=0;z<16;z++) {
                int top=index.top(kind,x,z);
                map.reality$setHeight(x,z,top<0 ? floor : minY+top+1);
            }
        }
        rememberPrimed(chunk);
        indexedCalibrations++;
        return true;
    }

    private static void resetHeights(LevelChunk chunk) {
        // Native priming leaves empty columns untouched, so discard old heights first.
        // Zero encodes minBuildHeight, including worlds whose minimum Y is negative.
        for (var type : TYPES) {
            int words = chunk.getOrCreateHeightmapUnprimed(type).getRawData().length;
            chunk.setHeightmap(type, new long[words]);
        }
    }

    private static boolean emptyColumn(LevelChunk chunk) {
        if (chunk.getHighestFilledSectionIndex() >= 0) return false;
        // Counts alone are insufficient for unusual mod states marked as air.
        // Conservative palette proof may reject unused entries, never real geometry.
        for (var section : chunk.getSections()) {
            if (section.getStates().maybeHas(state -> !state.is(Blocks.AIR)
                    && !state.is(Blocks.CAVE_AIR) && !state.is(Blocks.VOID_AIR))) return false;
        }
        return true;
    }

    /** Called after the complete new palette is installed, before another world mutation.
     * Ordinary LevelChunk.setBlockState keeps all four summaries current between calls.
     * Full native packets, unload and connection changes must invalidate this proof.
     * Returns false for first-use calibration, true for an incremental update.
     */
    static boolean afterReplacement(LevelChunk chunk, int minY, IntFunction<BlockState> target, BitSet changed) {
        return afterReplacement(chunk,minY,target,changed,null);
    }
    static boolean afterReplacement(LevelChunk chunk, int minY, IntFunction<BlockState> target, BitSet changed,BuildingSliceHeights index) {
        var proof = primed.getAndMoveToLast(chunk.getPos().toLong());
        if (proof == null || proof.get() != chunk) {
            int sectionIndex=chunk.getSectionIndex(minY);
            if (!calibrateFromOnlySection(chunk,sectionIndex,index)) rebuild(chunk);
            recordSection(chunk,sectionIndex,index);
            return false;
        }
        recordSection(chunk,chunk.getSectionIndex(minY),index);
        if (emptyColumn(chunk)) {
            // No top can remain: avoid four native downward scans per x/z column.
            resetHeights(chunk);
            return true;
        }
        for (var type : TYPES) {
            var heightmap = chunk.getOrCreateHeightmapUnprimed(type);
            var opaque = type.isOpaque();
            for (int first = changed.nextSetBit(0); first >= 0;) {
                int column = first & ~15, x = first >> 8, z = first >> 4 & 15;
                int top = heightmap.getFirstAvailable(x, z) - 1;
                // A different, unchanged section still determines this column's height.
                if (index != null && top < minY + 16) {
                    // The decode worker already evaluated this predicate for the complete target.
                    // A higher section still wins; only a top lost below this slice needs live data.
                    int local = index.top(typeIndex(type), x, z);
                    if (local >= 0) {
                        int newHeight = minY + local + 1;
                        if (newHeight != top + 1) ((BuildingHeightmapAccess) heightmap).reality$setHeight(x, z, newHeight);
                    } else if (top >= minY) {
                        ((BuildingHeightmapAccess) heightmap).reality$setHeight(x, z, firstAvailableBelow(chunk, type, x, z, minY - 1));
                    }
                } else if (top < minY + 16) {
                    int raised = -1;
                    for (int y = 15; y >= Math.max(0, top - minY); y--) {
                        if (changed.get(column + y) && opaque.test(target.apply(column + y))) {
                            raised = y;
                            break;
                        }
                    }
                    if (raised >= 0) {
                        heightmap.update(x, minY + raised, z, target.apply(column + raised));
                    } else if (top >= minY && changed.get(column + top - minY)) {
                        // Cached section tops avoid per-block walks through long empty spans.
                        // Unknown or invalidated sections still inspect their current states.
                        ((BuildingHeightmapAccess)heightmap).reality$setHeight(x,z,firstAvailableBelow(chunk,type,x,z,top-1));
                    }
                }
                first = changed.nextSetBit(column + 16);
            }
        }
        return true;
    }

    private static int firstAvailableBelow(LevelChunk chunk,Heightmap.Types type,int x,int z,int startY) {
        int first=Math.min(chunk.getSections().length-1,chunk.getSectionIndex(startY));
        for(int sectionIndex=first;sectionIndex>=0;sectionIndex--){
            var section=chunk.getSection(sectionIndex);int minY=chunk.getMinBuildHeight()+sectionIndex*16;
            var ref=indices.get(section);var index=ref==null?null:ref.get();
            if(index!=null){
                int top=index.top(typeIndex(type),x,z);indexHits++;
                if(top<0)continue;
                if(minY+top<=startY)return minY+top+1;
            }else if(section.hasOnlyAir()&&!section.getStates().maybeHas(state->!state.is(Blocks.AIR)&&!state.is(Blocks.CAVE_AIR)&&!state.is(Blocks.VOID_AIR)))continue;
            for(int y=Math.min(15,startY-minY);y>=0;y--)if(type.isOpaque().test(section.getBlockState(x,y,z)))return minY+y+1;
        }
        return chunk.getMinBuildHeight();
    }

    private ClientHeightmapUpdates() {}
}
