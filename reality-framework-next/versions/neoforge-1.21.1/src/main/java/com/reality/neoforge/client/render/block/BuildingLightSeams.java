package com.reality.neoforge.client.render.block;

import it.unimi.dsi.fastutil.longs.LongOpenHashSet;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.LightLayer;

/** Whole-layer installation does not enqueue native propagation into a neighboring
 * column owned by vanilla. Reconcile those interfaces after the surrounding
 * building jobs have installed their final arrays, using only currently loaded chunks. */
final class BuildingLightSeams {
    private final LongOpenHashSet nativeEdges = new LongOpenHashSet();

    void mark(LongOpenHashSet incomplete) { nativeEdges.addAll(incomplete); }
    boolean pending() { return !nativeEdges.isEmpty(); }
    void clear() { nativeEdges.clear(); }

    /** Returns the column that was checked. Ordinary native propagation performs
     * both decreases and increases, respecting real mod faces and sky entrances. */
    long reconcileNext(ClientLevel level) {
        var it = nativeEdges.iterator();
        long key = it.nextLong();
        it.remove();
        int x = ChunkPos.getX(key), z = ChunkPos.getZ(key);
        var chunk = level.getChunkSource().getChunk(x,z,false);
        if (chunk == null) return key;
        var engine = level.getLightEngine();
        var block = engine.getLayerListener(LightLayer.BLOCK);
        var sky = level.dimensionType().hasSkyLight() ? engine.getLayerListener(LightLayer.SKY) : null;
        var a = new BlockPos.MutableBlockPos();
        var b = new BlockPos.MutableBlockPos();
        for (var face : Direction.Plane.HORIZONTAL) {
            int dx = face.getStepX(), dz = face.getStepZ();
            var neighbor = level.getChunkSource().getChunk(x+dx,z+dz,false);
            if (neighbor == null) continue;
            for (int along=0; along<16; along++) {
                int ax = (x<<4) + (dx==0 ? along : dx>0 ? 15 : 0);
                int az = (z<<4) + (dz==0 ? along : dz>0 ? 15 : 0);
                int bx = ax+dx, bz = az+dz;
                int sourceA = sky == null ? 0 : chunk.getSkyLightSources().getLowestSourceY(ax&15,az&15);
                int sourceB = sky == null ? 0 : neighbor.getSkyLightSources().getLowestSourceY(bx&15,bz&15);
                for (int y=level.getMinBuildHeight(); y<level.getMaxBuildHeight(); y++) {
                    a.set(ax,y,az); b.set(bx,y,bz);
                    int left = block.getLightValue(a), right = block.getLightValue(b);
                    if (left != 0 || right != 0) {
                        block.checkBlock(a);
                        block.checkBlock(b);
                    }
                    if (sky == null) continue;
                    int sa=sky.getLightValue(a), sb=sky.getLightValue(b);
                    if (sa==15 && sb==15 && y>=sourceA && y>=sourceB) continue;
                    if (sa!=0 || sb!=0 || y>=sourceA || y>=sourceB) {
                        sky.checkBlock(a);
                        sky.checkBlock(b);
                    }
                }
            }
        }
        return key;
    }
}
